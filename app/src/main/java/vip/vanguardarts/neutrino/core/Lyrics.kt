package vip.vanguardarts.neutrino.core

/** [timeMs] is `null` in lyrics without time stamps. */
data class LyricsLine(val timeMs: Long?, val text: String)

data class Lyrics(val synced: Boolean, val lines: List<LyricsLine>) {
    /** The line being sung at [ms], or -1 before the first. */
    fun lineAt(ms: Long): Int = if (synced) lines.indexOfLast { it.timeMs!! <= ms } else -1
}

private val STAMP = Regex("^\\s*\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
private val OFFSET = Regex("^\\s*\\[offset:\\s*([+-]?\\d{1,9})\\s*]", RegexOption.IGNORE_CASE)

/** Information about the file, such as `[ar:Someone]`. */
private val INFO = Regex(
    "^\\s*\\[(ar|al|ti|au|by|re|ve|length|tool|la|offset|#)\\s*:.*]\\s*$",
    RegexOption.IGNORE_CASE,
)

/** Time stamps of single words, in the "enhanced" format. */
private val WORD_STAMP = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")
private val SPACES = Regex("\\s+")

/**
 * Reads LRC (lines with `[mm:ss.xx]` time stamps) or plain text. Returns `null`
 * if there is nothing to show.
 */
fun parseLyrics(source: String): Lyrics? {
    val timed = mutableListOf<Pair<Long, String>>()
    val plain = mutableListOf<String>()
    var offset = 0L

    for (raw in source.lineSequence()) {
        OFFSET.find(raw)?.let { offset = it.groupValues[1].toLong() }

        var rest = raw
        val times = mutableListOf<Long>()
        while (true) {
            val m = STAMP.find(rest) ?: break
            val (min, sec, fraction) = m.destructured
            val ms = if (fraction.isEmpty()) 0 else fraction.padEnd(3, '0').toLong()
            times += (min.toLong() * 60 + sec.toLong()) * 1000 + ms
            rest = rest.substring(m.range.last + 1)
        }
        val text = rest.replace(WORD_STAMP, "").replace(SPACES, " ").trim()
        // A line can be sung more than once.
        times.forEach { timed += it to text }
        if (times.isEmpty() && !INFO.matches(raw)) plain += raw.trim()
    }

    if (timed.isNotEmpty()) {
        // A positive offset shows the lyrics sooner.
        val lines = timed.map { (t, text) -> LyricsLine((t - offset).coerceAtLeast(0), text) }
        return Lyrics(true, lines.sortedBy { it.timeMs })
    }
    val lines = plain.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }
    return if (lines.isEmpty()) null else Lyrics(false, lines.map { LyricsLine(null, it) })
}
