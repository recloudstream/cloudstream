package com.lagradost.cloudstream3.ui.player

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.mihon.common.preference.DataPreferenceStore
import java.util.Locale

/**
 * Reads subtitles aloud with Android TextToSpeech. Language and voice are chosen in settings (Vietnamese by default).
 *
 * Lines are queued (none is cut off mid-sentence). When subtitles arrive faster than they can be read, there are 3 ways to cope:
 *  1. Auto speed-up: the further behind, the faster the next line is read, up to [PREF_MAX_RATE] %.
 *  2. Skip lines that are more than [PREF_DROP_SECONDS] seconds late compared to when they appeared on screen.
 *  3. Wait mode ([PREF_PAUSE_MODE]): pause the video until the line is read, no speed-up, no skipping.
 *
 * While reading, the video's original volume is lowered to [PREF_ORIGINAL_VOLUME] % and restored when the queue is empty.
 * All state is only touched on the main thread.
 */
object SubtitleTts {
    private const val TAG = "SubtitleTts"

    const val PREF_ENABLED = "subtitle_tts_enabled"
    const val PREF_VOICE = "subtitle_tts_voice"
    const val PREF_LANGUAGE = "subtitle_tts_language"
    const val PREF_ORIGINAL_VOLUME = "subtitle_tts_original_volume"
    const val PREF_SPEECH_RATE = "subtitle_tts_speech_rate"
    const val PREF_AUTO_BOOST = "subtitle_tts_auto_boost"
    const val PREF_MAX_RATE = "subtitle_tts_max_rate"
    const val PREF_DROP_SECONDS = "subtitle_tts_drop_seconds"
    const val PREF_PAUSE_MODE = "subtitle_tts_pause_mode"
    const val PREF_SHOW_SUBTITLE = "subtitle_tts_show_subtitle"

    /** Default reading language (BCP-47 tag). */
    const val DEFAULT_LANGUAGE = "vi-VN"

    /** Special value of [PREF_VOICE]: let the system pick the default voice for the language. */
    const val VOICE_DEFAULT = ""

    const val DEFAULT_ORIGINAL_VOLUME = 20 // %
    const val DEFAULT_SPEECH_RATE = 100 // %
    const val DEFAULT_MAX_RATE = 200 // %
    const val DEFAULT_DROP_SECONDS = 5

    /** Accepted delay (seconds) before speed-up starts. */
    private const val LAG_TOLERANCE_SEC = 1.0f

    /** Characters read per second at 1.0x speed (initial value, re-learned automatically). */
    private const val INITIAL_CPS = 13f

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Player operations needed by this class, provided by CS3IPlayer. */
    class Host(
        val getVolume: () -> Float,
        val setVolume: (Float) -> Unit,
        /** true if the user wants playback (playWhenReady), even while buffering. */
        val isPlayRequested: () -> Boolean,
        val setPlaying: (Boolean) -> Unit,
    )

    private class Item(val id: String, val text: String, val enqueuedAt: Long)

    private var tts: TextToSpeech? = null
    private var ready = false
    private var appContext: Context? = null
    private var host: Host? = null

    private val queue = ArrayDeque<Item>()
    private var current: Item? = null
    private var currentStartMs = 0L
    private var currentRate = 1f
    private var utteranceCounter = 0L
    private var lastText: String? = null

    /** Characters read per second at 1.0x, learned gradually from actual reading time. */
    private var cps = INITIAL_CPS

    // Lower the volume
    private var ducked = false
    private var savedVolume = 1f

    // Wait mode: the video is paused by the reader (as opposed to the user pausing it)
    private var pausedByTts = false

    private var appliedKey: String? = null

    private val watchdog = Runnable {
        Log.w(TAG, "Utterance timed out, moving on")
        val item = current
        if (item != null) {
            try {
                tts?.stop()
            } catch (t: Throwable) {
                Log.e(TAG, "stop failed", t)
            }
            current = null
            pump()
        }
    }

    private fun store(context: Context) = DataPreferenceStore(context)

    fun isEnabled(context: Context): Boolean =
        store(context).getBoolean(PREF_ENABLED, false).get()

    /** False only when reading is on and the user chose to hide the on-screen subtitle. */
    fun shouldShowSubtitle(context: Context): Boolean {
        val appCtx = context.applicationContext
        return !isEnabled(appCtx) || store(appCtx).getBoolean(PREF_SHOW_SUBTITLE, true).get()
    }

    /**
     * Called with each new group of subtitle cues (may be called from any thread).
     */
    fun onSubtitleText(context: Context, text: CharSequence?, host: Host) {
        val appCtx = context.applicationContext
        if (!isEnabled(appCtx)) {
            mainHandler.post { if (tts != null) stopAll() }
            return
        }

        val clean = clean(text)
        if (clean.isEmpty()) {
            // Cue disappeared: let the current line finish, only allow re-reading an identical line later.
            lastText = null
            return
        }
        // The player may resend the same cue several times (style change, small seek...)
        if (clean == lastText) return
        lastText = clean

        val now = SystemClock.elapsedRealtime()
        mainHandler.post {
            // Don't read lines that appear while the user has paused (unless we paused it ourselves).
            if (!host.isPlayRequested() && !pausedByTts) return@post

            this.host = host
            appContext = appCtx
            queue.addLast(Item("sub_tts_${++utteranceCounter}", clean, now))

            ensureEngine(appCtx)
            if (ready) pump()
        }
    }

    // ---------------------------------------------------------------- engine

    private fun ensureEngine(appCtx: Context) {
        if (tts != null) return
        tts = TextToSpeech(appCtx) { status ->
            mainHandler.post {
                val engine = tts ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    Log.e(TAG, "TTS init failed: $status")
                    release()
                    return@post
                }
                engine.setOnUtteranceProgressListener(progressListener)
                ready = true
                pump()
            }
        }
    }

    private fun applyVoice(appCtx: Context, engine: TextToSpeech) {
        val settings = store(appCtx)
        val languageTag = settings.getString(PREF_LANGUAGE, DEFAULT_LANGUAGE).get()
            .ifBlank { DEFAULT_LANGUAGE }
        val voiceName = settings.getString(PREF_VOICE, VOICE_DEFAULT).get()
        val key = "$languageTag|$voiceName"
        if (key == appliedKey) return
        appliedKey = key

        val locale = Locale.forLanguageTag(languageTag)
        val voice = if (voiceName.isEmpty()) null else
            engine.voices?.firstOrNull { it.name == voiceName && it.locale.language == locale.language }
        if (voice != null) {
            engine.setVoice(voice)
        } else {
            val result = engine.setLanguage(locale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.w(TAG, "TTS language not available on this device: $languageTag")
            }
        }
    }

    // ---------------------------------------------------------------- queue

    /** Takes the next line from the queue and reads it, or finishes if the queue is empty. */
    private fun pump() {
        val appCtx = appContext ?: return
        val engine = tts ?: return
        if (!ready) return

        val settings = store(appCtx)
        val pauseMode = settings.getBoolean(PREF_PAUSE_MODE, false).get()

        if (current != null) {
            // A new line arrives while reading: in wait mode, pause the video until reading is done.
            if (pauseMode && queue.isNotEmpty()) pauseVideo()
            return
        }

        val dropMs = settings.getInt(PREF_DROP_SECONDS, DEFAULT_DROP_SECONDS).get()
            .coerceIn(1, 60) * 1000L
        val now = SystemClock.elapsedRealtime()

        // Drop lines that have waited too long (except in wait mode), then take the first remaining line
        if (!pauseMode) {
            while (queue.isNotEmpty() && now - queue.first().enqueuedAt > dropMs) {
                Log.d(TAG, "Dropped stale line: ${queue.removeFirst().text}")
            }
        }
        val item = queue.removeFirstOrNull()
        if (item == null) {
            onIdle()
            return
        }

        applyVoice(appCtx, engine)

        // --- reading speed for this line
        val baseRate = settings.getInt(PREF_SPEECH_RATE, DEFAULT_SPEECH_RATE).get()
            .coerceIn(50, 200) / 100f
        var rate = baseRate
        val autoBoost = settings.getBoolean(PREF_AUTO_BOOST, true).get()
        if (!pauseMode && autoBoost) {
            val maxRate = settings.getInt(PREF_MAX_RATE, DEFAULT_MAX_RATE).get()
                .coerceIn(100, 200) / 100f
            val waited = (now - item.enqueuedAt) / 1000f
            val pendingChars = queue.sumOf { it.text.length }
            val lag = waited + pendingChars / (cps * baseRate)
            if (lag > LAG_TOLERANCE_SEC) {
                val boost = 1f + (lag - LAG_TOLERANCE_SEC) / 2f
                rate = (baseRate * boost).coerceAtMost(maxOf(maxRate, baseRate))
            }
        }
        engine.setSpeechRate(rate)

        duck(appCtx)

        current = item
        currentRate = rate
        currentStartMs = now

        val params = Bundle()
        val result = engine.speak(item.text, TextToSpeech.QUEUE_FLUSH, params, item.id)
        if (result != TextToSpeech.SUCCESS) {
            Log.w(TAG, "speak failed: $result")
            current = null
            pump()
            return
        }

        // Time limit in case the engine never reports completion, to avoid freezing the video in wait mode.
        mainHandler.removeCallbacks(watchdog)
        val expectedMs = (item.text.length / (cps * rate) * 1000f).toLong()
        mainHandler.postDelayed(watchdog, expectedMs * 2 + 3000L)

        // Wait mode: once the last line has started being read, let the video continue, watching while listening.
        if (queue.isEmpty()) resumeVideo() else if (pauseMode) pauseVideo()
    }

    private fun onIdle() {
        mainHandler.removeCallbacks(watchdog)
        restoreVolume()
        resumeVideo()
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            mainHandler.post {
                if (current?.id == utteranceId) currentStartMs = SystemClock.elapsedRealtime()
            }
        }

        override fun onDone(utteranceId: String?) = finished(utteranceId, true)

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = finished(utteranceId, false)

        override fun onError(utteranceId: String?, errorCode: Int) = finished(utteranceId, false)

        override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId, false)

        private fun finished(utteranceId: String?, success: Boolean) {
            mainHandler.post {
                val item = current ?: return@post
                if (item.id != utteranceId) return@post // old line was already stopped

                if (success) learnSpeed(item)
                current = null
                pump()
            }
        }
    }

    /** Learns the actual reading speed to estimate the queue delay accurately. */
    private fun learnSpeed(item: Item) {
        val seconds = (SystemClock.elapsedRealtime() - currentStartMs) / 1000f
        if (seconds < 0.3f || item.text.length < 8) return
        val sample = item.text.length / (seconds * currentRate)
        cps = (cps * 0.7f + sample * 0.3f).coerceIn(5f, 40f)
    }

    // ---------------------------------------------------------------- volume & video

    private fun duck(appCtx: Context) {
        val h = host ?: return
        if (!ducked) {
            val currentVolume = h.getVolume()
            if (currentVolume <= 0f) return // user has muted
            savedVolume = currentVolume
            ducked = true
        }
        val percent = store(appCtx).getInt(PREF_ORIGINAL_VOLUME, DEFAULT_ORIGINAL_VOLUME).get()
            .coerceIn(0, 100)
        h.setVolume(savedVolume * percent / 100f)
    }

    private fun restoreVolume() {
        if (!ducked) return
        ducked = false
        host?.setVolume(savedVolume)
    }

    private fun pauseVideo() {
        val h = host ?: return
        if (pausedByTts || !h.isPlayRequested()) return
        pausedByTts = true
        h.setPlaying(false)
    }

    private fun resumeVideo() {
        if (!pausedByTts) return
        pausedByTts = false
        host?.setPlaying(true)
    }

    /** Called by CS3IPlayer when the video starts playing: if the user pressed play, clear the "paused by us" state. */
    fun onPlaying() {
        mainHandler.post { pausedByTts = false }
    }

    // ---------------------------------------------------------------- stop / release

    /**
     * Stops reading (video paused, seek...). Ignored if the video was paused by the reader itself
     * in wait mode.
     */
    fun stop() {
        mainHandler.post {
            if (pausedByTts) return@post
            stopAll()
        }
    }

    private fun stopAll() {
        lastText = null
        queue.clear()
        current = null
        mainHandler.removeCallbacks(watchdog)
        try {
            tts?.stop()
        } catch (t: Throwable) {
            Log.e(TAG, "stop failed", t)
        }
        restoreVolume()
        resumeVideo()
    }

    /** Releases the engine, called when the player is destroyed. */
    fun release() {
        mainHandler.post {
            pausedByTts = false // player is about to be destroyed, no need to resume
            stopAll()
            try {
                tts?.shutdown()
            } catch (t: Throwable) {
                Log.e(TAG, "shutdown failed", t)
            }
            tts = null
            ready = false
            appliedKey = null
            host = null
        }
    }

    // ---------------------------------------------------------------- text processing

    private val tagRegex = Regex("<[^>]*>")
    private val assRegex = Regex("[{][^}]*[}]")
    private val noteRegex = Regex("[♪♫♬#]+")
    private val spaceRegex = Regex("\\s+")

    /** Strips HTML / ASS tags, music symbols and extra whitespace. */
    private fun clean(text: CharSequence?): String {
        if (text.isNullOrBlank()) return ""
        return try {
            text.toString()
                .replace(tagRegex, " ")
                .replace(assRegex, " ")
                .replace(noteRegex, " ")
                .replace(spaceRegex, " ")
                .trim()
        } catch (t: Throwable) {
            Log.e(TAG, "clean failed", t)
            text.toString().trim()
        }
    }

    // ---------------------------------------------------------------- languages & voices

    class VoiceInfo(val name: String, val languageTag: String, val needsNetwork: Boolean)

    /** Languages (tag -> display name) and voices supported by the device's TTS engine. */
    class EngineInfo(val languages: Map<String, String>, val voices: List<VoiceInfo>)

    private fun languageName(tag: String): String {
        val locale = Locale.forLanguageTag(tag)
        val name = locale.getDisplayName(locale)
        return if (name.isNullOrBlank()) tag
        else name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
    }

    /** Asks the device's TTS engine which languages and voices are available. The result is returned on the main thread. */
    fun loadEngineInfo(context: Context, onResult: (EngineInfo) -> Unit) {
        var probe: TextToSpeech? = null
        probe = TextToSpeech(context.applicationContext) { status ->
            var languages: Map<String, String> = emptyMap()
            var voices: List<VoiceInfo> = emptyList()
            val engine = probe
            if (status == TextToSpeech.SUCCESS && engine != null) {
                try {
                    languages = (engine.availableLanguages ?: emptySet<Locale>())
                        .filter { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
                        .map { it.toLanguageTag() to languageName(it.toLanguageTag()) }
                        .distinctBy { it.first }
                        .sortedBy { it.second }
                        .toMap()
                } catch (t: Throwable) {
                    Log.e(TAG, "list languages failed", t)
                }
                try {
                    voices = (engine.voices ?: emptySet<Voice>())
                        .filter { !it.isNotInstalled() }
                        .sortedBy { it.name }
                        .map {
                            VoiceInfo(it.name, it.locale.toLanguageTag(), it.isNetworkConnectionRequired)
                        }
                } catch (t: Throwable) {
                    Log.e(TAG, "list voices failed", t)
                }
            }
            try {
                engine?.shutdown()
            } catch (t: Throwable) {
                Log.e(TAG, "shutdown failed", t)
            }
            mainHandler.post { onResult(EngineInfo(languages, voices)) }
        }
    }

    /** Language list for the menu; always contains the selected language even if the engine hasn't reported it. */
    fun languageOptions(info: EngineInfo?, selectedTag: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        info?.languages?.let { result.putAll(it) }
        if (!result.containsKey(selectedTag)) result[selectedTag] = languageName(selectedTag)
        return result
    }

    /** Voice list for the selected language. The default entry is always first. */
    fun voiceOptions(info: EngineInfo?, languageTag: String, defaultLabel: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        result[VOICE_DEFAULT] = defaultLabel
        val language = Locale.forLanguageTag(languageTag).language
        info?.voices
            ?.filter { Locale.forLanguageTag(it.languageTag).language == language }
            ?.forEachIndexed { index, voice ->
                val net = if (voice.needsNetwork) " (online)" else ""
                result[voice.name] = "Giọng ${index + 1} - ${voice.name}$net"
            }
        return result
    }

    private fun Voice.isNotInstalled(): Boolean =
        features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
}
