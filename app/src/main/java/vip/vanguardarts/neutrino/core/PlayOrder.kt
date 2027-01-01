package vip.vanguardarts.neutrino.core

import kotlin.random.Random

/**
 * The order of the queue. The player's own playlist is always in the order that
 * is heard, so a shuffle rearranges it, and [original] remembers how it was.
 * Entries are known by an id of their own, as a track can be queued twice.
 */
object PlayOrder {
    /** The current entry first, then all others in random order. */
    fun shuffle(ids: List<String>, current: Int, random: Random = Random): List<String> {
        if (current !in ids.indices) return ids.shuffled(random)
        return listOf(ids[current]) + (ids.subList(0, current) + ids.drop(current + 1)).shuffled(random)
    }

    /**
     * Back to [original]. Entries queued since then stay right after the current
     * one if they are still to be played, or else before it.
     */
    fun unshuffle(ids: List<String>, current: Int, original: List<String>): List<String> {
        val place = HashMap<String, Int>(original.size)
        original.forEachIndexed { i, id -> place[id] = i }
        val now = ids.getOrNull(current)
        val restored = ids.filter { it in place }.sortedBy { place.getValue(it) }
        val added = ids.withIndex().filter { it.value !in place }
        if (added.isEmpty()) return restored
        // If the current one was itself added, the last known one before it marks the place.
        val anchor = if (now in place) now else ids.take(current + 1).lastOrNull { it in place }
        val at = if (anchor == null) 0 else restored.indexOf(anchor)
        val before = added.filter { it.index < current }.map { it.value }
        val after = added.filter { it.index >= current }.map { it.value }
        return if (now in place) {
            restored.take(at) + before + restored[at] + after + restored.drop(at + 1)
        } else {
            val cut = if (anchor == null) 0 else at + 1
            restored.take(cut) + before + after + restored.drop(cut)
        }
    }
}
