package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseTest {
    private val music = "/storage/emulated/0/Music"

    private fun song(path: String, title: String, artist: String?, album: String?, number: Int = 1) =
        track("$music/$path").copy(title = title, artist = artist, album = album, albumArtist = null, trackNumber = number)

    private val tracks = listOf(
        song("A/Café 100% #1|x/1.mp3", "One", "Ann", "Café 100% #1|x", 1),
        song("A/Café 100% #1|x/2.mp3", "Two", "Ann", "Café 100% #1|x", 2),
        song("B/3.mp3", "Two Moons", "Bob", "Night", 1),
        song("loose.mp3", "Loose", null, null),
    )
    private var playlists = listOf(
        Playlist(FAVORITES, "", listOf(tracks[2].toEntry())),
        Playlist("p", "Evening", listOf(tracks[3].toEntry(), tracks[0].toEntry(), PlaylistEntry("/gone", "Gone"))),
        Playlist("e", "Empty"),
    )

    private fun browse(list: List<Track> = tracks) =
        Browse(list, groupFolders(list), { playlists }, { mapOf(tracks[1].path to Plays(3, 1)) }, "Favorites")

    private fun Browse.child(id: String, title: String) = children(id)!!.single {
        when (it) {
            is BrowseItem.Group -> it.title == title
            is BrowseItem.Song -> it.track.title == title
            else -> false
        }
    }

    private val root = Spot(Place.ROOT).id

    @Test fun hasFourTabs() {
        val tabs = browse().children(root)!!.map { (it as BrowseItem.Group).spot.place }
        assertEquals(listOf(Place.PLAYLISTS, Place.ALBUMS, Place.ARTISTS, Place.FOLDERS), tabs)
    }

    @Test fun idsSurviveOddNames() {
        val b = browse()
        val album = b.child(Spot(Place.ALBUMS).id, "Café 100% #1|x")
        val songs = b.children(album.id)!!
        assertEquals(Spot.of(album.id)!!.id, album.id)
        assertTrue(songs[0] is BrowseItem.Shuffle)
        assertEquals(Selection(tracks.take(2), 1), b.select(songs[2].id))
        assertEquals(Selection(tracks.take(2), shuffle = true), b.select(songs[0].id))
        assertEquals(Selection(tracks.take(2)), b.select(album.id))
    }

    @Test fun listsPlaylistsThatHaveSongs() {
        val lists = browse().children(Spot(Place.PLAYLISTS).id)!!.map { it as BrowseItem.Group }
        assertEquals(
            listOf("Favorites", "RECENT", "MOST_PLAYED", "SONGS", "Evening"),
            lists.map { it.title.ifEmpty { it.spot.place.name } },
        )
        assertEquals(listOf(tracks[3], tracks[0]), lists.last().tracks)
    }

    @Test fun playsAFolderFromTheSongOn() {
        val b = browse()
        val folder = b.child(Spot(Place.FOLDERS).id, "Music")
        val loose = b.child(folder.id, "Loose")
        assertEquals(Selection(listOf(tracks[3]), 0), b.select(loose.id))
        assertEquals(4, b.select(folder.id + "|")!!.tracks.size)
        // Without songs of its own, a folder plays what is below.
        assertEquals(4, b.select(Spot(Place.FOLDERS).id)!!.tracks.size)
    }

    @Test fun cutsLongListsIntoParts() {
        val many = List(2345) { song("$it.mp3", "Song $it", "Artist $it", "Album $it") }
        val b = browse(many)
        for (place in listOf(Place.ARTISTS, Place.SONGS)) {
            val top = b.children(Spot(place).id)!!
            val parts = top.filterIsInstance<BrowseItem.Part>()
            assertEquals(24, parts.size)
            val all = parts.flatMap { b.children(it.id)!! }
            assertEquals(2345, all.map { it.id }.distinct().size)
            assertEquals(parts[1].first, all[100])
        }
        val song = b.children(Spot(Place.SONGS).id + "#3")!![7]
        assertEquals(307, b.select(song.id)!!.start)
        assertEquals(2345, b.select(song.id)!!.tracks.size)
        assertTrue(b.children(Spot(Place.SONGS).id)!!.size <= 101)
        assertNull(b.children(Spot(Place.SONGS).id + "#24"))
    }

    @Test fun findsGroupsBeforeSongs() {
        val found = browse().search("two")
        assertEquals(listOf("Two", "Two Moons"), found.map { (it as BrowseItem.Song).track.title })
        assertEquals(1, browse().select(found[1].id)!!.start)
        assertTrue(browse().search("BOB").first() is BrowseItem.Group)
        assertEquals(emptyList<BrowseItem>(), browse().search(" "))
    }

    @Test fun playsWhatIsSaid() {
        val b = browse()
        assertEquals(Selection(listOf(tracks[3], tracks[0])), b.spoken("evening"))
        assertEquals(Selection(listOf(tracks[2])), b.spoken("Favorites"))
        assertEquals(Selection(tracks.take(2)), b.spoken("ANN"))
        assertEquals(Selection(listOf(tracks[2])), b.spoken("night"))
        assertEquals(tracks[1], b.spoken("two")!!.tracks.first())
        assertEquals(tracks[2], b.spoken("two moons bob")!!.tracks.first())
        assertNull(b.spoken("nothing like this"))
        assertNull(b.spoken(" "))
    }

    @Test fun refusesWhatIsGone() {
        val b = browse()
        for (id in listOf("", "x", "browse:", "browse:what", Spot(Place.ALBUM, "gone").id, "browse:album/%zz")) {
            assertNull(id, b.children(id))
            assertNull(id, b.select(id))
        }
        // The album is gone, but the song is still there.
        assertNotNull(b.select(Spot(Place.ALBUM, "gone").id + "|" + tracks[0].path))
    }
}
