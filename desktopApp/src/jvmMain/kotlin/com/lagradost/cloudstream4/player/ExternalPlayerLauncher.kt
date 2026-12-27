package com.lagradost.cloudstream4.player

import com.lagradost.cloudstream4.DesktopOs
import com.lagradost.cloudstream4.DesktopPaths
import com.lagradost.cloudstream4.DesktopPlayerKind
import com.lagradost.cloudstream4.DesktopPreferences
import java.io.File

data class DetectedPlayer(
    val kind: DesktopPlayerKind,
    val executablePath: String,
    val displayName: String,
)

data class PlaybackRequest(
    val url: String,
    val title: String = "CloudStream",
    val referer: String? = null,
    val userAgent: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val subtitleUrl: String? = null,
    val startPositionSeconds: Long = 0L,
    val fullscreen: Boolean = false,
)

object ExternalPlayerLauncher {

    fun detectInstalledPlayers(): List<DetectedPlayer> {
        val detected = mutableListOf<DetectedPlayer>()
        val candidates = when (DesktopPaths.currentOs) {
            DesktopOs.Windows -> listOf(
                DesktopPlayerKind.Mpv to listOf(
                    "mpv.exe",
                    """C:\Program Files\mpv\mpv.exe""",
                    """C:\Program Files (x86)\mpv\mpv.exe""",
                    "${System.getenv("LOCALAPPDATA").orEmpty()}\\Programs\\mpv\\mpv.exe",
                    "${System.getenv("USERPROFILE").orEmpty()}\\scoop\\shims\\mpv.exe",
                ),
                DesktopPlayerKind.Vlc to listOf(
                    "vlc.exe",
                    """C:\Program Files\VideoLAN\VLC\vlc.exe""",
                    """C:\Program Files (x86)\VideoLAN\VLC\vlc.exe""",
                ),
                DesktopPlayerKind.PotPlayer to listOf(
                    "PotPlayerMini64.exe",
                    """C:\Program Files\DAUM\PotPlayer\PotPlayerMini64.exe""",
                    """C:\Program Files (x86)\DAUM\PotPlayer\PotPlayerMini.exe""",
                ),
                DesktopPlayerKind.MpcHc to listOf(
                    "mpc-hc64.exe",
                    """C:\Program Files\MPC-HC\mpc-hc64.exe""",
                    """C:\Program Files (x86)\MPC-HC\mpc-hc.exe""",
                ),
                DesktopPlayerKind.Ffplay to listOf("ffplay.exe"),
            )
            DesktopOs.MacOS -> listOf(
                DesktopPlayerKind.Mpv to listOf("mpv", "/opt/homebrew/bin/mpv", "/usr/local/bin/mpv"),
                DesktopPlayerKind.Vlc to listOf("vlc", "/Applications/VLC.app/Contents/MacOS/VLC"),
                DesktopPlayerKind.Ffplay to listOf("ffplay", "/opt/homebrew/bin/ffplay"),
            )
            else -> listOf(
                DesktopPlayerKind.Mpv to listOf("mpv", "/usr/bin/mpv", "/usr/local/bin/mpv"),
                DesktopPlayerKind.Vlc to listOf("vlc", "/usr/bin/vlc", "/usr/local/bin/vlc"),
                DesktopPlayerKind.Ffplay to listOf("ffplay", "/usr/bin/ffplay"),
            )
        }

        for ((kind, paths) in candidates) {
            val found = paths.firstOrNull { pathExistsOrInPath(it) }
            if (found != null) {
                detected += DetectedPlayer(
                    kind = kind,
                    executablePath = resolveExecutable(found),
                    displayName = kind.displayName,
                )
            }
        }
        return detected
    }

    private fun pathExistsOrInPath(candidate: String): Boolean {
        if (candidate.isBlank()) return false
        val file = File(candidate)
        if (file.isAbsolute) return file.isFile
        val pathEnv = System.getenv("PATH").orEmpty()
        return pathEnv.split(File.pathSeparator).any { dir ->
            dir.isNotBlank() && File(dir, candidate).isFile
        }
    }

    private fun resolveExecutable(candidate: String): String {
        val file = File(candidate)
        if (file.isAbsolute && file.isFile) return file.absolutePath
        val pathEnv = System.getenv("PATH").orEmpty()
        for (dir in pathEnv.split(File.pathSeparator)) {
            if (dir.isBlank()) continue
            val resolved = File(dir, candidate)
            if (resolved.isFile) return resolved.absolutePath
        }
        return candidate
    }

    fun launch(request: PlaybackRequest, prefs: DesktopPreferences): Result<String> = runCatching {
        val kind = prefs.resolvedPlayerKind()
        val fullscreen = request.fullscreen || prefs.preferFullscreen.get()
        val fullReq = request.copy(fullscreen = fullscreen)

        if (kind == DesktopPlayerKind.SystemDefault) {
            val ok = DesktopPaths.openUrl(fullReq.url)
            require(ok) { "System could not open stream URL." }
            return@runCatching "Opened in system default handler"
        }

        if (kind == DesktopPlayerKind.Custom) {
            val customPath = prefs.customPlayerPath.get().trim()
            require(customPath.isNotEmpty()) { "Custom player path is not configured in Settings." }
            val args = buildCustomCommand(customPath, prefs.customPlayerArgs.get(), fullReq)
            ProcessBuilder(args).start()
            return@runCatching "Launched custom player"
        }

        val detected = detectInstalledPlayers()
        val target = when (kind) {
            DesktopPlayerKind.Auto -> detected.firstOrNull()
            else -> detected.firstOrNull { it.kind == kind }
        }

        if (target == null) {
            if (kind == DesktopPlayerKind.Auto) {
                val ok = DesktopPaths.openUrl(fullReq.url)
                require(ok) { "No external player (MPV/VLC) found and system default failed." }
                return@runCatching "No MPV/VLC detected, opened with system default"
            } else {
                error("${kind.displayName} was not detected on this system. Install it or choose another player in Settings.")
            }
        }

        val command = buildCommand(target, fullReq)
        ProcessBuilder(command).start()
        "Launched ${target.displayName}"
    }

    fun buildCommand(player: DetectedPlayer, request: PlaybackRequest): List<String> {
        val mergedHeaders = buildMap {
            putAll(request.headers)
            request.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            request.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        }

        return when (player.kind) {
            DesktopPlayerKind.Mpv -> buildMpvArgs(player.executablePath, request, mergedHeaders)
            DesktopPlayerKind.Vlc -> buildVlcArgs(player.executablePath, request, mergedHeaders)
            DesktopPlayerKind.PotPlayer -> buildList {
                add(player.executablePath)
                add(request.url)
                if (request.fullscreen) add("/fullscreen")
                if (request.title.isNotBlank()) add("/title=${request.title}")
                if (request.subtitleUrl?.isNotBlank() == true) add("/sub=${request.subtitleUrl}")
                if (request.startPositionSeconds > 0) add("/seek=${formatHms(request.startPositionSeconds)}")
            }
            DesktopPlayerKind.MpcHc -> buildList {
                add(player.executablePath)
                add(request.url)
                add("/play")
                if (request.fullscreen) add("/fullscreen")
                if (request.subtitleUrl?.isNotBlank() == true) {
                    add("/sub")
                    add(request.subtitleUrl)
                }
                if (request.startPositionSeconds > 0) {
                    add("/start")
                    add((request.startPositionSeconds * 1000L).toString())
                }
            }
            DesktopPlayerKind.Ffplay -> buildList {
                add(player.executablePath)
                if (request.fullscreen) add("-fs")
                if (request.title.isNotBlank()) {
                    add("-window_title")
                    add(request.title)
                }
                if (mergedHeaders.isNotEmpty()) {
                    add("-headers")
                    add(mergedHeaders.entries.joinToString("\r\n") { "${it.key}: ${it.value}" } + "\r\n")
                }
                if (request.startPositionSeconds > 0) {
                    add("-ss")
                    add(request.startPositionSeconds.toString())
                }
                add(request.url)
            }
            else -> listOf(player.executablePath, request.url)
        }
    }

    private fun buildMpvArgs(
        exe: String,
        request: PlaybackRequest,
        headers: Map<String, String>,
    ): List<String> = buildList {
        add(exe)
        add("--force-media-title=${request.title}")
        if (request.fullscreen) add("--fullscreen")
        headers["Referer"]?.let { add("--referrer=$it") }
        headers["User-Agent"]?.let { add("--user-agent=$it") }
        val otherHeaders = headers.filterKeys { !it.equals("Referer", true) && !it.equals("User-Agent", true) }
        if (otherHeaders.isNotEmpty()) {
            add("--http-header-fields=${otherHeaders.entries.joinToString(",") { "${it.key}: ${it.value}" }}")
        }
        request.subtitleUrl?.takeIf { it.isNotBlank() }?.let { add("--sub-file=$it") }
        if (request.startPositionSeconds > 0) add("--start=${request.startPositionSeconds}")
        add(request.url)
    }

    private fun buildVlcArgs(
        exe: String,
        request: PlaybackRequest,
        headers: Map<String, String>,
    ): List<String> = buildList {
        add(exe)
        if (request.fullscreen) add("--fullscreen")
        if (request.title.isNotBlank()) add("--meta-title=${request.title}")
        headers["Referer"]?.let { add("--http-referrer=$it") }
        headers["User-Agent"]?.let { add("--http-user-agent=$it") }
        request.subtitleUrl?.takeIf { it.isNotBlank() }?.let { add("--sub-file=$it") }
        if (request.startPositionSeconds > 0) add("--start-time=${request.startPositionSeconds}")
        add(request.url)
    }

    fun buildCustomCommand(exe: String, template: String, request: PlaybackRequest): List<String> {
        val rawTokens = tokenizeArgs(template.ifBlank { "{url}" })
        val expanded = rawTokens.map { token ->
            token
                .replace("{url}", request.url)
                .replace("{title}", request.title)
                .replace("{referer}", request.referer.orEmpty())
                .replace("{user_agent}", request.userAgent.orEmpty())
                .replace("{sub}", request.subtitleUrl.orEmpty())
                .replace("{start}", request.startPositionSeconds.toString())
        }.filter { it.isNotEmpty() }
        return listOf(exe) + expanded.ifEmpty { listOf(request.url) }
    }

    fun buildMpvCommandString(request: PlaybackRequest): String {
        val mergedHeaders = buildMap {
            putAll(request.headers)
            request.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            request.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        }
        return buildMpvArgs("mpv", request, mergedHeaders).joinToString(" ") { quoteArg(it) }
    }

    fun buildFfmpegCommandString(request: PlaybackRequest, outputFile: String = "output.mp4"): String {
        val mergedHeaders = buildMap {
            putAll(request.headers)
            request.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            request.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        }
        val args = buildList {
            add("ffmpeg")
            if (mergedHeaders.isNotEmpty()) {
                add("-headers")
                add(mergedHeaders.entries.joinToString("\\r\\n") { "${it.key}: ${it.value}" })
            }
            add("-i")
            add(request.url)
            add("-c")
            add("copy")
            add(outputFile)
        }
        return args.joinToString(" ") { quoteArg(it) }
    }

    internal fun tokenizeArgs(raw: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var quoteChar = '"'
        for (ch in raw) {
            when {
                inQuotes && ch == quoteChar -> inQuotes = false
                !inQuotes && (ch == '"' || ch == '\'') -> {
                    inQuotes = true
                    quoteChar = ch
                }
                !inQuotes && ch.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        result += current.toString()
                        current.setLength(0)
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) result += current.toString()
        return result
    }

    private fun quoteArg(arg: String): String {
        if (arg.isEmpty()) return "\"\""
        return if (arg.any { it.isWhitespace() || it == '"' }) {
            "\"${arg.replace("\"", "\\\"")}\""
        } else arg
    }

    private fun formatHms(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }
}
