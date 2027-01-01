package vip.vanguardarts.neutrino.data

import kotlinx.serialization.Serializable
import vip.vanguardarts.neutrino.core.Eq
import vip.vanguardarts.neutrino.core.GainMode
import vip.vanguardarts.neutrino.core.TrackSort

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val sort: TrackSort = TrackSort(),
    val eqEnabled: Boolean = false,
    val eqGains: List<Float> = Eq.FLAT,
    /** Evens out the loudness of tracks by their ReplayGain tags. */
    val gainMode: GainMode = GainMode.OFF,
    val gainPreamp: Float = 0f,
    /** Folders the user opened for `.lrc` files, as document tree addresses. */
    val lyricsFolders: List<String> = emptyList(),
    /** Whether to look for a new version when the app is opened. */
    val autoUpdateCheck: Boolean = true,
)
