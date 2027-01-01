package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random

fun track(
    path: String,
    title: String = path.substringAfterLast('/').substringBeforeLast('.'),
    artist: String? = null,
    album: String? = null,
    albumArtist: String? = null,
    no: Int? = null,
    disc: Int? = null,
    secs: Long = 100,
) = Track(path, 0, title, artist, album, albumArtist, null, no, disc, secs * 1000)

class TextTest {
    @Test fun ordersNumbersAndAccents() {
        val sorted = listOf("Track 10", "éclair", "track 2", "Eclipse", "Track 02b").sortedWith(textOrder)
        assertEquals(listOf("éclair", "Eclipse", "track 2", "Track 02b", "Track 10"), sorted)
    }

    @Test fun decodesOldFiles() {
        assertEquals("é", decodeText("é".toByteArray()))
        assertEquals("é", decodeText(byteArrayOf(0xE9.toByte())))
        assertEquals("é", decodeText(byteArrayOf(-1, -2, 0xE9.toByte(), 0)))
        assertEquals("é", decodeText(byteArrayOf(-2, -1, 0, 0xE9.toByte())))
        assertEquals("é", decodeText("\uFEFFé".toByteArray()))
        assertEquals("", decodeText(byteArrayOf()))
    }

    @Test fun formatsTime() {
        assertEquals("0:00", formatTime(-5))
        assertEquals("3:07", formatTime(187_900))
        assertEquals("1:02:09", formatTime(3_729_000))
    }
}

class LibraryTest {
    private val a = track("/m/a.mp3", "B side", "Zed", "One", no = 2)
    private val b = track("/m/b.mp3", "Opener", "Zed", "One", no = 1)
    private val c = track("/m/c.mp3", "Disc two", "Zed", "One", no = 1, disc = 2)
    private val d = track("/m/d.mp3", "Alone", "Abe", secs = 5)
    private val e = track("/m/e.mp3", "Mystery")

    @Test fun keepsAlbumOrderWhenReversed() {
        assertEquals(listOf(d, b, a, c, e), sortTracks(listOf(e, c, a, d, b)))
        assertEquals(listOf(b, a, c, d, e), sortTracks(listOf(e, c, a, d, b), TrackSort(SortKey.ARTIST, true)))
        assertEquals(d, sortTracks(listOf(a, b, d), TrackSort(SortKey.DURATION)).first())
    }

    @Test fun searchesAllWordsWithoutAccents() {
        val t = track("/m/x.mp3", "Café", "Björk", "Début")
        assertEquals(listOf(t), filterTracks(listOf(t, a), "bjork cafe"))
        assertEquals(emptyList<Track>(), filterTracks(listOf(t, a), "bjork zed"))
        assertEquals(2, filterTracks(listOf(t, a), "  ").size)
    }

    @Test fun tellsAlbumsOfTheSameNameApart() {
        val list = listOf(
            track("/m/x/CD 1/1.mp3", artist = "X", album = "Hits"),
            track("/m/x/CD 2/1.mp3", artist = "Y", album = "hits"),
            track("/m/y/1.mp3", artist = "Z", album = "Hits"),
            track("/m/loose.mp3"),
        )
        val albums = groupAlbums(list)
        assertEquals(listOf(2, 1, 1), albums.map { it.tracks.size }.sortedDescending())
        assertTrue(albums.first { it.tracks.size == 2 }.variousArtists)
        assertEquals("", albums.last().title)
    }

    @Test fun groupsArtistsByAlbumArtist() {
        val list = listOf(
            track("/1.mp3", artist = "A feat. B", album = "P", albumArtist = "A"),
            track("/2.mp3", artist = "a", album = "Q"),
            track("/3.mp3"),
        )
        val artists = groupArtists(list)
        assertEquals(listOf("A", ""), artists.map { it.title })
        assertEquals(listOf(2, 0), artists.map { it.albumCount })
    }
}

class LyricsTest {
    @Test fun readsTimedLines() {
        val l = parseLyrics("[ar:X]\r\n[offset:+500]\n[00:10.50][01:00]Twice\n[00:05.2] <00:05.2>One  <00:06>two")!!
        assertTrue(l.synced)
        assertEquals(listOf(4700L, 10000L, 59500L), l.lines.map { it.timeMs })
        assertEquals("One two", l.lines[0].text)
        assertEquals(-1, l.lineAt(4699))
        assertEquals(1, l.lineAt(10000))
        assertEquals(2, l.lineAt(999_999))
    }

    @Test fun readsPlainText() {
        val l = parseLyrics("\n\nla\n\nlo\n")!!
        assertEquals(listOf("la", "", "lo"), l.lines.map { it.text })
        assertEquals(-1, l.lineAt(5000))
        assertNull(parseLyrics("[ti:Nothing]\n \n"))
    }
}

class M3uTest {
    private val phone = "/storage/emulated/0/Music"

    @Test fun readsTheWaysPlayersWriteEntries() {
        val got = parseM3u(
            "#EXTM3U\r\n#EXTINF:187,A - B\r\na.mp3\r\nC:\\Music\\X\\b.mp3\n\nfile:///abs/e%20%C3%A9.mp3\n" +
                "#EXTINF:-1,Radio\nhttp://radio/x.mp3\n100%.mp3",
        )
        assertEquals(listOf("a.mp3", "C:/Music/X/b.mp3", "/abs/e é.mp3", "100%.mp3"), got.map { it.path })
        assertEquals(M3uEntry("a.mp3", "A - B", 187), got[0])
        assertNull(got[3].label)
    }

    @Test fun findsFilesFromAComputer() {
        val one = track("$phone/Abe/First/01.mp3", "One", "Abe", secs = 100)
        val two = track("$phone/Zed/Second/01.mp3", "Two", "Zed", secs = 200)
        val song = track("$phone/song.mp3", "Song", "Zed", secs = 60)
        val library = listOf(one, two, song)
        fun match(vararg e: M3uEntry) = matchM3u(e.toList(), library)

        assertEquals(listOf(two, one), match(M3uEntry("/home/x/Music/Zed/Second/01.mp3"), M3uEntry("../abe/First/01.MP3")))
        // The same name in several folders is not enough.
        assertEquals(listOf(null), match(M3uEntry("/x/01.mp3")))
        assertEquals(listOf(two), match(M3uEntry("/x/01.mp3", "Zed - Two", 201)))
        // Another format, found by artist, title and length.
        assertEquals(listOf(song), match(M3uEntry("/x/03 Song.flac", "Zed - Song", 61)))
        assertEquals(listOf(null), match(M3uEntry("/x/03 Song.flac", "Zed - Song", 90)))
    }

    @Test fun whatIsWrittenReadsBack() {
        val t = track("$phone/in here.mp3", "In", "Abe", secs = 61)
        val entries = listOf(t.toEntry(), PlaylistEntry("$phone/#1.mp3", "x"), PlaylistEntry("/sd/two\nlines %.mp3", "y"))
        val text = writeM3u(entries, mapOf(t.path to t), phone)
        assertTrue(text.startsWith("#EXTM3U\n#EXTINF:61,Abe - In\nin here.mp3\n"))
        assertEquals(listOf("in here.mp3", "./#1.mp3", "/sd/two\nlines %.mp3"), parseM3u(text).map { it.path })
        assertEquals(t, matchM3u(parseM3u(text), listOf(t)).first())
    }
}

class PlayOrderTest {
    private val ids = (1..9).map { "$it" }

    @Test fun shufflesAroundTheCurrentEntry() {
        val s = PlayOrder.shuffle(ids, 4, Random(1))
        assertEquals("5", s.first())
        assertEquals(ids, s.sorted())
        assertEquals(ids, PlayOrder.shuffle(ids, -1, Random(1)).sorted())
    }

    @Test fun restoresTheOrder() {
        val s = PlayOrder.shuffle(ids, 4, Random(1))
        assertEquals(ids, PlayOrder.unshuffle(s, 3, ids))
        // "n" was queued to play next.
        val at = 3
        val queued = s.toMutableList().apply { add(at + 1, "n") }
        val back = PlayOrder.unshuffle(queued, at, ids)
        assertEquals("n", back[back.indexOf(s[at]) + 1])
        assertEquals(ids, back - "n")
        // It is playing now, so the list goes on after the one before it.
        val playing = PlayOrder.unshuffle(queued, at + 1, ids)
        assertEquals("n", playing[playing.indexOf(s[at]) + 1])
        assertEquals(10, playing.size)
        // A removed entry does not come back.
        assertEquals(ids - "7", PlayOrder.unshuffle(s - "7", 0, ids))
    }
}

class EqTest {
    private fun gainAt(freq: Double, gains: List<Float>, rate: Int = 44100): Double {
        val eq = EqFilter(rate, 1).apply { setGains(gains) }
        var peak = 0.0
        for (i in 0 until rate) {
            val y = eq.process(0.1 * sin(2 * PI * freq * i / rate), 0)
            if (i > rate / 2) peak = maxOf(peak, abs(y))
        }
        return 20 * log10(peak / 0.1)
    }

    @Test fun raisesOnlyTheChosenBand() {
        val gains = List(10) { if (it == 5) 6f else 0f }
        assertEquals(6.0, gainAt(1000.0, gains), 0.1)
        assertEquals(0.0, gainAt(62.0, gains), 0.2)
    }

    @Test fun staysStableAtLowSampleRates() {
        assertTrue(gainAt(9000.0, List(10) { 12f }, 22050) < 30)
        assertTrue(EqFilter(22050, 2).apply { setGains(List(9) { 0f } + 12f) }.isFlat)
    }
}
