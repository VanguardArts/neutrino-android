package vip.vanguardarts.neutrino.core

/** A folder that has music in it, or in the folders below. */
class Folder(
    /** Empty for the list of storages, when there is more than one. */
    val path: String,
    val folders: List<Folder>,
    /** The music right in this folder, by file name. */
    val tracks: List<Track>,
) {
    val name: String get() = path.substringAfterLast('/')

    /** With the music in the folders below, in the order they are listed. */
    val allTracks: List<Track> by lazy { folders.flatMap { it.allTracks } + tracks }
}

/** The phone's storage is `/storage/emulated/0`; a memory card is `/storage/1234-ABCD`. */
fun storageRoot(path: String): String =
    path.split('/').take(if (path.startsWith("/storage/emulated/")) 4 else 3).joinToString("/")

private val byFileName =
    Comparator<Track> { a, b -> textOrder.compare(a.fileName, b.fileName) }.thenBy { it.path }
private val byFolderName =
    Comparator<Folder> { a, b -> textOrder.compare(a.name, b.name) }.thenBy { it.path }

private fun folder(path: String, tracks: List<Track>): Folder {
    val start = path.length + 1
    val (below, here) = tracks.partition { it.path.indexOf('/', start) >= 0 }
    return Folder(
        path,
        below.groupBy { it.path.substring(0, it.path.indexOf('/', start)) }
            .map { (sub, list) -> folder(sub, list) }
            .sortedWith(byFolderName),
        here.sortedWith(byFileName),
    )
}

/** The storage with the music or, if there are several, a list of them with the phone's own first. */
fun groupFolders(tracks: List<Track>): Folder {
    val storages = tracks.groupBy { storageRoot(it.path) }
        .map { (root, list) -> folder(root, list) }
        .sortedWith(compareBy<Folder> { !it.path.startsWith("/storage/emulated/") }.then(byFolderName))
    return storages.singleOrNull() ?: Folder("", storages, emptyList())
}

/** The folder with this path, or `null` when it has no music (any more). */
fun Folder.find(path: String): Folder? {
    if (path == this.path) return this
    if (this.path.isNotEmpty() && !path.startsWith(this.path + "/")) return null
    return folders.firstNotNullOfOrNull { it.find(path) }
}

/** Folders at any depth with every word of the search in their name. */
fun Folder.search(search: String): List<Folder> {
    val words = fold(search).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return folders.flatMap { f ->
        val name = fold(f.name)
        // A storage is shown under another name.
        val found = f.path != storageRoot(f.path) && words.all { it in name }
        (if (found) listOf(f) else emptyList()) + f.search(search)
    }
}
