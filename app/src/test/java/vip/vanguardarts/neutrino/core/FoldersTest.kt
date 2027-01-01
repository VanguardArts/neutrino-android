package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoldersTest {
    private val phone = "/storage/emulated/0"
    private val card = "/storage/1234-ABCD"

    private fun tree(vararg paths: String) = groupFolders(paths.map { track(it) })
    private fun names(tracks: List<Track>) = tracks.map { it.fileName }

    @Test fun showsTheContentsOfTheOnlyStorage() {
        val root = tree("$phone/loose.mp3", "$phone/Music/Jazz/10 b.mp3", "$phone/Music/Jazz/2 a.mp3", "$phone/Download/c.mp3")
        assertEquals(phone, root.path)
        assertEquals(listOf("Download", "Music"), root.folders.map { it.name })
        assertEquals(listOf("loose.mp3"), names(root.tracks))
        assertEquals(listOf("c.mp3", "2 a.mp3", "10 b.mp3", "loose.mp3"), names(root.allTracks))
        val music = root.find("$phone/Music")!!
        assertEquals(emptyList<Track>(), music.tracks)
        assertEquals(listOf("2 a.mp3", "10 b.mp3"), names(music.find("$phone/Music/Jazz")!!.tracks))
    }

    @Test fun listsSeveralStoragesWithThePhoneFirst() {
        val root = tree("$card/Music/a.mp3", "$phone/Music/b.mp3")
        assertEquals("", root.path)
        assertEquals(listOf(phone, card), root.folders.map { it.path })
        assertEquals(listOf("a.mp3"), names(root.find("$card/Music")!!.tracks))
    }

    @Test fun doesNotMixUpSimilarNames() {
        val root = tree("$phone/Music/a.mp3", "$phone/Music 2/b.mp3")
        assertEquals(listOf("a.mp3"), names(root.find("$phone/Music")!!.allTracks))
        assertNull(root.find("$phone/Mus"))
        assertNull(root.find("$phone/Music/gone"))
        assertNull(root.find("$card/Music"))
    }

    @Test fun searchesFoldersAtAnyDepth() {
        val root = tree("$phone/Music/Été live/Disc 1/a.mp3", "$phone/Music/Live/b.mp3")
        assertEquals(listOf("Été live", "Live"), root.search("live").map { it.name })
        assertEquals(listOf("Été live"), root.search(" LIVE ete ").map { it.name })
        assertEquals(emptyList<Folder>(), root.search(" "))
    }

    @Test fun hasNothingWithoutMusic() {
        assertEquals(emptyList<Folder>(), tree().folders)
    }
}
