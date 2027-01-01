package vip.vanguardarts.neutrino.data

import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import vip.vanguardarts.neutrino.core.FAVORITES
import vip.vanguardarts.neutrino.core.Playlist
import vip.vanguardarts.neutrino.core.PlaylistEntry

/** The user's playlists. As on the desktop, a track is in a playlist at most once. */
class PlaylistRepository(file: File, scope: CoroutineScope) {
    private val store = JsonStore(file, ListSerializer(Playlist.serializer()), emptyList(), scope)
    val state: StateFlow<List<Playlist>> = store.state

    fun create(name: String, entries: List<PlaylistEntry> = emptyList()): String {
        val id = UUID.randomUUID().toString()
        store.update { it + Playlist(id, name.trim(), entries.distinctBy { e -> e.path }) }
        return id
    }

    fun replaceAll(playlists: List<Playlist>) = store.update { playlists }

    /** Puts a track among the favorites, newest first, or takes it out. */
    fun setFavorite(entry: PlaylistEntry, favorite: Boolean) = store.update { all ->
        val old = all.firstOrNull { it.id == FAVORITES } ?: Playlist(FAVORITES, "")
        val rest = old.entries.filter { it.path != entry.path }
        val new = old.copy(entries = if (favorite) listOf(entry) + rest else rest)
        listOf(new) + all.filter { it.id != FAVORITES }
    }

    private fun change(id: String, f: (Playlist) -> Playlist) =
        store.update { all -> all.map { if (it.id == id) f(it) else it } }

    fun rename(id: String, name: String) = change(id) { it.copy(name = name.trim()) }

    fun delete(id: String) = store.update { all -> all.filter { it.id != id } }

    /** Puts back a playlist that was just deleted. */
    fun restore(playlist: Playlist, at: Int) = store.update { all ->
        if (all.any { it.id == playlist.id }) all
        else all.toMutableList().apply { add(at.coerceIn(0, size), playlist) }
    }

    /** Returns how many were new. */
    fun add(id: String, entries: List<PlaylistEntry>): Int {
        var added = 0
        change(id) { p ->
            val known = p.entries.mapTo(HashSet()) { it.path }
            val new = entries.filter { known.add(it.path) }
            added = new.size
            p.copy(entries = p.entries + new)
        }
        return added
    }

    fun remove(id: String, paths: Set<String>) =
        change(id) { p -> p.copy(entries = p.entries.filter { it.path !in paths }) }

    fun setEntries(id: String, entries: List<PlaylistEntry>) =
        change(id) { it.copy(entries = entries) }
}
