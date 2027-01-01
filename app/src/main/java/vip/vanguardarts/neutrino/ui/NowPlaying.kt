package vip.vanguardarts.neutrino.ui

import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.Lyrics
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.formatTime
import vip.vanguardarts.neutrino.core.toEntry
import vip.vanguardarts.neutrino.data.LyricsRepository
import vip.vanguardarts.neutrino.neutrino
import vip.vanguardarts.neutrino.playback.Sleep

/** The position in the track, looked up while it is on screen. */
@Composable
private fun rememberPosition(player: PlayerViewModel, state: PlayerState): Long {
    val owner = LocalLifecycleOwner.current
    var position by remember { mutableLongStateOf(player.positionMs) }
    LaunchedEffect(state, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                position = player.positionMs
                delay(200)
            } while (state.playing)
            // A seek while paused takes a moment to be known.
            while (true) {
                position = player.positionMs
                delay(500)
            }
        }
    }
    return position
}

@Composable
fun MiniPlayer(state: PlayerState, actions: Actions, onOpen: () -> Unit) {
    val entry = state.current ?: return
    val library by LocalContext.current.neutrino.library.state.collectAsStateWithLifecycle()
    val position = rememberPosition(actions.player, state)
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
        LinearProgressIndicator(
            progress = { if (state.durationMs > 0) position.toFloat() / state.durationMs else 0f },
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.open_now_playing), onClick = onOpen)
                .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy < -12) onOpen() } }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Cover(library.byPath[entry.path], CoverSize.ROW, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    entry.artist ?: stringResource(R.string.unknown_artist),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            GlyphButton(
                if (state.playing) R.drawable.ic_pause else R.drawable.ic_play,
                stringResource(if (state.playing) R.string.pause else R.string.play),
                actions.player::togglePlay,
            )
            GlyphButton(R.drawable.ic_skip_forward, stringResource(R.string.next), actions.player::next)
        }
    }
}

@Composable
fun NowPlayingScreen(actions: Actions) {
    val app = LocalContext.current.neutrino
    val state by actions.player.state.collectAsStateWithLifecycle()
    val library by app.library.state.collectAsStateWithLifecycle()
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val entry = state.current
    val track = entry?.let { library.byPath[it.path] }
    val position = rememberPosition(actions.player, state)

    Column(
        Modifier
            .fillMaxSize()
            .pointerInput(showLyrics) {
                if (!showLyrics) detectVerticalDragGestures { _, dy -> if (dy > 24) actions.back() }
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(R.drawable.ic_chevron_down, stringResource(R.string.close), actions.back)
            Text(
                stringResource(R.string.now_playing).uppercase(),
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                style = Caption,
            )
            val subtitle = track?.let { trackSubtitle(it) }.orEmpty()
            GlyphButton(
                R.drawable.ic_more,
                stringResource(R.string.more),
                { track?.let { actions.menu = MenuTarget(it.title, subtitle, listOf(it), single = true) } },
                enabled = track != null,
            )
        }
        if (entry == null) {
            EmptyState(R.drawable.ic_music_note, stringResource(R.string.queue_empty), stringResource(R.string.queue_empty_text))
            return@Column
        }
        val top: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier, Alignment.Center) {
                if (showLyrics) {
                    LyricsPane(entry.path, position, actions)
                } else {
                    Cover(
                        track,
                        CoverSize.FULL,
                        Modifier
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                            .aspectRatio(1f),
                        placeholder = 72.dp,
                    )
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Controls(entry, track, state, position, showLyrics, { showLyrics = !showLyrics }, actions, modifier)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    top(Modifier.weight(1f).fillMaxHeight())
                    controls(Modifier.weight(1f))
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    top(Modifier.weight(1f).fillMaxWidth())
                    controls(Modifier.widthIn(max = 560.dp))
                }
            }
        }
    }
}

@Composable
private fun Controls(
    entry: QueueEntry,
    track: Track?,
    state: PlayerState,
    position: Long,
    showLyrics: Boolean,
    onLyrics: () -> Unit,
    actions: Actions,
    modifier: Modifier,
) = Column(modifier.padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                entry.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                entry.artist ?: stringResource(R.string.unknown_artist),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            track?.album?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (track != null) FavoriteButton(track)
    }
    val resources = LocalResources.current
    SeekBar(entry.id, position, state.durationMs, actions.player::seekTo)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        val on = stringResource(R.string.on)
        val off = stringResource(R.string.off)
        GlyphButton(
            R.drawable.ic_shuffle,
            stringResource(R.string.shuffle),
            {
                actions.player.toggleShuffle()
                val others = state.queue.size - 1
                actions.say(
                    when {
                        state.shuffle -> resources.getString(R.string.shuffle_off)
                        others > 0 -> resources.getQuantityString(R.plurals.shuffle_on, others, others)
                        else -> resources.getString(R.string.shuffle_alone)
                    },
                )
            },
            Modifier.semantics { stateDescription = if (state.shuffle) on else off },
            active = state.shuffle,
        )
        GlyphButton(R.drawable.ic_skip_back, stringResource(R.string.previous), actions.player::previous, Modifier.size(56.dp))
        FilledIconButton(actions.player::togglePlay, Modifier.size(68.dp), shape = CircleShape) {
            Glyph(
                if (state.playing) R.drawable.ic_pause else R.drawable.ic_play,
                Modifier.size(30.dp),
                label = stringResource(if (state.playing) R.string.pause else R.string.play),
            )
        }
        GlyphButton(R.drawable.ic_skip_forward, stringResource(R.string.next), actions.player::next, Modifier.size(56.dp))
        val repeat = stringResource(
            when (state.repeat) {
                Player.REPEAT_MODE_ONE -> R.string.repeat_one
                Player.REPEAT_MODE_ALL -> R.string.repeat_all
                else -> R.string.off
            },
        )
        GlyphButton(
            if (state.repeat == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            stringResource(R.string.repeat),
            actions.player::cycleRepeat,
            Modifier.semantics { stateDescription = repeat },
            active = state.repeat != Player.REPEAT_MODE_OFF,
        )
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        GlyphButton(R.drawable.ic_lyrics, stringResource(R.string.lyrics), onLyrics, active = showLyrics)
        GlyphButton(R.drawable.ic_equalizer, stringResource(R.string.equalizer), { actions.open(EqualizerRoute) })
        SleepButton(actions)
        GlyphButton(R.drawable.ic_queue, stringResource(R.string.queue), { actions.open(QueueRoute) })
    }
}

@Composable
private fun FavoriteButton(track: Track) {
    val repository = LocalContext.current.neutrino.playlists
    val playlists by repository.state.collectAsStateWithLifecycle()
    val favorite = isFavorite(playlists, track.path)
    GlyphButton(
        if (favorite) R.drawable.ic_heart_filled else R.drawable.ic_heart,
        stringResource(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
        { repository.setFavorite(track.toEntry(), !favorite) },
        active = favorite,
    )
}

@Composable
private fun SleepButton(actions: Actions) {
    val sleep by LocalContext.current.neutrino.sleepTimer.state.collectAsStateWithLifecycle()
    val until = sleep as? Sleep.Until
    val label = stringResource(R.string.sleep_timer)
    if (until == null) {
        GlyphButton(R.drawable.ic_moon, label, { actions.sleepMenu = true }, active = sleep == Sleep.EndOfTrack)
        return
    }
    val minutes by produceState(1L, until) {
        while (true) {
            value = ((until.at - SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(1)
            delay(1000)
        }
    }
    Box(
        Modifier
            .size(48.dp)
            .clickable(onClickLabel = label) { actions.sleepMenu = true },
        Alignment.Center,
    ) {
        Text("${minutes}m", color = MaterialTheme.colorScheme.primary, style = Digits)
    }
}

@Composable
private fun SeekBar(id: String, position: Long, duration: Long, onSeek: (Long) -> Unit) {
    // Where the finger is, until the player has caught up.
    var held by remember(id) { mutableFloatStateOf(-1f) }
    var released by remember(id) { mutableStateOf(false) }
    LaunchedEffect(position, released) { if (released) { delay(300); held = -1f; released = false } }
    val shown = if (held >= 0) (held * duration).toLong() else position
    val label = stringResource(R.string.seek)
    val spoken = "${formatTime(shown)} / ${formatTime(duration)}"
    Column {
        ThinSlider(
            if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f,
            {
                held = it
                released = false
            },
            Modifier.semantics {
                contentDescription = label
                stateDescription = spoken
            },
            enabled = duration > 0,
            onDone = {
                if (held >= 0) onSeek((held * duration).toLong())
                released = true
            },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(formatTime(shown), color = MaterialTheme.colorScheme.onSurfaceVariant, style = Digits)
            Text(formatTime(duration), color = MaterialTheme.colorScheme.onSurfaceVariant, style = Digits)
        }
    }
}

/** Asks for a folder with `.lrc` files, and keeps access to it. */
@Composable
fun rememberFolderPicker(actions: Actions): () -> Unit {
    val app = LocalContext.current.neutrino
    val resources = LocalResources.current
    val launcher = rememberLauncherForActivityResult(OpenDocumentTree()) { tree ->
        if (tree == null) return@rememberLauncherForActivityResult
        if (!LyricsRepository.isOnPhone(tree)) {
            actions.say(resources.getString(R.string.folder_not_supported))
            return@rememberLauncherForActivityResult
        }
        app.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.settings.update { it.copy(lyricsFolders = (it.lyricsFolders + tree.toString()).distinct()) }
    }
    return { launcher.launch(LyricsRepository.musicFolder) }
}

@Composable
private fun LyricsPane(path: String, position: Long, actions: Actions) {
    val app = LocalContext.current.neutrino
    val embedded by app.lyrics.embedded.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val inTags = embedded?.takeIf { it.first == path }
    val loaded by produceState<Pair<String, Lyrics?>?>(null, path, inTags, settings.lyricsFolders) {
        value = path to app.lyrics.load(path, inTags?.second)
    }
    val (_, lyrics) = loaded?.takeIf { it.first == path } ?: return
    if (lyrics == null) {
        // The tags are still being read.
        if (inTags == null) return
        val pick = rememberFolderPicker(actions)
        EmptyState(R.drawable.ic_lyrics, stringResource(R.string.no_lyrics), stringResource(R.string.no_lyrics_text)) {
            if (settings.lyricsFolders.isEmpty()) {
                OutlinedButton(pick, shape = MaterialTheme.shapes.medium) { Text(stringResource(R.string.choose_folder)) }
            }
        }
        return
    }
    val list = rememberLazyListState()
    val current = lyrics.lineAt(position + 100)
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var scrolledAt by remember(path) { mutableLongStateOf(0) }
    LaunchedEffect(dragged) { if (dragged) scrolledAt = SystemClock.elapsedRealtime() }
    LaunchedEffect(current, lyrics) {
        // After scrolling by hand, the song is followed again a little later.
        if (current < 0 || SystemClock.elapsedRealtime() - scrolledAt < 5000) return@LaunchedEffect
        val height = list.layoutInfo.viewportEndOffset - list.layoutInfo.viewportStartOffset
        list.animateScrollToItem(current, -height * 2 / 5)
    }
    LazyColumn(Modifier.fillMaxSize(), list, horizontalAlignment = Alignment.CenterHorizontally) {
        itemsIndexed(lyrics.lines) { i, line ->
            val now = i == current
            val time = line.timeMs
            Text(
                line.text.ifEmpty { if (time != null) "♪" else "" },
                Modifier
                    .fillMaxWidth()
                    .then(
                        if (time == null) Modifier else Modifier.clickable {
                            scrolledAt = 0
                            actions.player.seekTo(time)
                        },
                    )
                    .heightIn(min = 24.dp)
                    .padding(horizontal = 24.dp, vertical = if (time == null) 2.dp else 8.dp),
                color = when {
                    now -> MaterialTheme.colorScheme.primary
                    time == null -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = if (now) FontWeight.SemiBold else null,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
            )
        }
    }
}

@Composable
fun QueueScreen(actions: Actions) {
    val state by actions.player.state.collectAsStateWithLifecycle()
    val library by LocalContext.current.neutrino.library.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.queue), actions.back) {
            GlyphButton(
                R.drawable.ic_trash,
                stringResource(R.string.queue_clear),
                actions.player::clearUpcoming,
                enabled = state.index < state.queue.size - 1,
            )
        }
        if (state.queue.isEmpty()) {
            EmptyState(R.drawable.ic_queue, stringResource(R.string.queue_empty), stringResource(R.string.queue_empty_text))
            return@Column
        }
        var entries by remember(state.queue) { mutableStateOf(state.queue) }
        val list = rememberLazyListState((state.index - 1).coerceAtLeast(0))
        val reorder = rememberReorderableLazyListState(list) { from, to ->
            val a = entries.indexOfFirst { it.id == from.key }
            val b = entries.indexOfFirst { it.id == to.key }
            if (a >= 0 && b >= 0) entries = entries.toMutableList().apply { add(b, removeAt(a)) }
        }
        LazyColumn(Modifier.fillMaxSize(), list) {
            itemsIndexed(entries, { _, e -> e.id }) { i, entry ->
                ReorderableItem(reorder, entry.id) {
                    val moves = moveActions(i, entries.size) { actions.player.move(entry.id, it) }
                    TrackRow(
                        title = entry.title,
                        subtitle = entry.artist ?: stringResource(R.string.unknown_artist),
                        modifier = Modifier.semantics { customActions = moves },
                        track = library.byPath[entry.path],
                        playing = entry.id == state.current?.id,
                        onClick = { actions.player.jumpTo(entry.id) },
                        trailing = {
                            DragHandle(
                                Modifier.draggableHandle(
                                    onDragStopped = {
                                        actions.player.move(entry.id, entries.indexOfFirst { it.id == entry.id })
                                    },
                                ),
                            )
                            GlyphButton(
                                R.drawable.ic_close,
                                stringResource(R.string.remove_from_queue),
                                { actions.player.removeFromQueue(entry.id) },
                            )
                        },
                    )
                }
            }
        }
    }
}
