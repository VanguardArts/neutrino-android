package vip.vanguardarts.neutrino.core

import kotlinx.serialization.Serializable

@Serializable
enum class SortKey { TITLE, ARTIST, ALBUM, DURATION }

@Serializable
data class TrackSort(val key: SortKey = SortKey.ARTIST, val descending: Boolean = false)

private fun byText(get: (Track) -> String?) =
    Comparator<Track> { a, b -> textOrder.compare(get(a).orEmpty(), get(b).orEmpty()) }

private val byArtist = byText { it.albumArtist ?: it.artist }
private val byAlbum = byText { it.album }
private val byTitle = byText { it.title }

/** Disc and track order. Untagged discs count as the first; untagged tracks come last. */
private val byPlace = compareBy<Track>({ it.discNumber ?: 1 }, { it.trackNumber ?: Int.MAX_VALUE })
private val byPath = compareBy<Track> { it.path }

/**
 * Sorted by artist or album, the tracks of an album stay in disc and track
 * order, also when the sort is reversed. Tracks without an artist or album come
 * last.
 */
fun sortTracks(tracks: List<Track>, sort: TrackSort = TrackSort()): List<Track> {
    val first: Comparator<Track>
    val ties: Comparator<Track>
    val known: (Track) -> Boolean
    when (sort.key) {
        SortKey.TITLE -> {
            first = byTitle
            ties = byArtist.then(byAlbum)
            known = { true }
        }
        SortKey.ARTIST -> {
            first = byArtist
            ties = byAlbum.then(byPlace).then(byTitle)
            known = { !(it.albumArtist ?: it.artist).isNullOrEmpty() }
        }
        SortKey.ALBUM -> {
            first = byAlbum
            ties = byArtist.then(byPlace).then(byTitle)
            known = { !it.album.isNullOrEmpty() }
        }
        SortKey.DURATION -> {
            first = compareBy { it.durationMs }
            ties = byArtist.then(byTitle)
            known = { true }
        }
    }
    val chosen = if (sort.descending) first.reversed() else first
    return tracks.sortedWith(compareBy<Track> { !known(it) }.then(chosen).then(ties).then(byPath))
}

/** Tracks with every word of the search in their title, artist, album or file name. */
fun filterTracks(tracks: List<Track>, search: String): List<Track> {
    val words = fold(search).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return tracks
    return tracks.filter { t ->
        val text = fold(
            listOfNotNull(t.title, t.artist, t.album, t.albumArtist, t.fileName).joinToString("\n"),
        )
        words.all { it in text }
    }
}

/** An album or an artist. */
data class TrackGroup(
    val key: String,
    /** Empty for the tracks that have no album or artist. */
    val title: String,
    /** The artist of an album, or `null` when unknown. */
    val artist: String?,
    val variousArtists: Boolean,
    val albumCount: Int,
    /** In playing order. */
    val tracks: List<Track>,
)

private val DISC_FOLDER = Regex("(?:cd|dis[ck])[\\s._-]*\\d+\\b.*", RegexOption.IGNORE_CASE)

/**
 * The folder an album's files share. Discs kept in folders such as "CD 2" or
 * "Disc 1" belong to the folder above.
 */
fun albumFolder(path: String): String {
    val folder = path.substringBeforeLast('/', "")
    return if (DISC_FOLDER.matches(folder.substringAfterLast('/'))) {
        folder.substringBeforeLast('/', "")
    } else {
        folder
    }
}

/** The value all tracks share, ignoring case, or `null`. */
private fun shared(tracks: List<Track>, get: (Track) -> String?): String? {
    val first = get(tracks.first())?.takeIf { it.isNotBlank() } ?: return null
    return first.takeIf { tracks.all { t -> fold(get(t).orEmpty()) == fold(first) } }
}

private val byGroupTitle: Comparator<TrackGroup> =
    compareBy<TrackGroup> { it.title.isEmpty() }
        .then { a, b -> textOrder.compare(a.title, b.title) }
        .then { a, b -> textOrder.compare(a.artist.orEmpty(), b.artist.orEmpty()) }

fun albumKey(t: Track): String {
    val album = t.album?.takeIf { it.isNotBlank() } ?: return ""
    val owner = t.albumArtist?.takeIf { it.isNotBlank() }?.let(::fold) ?: albumFolder(t.path)
    return fold(album) + "\u0000" + owner
}

fun artistName(t: Track): String =
    t.albumArtist?.trim()?.ifEmpty { null } ?: t.artist?.trim().orEmpty()

fun artistKey(t: Track): String = fold(artistName(t))

/**
 * Albums by title. Two albums of the same name are told apart by their album
 * artist or, without that tag, by the folder they are in.
 */
fun groupAlbums(tracks: List<Track>): List<TrackGroup> =
    tracks.groupBy(::albumKey).map { (key, list) ->
        val ordered = sortTracks(list, TrackSort(SortKey.ALBUM))
        val artist = shared(ordered) { it.albumArtist } ?: shared(ordered) { it.artist }
        TrackGroup(
            key = key,
            title = if (key.isEmpty()) "" else ordered.first().album.orEmpty().trim(),
            artist = artist,
            variousArtists = artist == null && ordered.any { it.artist != null },
            albumCount = 1,
            tracks = ordered,
        )
    }.sortedWith(byGroupTitle)

/** Artists by name, using the album artist where there is one. */
fun groupArtists(tracks: List<Track>): List<TrackGroup> =
    tracks.groupBy(::artistKey).map { (key, list) ->
        val ordered = sortTracks(list)
        TrackGroup(
            key = key,
            title = artistName(ordered.first()),
            artist = null,
            variousArtists = false,
            albumCount = ordered.map(::albumKey).filter { it.isNotEmpty() }.distinct().size,
            tracks = ordered,
        )
    }.sortedWith(byGroupTitle)
