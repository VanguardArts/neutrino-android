package vip.vanguardarts.neutrino.data

import java.io.IOException
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vip.vanguardarts.neutrino.core.FAVORITES
import vip.vanguardarts.neutrino.core.M3uEntry
import vip.vanguardarts.neutrino.core.Playlist
import vip.vanguardarts.neutrino.core.Plays
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.matchM3u

private const val FORMAT = 1

/** Everything the user made or set in Neutrino, in one file. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class Backup(
    /** Goes up when older versions could no longer read the file properly. */
    @EncodeDefault(EncodeDefault.Mode.ALWAYS)
    val neutrinoBackup: Int = FORMAT,
    val settings: Settings,
    val playlists: List<Playlist>,
    val plays: Map<String, Plays>,
) {
    /** The playlists the user made, and the favorites if there are any. */
    val playlistCount: Int get() = playlists.count { it.id != FAVORITES || it.entries.isNotEmpty() }
}

private val json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    prettyPrint = true
}

fun writeBackup(backup: Backup): String = json.encodeToString(Backup.serializer(), backup)

/** Throws an [IOException] when this is not a backup that this version can read. */
fun readBackup(text: String): Backup {
    val backup = try {
        // Without the mark it could be any file, so it must be there.
        if ("\"neutrinoBackup\"" !in text) throw IOException("not a backup")
        json.decodeFromString(Backup.serializer(), text)
    } catch (e: IllegalArgumentException) { // also SerializationException
        throw IOException("damaged backup", e)
    }
    if (backup.neutrinoBackup !in 1..FORMAT) throw IOException("made by a newer version")
    return backup
}

/**
 * The same backup with the music found where it is on this phone: a memory card
 * has another name on each phone. What is not found is kept as it is.
 */
fun Backup.movedTo(library: List<Track>): Backup {
    val known = library.mapTo(HashSet()) { it.path }
    val labels = HashMap<String, String?>()
    plays.keys.forEach { labels[it] = null }
    playlists.forEach { p -> p.entries.forEach { e -> labels[e.path] = e.artist?.let { "$it - ${e.title}" } ?: e.title } }
    val missing = labels.filterKeys { it !in known }.toList()
    val found = matchM3u(missing.map { (path, label) -> M3uEntry(path, label) }, library)
    val moved = missing.zip(found).mapNotNull { (old, track) -> track?.let { old.first to it.path } }.toMap()
    if (moved.isEmpty()) return this
    return copy(
        playlists = playlists.map { p ->
            p.copy(entries = p.entries.map { it.copy(path = moved[it.path] ?: it.path) }.distinctBy { it.path })
        },
        plays = plays.entries.groupBy({ moved[it.key] ?: it.key }, { it.value })
            .mapValues { (_, all) -> Plays(all.sumOf { it.count }, all.maxOf { it.last }) },
    )
}
