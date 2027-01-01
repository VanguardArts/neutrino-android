package vip.vanguardarts.neutrino.core

import kotlinx.serialization.Serializable

/** How often a track was listened to, and when last, in milliseconds since 1970. */
@Serializable
data class Plays(val count: Int = 0, val last: Long = 0)

const val AUTO_LIST_SIZE = 100

/** The newest files first; those copied together stay in album order. */
fun recentlyAdded(tracks: List<Track>): List<Track> =
    // Copying an album takes a while: by the minute, its tracks stay together more often.
    sortTracks(tracks).sortedByDescending { it.addedAt / 60 }.take(AUTO_LIST_SIZE)

/** The tracks listened to most often; of two with the same count, the one heard last. */
fun mostPlayed(tracks: List<Track>, plays: Map<String, Plays>): List<Track> =
    tracks.filter { (plays[it.path]?.count ?: 0) > 0 }
        .sortedWith(
            compareByDescending<Track> { plays.getValue(it.path).count }
                .thenByDescending { plays.getValue(it.path).last }
                .thenBy { it.path },
        )
        .take(AUTO_LIST_SIZE)

/**
 * Decides when a track counts as listened to: after half of it, or four minutes.
 * Only the time it really played counts, so skipping ahead does not.
 */
class ListenCounter {
    private var needed = Long.MAX_VALUE
    private var heard = 0L
    private var since: Long? = null

    /** A track starts, also when it is repeated. */
    fun start(durationMs: Long, now: Long) {
        needed = if (durationMs > 0) minOf(durationMs / 2, 4 * 60_000L) else Long.MAX_VALUE
        heard = 0
        if (since != null) since = now
    }

    fun playing(playing: Boolean, now: Long) {
        since?.let { heard += now - it }
        since = if (playing) now else null
    }

    /** Whether the track counts by now. Says so once per [start]. */
    fun due(now: Long): Boolean {
        if (heard + (since?.let { now - it } ?: 0) < needed) return false
        needed = Long.MAX_VALUE
        return true
    }
}
