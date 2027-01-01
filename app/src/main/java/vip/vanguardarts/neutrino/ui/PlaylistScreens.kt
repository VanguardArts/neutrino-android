package vip.vanguardarts.neutrino.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.decodeText
import vip.vanguardarts.neutrino.core.matchM3u
import vip.vanguardarts.neutrino.core.parseM3u
import vip.vanguardarts.neutrino.core.toEntry
import vip.vanguardarts.neutrino.core.writeM3u
import vip.vanguardarts.neutrino.data.LyricsRepository
import vip.vanguardarts.neutrino.neutrino

private const val MAX_PLAYLIST_BYTES = 10 * 1024 * 1024

/** The name of a picked file. */
private fun ContentResolver.nameOf(uri: Uri): String =
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        .orEmpty()

@Composable
private fun rememberImporter(actions: Actions): () -> Unit {
    val app = LocalContext.current.neutrino
    val resources = LocalResources.current
    val launcher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) {
            // Goes on if the screen is turned or left meanwhile.
            actions.launch {
                val message = withContext(Dispatchers.IO) {
                    try {
                        val name = app.contentResolver.nameOf(uri)
                        if (!name.substringAfterLast('.', "").lowercase().startsWith("m3u")) {
                            return@withContext resources.getString(R.string.import_not_playlist)
                        }
                        val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
                            val all = input.readBytes()
                            if (all.size > MAX_PLAYLIST_BYTES) throw IOException("too large") else all
                        } ?: throw IOException("no data")
                        val wanted = parseM3u(decodeText(bytes))
                        val found = matchM3u(wanted, app.library.awaitLoaded().tracks).filterNotNull()
                        if (found.isEmpty()) return@withContext resources.getString(R.string.import_none)
                        val title = name.substringBeforeLast('.')
                        app.playlists.create(title, found.map { it.toEntry() })
                        if (found.size == wanted.size) {
                            resources.getString(R.string.import_all, title)
                        } else {
                            resources.getString(R.string.import_some, title, found.size, wanted.size)
                        }
                    } catch (e: IOException) {
                        Log.w("Playlists", "import failed", e)
                        resources.getString(R.string.import_failed)
                    } catch (e: SecurityException) {
                        Log.w("Playlists", "import failed", e)
                        resources.getString(R.string.import_failed)
                    }
                }
                actions.say(message)
            }
        }
    }
    // Phones disagree on the type of these files, so any can be picked.
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
fun PlaylistsBarActions(actions: Actions) {
    val app = LocalContext.current.neutrino
    val import = rememberImporter(actions)
    var naming by rememberSaveable { mutableStateOf(false) }
    GlyphButton(R.drawable.ic_import_file, stringResource(R.string.import_m3u), import)
    GlyphButton(R.drawable.ic_plus, stringResource(R.string.new_playlist), { naming = true })
    if (naming) {
        NameDialog(stringResource(R.string.new_playlist), stringResource(R.string.create), onDismiss = { naming = false }) {
            actions.open(PlaylistRoute(app.playlists.create(it)))
        }
    }
}

@Composable
fun PlaylistsTab(actions: Actions) {
    val app = LocalContext.current.neutrino
    val playlists by app.playlists.state.collectAsStateWithLifecycle()
    if (playlists.isEmpty()) {
        var naming by rememberSaveable { mutableStateOf(false) }
        val import = rememberImporter(actions)
        EmptyState(
            R.drawable.ic_list_music,
            stringResource(R.string.playlists_empty),
            stringResource(R.string.playlists_empty_text),
        ) {
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
                Button({ naming = true }, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.new_playlist)) }
                OutlinedButton(import, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.import_m3u)) }
            }
        }
        if (naming) {
            NameDialog(stringResource(R.string.new_playlist), stringResource(R.string.create), onDismiss = { naming = false }) {
                actions.open(PlaylistRoute(app.playlists.create(it)))
            }
        }
        return
    }
    val library by app.library.state.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        items(playlists, { it.id }) { p ->
            val tracks = p.entries.mapNotNull { library.byPath[it.path] }
            val count = pluralStringResource(R.plurals.song_count, p.entries.size, p.entries.size)
            val menu = { actions.menu = MenuTarget(p.name, count, tracks, single = false) }
            TrackRow(
                title = p.name,
                subtitle = count,
                cover = tracks.firstOrNull(),
                onClick = { actions.open(PlaylistRoute(p.id)) },
                onLongClick = menu,
                trailing = { GlyphButton(R.drawable.ic_more, stringResource(R.string.more_for, p.name), menu) },
            )
        }
    }
}

@Composable
fun PlaylistScreen(route: PlaylistRoute, actions: Actions) {
    val app = LocalContext.current.neutrino
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val playlists by app.playlists.state.collectAsStateWithLifecycle()
    val library by app.library.state.collectAsStateWithLifecycle()
    val player by actions.player.state.collectAsStateWithLifecycle()
    val selection = rememberSelection()
    var renaming by rememberSaveable { mutableStateOf(false) }
    val playlist = playlists.firstOrNull { it.id == route.id } ?: return
    val tracks = remember(playlist, library) { playlist.entries.mapNotNull { library.byPath[it.path] } }

    val export = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            scope.launch {
                val done = withContext(Dispatchers.IO) {
                    try {
                        val text = writeM3u(playlist.entries, library.byPath, LyricsRepository.folderOf(uri))
                        app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
                    } catch (e: IOException) {
                        Log.w("Playlists", "export failed", e)
                        false
                    }
                }
                actions.say(resources.getString(if (done) R.string.export_done else R.string.export_failed))
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionBar(selection, actions, playlist.entries, library.byPath) { chosen ->
                GlyphButton(
                    R.drawable.ic_trash,
                    stringResource(R.string.remove_from_playlist),
                    {
                        app.playlists.remove(playlist.id, chosen)
                        selection.clear()
                    },
                )
            }
        } else {
            val count = pluralStringResource(R.plurals.song_count, playlist.entries.size, playlist.entries.size)
            val extra = listOf(
                MenuAction(R.drawable.ic_pencil, stringResource(R.string.rename)) { renaming = true },
                MenuAction(R.drawable.ic_export_file, stringResource(R.string.export_m3u)) {
                    export.launch(playlist.name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_") + ".m3u8")
                },
                MenuAction(R.drawable.ic_trash, stringResource(R.string.delete), destructive = true) {
                    val at = playlists.indexOf(playlist)
                    actions.back()
                    app.playlists.delete(playlist.id)
                    actions.say(resources.getString(R.string.playlist_deleted, playlist.name), resources.getString(R.string.undo)) {
                        app.playlists.restore(playlist, at)
                    }
                },
            )
            Bar(playlist.name, actions.back) {
                GlyphButton(
                    R.drawable.ic_more,
                    stringResource(R.string.more),
                    { actions.menu = MenuTarget(playlist.name, count, tracks, single = false, extra = extra) },
                )
            }
        }
        if (playlist.entries.isEmpty()) {
            EmptyState(
                R.drawable.ic_list_music,
                stringResource(R.string.playlist_empty),
                stringResource(R.string.playlist_empty_text),
            )
        } else {
            // Moved here while dragging, and saved when let go.
            var entries by remember(playlist.entries) { mutableStateOf(playlist.entries) }
            val list = rememberLazyListState()
            val reorder = rememberReorderableLazyListState(list) { from, to ->
                val a = entries.indexOfFirst { it.path == from.key }
                val b = entries.indexOfFirst { it.path == to.key }
                if (a >= 0 && b >= 0) entries = entries.toMutableList().apply { add(b, removeAt(a)) }
            }
            LazyColumn(Modifier.fillMaxSize(), list) {
                item(key = 0) {
                    if (tracks.isNotEmpty()) PlayButtons(tracks, actions, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                itemsIndexed(entries, { _, e -> e.path }) { i, entry ->
                    ReorderableItem(reorder, entry.path) {
                        val track = library.byPath[entry.path]
                        val remove = { app.playlists.remove(playlist.id, setOf(entry.path)) }
                        val moves = moveActions(i, entries.size) { to ->
                            app.playlists.setEntries(playlist.id, entries.toMutableList().apply { add(to, removeAt(i)) })
                        }
                        val handle: @Composable () -> Unit = {
                            if (!selection.active) {
                                DragHandle(
                                    Modifier.draggableHandle(
                                        onDragStopped = { app.playlists.setEntries(playlist.id, entries) },
                                    ),
                                )
                            }
                        }
                        val row = Modifier.semantics { customActions = moves }
                        if (track != null) {
                            LibraryTrack(
                                track,
                                actions,
                                selection,
                                playing = track.path == player.current?.path,
                                modifier = row,
                                extra = listOf(
                                    MenuAction(R.drawable.ic_trash, stringResource(R.string.remove_from_playlist), run = remove),
                                ),
                                trailing = handle,
                            ) { actions.player.play(tracks, tracks.indexOf(track)) }
                        } else {
                            TrackRow(
                                title = entry.title,
                                subtitle = stringResource(R.string.not_on_phone),
                                modifier = row,
                                available = false,
                                selected = entry.path in selection.paths,
                                onClick = { if (selection.active) selection.toggle(entry.path) },
                                onLongClick = { selection.toggle(entry.path) },
                                trailing = {
                                    handle()
                                    GlyphButton(R.drawable.ic_close, stringResource(R.string.remove_from_playlist), remove)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    if (renaming) {
        NameDialog(
            stringResource(R.string.rename_playlist),
            stringResource(R.string.rename),
            playlist.name,
            onDismiss = { renaming = false },
        ) { app.playlists.rename(playlist.id, it) }
    }
}

@Composable
fun DragHandle(modifier: Modifier) = Glyph(
    R.drawable.ic_drag,
    modifier
        // Holding the handle still must not select the row.
        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
        .size(44.dp)
        .padding(12.dp),
    MaterialTheme.colorScheme.onSurfaceVariant,
    stringResource(R.string.reorder),
)

/** Moving a row for those who cannot drag it. */
@Composable
fun moveActions(at: Int, count: Int, move: (Int) -> Unit): List<CustomAccessibilityAction> {
    val up = stringResource(R.string.move_up)
    val down = stringResource(R.string.move_down)
    return buildList {
        if (at > 0) add(CustomAccessibilityAction(up) { move(at - 1); true })
        if (at < count - 1) add(CustomAccessibilityAction(down) { move(at + 1); true })
    }
}
