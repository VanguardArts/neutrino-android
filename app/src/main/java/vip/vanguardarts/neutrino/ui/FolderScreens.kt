package vip.vanguardarts.neutrino.ui

import android.os.storage.StorageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.Folder
import vip.vanguardarts.neutrino.core.filterTracks
import vip.vanguardarts.neutrino.core.find
import vip.vanguardarts.neutrino.core.search
import vip.vanguardarts.neutrino.core.storageRoot
import vip.vanguardarts.neutrino.core.toEntry
import vip.vanguardarts.neutrino.neutrino
import java.io.File

/** The folder's name; for a storage, what Android calls it, such as "SD card". */
@Composable
private fun folderName(path: String): String {
    val context = LocalContext.current
    return remember(path) {
        val storage = if (path == storageRoot(path)) {
            context.getSystemService(StorageManager::class.java)?.getStorageVolume(File(path))?.getDescription(context)
        } else {
            null
        }
        storage ?: path.substringAfterLast('/')
    }
}

/** Where something is, such as "Music › Jazz", without the storage. */
private fun place(path: String): String =
    path.substringBeforeLast('/').removePrefix(storageRoot(path)).trim('/').replace("/", " › ")

@Composable
private fun folderSubtitle(folder: Folder): String = listOfNotNull(
    folder.folders.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.folder_count, it, it) },
    pluralStringResource(R.plurals.song_count, folder.allTracks.size, folder.allTracks.size),
).joinToString(" · ")

@Composable
private fun FolderRow(folder: Folder, actions: Actions, subtitle: String = folderSubtitle(folder)) {
    val name = folderName(folder.path)
    val menu = MenuTarget(name, folderSubtitle(folder), folder.allTracks, single = false)
    TrackRow(
        title = name,
        subtitle = subtitle,
        icon = R.drawable.ic_folder,
        onClick = { actions.open(FolderRoute(folder.path)) },
        onLongClick = { actions.menu = menu },
        trailing = { GlyphButton(R.drawable.ic_more, stringResource(R.string.more_for, name), { actions.menu = menu }) },
    )
}

private fun LazyListScope.folderContents(folder: Folder, current: String?, selection: Selection, actions: Actions) {
    item(key = "play") { PlayButtons(folder.allTracks, actions, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
    items(folder.folders, { it.path }, { "folder" }) { FolderRow(it, actions) }
    itemsIndexed(folder.tracks, { _, t -> t.path }, { _, _ -> "song" }) { i, t ->
        // The file name, because that is what the order goes by.
        LibraryTrack(t, actions, selection, playing = t.path == current, subtitle = t.fileName) {
            actions.player.play(folder.tracks, i)
        }
    }
}

@Composable
fun FoldersTab(root: Folder, query: String, current: String?, selection: Selection, actions: Actions) {
    val list = rememberLazyListState()
    LaunchedEffect(list) { actions.toTop.collect { list.scrollToItem(0) } }
    if (query.isBlank()) {
        LazyColumn(Modifier.fillMaxSize(), list) { folderContents(root, current, selection, actions) }
        return
    }
    val found = computed(root, query) { root.search(query) to filterTracks(root.allTracks, query) } ?: return
    val (folders, songs) = found
    if (folders.isEmpty() && songs.isEmpty()) return NothingFound(query)
    LazyColumn(Modifier.fillMaxSize(), list) {
        if (folders.isNotEmpty()) item(key = "folders") { SectionCaption(stringResource(R.string.folders)) }
        items(folders, { it.path }, { "folder" }) { f ->
            FolderRow(f, actions, place(f.path).ifEmpty { folderName(storageRoot(f.path)) })
        }
        if (songs.isNotEmpty()) item(key = "songs") { SectionCaption(stringResource(R.string.songs)) }
        itemsIndexed(songs, { _, t -> t.path }, { _, _ -> "song" }) { i, t ->
            LibraryTrack(
                t,
                actions,
                selection,
                playing = t.path == current,
                subtitle = place(t.path).ifEmpty { folderName(storageRoot(t.path)) },
            ) { actions.player.play(songs, i) }
        }
    }
}

/** The folders above, each of which can be opened. */
@Composable
private fun Crumbs(path: String, tab: Folder?, actions: Actions) {
    val root = storageRoot(path)
    val above = generateSequence(path) { it.substringBeforeLast('/') }
        .takeWhile { it.length >= root.length }.toList().reversed().dropLast(1)
    if (above.isEmpty()) return
    val scroll = rememberScrollState()
    // The nearest folders matter most.
    LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(horizontal = 8.dp),
    ) {
        above.forEach { folder ->
            Text(
                folderName(folder) + "  ›",
                Modifier
                    .clickable {
                        // The only storage is what the tab itself shows.
                        if (folder == tab?.path) actions.home(Tab.FOLDERS) else actions.open(FolderRoute(folder))
                    }
                    .heightIn(min = 48.dp)
                    .wrapContentHeight()
                    .padding(horizontal = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun FolderScreen(route: FolderRoute, actions: Actions) {
    val library by LocalContext.current.neutrino.library.state.collectAsStateWithLifecycle()
    val player by actions.player.state.collectAsStateWithLifecycle()
    val root = computed(library) { library.folders }
    val folder = remember(root, route) { root?.find(route.path) }
    val selection = rememberSelection()
    val name = folderName(route.path)
    Column(Modifier.fillMaxSize()) {
        if (folder == null) {
            Bar(name, actions.back)
            if (library.loaded && root != null) {
                EmptyState(R.drawable.ic_folder, stringResource(R.string.folder_empty), stringResource(R.string.folder_empty_text))
            }
            return@Column
        }
        if (selection.active) {
            SelectionBar(selection, actions, folder.tracks.map { it.toEntry() }, library.byPath)
        } else {
            val menu = MenuTarget(name, folderSubtitle(folder), folder.allTracks, single = false)
            Bar(name, actions.back) { GlyphButton(R.drawable.ic_more, stringResource(R.string.more), { actions.menu = menu }) }
        }
        Crumbs(route.path, root, actions)
        LazyColumn(Modifier.fillMaxSize()) { folderContents(folder, player.current?.path, selection, actions) }
    }
}
