package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainTest {
    private fun factor(mode: GainMode, preamp: Float = 0f, vararg tags: Pair<String, String>) =
        gainFactor(mode, gainTags(mapOf(*tags)), preamp)

    private val both = arrayOf("replaygain_track_gain" to "-6.00 dB", "REPLAYGAIN_ALBUM_GAIN" to "-20 dB")

    @Test fun readsNumbers() {
        assertEquals(-7.2f, parseGain("-7.20 dB"))
        assertEquals(1.5f, parseGain("+1.5dB"))
        assertEquals(-3f, parseGain("  -3 db  "))
        assertNull(parseGain("dB"))
        assertNull(parseGain("NaN"))
    }

    @Test fun usesTheChosenGain() {
        assertEquals(1f, factor(GainMode.OFF, 6f, *both), 0f)
        assertEquals(0.501187f, factor(GainMode.TRACK, 0f, *both), 1e-4f)
        assertEquals(0.1f, factor(GainMode.ALBUM, 0f, *both), 1e-4f)
        assertEquals(1f, factor(GainMode.TRACK, 6f, *both), 1e-4f)
    }

    @Test fun usesTheOtherGainIfThereIsOnlyOne() {
        assertEquals(0.1f, factor(GainMode.ALBUM, 0f, "REPLAYGAIN_TRACK_GAIN" to "-20 dB"), 1e-4f)
        assertEquals(0.1f, factor(GainMode.TRACK, 0f, "REPLAYGAIN_ALBUM_GAIN" to "-20 dB"), 1e-4f)
    }

    @Test fun leavesFilesWithoutTagsAlone() {
        assertEquals(1f, factor(GainMode.TRACK, 10f), 0f)
        assertEquals(1f, factor(GainMode.TRACK, 10f, "REPLAYGAIN_TRACK_GAIN" to "loud"), 0f)
    }

    @Test fun doesNotCutOffTheLoudestPart() {
        val tags = arrayOf("REPLAYGAIN_TRACK_GAIN" to "+6 dB", "REPLAYGAIN_TRACK_PEAK" to "0.8")
        assertEquals(1.25f, factor(GainMode.TRACK, 0f, *tags), 1e-4f)
    }

    @Test fun readsOpus() {
        // -2816 / 256 = -11 dB, and 5 dB more.
        assertEquals(0.501187f, factor(GainMode.TRACK, 0f, "R128_TRACK_GAIN" to "-2816"), 1e-4f)
    }
}
