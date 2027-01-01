package vip.vanguardarts.neutrino.core

import java.net.URLDecoder
import java.net.URLEncoder

/** A place in the library as a car shows it. */
enum class Place { ROOT, PLAYLISTS, ALBUMS, ARTISTS, FOLDERS, SONGS, RECENT, MOST_PLAYED, PLAYLIST, ALBUM, ARTIST, FOLDER, SEARCH }

/** [key] tells apart two albums, folders and so on. */
data class Spot(val place: Place, val key: String = "") {
    val id: String
        get() = PREFIX + place.name.lowercase() + if (key.isEmpty()) "" else "/" + URLEncoder.encode(key, "UTF-8")

    companion object {
        const val PREFIX = "browse:"

        fun of(id: String): Spot? {
            if (!id.startsWith(PREFIX)) return null
            val (name, key) = id.removePrefix(PREFIX).split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val place = Place.entries.firstOrNull { it.name.lowercase() == name } ?: return null
            return try {
                Spot(place, URLDecoder.decode(key, "UTF-8"))
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

sealed interface BrowseItem {
    val id: String

    /** Something to open. Its [title] is empty where the place has a fixed name, or none. */
    data class Group(val spot: Spot, val title: String, val tracks: List<Track>, val artist: String? = null) :
        BrowseItem {
        override val id get() = spot.id
    }

    /** A stretch of a long list. */
    data class Part(override val id: String, val first: BrowseItem, val last: BrowseItem) : BrowseItem

    /** Plays everything in a place in random order. */
    data class Shuffle(val spot: Spot) : BrowseItem {
        override val id get() = spot.id + "|"
    }

    /** Plays the place it is in, from this track on. */
    data class Song(val spot: Spot, val track: Track, val heading: String? = null) : BrowseItem {
        override val id get() = spot.id + "|" + track.path
    }
}

/** What to play: [start] is `null` for no particular track. */
data class Selection(val tracks: List<Track>, val start: Int? = null, val shuffle: Boolean = false)

/**
 * The library as a tree of short lists, for cars. Long lists are cut into parts:
 * only so much fits in an answer to another app, and nobody should scroll through
 * thousands of songs while driving.
 */
class Browse(
    private val tracks: List<Track>,
    private val folders: Folder,
    private val playlists: () -> List<Playlist>,
    private val plays: () -> Map<String, Plays>,
    private val favorites: String,
) {
    private val byPath by lazy { tracks.associateBy { it.path } }
    private val sorted by lazy { sortTracks(tracks) }
    private val albums by lazy { groupAlbums(tracks) }
    private val artists by lazy { groupArtists(tracks) }

    private fun nameOf(playlist: Playlist) = if (playlist.id == FAVORITES) favorites else playlist.name

    private fun Playlist.tracks() = entries.mapNotNull { byPath[it.path] }

    private fun group(playlist: Playlist) =
        BrowseItem.Group(Spot(Place.PLAYLIST, playlist.id), nameOf(playlist), playlist.tracks())

    private fun group(place: Place, g: TrackGroup) = BrowseItem.Group(Spot(place, g.key), g.title, g.tracks, g.artist)

    private fun group(folder: Folder) =
        BrowseItem.Group(Spot(Place.FOLDER, folder.path), folder.name, folder.allTracks)

    private fun folder(spot: Spot): Folder? = if (spot.place == Place.FOLDERS) folders else folders.find(spot.key)

    /** What the place holds, or `null` if it is gone. */
    fun group(spot: Spot): BrowseItem.Group? = when (spot.place) {
        Place.ROOT, Place.PLAYLISTS, Place.ALBUMS, Place.ARTISTS, Place.FOLDERS ->
            BrowseItem.Group(spot, "", emptyList())
        Place.SONGS -> BrowseItem.Group(spot, "", sorted)
        Place.RECENT -> BrowseItem.Group(spot, "", recentlyAdded(tracks))
        Place.MOST_PLAYED -> BrowseItem.Group(spot, "", mostPlayed(tracks, plays()))
        Place.PLAYLIST -> playlists().firstOrNull { it.id == spot.key }?.let(::group)
        Place.ALBUM -> albums.firstOrNull { it.key == spot.key }?.let { group(spot.place, it) }
        Place.ARTIST -> artists.firstOrNull { it.key == spot.key }?.let { group(spot.place, it) }
        Place.FOLDER -> folder(spot)?.let(::group)
        Place.SEARCH -> BrowseItem.Group(spot, spot.key, filterTracks(sorted, spot.key))
    }

    /** What is in the place or part with this id, or `null` if it is gone. */
    fun children(id: String): List<BrowseItem>? {
        val spot = Spot.of(id.substringBefore('#')) ?: return null
        val all = all(spot) ?: return null
        val size = partSize(all.size)
        if ('#' in id) {
            return id.substringAfter('#').toIntOrNull()?.let { all.chunked(size).getOrNull(it) }
        }
        val shuffle = if (toShuffle(spot).size > 1) listOf(BrowseItem.Shuffle(spot)) else emptyList()
        if (all.size <= LIMIT) return shuffle + all
        return shuffle + all.chunked(size).mapIndexed { i, part ->
            BrowseItem.Part("$id#$i", part.first(), part.last())
        }
    }

    private fun partSize(count: Int) = maxOf(PART, (count + PART - 1) / PART)

    private fun all(spot: Spot): List<BrowseItem>? = when (spot.place) {
        Place.ROOT -> listOf(Place.PLAYLISTS, Place.ALBUMS, Place.ARTISTS, Place.FOLDERS)
            .mapNotNull { group(Spot(it)) }
        Place.PLAYLISTS -> {
            val (favorite, others) = playlists().partition { it.id == FAVORITES }
            val lists = favorite.map(::group) +
                listOf(Place.RECENT, Place.MOST_PLAYED, Place.SONGS).mapNotNull { group(Spot(it)) } +
                others.map(::group)
            lists.filter { it.tracks.isNotEmpty() }
        }
        Place.ALBUMS -> albums.map { group(Place.ALBUM, it) }
        Place.ARTISTS -> artists.map { group(Place.ARTIST, it) }
        Place.FOLDERS, Place.FOLDER ->
            folder(spot)?.let { f -> f.folders.map(::group) + f.tracks.map { BrowseItem.Song(spot, it) } }
        Place.ARTIST -> group(spot)?.tracks?.map { BrowseItem.Song(spot, it, it.album) }
        Place.SEARCH -> search(spot.key)
        else -> group(spot)?.tracks?.map { BrowseItem.Song(spot, it) }
    }

    private fun toShuffle(spot: Spot): List<Track> = when (spot.place) {
        Place.ROOT, Place.PLAYLISTS, Place.ALBUMS, Place.ARTISTS, Place.SEARCH -> emptyList()
        Place.FOLDERS -> folders.allTracks
        else -> group(spot)?.tracks.orEmpty()
    }

    /** Artists, albums and playlists with these words in their name, then songs. */
    fun search(words: String): List<BrowseItem> {
        val wanted = fold(words).split(' ').filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return emptyList()
        fun matches(name: String) = fold(name).let { n -> wanted.all { it in n } }
        val groups = artists.filter { matches(it.title) }.map { group(Place.ARTIST, it) } +
            albums.filter { matches(it.title) }.map { group(Place.ALBUM, it) } +
            playlists().filter { matches(nameOf(it)) }.map(::group).filter { it.tracks.isNotEmpty() }
        val spot = Spot(Place.SEARCH, words)
        return groups.take(PART / 2) + filterTracks(sorted, words).take(PART).map { BrowseItem.Song(spot, it) }
    }

    /** What to play for an id from this tree, or `null` if it is gone. */
    fun select(id: String): Selection? {
        val spot = Spot.of(id.substringBefore('|').substringBefore('#')) ?: return null
        if ('|' !in id) return all(spot).orEmpty().songs().ifEmpty { toShuffle(spot) }.selection()
        val path = id.substringAfter('|')
        if (path.isEmpty()) return toShuffle(spot).selection()?.copy(shuffle = true)
        val list = all(spot).orEmpty().songs()
        val at = list.indexOfFirst { it.path == path }
        return if (at >= 0) Selection(list, at) else byPath[path]?.let { Selection(listOf(it), 0) }
    }

    private fun List<BrowseItem>.songs() = filterIsInstance<BrowseItem.Song>().map { it.track }

    private fun List<Track>.selection() = takeIf { it.isNotEmpty() }?.let { Selection(it) }

    /**
     * What to play when someone says [words]: a playlist, artist or album of that
     * name, or else the songs that match, the one with that very title first.
     */
    fun spoken(words: String): Selection? {
        val name = fold(words).trim()
        if (name.isEmpty()) return null
        val list = playlists().firstOrNull { fold(nameOf(it)).trim() == name }?.tracks()?.ifEmpty { null }
            ?: artists.firstOrNull { fold(it.title) == name }?.tracks
            ?: albums.firstOrNull { fold(it.title) == name }?.tracks
        if (list != null) return Selection(list)
        val (exact, others) = filterTracks(sorted, words).partition { fold(it.title).trim() == name }
        return (exact + others).selection()?.copy(start = 0)
    }

    private companion object {
        /** Longer lists are cut into parts. */
        const val LIMIT = 200
        const val PART = 100
    }
}
