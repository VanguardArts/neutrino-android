package vip.vanguardarts.neutrino.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.data.LibraryRepository
import vip.vanguardarts.neutrino.data.find
import vip.vanguardarts.neutrino.data.nameOf
import vip.vanguardarts.neutrino.data.readOpenedFile
import vip.vanguardarts.neutrino.neutrino

@Serializable data object HomeRoute
@Serializable data object NowPlayingRoute
@Serializable data object QueueRoute
@Serializable data object EqualizerRoute
@Serializable data object SettingsRoute

/** The album or artist that the track with this path belongs to. */
@Serializable data class AlbumRoute(val track: String)
@Serializable data class ArtistRoute(val track: String)
@Serializable data class FolderRoute(val path: String)
@Serializable data class PlaylistRoute(val id: String)
@Serializable data class AutoListRoute(val list: AutoList)

@Composable
fun Root(player: PlayerViewModel) {
    val library = LocalContext.current.neutrino.library
    var allowed by remember { mutableStateOf(library.hasPermission()) }
    LifecycleResumeEffect(Unit) {
        allowed = library.hasPermission()
        library.refresh()
        onPauseOrDispose {}
    }
    if (allowed) {
        Main(player)
    } else {
        PermissionScreen {
            allowed = library.hasPermission()
            library.refresh()
        }
    }
}

@Composable
private fun PermissionScreen(onResult: () -> Unit) {
    val activity = LocalActivity.current
    var declined by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        // Android stops asking after the second time.
        declined = !granted && activity?.shouldShowRequestPermissionRationale(LibraryRepository.PERMISSION) == false
        onResult()
    }
    Scaffold { padding ->
        EmptyState(
            R.drawable.ic_logo,
            stringResource(R.string.permission_title),
            stringResource(if (declined) R.string.permission_denied else R.string.permission_text),
            Modifier.padding(padding),
        ) {
            Button(
                {
                    if (declined) {
                        activity?.startActivity(
                            Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
                        )
                    } else {
                        request.launch(LibraryRepository.PERMISSION)
                    }
                },
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(stringResource(if (declined) R.string.permission_settings else R.string.permission_allow))
            }
        }
    }
}

@Composable
private fun Main(player: PlayerViewModel) {
    val app = LocalContext.current.neutrino
    val resources = LocalResources.current
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Tab.SONGS) }
    var search by rememberSaveable { mutableStateOf<String?>(null) }
    val actions = remember(nav, player) {
        Actions(
            player = player,
            open = { route ->
                // From the player, an album opens in the library, not on top of the player.
                val full = route is AlbumRoute || route is ArtistRoute || route is FolderRoute
                val top = nav.currentBackStackEntry?.takeIf { it.destination.hasRoute<FolderRoute>() }
                // A folder opens on top of the one above it, but is never open twice.
                val open = route is FolderRoute &&
                    (top?.toRoute<FolderRoute>() == route || nav.popBackStack(route, inclusive = false))
                if (!open) {
                    nav.navigate(route) {
                        launchSingleTop = route !is FolderRoute
                        if (full) popUpTo<NowPlayingRoute> { inclusive = true }
                    }
                }
            },
            back = { nav.popBackStack() },
            home = {
                tab = it
                search = null
                nav.popBackStack(HomeRoute, inclusive = false)
            },
            snackbar = snackbar,
            scope = scope,
        )
    }
    val state by player.state.collectAsStateWithLifecycle()
    val at = nav.currentBackStackEntryAsState().value?.destination
    val inLibrary = at != null && (
        at.hasRoute<HomeRoute>() || at.hasRoute<AlbumRoute>() || at.hasRoute<ArtistRoute>() ||
            at.hasRoute<FolderRoute>() || at.hasRoute<PlaylistRoute>() || at.hasRoute<AutoListRoute>()
        )

    LaunchedEffect(Unit) {
        app.events.unplayable.collect { actions.say(resources.getString(R.string.cannot_play, it)) }
    }

    LaunchedEffect(Unit) {
        app.toOpen.filterNotNull().collect { uri ->
            app.toOpen.value = null
            val name = withContext(Dispatchers.IO) { app.contentResolver.nameOf(uri) }
            if (isPlaylistFile(name)) {
                actions.home(Tab.PLAYLISTS)
                actions.say(importPlaylist(app, resources, uri))
            } else {
                val track = withContext(Dispatchers.IO) {
                    app.library.awaitLoaded().find(app, uri) ?: readOpenedFile(app, uri)
                }
                player.play(listOf(track))
                actions.open(NowPlayingRoute)
            }
        }
    }

    Scaffold(
        bottomBar = {
            if (inLibrary) {
                Column {
                    MiniPlayer(state, actions) { actions.open(NowPlayingRoute) }
                    HorizontalDivider()
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = {
                                    val stay = tab == t && !nav.popBackStack(HomeRoute, inclusive = false)
                                    if (stay) actions.toTop.tryEmit(Unit)
                                    if (tab != t) nav.popBackStack(HomeRoute, inclusive = false)
                                    tab = t
                                },
                                icon = { Glyph(t.icon, Modifier.size(22.dp)) },
                                label = { Text(stringResource(t.label), maxLines = 1) },
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            NavHost(
                nav,
                HomeRoute,
                enterTransition = { fadeIn(tween(150)) },
                exitTransition = { fadeOut(tween(100)) },
            ) {
                composable<HomeRoute> { HomeScreen(tab, search, { search = it }, actions) }
                composable<AlbumRoute> { AlbumScreen(it.toRoute(), actions) }
                composable<ArtistRoute> { ArtistScreen(it.toRoute(), actions) }
                composable<FolderRoute> { FolderScreen(it.toRoute(), actions) }
                composable<PlaylistRoute> { PlaylistScreen(it.toRoute(), actions) }
                composable<AutoListRoute> { AutoListScreen(it.toRoute(), actions) }
                composable<NowPlayingRoute>(
                    enterTransition = { slideInVertically(tween(220)) { it / 3 } + fadeIn(tween(150)) },
                    popExitTransition = { slideOutVertically(tween(200)) { it / 3 } + fadeOut(tween(150)) },
                ) { NowPlayingScreen(actions) }
                composable<QueueRoute> { QueueScreen(actions) }
                composable<EqualizerRoute> { EqualizerScreen(actions) }
                composable<SettingsRoute> { SettingsScreen(actions) }
            }
        }
    }
    ActionSheets(actions)
    UpdateHost(actions)
}
