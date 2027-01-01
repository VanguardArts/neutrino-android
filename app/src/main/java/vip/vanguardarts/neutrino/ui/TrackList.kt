package vip.vanguardarts.neutrino.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.PlaylistEntry
import vip.vanguardarts.neutrino.core.Track

/** Tracks picked by pressing and holding, by path. */
class Selection(initial: Set<String> = emptySet()) {
    var paths by mutableStateOf(initial)
        private set
    val active get() = paths.isNotEmpty()

    fun toggle(path: String) {
        paths = if (path in paths) paths - path else paths + path
    }

    fun set(all: Collection<String>) {
        paths = all.toSet()
    }

    fun clear() {
        paths = emptySet()
    }
}

@Composable
fun rememberSelection(): Selection = rememberSaveable(
    saver = Saver({ ArrayList(it.paths) }, { Selection(it.toSet()) }),
) { Selection() }

/** The bar on top while tracks are selected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionBar(
    selection: Selection,
    actions: Actions,
    /** Everything that can be selected, in order. */
    entries: List<PlaylistEntry>,
    library: Map<String, Track>,
    extra: @Composable RowScope.(chosen: Set<String>) -> Unit = {},
) {
    BackHandler { selection.clear() }
    val chosen = entries.filter { it.path in selection.paths }
    val tracks = chosen.mapNotNull { library[it.path] }
    TopAppBar(
        title = { Text(stringResource(R.string.selected_count, chosen.size), style = MaterialTheme.typography.titleMedium) },
        navigationIcon = { GlyphButton(R.drawable.ic_close, stringResource(R.string.close), selection::clear) },
        actions = {
            GlyphButton(R.drawable.ic_check, stringResource(R.string.select_all), { selection.set(entries.map { it.path }) })
            GlyphButton(
                R.drawable.ic_queue,
                stringResource(R.string.add_to_queue),
                {
                    actions.player.addToQueue(tracks)
                    selection.clear()
                },
                enabled = tracks.isNotEmpty(),
            )
            GlyphButton(
                R.drawable.ic_plus,
                stringResource(R.string.add_to_playlist),
                {
                    actions.addTo = chosen
                    selection.clear()
                },
            )
            extra(selection.paths)
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    navigationIcon = {
        if (onBack != null) GlyphButton(R.drawable.ic_chevron_left, stringResource(R.string.back), onBack)
    },
    actions = actions,
    colors = TopAppBarDefaults.topAppBarColors(
        containerColor = MaterialTheme.colorScheme.background,
        scrolledContainerColor = MaterialTheme.colorScheme.background,
    ),
)

@Composable
fun trackSubtitle(t: Track): String =
    listOf(t.artist ?: stringResource(R.string.unknown_artist), t.album.orEmpty())
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

/** A library track: tap to play, hold to select, and a menu. */
@Composable
fun LibraryTrack(
    track: Track,
    actions: Actions,
    selection: Selection,
    playing: Boolean,
    modifier: Modifier = Modifier,
    number: Int? = null,
    showCover: Boolean = true,
    subtitle: String = trackSubtitle(track),
    extra: List<MenuAction> = emptyList(),
    trailing: @Composable () -> Unit = {},
    onPlay: () -> Unit,
) {
    val context = trackSubtitle(track)
    TrackRow(
        title = track.title,
        subtitle = subtitle,
        modifier = modifier,
        track = track,
        number = number,
        showCover = showCover,
        playing = playing,
        selected = track.path in selection.paths,
        onClick = { if (selection.active) selection.toggle(track.path) else onPlay() },
        onLongClick = { selection.toggle(track.path) },
        trailing = {
            trailing()
            GlyphButton(
                R.drawable.ic_more,
                stringResource(R.string.more_for, track.title),
                { actions.menu = MenuTarget(track.title, context, listOf(track), single = true, extra = extra) },
                enabled = !selection.active,
            )
        },
    )
}
