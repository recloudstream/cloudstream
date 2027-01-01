package com.lagradost.cloudstream3.ui.player.smooth

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Catatan kejadian pemutar di memori; hilang saat aplikasi ditutup. */
object DiagnosticLog {
    const val MAX = 300
    private val entries = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    private fun add(level: String, message: String) {
        if (entries.size >= MAX) entries.removeFirst()
        entries.addLast("${clock.format(Date())} $level ${message.take(400)}")
    }

    fun info(message: String) = add("INFO ", message)
    fun warn(message: String) = add("WARN ", message)
    fun error(message: String) = add("ERROR", message)

    @Synchronized
    fun text(): String = entries.joinToString("\n")

    @Synchronized
    fun clear() = entries.clear()
}
