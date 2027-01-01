package vip.vanguardarts.neutrino.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import vip.vanguardarts.neutrino.core.FAVORITES
import vip.vanguardarts.neutrino.core.Playlist
import vip.vanguardarts.neutrino.core.PlaylistEntry
import vip.vanguardarts.neutrino.core.Plays
import vip.vanguardarts.neutrino.core.track

class BackupTest {
    private val old = "/storage/1111-AAAA/Music/Band/Album/01 Song.mp3"
    private val new = "/storage/2222-BBBB/Music/Band/Album/01 Song.mp3"
    private val backup = Backup(
        settings = Settings(theme = ThemeMode.DARK),
        playlists = listOf(
            Playlist(FAVORITES, ""),
            Playlist("1", "Mix", listOf(PlaylistEntry(old, "Song", "Band"), PlaylistEntry("/gone.mp3", "Gone"))),
        ),
        plays = mapOf(old to Plays(3, 50), new to Plays(1, 70)),
    )

    @Test fun readsWhatItWrote() = assertEquals(backup, readBackup(writeBackup(backup)))

    @Test fun refusesOtherFiles() {
        val others = listOf(
            "", "#EXTM3U", "{}", "{\"settings\":{},\"playlists\":[],\"plays\":{}}",
            writeBackup(backup).dropLast(10), writeBackup(backup.copy(neutrinoBackup = 2)),
        )
        for (text in others) assertThrows(text, IOException::class.java) { readBackup(text) }
    }

    @Test fun findsMusicOnAnotherMemoryCard() {
        val moved = backup.movedTo(listOf(track(new, "Song", "Band")))
        assertEquals(listOf(new, "/gone.mp3"), moved.playlists[1].entries.map { it.path })
        assertEquals(mapOf(new to Plays(4, 70)), moved.plays)
        assertEquals(backup, backup.movedTo(listOf(track(old), track(new))))
    }

    @Test fun countsPlaylists() = assertEquals(1, backup.playlistCount)
}
