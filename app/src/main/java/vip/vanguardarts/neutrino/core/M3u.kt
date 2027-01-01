package vip.vanguardarts.neutrino.core

import java.net.URLEncoder
import kotlin.math.abs

/** An entry of an M3U playlist file. */
data class M3uEntry(
    val path: String,
    /** From the `#EXTINF` line, usually "Artist - Title". */
    val label: String? = null,
    val durationSecs: Long? = null,
)

private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]+)://")
private val EXTINF = Regex("^#EXTINF:\\s*(-?\\d+)?[^,]*,(.*)$", RegexOption.IGNORE_CASE)

private fun percentDecode(s: String): String {
    val bytes = s.toByteArray()
    val out = java.io.ByteArrayOutputStream(bytes.size)
    var i = 0
    while (i < bytes.size) {
        val hex = if (bytes[i] == '%'.code.toByte() && i + 2 < bytes.size) {
            val high = Character.digit(bytes[i + 1].toInt(), 16)
            val low = Character.digit(bytes[i + 2].toInt(), 16)
            if (high >= 0 && low >= 0) high * 16 + low else null
        } else {
            null
        }
        out.write(hex ?: bytes[i].toInt())
        i += if (hex == null) 1 else 3
    }
    return decodeText(out.toByteArray())
}

/** Reads a playlist file. Web addresses are left out. */
fun parseM3u(text: String): List<M3uEntry> {
    val entries = mutableListOf<M3uEntry>()
    var info: MatchResult? = null
    for (raw in text.lineSequence()) {
        val line = raw.trim()
        if (line.startsWith("#")) {
            EXTINF.find(line)?.let { info = it }
            continue
        }
        if (line.isEmpty()) continue
        val scheme = SCHEME.find(line)?.groupValues?.get(1)?.lowercase()
        val path = when (scheme) {
            null -> line
            // After the host, which is empty or the computer it was written on.
            "file" -> percentDecode("/" + line.substring(7).substringAfter('/'))
            else -> null
        }
        if (path != null) {
            entries += M3uEntry(
                path = path.replace('\\', '/'),
                label = info?.groupValues?.get(2)?.trim()?.ifEmpty { null },
                durationSecs = info?.groupValues?.get(1)?.toLongOrNull()?.takeIf { it > 0 },
            )
        }
        info = null
    }
    return entries
}

private fun parts(path: String): List<String> {
    val out = ArrayList<String>()
    for (p in path.split('/')) {
        when (p) {
            "", "." -> {}
            ".." -> out.removeLastOrNull()
            else -> out += fold(p)
        }
    }
    return out
}

/**
 * Finds the phone's tracks for the entries of a playlist, which may have been
 * written on a computer where the music is in another place. `null` marks an
 * entry that is not on the phone.
 *
 * Of the files with the right name, the one that shares the most folders wins.
 * Failing that, the artist, title and length must match, so that a FLAC on the
 * computer finds the MP3 on the phone.
 */
fun matchM3u(entries: List<M3uEntry>, library: List<Track>): List<Track?> {
    val byPath = library.associateBy { it.path }
    val byName = library.groupBy { fold(it.fileName) }
    val byLabel = library.groupBy { fold(it.artist?.let { a -> "$a - ${it.title}" } ?: it.title) }

    fun fitsLabel(t: Track, e: M3uEntry): Boolean {
        val label = e.label ?: return false
        val fits = fold(label) == fold(t.title) || fold(label) == fold("${t.artist} - ${t.title}")
        return fits && (e.durationSecs == null || abs(t.durationMs / 1000 - e.durationSecs) <= 3)
    }

    return entries.map { e ->
        byPath[e.path]?.let { return@map it }
        val wanted = parts(e.path).asReversed()
        val named = byName[wanted.firstOrNull()].orEmpty()
        if (named.isNotEmpty()) {
            val scored = named.map { t ->
                t to parts(t.path).asReversed().zip(wanted).takeWhile { (a, b) -> a == b }.size
            }
            val best = scored.maxOf { it.second }
            val top = scored.filter { it.second == best }.map { it.first }
            // "01.mp3" says little when several albums have one.
            return@map top.singleOrNull() ?: top.firstOrNull { fitsLabel(it, e) }
        }
        e.label?.let { byLabel[fold(it)] }?.firstOrNull { fitsLabel(it, e) }
    }
}

/**
 * Writes a playlist file to be kept in the folder [base], if that is known.
 * Files below it are written relative to it, so that both can be moved together.
 */
fun writeM3u(entries: List<PlaylistEntry>, library: Map<String, Track>, base: String?): String =
    buildString {
        fun oneLine(s: String) = s.replace('\n', ' ').replace('\r', ' ')
        append("#EXTM3U\n")
        for (e in entries) {
            val track = library[e.path]
            val secs = track?.let { (it.durationMs + 500) / 1000 } ?: -1
            val artist = (track?.artist ?: e.artist)?.let { "$it - " }.orEmpty()
            append("#EXTINF:$secs,${oneLine(artist + (track?.title ?: e.title))}\n")
            val prefix = base?.let { it.trimEnd('/') + "/" }
            append(
                when {
                    e.path.any { it == '\n' || it == '\r' } -> "file://" + e.path.split('/')
                        .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
                    prefix != null && e.path.startsWith(prefix) -> {
                        val rel = e.path.removePrefix(prefix)
                        // Not to be taken for a comment.
                        if (rel.startsWith("#")) "./$rel" else rel
                    }
                    else -> e.path
                },
            )
            append('\n')
        }
    }
