package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test fun comparesVersionsByNumber() {
        assertTrue(isNewer("1.0.10", "1.0.9"))
        assertTrue(isNewer("2.0.0", "1.9.9"))
        assertFalse(isNewer("1.0.0", "1.0.0"))
        assertFalse(isNewer("1.9.0", "1.10.0"))
        assertFalse(isNewer("next", "1.0.0"))
    }

    @Test fun refusesWhatShouldNotBeDownloaded() {
        val good = Release("1.0.1", 4_000_000, "a".repeat(64))
        assertEquals(true, good.valid)
        listOf(
            good.copy(version = "1.0.1/../../evil"),
            good.copy(version = "1.0"),
            good.copy(size = 0),
            good.copy(size = Long.MAX_VALUE),
            good.copy(sha256 = ""),
            good.copy(sha256 = "A".repeat(64)),
        ).forEach { assertFalse("$it", it.valid) }
    }
}
