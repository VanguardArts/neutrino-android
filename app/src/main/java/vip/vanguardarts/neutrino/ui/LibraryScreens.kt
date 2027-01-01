package vip.vanguardarts.neutrino.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.SortKey
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.TrackGroup
import vip.vanguardarts.neutrino.core.TrackSort
import vip.vanguardarts.neutrino.core.albumKey
import vip.vanguardarts.neutrino.core.artistKey
import vip.vanguardarts.neutrino.core.filterTracks
import vip.vanguardarts.neutrino.core.groupAlbums
import vip.vanguardarts.neutrino.core.groupArtists
import vip.vanguardarts.neutrino.core.sortTracks
import vip.vanguardarts.neutrino.core.toEntry
import vip.vanguardarts.neutrino.data.Library
import vip.vanguardarts.neutrino.neutrino

enum class Tab(val icon: Int, val label: Int) {
    SONGS(R.drawable.ic_music_note, R.string.songs),
    ALBUMS(R.drawable.ic_disc, R.string.albums),
    ARTISTS(R.drawable.ic_artist, R.string.artists),
    FOLDERS(R.drawable.ic_folder, R.string.folders),
    PLAYLISTS(R.drawable.ic_list_music, R.string.playlists),
}

/** Works something out in the background. `null` until it is ready the first time. */
@Composable
fun <T> computed(vararg keys: Any?, block: () -> T): T? {
    val result by produceState<T?>(null, *keys) { value = withContext(Dispatchers.Default) { block() } }
    return result
}

@Composable
fun HomeScreen(tab: Tab, search: String?, onSearch: (String?) -> Unit, actions: Actions) {
    val app = LocalContext.current.neutrino
    val library by app.library.state.collectAsStateWithLifecycle()
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val player by actions.player.state.collectAsStateWithLifecycle()
    val selection = rememberSelection()
    val picked = rememberSelection()
    val folders = if (tab == Tab.FOLDERS) computed(library) { library.folders } else null
    val query = search.orEmpty()
    val songs = computed(library.tracks, settings.sort, query) { sortTracks(filterTracks(library.tracks, query), settings.sort) }

    Column(Modifier.fillMaxSize()) {
        when {
            tab == Tab.SONGS && selection.active ->
                SelectionBar(selection, actions, songs.orEmpty().map { it.toEntry() }, library.byPath)
            tab == Tab.FOLDERS && picked.active ->
                SelectionBar(picked, actions, (if (query.isBlank()) folders?.tracks else folders?.allTracks).orEmpty().map { it.toEntry() }, library.byPath)
            search != null && tab != Tab.PLAYLISTS -> SearchBar(search, onSearch)
            else -> Bar(stringResource(tab.label)) {
                UpdateButton(actions)
                if (tab == Tab.PLAYLISTS) {
                    PlaylistsBarActions(actions)
                } else {
                    GlyphButton(R.drawable.ic_search, stringResource(R.string.search), { onSearch("") })
                    if (tab == Tab.SONGS) {
                        SortMenu(settings.sort) { sort -> app.settings.update { it.copy(sort = sort) } }
                    }
                }
                GlyphButton(R.drawable.ic_settings, stringResource(R.string.settings), { actions.open(SettingsRoute) })
            }
        }
        when {
            tab == Tab.PLAYLISTS -> PlaylistsTab(actions)
            !library.loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            library.tracks.isEmpty() -> EmptyState(
                R.drawable.ic_music_note,
                stringResource(R.string.library_empty),
                stringResource(R.string.library_empty_text),
            )
            tab == Tab.SONGS -> SongsTab(songs ?: return@Column, query, player.current?.path, selection, actions)
            tab == Tab.ALBUMS -> AlbumsTab(library, query, actions)
            tab == Tab.FOLDERS -> FoldersTab(folders ?: return@Column, query, player.current?.path, picked, actions)
            else -> ArtistsTab(library, query, actions)
        }
    }
}

@Composable
private fun SearchBar(search: String, onSearch: (String?) -> Unit) {
    val focus = remember { FocusRequester() }
    BackHandler { onSearch(null) }
    Bar(title = "", onBack = { onSearch(null) }) {
        Box(
            Modifier
                .weight(1f)
                .padding(start = 56.dp),
            Alignment.CenterStart,
        ) {
            if (search.isEmpty()) {
                Text(
                    stringResource(R.string.search_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            BasicTextField(
                search,
                { onSearch(it) },
                Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                singleLine = true,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
        }
        if (search.isNotEmpty()) GlyphButton(R.drawable.ic_close, stringResource(R.string.clear), { onSearch("") })
    }
    LaunchedEffect(Unit) { if (search.isEmpty()) focus.requestFocus() }
}

@Composable
private fun SortMenu(sort: TrackSort, onSort: (TrackSort) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    GlyphButton(R.drawable.ic_sort, stringResource(R.string.sort_by), { open = true })
    DropdownMenu(open, { open = false }) {
        val keys = listOf(
            SortKey.ARTIST to R.string.sort_artist,
            SortKey.TITLE to R.string.sort_title,
            SortKey.ALBUM to R.string.sort_album,
            SortKey.DURATION to R.string.sort_duration,
        )
        @Composable
        fun item(label: Int, chosen: Boolean, new: TrackSort) = DropdownMenuItem(
            text = { Text(stringResource(label)) },
            onClick = {
                onSort(new)
                open = false
            },
            trailingIcon = {
                if (chosen) Glyph(R.drawable.ic_check, Modifier.size(18.dp), MaterialTheme.colorScheme.primary, stringResource(R.string.on))
            },
        )
        keys.forEach { (key, label) -> item(label, sort.key == key, sort.copy(key = key)) }
        HorizontalDivider()
        item(R.string.ascending, !sort.descending, sort.copy(descending = false))
        item(R.string.descending, sort.descending, sort.copy(descending = true))
    }
}

@Composable
fun NothingFound(query: String) = EmptyState(
    R.drawable.ic_search,
    stringResource(R.string.nothing_found),
    stringResource(R.string.nothing_found_text, query.trim()),
)

@Composable
fun PlayButtons(tracks: List<Track>, actions: Actions, modifier: Modifier = Modifier) =
    Row(modifier, Arrangement.spacedBy(12.dp)) {
        Button({ actions.player.play(tracks) }, Modifier.weight(1f), shape = MaterialTheme.shapes.medium) {
            Glyph(R.drawable.ic_play, Modifier.size(16.dp))
            Text(stringResource(R.string.play_all), Modifier.padding(start = 8.dp), maxLines = 1)
        }
        OutlinedButton({ actions.player.playShuffled(tracks) }, Modifier.weight(1f), shape = MaterialTheme.shapes.medium) {
            Glyph(R.drawable.ic_shuffle, Modifier.size(16.dp))
            Text(stringResource(R.string.shuffle_all), Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }

@Composable
private fun SongsTab(songs: List<Track>, query: String, current: String?, selection: Selection, actions: Actions) {
    if (songs.isEmpty()) return NothingFound(query)
    val list = rememberLazyListState()
    LaunchedEffect(list) { actions.toTop.collect { list.scrollToItem(0) } }
    LazyColumn(Modifier.fillMaxSize(), list) {
        item(key = "play") { PlayButtons(songs, actions, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        item(key = "count") { SectionCaption(pluralStringResource(R.plurals.song_count, songs.size, songs.size)) }
        itemsIndexed(songs, { _, t -> t.path }, { _, _ -> "song" }) { i, t ->
            LibraryTrack(t, actions, selection, playing = t.path == current) { actions.player.play(songs, i) }
        }
    }
}

@Composable
private fun albumTarget(group: TrackGroup) =
    MenuTarget(groupTitle(group, true), groupArtist(group), group.tracks, single = false)

@Composable
private fun AlbumsTab(library: Library, query: String, actions: Actions) {
    val albums = computed(library.tracks, query) { groupAlbums(filterTracksByAlbum(library.tracks, query)) } ?: return
    if (albums.isEmpty()) return NothingFound(query)
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) { actions.toTop.collect { grid.scrollToItem(0) } }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp),
        Modifier.fillMaxSize(),
        grid,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(albums, { it.key }) { AlbumTile(it, actions) }
    }
}

/** The whole album for each track found, so that an album is never shown in part. */
private fun filterTracksByAlbum(tracks: List<Track>, query: String): List<Track> {
    if (query.isBlank()) return tracks
    val keys = filterTracks(tracks, query).mapTo(HashSet(), ::albumKey)
    return tracks.filter { albumKey(it) in keys }
}

private fun filterTracksByArtist(tracks: List<Track>, query: String): List<Track> {
    if (query.isBlank()) return tracks
    val keys = filterTracks(tracks, query).mapTo(HashSet(), ::artistKey)
    return tracks.filter { artistKey(it) in keys }
}

@Composable
private fun AlbumTile(group: TrackGroup, actions: Actions, modifier: Modifier = Modifier) {
    val menu = albumTarget(group)
    Column(
        modifier.combinedClickable(
            onLongClickLabel = stringResource(R.string.more),
            onLongClick = { actions.menu = menu },
            onClick = { actions.open(AlbumRoute(group.tracks.first().path)) },
        ),
    ) {
        Cover(
            group.tracks.first(),
            CoverSize.GRID,
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            placeholder = 40.dp,
        )
        Text(
            groupTitle(group, true),
            Modifier.padding(top = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            groupArtist(group),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ArtistsTab(library: Library, query: String, actions: Actions) {
    val artists = computed(library.tracks, query) { groupArtists(filterTracksByArtist(library.tracks, query)) } ?: return
    if (artists.isEmpty()) return NothingFound(query)
    val list = rememberLazyListState()
    LaunchedEffect(list) { actions.toTop.collect { list.scrollToItem(0) } }
    LazyColumn(Modifier.fillMaxSize(), list) {
        items(artists, { it.key }) { group ->
            val title = groupTitle(group, false)
            val subtitle = artistSubtitle(group)
            TrackRow(
                title = title,
                subtitle = subtitle,
                onClick = { actions.open(ArtistRoute(group.tracks.first().path)) },
                onLongClick = { actions.menu = MenuTarget(title, subtitle, group.tracks, single = false) },
                trailing = {
                    GlyphButton(
                        R.drawable.ic_more,
                        stringResource(R.string.more_for, title),
                        { actions.menu = MenuTarget(title, subtitle, group.tracks, single = false) },
                    )
                },
                cover = group.tracks.first(),
            )
        }
    }
}

@Composable
private fun artistSubtitle(group: TrackGroup): String = listOfNotNull(
    group.albumCount.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.album_count, it, it) },
    pluralStringResource(R.plurals.song_count, group.tracks.size, group.tracks.size),
).joinToString(" · ")

@Composable
fun AlbumScreen(route: AlbumRoute, actions: Actions) {
    val library by LocalContext.current.neutrino.library.state.collectAsStateWithLifecycle()
    val player by actions.player.state.collectAsStateWithLifecycle()
    val album = remember(library.tracks, route) {
        library.byPath[route.track]?.let { t ->
            val key = albumKey(t)
            groupAlbums(library.tracks.filter { albumKey(it) == key }).first()
        }
    }
    val selection = rememberSelection()
    Column(Modifier.fillMaxSize()) {
        if (album == null) {
            Bar("", actions.back)
            if (library.loaded) EmptyState(R.drawable.ic_disc, stringResource(R.string.not_on_phone), "")
            return@Column
        }
        if (selection.active) {
            SelectionBar(selection, actions, album.tracks.map { it.toEntry() }, library.byPath)
        } else {
            val menu = albumTarget(album)
            Bar("", actions.back) { GlyphButton(R.drawable.ic_more, stringResource(R.string.more), { actions.menu = menu }) }
        }
        val discs = album.tracks.map { it.discNumber ?: 1 }.distinct().size > 1
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "head") {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    Arrangement.spacedBy(16.dp),
                    Alignment.CenterVertically,
                ) {
                    Cover(album.tracks.first(), CoverSize.GRID, Modifier.size(128.dp), 40.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            groupTitle(album, true),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge,
                        )
                        val link = artistKey(album.tracks.first()).isNotEmpty() && album.artist != null
                        Text(
                            groupArtist(album),
                            if (link) {
                                Modifier.clickable { actions.open(ArtistRoute(album.tracks.first().path)) }
                            } else {
                                Modifier
                            },
                            color = if (link) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val year = album.tracks.firstNotNullOfOrNull { it.year }
                        val count = pluralStringResource(R.plurals.song_count, album.tracks.size, album.tracks.size)
                        Text(
                            listOfNotNull(year?.toString(), count).joinToString(" · "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            item(key = "play") { PlayButtons(album.tracks, actions, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            itemsIndexed(album.tracks, { _, t -> t.path }) { i, t ->
                val disc = t.discNumber ?: 1
                if (discs && (i == 0 || (album.tracks[i - 1].discNumber ?: 1) != disc)) {
                    SectionCaption(stringResource(R.string.disc, disc))
                }
                LibraryTrack(
                    t,
                    actions,
                    selection,
                    playing = t.path == player.current?.path,
                    number = t.trackNumber,
                    showCover = false,
                    subtitle = if (album.artist == null || t.artist != album.artist) t.artist.orEmpty() else "",
                ) { actions.player.play(album.tracks, i) }
            }
        }
    }
}

@Composable
fun ArtistScreen(route: ArtistRoute, actions: Actions) {
    val library by LocalContext.current.neutrino.library.state.collectAsStateWithLifecycle()
    val player by actions.player.state.collectAsStateWithLifecycle()
    val artist = remember(library.tracks, route) {
        library.byPath[route.track]?.let { t ->
            val key = artistKey(t)
            groupArtists(library.tracks.filter { artistKey(it) == key }).first()
        }
    }
    val selection = rememberSelection()
    Column(Modifier.fillMaxSize()) {
        if (artist == null) {
            Bar("", actions.back)
            if (library.loaded) EmptyState(R.drawable.ic_artist, stringResource(R.string.not_on_phone), "")
            return@Column
        }
        val title = groupTitle(artist, false)
        val subtitle = artistSubtitle(artist)
        if (selection.active) {
            SelectionBar(selection, actions, artist.tracks.map { it.toEntry() }, library.byPath)
        } else {
            Bar(title, actions.back) {
                GlyphButton(
                    R.drawable.ic_more,
                    stringResource(R.string.more),
                    { actions.menu = MenuTarget(title, subtitle, artist.tracks, single = false) },
                )
            }
        }
        val albums = remember(artist) { groupAlbums(artist.tracks).filter { it.key.isNotEmpty() } }
        LazyColumn(Modifier.fillMaxSize()) {
            item(key = "play") { PlayButtons(artist.tracks, actions, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            if (albums.isNotEmpty()) item(key = "albums") { SectionCaption(stringResource(R.string.albums)) }
            items(albums, { "album " + it.key }) { group ->
                val year = group.tracks.firstNotNullOfOrNull { it.year }
                val count = pluralStringResource(R.plurals.song_count, group.tracks.size, group.tracks.size)
                val menu = albumTarget(group)
                TrackRow(
                    title = groupTitle(group, true),
                    subtitle = listOfNotNull(year?.toString(), count).joinToString(" · "),
                    cover = group.tracks.first(),
                    onClick = { actions.open(AlbumRoute(group.tracks.first().path)) },
                    onLongClick = { actions.menu = menu },
                    trailing = { GlyphButton(R.drawable.ic_more, stringResource(R.string.more_for, menu.title), { actions.menu = menu }) },
                )
            }
            item(key = "songs") { SectionCaption(stringResource(R.string.songs)) }
            itemsIndexed(artist.tracks, { _, t -> t.path }) { i, t ->
                LibraryTrack(t, actions, selection, playing = t.path == player.current?.path, subtitle = t.album.orEmpty()) {
                    actions.player.play(artist.tracks, i)
                }
            }
        }
    }
}
