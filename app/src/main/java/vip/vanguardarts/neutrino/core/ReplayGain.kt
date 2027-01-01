package vip.vanguardarts.neutrino.core

import kotlin.math.pow
import kotlinx.serialization.Serializable

@Serializable
enum class GainMode { OFF, TRACK, ALBUM }

/** What a file's tags say about its loudness. Gains are in decibels; a peak of 1 is full scale. */
data class GainTags(
    val trackDb: Float? = null,
    val albumDb: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
)

/** Reads the tags by name, as written by the usual programs. */
fun gainTags(tags: Map<String, String>): GainTags {
    val named = tags.mapKeys { it.key.trim().uppercase() }
    fun number(name: String) = named[name]?.let(::parseGain)
    // Opus files have a whole number of 1/256 dB, and aim 5 dB lower than ReplayGain.
    fun opus(name: String) = named[name]?.trim()?.toIntOrNull()?.let { it / 256f + 5 }
    return GainTags(
        trackDb = number("REPLAYGAIN_TRACK_GAIN") ?: opus("R128_TRACK_GAIN"),
        albumDb = number("REPLAYGAIN_ALBUM_GAIN") ?: opus("R128_ALBUM_GAIN"),
        trackPeak = number("REPLAYGAIN_TRACK_PEAK")?.takeIf { it > 0 },
        albumPeak = number("REPLAYGAIN_ALBUM_PEAK")?.takeIf { it > 0 },
    )
}

/** "-7.20 dB", "+1.5dB" or "0.98". */
fun parseGain(value: String): Float? =
    value.trim().lowercase().removeSuffix("db").trim().toFloatOrNull()?.takeIf { it.isFinite() }

/**
 * What to multiply the sound by. Files without the tags play as they are, as on
 * the desktop, also without the pre-amp. With only one of the two gains, that one
 * is used. Never so loud that the loudest part would be cut off.
 */
fun gainFactor(mode: GainMode, tags: GainTags, preampDb: Float): Float {
    val album = mode == GainMode.ALBUM && tags.albumDb != null || tags.trackDb == null
    val db = (if (album) tags.albumDb else tags.trackDb) ?: return 1f
    if (mode == GainMode.OFF) return 1f
    val factor = 10f.pow((db + preampDb).coerceIn(-60f, 60f) / 20)
    val peak = (if (album) tags.albumPeak else tags.trackPeak) ?: return factor
    return minOf(factor, 1 / peak)
}
