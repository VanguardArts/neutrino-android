package vip.vanguardarts.neutrino.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.FAVORITES
import vip.vanguardarts.neutrino.core.Playlist
import vip.vanguardarts.neutrino.core.PlaylistEntry
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.albumKey
import vip.vanguardarts.neutrino.core.artistKey
import vip.vanguardarts.neutrino.core.toEntry
import vip.vanguardarts.neutrino.neutrino

/** An extra line in a menu. */
data class MenuAction(val icon: Int, val label: String, val destructive: Boolean = false, val run: () -> Unit)

/** What a menu is about: one track, or the tracks of an album, artist or playlist. */
data class MenuTarget(
    val title: String,
    val subtitle: String,
    val tracks: List<Track>,
    val single: Boolean,
    val extra: List<MenuAction> = emptyList(),
)

/** What any screen can ask for. */
class Actions(
    val player: PlayerViewModel,
    val open: (Any) -> Unit,
    val back: () -> Unit,
    val home: (Tab) -> Unit,
    val snackbar: SnackbarHostState,
    private val scope: CoroutineScope,
) {
    var menu by mutableStateOf<MenuTarget?>(null)
    var addTo by mutableStateOf<List<PlaylistEntry>?>(null)
    var sleepMenu by mutableStateOf(false)
    var updateDialog by mutableStateOf(false)

    /** Sent when the tab that is already open is tapped. */
    val toTop = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun launch(block: suspend CoroutineScope.() -> Unit) {
        scope.launch(block = block)
    }

    fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val length = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long
            if (snackbar.showSnackbar(text, action, duration = length) == SnackbarResult.ActionPerformed) onAction()
        }
    }
}

@Composable
fun SheetRow(icon: Int, label: String, color: Color = MaterialTheme.colorScheme.onSurface, trailing: String? = null, onClick: () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .heightIn(min = 52.dp)
        .padding(horizontal = 24.dp, vertical = 8.dp),
    Arrangement.spacedBy(20.dp),
    Alignment.CenterVertically,
) {
    Glyph(icon, Modifier.size(20.dp), color)
    Text(label, Modifier.weight(1f), color, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (trailing != null) Text(trailing, color = MaterialTheme.colorScheme.onSurfaceVariant, style = Digits)
}

fun isFavorite(playlists: List<Playlist>, path: String): Boolean =
    playlists.firstOrNull { it.id == FAVORITES }?.entries.orEmpty().any { it.path == path }

/** The menus and dialogs that open over any screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheets(actions: Actions) {
    actions.menu?.let { target ->
        val close = { actions.menu = null }
        ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp)) {
                    Text(target.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(
                        target.subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                HorizontalDivider()
                @Composable
                fun row(icon: Int, label: String, destructive: Boolean = false, run: () -> Unit) = SheetRow(
                    icon,
                    label,
                    if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                ) {
                    close()
                    run()
                }
                if (target.tracks.isNotEmpty()) {
                    if (!target.single) {
                        row(R.drawable.ic_play, stringResource(R.string.play_all)) { actions.player.play(target.tracks) }
                        row(R.drawable.ic_shuffle, stringResource(R.string.shuffle_all)) { actions.player.playShuffled(target.tracks) }
                    }
                    row(R.drawable.ic_play_next, stringResource(R.string.play_next)) { actions.player.playNext(target.tracks) }
                    row(R.drawable.ic_queue, stringResource(R.string.add_to_queue)) { actions.player.addToQueue(target.tracks) }
                    row(R.drawable.ic_plus, stringResource(R.string.add_to_playlist)) {
                        actions.addTo = target.tracks.map { it.toEntry() }
                    }
                }
                target.tracks.singleOrNull()?.takeIf { target.single }?.let { t ->
                    val playlists = LocalContext.current.neutrino.playlists
                    val all by playlists.state.collectAsStateWithLifecycle()
                    val favorite = isFavorite(all, t.path)
                    row(
                        if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart,
                        stringResource(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                    ) { playlists.setFavorite(t.toEntry(), !favorite) }
                    if (albumKey(t).isNotEmpty()) {
                        row(R.drawable.ic_disc, stringResource(R.string.go_to_album)) { actions.open(AlbumRoute(t.path)) }
                    }
                    if (artistKey(t).isNotEmpty()) {
                        row(R.drawable.ic_artist, stringResource(R.string.go_to_artist)) { actions.open(ArtistRoute(t.path)) }
                    }
                    row(R.drawable.ic_folder, stringResource(R.string.go_to_folder)) {
                        actions.open(FolderRoute(t.path.substringBeforeLast('/')))
                    }
                }
                target.extra.forEach { row(it.icon, it.label, it.destructive, it.run) }
            }
        }
    }
    actions.addTo?.let { AddToPlaylist(actions, it) }
    if (actions.sleepMenu) SleepSheet(actions)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddToPlaylist(actions: Actions, entries: List<PlaylistEntry>) {
    val repository = LocalContext.current.neutrino.playlists
    val playlists by repository.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val close = { actions.addTo = null }
    // With no playlist yet, straight to making one.
    var naming by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(playlists.none { it.id != FAVORITES }) }
    if (naming) {
        NameDialog(stringResource(R.string.new_playlist), stringResource(R.string.create), onDismiss = close) {
            repository.create(it, entries)
            actions.say(resources.getString(R.string.added_to, it.trim()))
        }
        return
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.add_to_playlist),
                Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            HorizontalDivider()
            SheetRow(R.drawable.ic_plus, stringResource(R.string.new_playlist), MaterialTheme.colorScheme.primary) { naming = true }
            playlists.forEach { p ->
                val name = playlistName(p)
                val icon = if (p.id == FAVORITES) R.drawable.ic_heart else R.drawable.ic_list_music
                SheetRow(icon, name, trailing = p.entries.size.toString()) {
                    val added = repository.add(p.id, entries)
                    actions.say(resources.getString(if (added > 0) R.string.added_to else R.string.already_in, name))
                    close()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepSheet(actions: Actions) {
    val timer = LocalContext.current.neutrino.sleepTimer
    val state by timer.state.collectAsStateWithLifecycle()
    val close = { actions.sleepMenu = false }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(
                stringResource(R.string.sleep_timer),
                Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
            HorizontalDivider()
            for (m in listOf(15, 30, 45, 60, 90)) {
                SheetRow(R.drawable.ic_moon, pluralStringResource(R.plurals.minutes, m, m)) {
                    timer.start(m)
                    close()
                }
            }
            SheetRow(R.drawable.ic_music_note, stringResource(R.string.sleep_end_of_track)) {
                timer.endOfTrack()
                close()
            }
            if (state != vip.vanguardarts.neutrino.playback.Sleep.Off) {
                SheetRow(R.drawable.ic_close, stringResource(R.string.sleep_turn_off), MaterialTheme.colorScheme.primary) {
                    timer.cancel()
                    close()
                }
            }
        }
    }
}
