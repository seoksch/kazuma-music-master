package com.kazuma.music.master

import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * M3U 재생목록에 적힌 한 곡.
 * location 은 content:// URI, file 경로, 또는 http 주소 그대로다.
 */
data class M3uEntry(
    val location: String,
    val title: String,
    val durationMs: Long
)

/**
 * M3U / M3U8 재생목록 텍스트를 읽고 쓴다.
 *
 * - `#EXTINF:<초>,<아티스트> - <제목>` 줄은 바로 다음 곡 줄의 제목·길이로 붙는다.
 * - `#` 로 시작하는 다른 줄과 빈 줄은 건너뛴다.
 * - 윈도우에서 만든 CRLF 줄바꿈과 파일 맨 앞의 BOM 도 그대로 읽는다.
 */
object M3uCodec {
    fun parse(raw: String): List<M3uEntry> {
        val out = mutableListOf<M3uEntry>()
        var pendingDurationMs = 0L
        var pendingTitle = ""
        raw.trimStart('\uFEFF').lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val body = line.substringAfter(':')
                val seconds = body.substringBefore(',').trim().toLongOrNull() ?: 0L
                pendingDurationMs = if (seconds > 0L) seconds * 1000L else 0L
                pendingTitle = body.substringAfter(',', "").trim()
                return@forEach
            }
            if (line.startsWith("#")) return@forEach
            out += M3uEntry(
                location = line,
                title = pendingTitle.ifBlank { titleFromLocation(line) },
                durationMs = pendingDurationMs
            )
            pendingTitle = ""
            pendingDurationMs = 0L
        }
        return out
    }

    fun write(entries: List<M3uEntry>): String = buildString {
        appendLine("#EXTM3U")
        entries.forEach { entry ->
            val title = entry.title.replace('\n', ' ').replace('\r', ' ').trim()
            appendLine("#EXTINF:${entry.durationMs.coerceAtLeast(0L) / 1000L},$title")
            appendLine(entry.location)
        }
    }

    /** M3U 에 적힌 위치를 ExoPlayer 가 읽을 수 있는 URI 문자열로 바꾼다. */
    fun toTrackUri(location: String): String {
        val trimmed = location.trim()
        return if (SCHEME.containsMatchIn(trimmed)) trimmed else Uri.fromFile(File(trimmed)).toString()
    }

    /** UTF-8 우선, 깨지면 EUC-KR 로 다시 읽는다. */
    fun decodeText(bytes: ByteArray): String {
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return runCatching { utf8.decode(ByteBuffer.wrap(bytes)).toString() }
            .getOrElse { runCatching { String(bytes, charset("EUC-KR")) }.getOrDefault(String(bytes, Charsets.UTF_8)) }
    }

    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

    private fun titleFromLocation(location: String): String {
        val file = location.substringBefore('?').trimEnd('/').substringAfterLast('/')
        val decoded = runCatching { java.net.URLDecoder.decode(file, "UTF-8") }.getOrDefault(file)
        return decoded.substringBeforeLast('.').ifBlank { decoded }.ifBlank { location }
    }
}
