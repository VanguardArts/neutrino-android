package vip.vanguardarts.neutrino.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.text.Normalizer

private val MARKS = Regex("\\p{Mn}+")

/** For comparing text: without accents, case, or space around it. */
fun fold(s: String): String =
    MARKS.replace(Normalizer.normalize(s.trim(), Normalizer.Form.NFD), "").lowercase()

/**
 * How text is ordered. The app replaces it with the rules of the phone's
 * language; this one ignores case and accents and puts "Track 2" before
 * "Track 10".
 */
@Volatile
var textOrder: Comparator<String> = Comparator { a, b -> compareNatural(fold(a), fold(b)) }

private fun compareNatural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            val x = a.substring(i).takeWhile { it.isDigit() }
            val y = b.substring(j).takeWhile { it.isDigit() }
            val m = x.trimStart('0')
            val n = y.trimStart('0')
            val c = compareValuesBy(m, n, { it.length }, { it })
            if (c != 0) return c
            i += x.length
            j += y.length
        } else {
            val c = a[i].compareTo(b[j])
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

/** UTF-8, UTF-16 with a byte order mark, or else Latin-1, which older programs wrote. */
fun decodeText(bytes: ByteArray): String {
    fun starts(vararg mark: Int) =
        bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }

    fun from(skip: Int, charset: Charset) = String(bytes, skip, bytes.size - skip, charset)
    return when {
        starts(0xEF, 0xBB, 0xBF) -> from(3, Charsets.UTF_8)
        starts(0xFF, 0xFE) -> from(2, Charsets.UTF_16LE)
        starts(0xFE, 0xFF) -> from(2, Charsets.UTF_16BE)
        else -> try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        }
    }
}

/** 3:07, or 1:02:09. */
fun formatTime(ms: Long): String {
    val secs = ms.coerceAtLeast(0) / 1000
    val h = secs / 3600
    val m = secs / 60 % 60
    val s = (secs % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$s" else "$m:$s"
}
