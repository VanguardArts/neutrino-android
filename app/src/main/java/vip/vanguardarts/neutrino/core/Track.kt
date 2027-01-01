package vip.vanguardarts.neutrino.core

import kotlinx.serialization.Serializable

/** A piece of music on the phone. [path] identifies it, also after a rescan. */
data class Track(
    val path: String,
    /** The id in Android's media library; it can change when files are rescanned. */
    val mediaId: Long,
    val title: String,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val year: Int?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val durationMs: Long,
    /** When Android first saw the file, in seconds since 1970. */
    val addedAt: Long = 0,
) {
    val fileName: String get() = path.substringAfterLast('/')
}

/** The entry of a playlist. The details are kept to show it when the file is gone. */
@Serializable
data class PlaylistEntry(
    val path: String,
    val title: String,
    val artist: String? = null,
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val entries: List<PlaylistEntry> = emptyList(),
)

/** The id of the playlist that holds the favorites. Its name depends on the language. */
const val FAVORITES = "favorites"

fun Track.toEntry() = PlaylistEntry(path, title, artist)
