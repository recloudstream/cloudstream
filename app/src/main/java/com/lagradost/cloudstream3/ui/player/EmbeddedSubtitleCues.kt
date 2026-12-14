@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.lagradost.cloudstream3.ui.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SubtitleParser
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.UpdatedMatroskaExtractor
import java.io.ByteArrayOutputStream

/** Reads every embedded text subtitle line of a local MKV so the sync dialog has the full list. */
object EmbeddedSubtitleCues {
    @Volatile
    private var byTrack: Map<String, List<SubtitleCue>> = emptyMap()

    @Volatile
    private var token: String = ""

    fun prefetch(context: Context, uri: Uri) {
        byTrack = emptyMap()
        token = uri.toString()
        if (uri.scheme != "content" && uri.scheme != "file") return
        val app = context.applicationContext
        val mine = token
        Thread {
            try {
                val result = extract(app, uri)
                if (mine == token) byTrack = result
            } catch (t: Throwable) {
                Log.e("EmbeddedSubCues", "extract failed", t)
            }
        }.start()
    }

    fun cuesFor(trackId: String?): List<SubtitleCue>? {
        val m = byTrack
        if (m.isEmpty()) return null
        return m[trackId] ?: m.values.singleOrNull()
    }

    private val END_SRT = Regex("-->\\s*(\\d+):(\\d+):(\\d+)[,.](\\d+)")
    private val SSA = Regex("^Dialogue:\\s*[^,]*,\\d+:\\d+:\\d+[:.]\\d+,(\\d+):(\\d+):(\\d+)[:.](\\d+),(.*)$", RegexOption.DOT_MATCHES_ALL)

    private fun tc(h: String, m: String, s: String, f: String): Long =
        ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + (f + "00").take(3).toLong()

    private fun clean(t: String): List<String> =
        t.replace(Regex("\\{[^}]*\\}"), "")
            .replace(Regex("<[^>]+>"), "")
            .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            .split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    private class CueTrack(val type: Int) : TrackOutput {
        var id: String? = null
        var mime: String? = null
        val cues = ArrayList<SubtitleCue>()
        private val buf = ByteArrayOutputStream()
        private val scratch = ByteArray(64 * 1024)
        private val isText get() = type == C.TRACK_TYPE_TEXT

        override fun format(format: Format) {
            id = format.id
            mime = format.sampleMimeType
        }

        override fun sampleData(
            input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int
        ): Int {
            val n = input.read(scratch, 0, minOf(length, scratch.size))
            if (n > 0 && isText) buf.write(scratch, 0, n)
            return n
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (isText) buf.write(data.data, data.position, length)
            data.skipBytes(length)
        }

        override fun sampleMetadata(
            timeUs: Long, flags: Int, size: Int, offset: Int,
            cryptoData: TrackOutput.CryptoData?
        ) {
            if (isText && buf.size() > 0) parse(timeUs / 1000, String(buf.toByteArray(), Charsets.UTF_8))
            buf.reset()
        }

        private fun parse(startMs: Long, s: String) {
            val dur: Long
            val text: String
            when (mime) {
                MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_VTT -> {
                    val m = END_SRT.find(s) ?: return
                    dur = tc(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                    text = s.substring(m.range.last + 1)
                }
                MimeTypes.TEXT_SSA -> {
                    val m = SSA.find(s) ?: return
                    dur = tc(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                    text = m.groupValues[5].split(",", limit = 9).lastOrNull() ?: return
                }
                else -> return
            }
            val lines = clean(text)
            if (lines.isNotEmpty()) cues.add(SubtitleCue(startMs, maxOf(dur, 1L), lines))
        }
    }

    private class Out : ExtractorOutput {
        val tracks = HashMap<Int, CueTrack>()
        override fun track(id: Int, type: Int): TrackOutput =
            tracks.getOrPut(id) { CueTrack(type) }

        override fun endTracks() {}
        override fun seekMap(seekMap: SeekMap) {}
    }

    private fun extract(context: Context, uri: Uri): Map<String, List<SubtitleCue>> {
        val out = Out()
        val ds = DefaultDataSource.Factory(context).createDataSource()
        try {
            val total = ds.open(DataSpec(uri))
            var input = DefaultExtractorInput(ds, 0, total)
            val extractor = UpdatedMatroskaExtractor(
                SubtitleParser.Factory.UNSUPPORTED,
                UpdatedMatroskaExtractor.FLAG_EMIT_RAW_SUBTITLE_DATA
            )
            extractor.init(out)
            val holder = PositionHolder()
            while (true) {
                val r = extractor.read(input, holder)
                if (r == Extractor.RESULT_END_OF_INPUT) break
                if (r == Extractor.RESULT_SEEK) {
                    ds.close()
                    ds.open(DataSpec.Builder().setUri(uri).setPosition(holder.position).build())
                    input = DefaultExtractorInput(ds, holder.position, total)
                }
            }
        } finally {
            try { ds.close() } catch (_: Throwable) {}
        }
        val res = LinkedHashMap<String, List<SubtitleCue>>()
        out.tracks.values.forEach { t ->
            val id = t.id
            if (id != null && t.cues.isNotEmpty()) {
                res[id] = t.cues.sortedBy { it.startTimeMs }.distinctBy { it.startTimeMs to it.text }
            }
        }
        return res
    }
}
