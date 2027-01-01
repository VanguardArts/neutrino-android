package vip.vanguardarts.neutrino.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionTest {
    private val library = listOf("/a", "/b", "/c").associateWith { track(it) }

    @Test fun leavesOutWhatIsGone() {
        val queue = SavedQueue(listOf("/c", "/gone", "/a", "/b"), original = listOf(2, 3, 1, 0))
        val r = restoreQueue(queue, SavedPosition(2, "/a", 5000), library)!!
        assertEquals(listOf("/c", "/a", "/b"), r.tracks.map { it.path })
        assertEquals(listOf(1, 2, 0), r.original)
        assertEquals(1, r.index)
        assertEquals(5000, r.positionMs)
    }

    @Test fun startsTheNextTrackWhenTheCurrentOneIsGone() {
        val queue = SavedQueue(listOf("/c", "/gone", "/a"))
        val r = restoreQueue(queue, SavedPosition(1, "/gone", 5000), library)!!
        assertEquals(1, r.index)
        assertEquals(0, r.positionMs)
        assertEquals(0, restoreQueue(queue, SavedPosition(7), library)!!.index)
        assertNull(restoreQueue(SavedQueue(listOf("/gone")), SavedPosition(), library))
    }

    @Test fun readsLyricsFrames() {
        fun frame(encoding: Int, body: ByteArray) =
            byteArrayOf(encoding.toByte()) + "eng".toByteArray() + body
        assertEquals("la\nlé", decodeUslt(frame(3, "about\u0000la\nlé".toByteArray())))
        assertEquals("é", decodeUslt(frame(0, byteArrayOf(0, 0xE9.toByte()))))
        val wide = "\uFEFF\u0000".toByteArray(Charsets.UTF_16LE) + "\uFEFFlé".toByteArray(Charsets.UTF_16LE)
        assertEquals("lé", decodeUslt(frame(1, wide)))
        assertNull(decodeUslt(frame(3, "no end".toByteArray())))
        assertNull(decodeUslt(byteArrayOf(3)))
    }
}
