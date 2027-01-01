package vip.vanguardarts.neutrino.playback

import android.os.SystemClock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface Sleep {
    data object Off : Sleep

    /** Pauses when [SystemClock.elapsedRealtime] reaches [at]. */
    data class Until(val at: Long) : Sleep
    data object EndOfTrack : Sleep
}

/** Set by the screens, acted on by the playback service. */
class SleepTimer {
    private val mutable = MutableStateFlow<Sleep>(Sleep.Off)
    val state: StateFlow<Sleep> = mutable.asStateFlow()

    fun start(minutes: Int) {
        mutable.value = Sleep.Until(SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    fun endOfTrack() {
        mutable.value = Sleep.EndOfTrack
    }

    fun cancel() {
        mutable.value = Sleep.Off
    }
}

/** Things that went wrong while playing, to be shown if a screen is open. */
class PlaybackEvents {
    private val mutable =
        MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Titles of tracks that could not be played. */
    val unplayable: SharedFlow<String> = mutable.asSharedFlow()

    fun reportUnplayable(title: String) {
        mutable.tryEmit(title)
    }
}
