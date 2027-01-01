package vip.vanguardarts.neutrino.core

import kotlinx.serialization.Serializable

/** What was playing, kept between runs. */
@Serializable
data class SavedQueue(
    /** In the order they are heard. */
    val paths: List<String> = emptyList(),
    /** With shuffle on: the unshuffled order, as indices into [paths]. */
    val original: List<Int>? = null,
    /** The player's repeat mode. */
    val repeat: Int = 0,
)

/** Kept apart from the queue, as it is saved every few seconds. */
@Serializable
data class SavedPosition(val index: Int = 0, val path: String? = null, val ms: Long = 0)

data class RestoredQueue(
    val tracks: List<Track>,
    /** Indices into [tracks], if the queue was shuffled. */
    val original: List<Int>?,
    val index: Int,
    val positionMs: Long,
)

/** The saved queue without the tracks that are gone, or `null` if none are left. */
fun restoreQueue(queue: SavedQueue, at: SavedPosition, library: Map<String, Track>): RestoredQueue? {
    val moved = HashMap<Int, Int>()
    val tracks = ArrayList<Track>()
    queue.paths.forEachIndexed { i, path ->
        library[path]?.let {
            moved[i] = tracks.size
            tracks += it
        }
    }
    if (tracks.isEmpty()) return null
    val index = (at.index until queue.paths.size).firstNotNullOfOrNull { moved[it] } ?: 0
    return RestoredQueue(
        tracks = tracks,
        original = queue.original?.mapNotNull { moved[it] },
        index = index,
        positionMs = if (tracks[index].path == at.path) at.ms.coerceAtLeast(0) else 0,
    )
}
