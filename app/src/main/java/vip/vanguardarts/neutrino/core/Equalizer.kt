package vip.vanguardarts.neutrino.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The same ten bands, presets and filters as Neutrino on the desktop. */
object Eq {
    const val BANDS = 10
    const val MAX_DB = 12f
    val FREQUENCIES = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val FLAT = List(BANDS) { 0f }
    val PRESETS: List<Pair<String, List<Float>>> = listOf(
        "Flat" to FLAT,
        "Bass" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
        "Treble" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 2f, 4f, 5f, 6f),
        "Vocal" to listOf(-1f, 0f, 0f, 1f, 3f, 3f, 2f, 0f, 0f, -1f),
        "Rock" to listOf(5f, 4f, 2f, 0f, -1f, 0f, 2f, 3f, 4f, 5f),
    )
}

/** Peaking filters, one per band, for sound with a number of interleaved channels. */
class EqFilter(private val sampleRate: Int, private val channels: Int) {
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double)

    private var gains: List<Float> = Eq.FLAT
    private var filters: Array<Biquad?> = arrayOfNulls(Eq.BANDS)
    private val state = DoubleArray(channels * Eq.BANDS * 2)

    val isFlat: Boolean get() = filters.all { it == null }

    fun setGains(new: List<Float>) {
        if (new == gains) return
        gains = new
        filters = Array(Eq.BANDS) { peaking(Eq.FREQUENCIES[it].toDouble(), new.getOrElse(it) { 0f }) }
    }

    /** Forgets the sound so far, for example after a seek. */
    fun reset() = state.fill(0.0)

    fun process(sample: Double, channel: Int): Double {
        var y = sample
        for (band in 0 until Eq.BANDS) {
            val f = filters[band] ?: continue
            val z = (channel * Eq.BANDS + band) * 2
            val out = f.b0 * y + state[z]
            state[z] = f.b1 * y - f.a1 * out + state[z + 1]
            state[z + 1] = f.b2 * y - f.a2 * out
            y = out
        }
        return y
    }

    /**
     * An RBJ peaking filter about an octave wide. A band too close to the
     * highest frequency the sound can hold is left out, as it would ring.
     */
    private fun peaking(centre: Double, gainDb: Float): Biquad? {
        if (abs(gainDb) < 0.05f || centre >= 0.45 * sampleRate) return null
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2 * PI * centre / sampleRate
        val alpha = sin(w) / (2 * sqrt(2.0))
        val a0 = 1 + alpha / a
        return Biquad(
            b0 = (1 + alpha * a) / a0,
            b1 = -2 * cos(w) / a0,
            b2 = (1 - alpha * a) / a0,
            a1 = -2 * cos(w) / a0,
            a2 = (1 - alpha / a) / a0,
        )
    }
}
