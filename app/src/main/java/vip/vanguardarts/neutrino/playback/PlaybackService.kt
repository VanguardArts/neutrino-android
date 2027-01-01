@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder.UnshuffledShuffleOrder
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vip.vanguardarts.neutrino.MainActivity
import vip.vanguardarts.neutrino.NeutrinoApp
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.FAVORITES
import vip.vanguardarts.neutrino.core.ListenCounter
import vip.vanguardarts.neutrino.core.PlayOrder
import vip.vanguardarts.neutrino.core.Plays
import vip.vanguardarts.neutrino.core.RestoredQueue
import vip.vanguardarts.neutrino.core.SavedPosition
import vip.vanguardarts.neutrino.core.SavedQueue
import vip.vanguardarts.neutrino.core.Spot
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.gainTags
import vip.vanguardarts.neutrino.core.restoreQueue
import vip.vanguardarts.neutrino.core.toEntry
import vip.vanguardarts.neutrino.data.CoverProvider
import vip.vanguardarts.neutrino.data.JsonStore
import vip.vanguardarts.neutrino.data.LibraryRepository
import vip.vanguardarts.neutrino.data.LyricsRepository
import vip.vanguardarts.neutrino.data.contentUri
import vip.vanguardarts.neutrino.data.isOpenedFile
import vip.vanguardarts.neutrino.data.namedTags
import vip.vanguardarts.neutrino.neutrino
import vip.vanguardarts.neutrino.widget.PlayerWidget
import vip.vanguardarts.neutrino.widget.WidgetState

private const val QUEUE_ID = "vip.vanguardarts.neutrino.QUEUE_ID"

/** Tells apart two entries of the queue that are the same track. */
val MediaItem.queueId: String
    get() = mediaMetadata.extras?.getString(QUEUE_ID) ?: mediaId

fun nextRepeatMode(mode: Int): Int = when (mode) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}

private fun Track.toMediaItem(): MediaItem {
    val uri = contentUri()
    return MediaItem.Builder()
        .setMediaId(path)
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setAlbumArtist(albumArtist)
                .setDurationMs(durationMs)
                .setArtworkUri(uri)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setExtras(Bundle().apply { putString(QUEUE_ID, UUID.randomUUID().toString()) })
                .build(),
        )
        .build()
}

/**
 * Plays music, also with the screen off. The player's playlist is always in the
 * order that is heard: shuffling rearranges it (see [PlayOrder]), so "play next"
 * and the queue screen work the same either way.
 */
class PlaybackService : MediaLibraryService() {
    private lateinit var app: NeutrinoApp
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private lateinit var car: CarLibrary
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val equalizer = EqAudioProcessor()

    /** Opened off the main thread, before anything is saved. */
    private var queueStore: JsonStore<SavedQueue>? = null
    private var positionStore: JsonStore<SavedPosition>? = null

    /** With shuffle on: the ids of the queue as it was before. */
    private var original: List<String> = emptyList()

    /** Whether something was asked for, which the saved queue must not replace. */
    private var asked = false

    /** The lists a car has shown, the latest last. */
    private val shown = LinkedHashSet<String>()

    /** Tracks in a row that could not be played. */
    private var failures = 0
    private var ticker: Job? = null

    private val listened = ListenCounter()
    private var listeningTo: String? = null

    /** Whether the queue has a file that another app opened in Neutrino. */
    private var hasOpenedFile = false

    override fun onCreate() {
        super.onCreate()
        app = neutrino
        car = CarLibrary(app)
        player = ExoPlayer.Builder(this, Renderers(this, equalizer))
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    this,
                    DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true, // pause for calls and other players
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.setShuffleOrder(UnshuffledShuffleOrder(0))
        player.addListener(PlayerListener())

        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(open)
            .setBitmapLoader(app.artwork)
            .setMediaButtonPreferences(buttons())
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build()
                .apply { setSmallIcon(R.drawable.ic_logo) },
        )

        scope.launch {
            app.settings.state.collect {
                equalizer.gains = it.eqGains.takeIf { _ -> it.eqEnabled }
                equalizer.replayGain = it.gainMode to it.gainPreamp
            }
        }
        scope.launch { runSleepTimer() }
        scope.launch { app.playlists.state.collect { updateButtons() } }
        scope.launch {
            car.changes.collectLatest {
                delay(1000) // several changes often come together
                shown.toList().forEach { session.notifyChildrenChanged(it, Int.MAX_VALUE, null) }
            }
        }
        scope.launch {
            val saved = loadSaved()
            if (saved != null && player.mediaItemCount == 0 && !asked) {
                val start = adopt(saved)
                player.setMediaItems(start.mediaItems, start.startIndex, start.startPositionMs)
                player.prepare()
            }
        }
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaLibrarySession = session

    override fun onDestroy() {
        savePosition()
        updateWidget(playing = false)
        app.sleepTimer.cancel()
        scope.cancel()
        handler.removeCallbacks(applyShuffle)
        handler.removeCallbacks(nextRound)
        session.release()
        player.release()
        super.onDestroy()
    }

    // The queue

    private fun items(): List<MediaItem> = List(player.mediaItemCount, player::getMediaItemAt)

    /**
     * What a controller asks to play. Only the phone's own music is accepted, and
     * by its path alone, as any app may connect. Neutrino itself may also play a
     * file that it was asked to open.
     */
    private fun resolve(items: List<MediaItem>, controller: ControllerInfo): List<MediaItem> {
        val library = app.library.state.value.byPath
        val own = controller.uid == Process.myUid()
        return items.mapNotNull {
            library[it.mediaId]?.toMediaItem() ?: if (own && isOpenedFile(it.mediaId)) openedFile(it) else null
        }
    }

    private fun openedFile(item: MediaItem): MediaItem = item.buildUpon()
        .setUri(item.mediaId)
        .setMediaMetadata(
            item.mediaMetadata.buildUpon()
                .setExtras(Bundle().apply { putString(QUEUE_ID, UUID.randomUUID().toString()) })
                .build(),
        )
        .build()

    /** Puts the queue in the order of [ids] without disturbing the current track. */
    private fun rearrange(ids: List<String>) {
        val now = player.currentMediaItem?.queueId ?: return
        val byId = items().associateBy { it.queueId }
        val ordered = ids.mapNotNull(byId::get)
        val at = ordered.indexOfFirst { it.queueId == now }
        if (at < 0 || ordered.size != player.mediaItemCount) return
        player.removeMediaItems(player.currentMediaItemIndex + 1, player.mediaItemCount)
        player.removeMediaItems(0, player.currentMediaItemIndex)
        player.addMediaItems(0, ordered.subList(0, at))
        player.addMediaItems(ordered.subList(at + 1, ordered.size))
    }

    private val applyShuffle = Runnable {
        val ids = items().map { it.queueId }
        if (player.shuffleModeEnabled) {
            original = ids
            rearrange(PlayOrder.shuffle(ids, player.currentMediaItemIndex))
        } else {
            rearrange(PlayOrder.unshuffle(ids, player.currentMediaItemIndex, original))
            original = emptyList()
        }
    }

    private val nextRound = Runnable {
        if (player.shuffleModeEnabled) {
            rearrange(PlayOrder.shuffle(items().map { it.queueId }, player.currentMediaItemIndex))
        }
    }

    /** Puts a new queue in the order it will be heard. */
    private fun ordered(items: List<MediaItem>, start: Int, positionMs: Long): MediaItemsWithStartPosition {
        // No need to do so again.
        handler.removeCallbacks(applyShuffle)
        if (!player.shuffleModeEnabled || items.isEmpty()) {
            original = emptyList()
            return MediaItemsWithStartPosition(items, start, positionMs)
        }
        original = items.map { it.queueId }
        val byId = items.associateBy { it.queueId }
        val shuffled = PlayOrder.shuffle(original, start).map(byId::getValue)
        return MediaItemsWithStartPosition(shuffled, 0, positionMs)
    }

    // Cars, and others that show the library

    /**
     * Who may see what music there is: Neutrino itself, the system with Android
     * Auto, and apps that the user lets read the music anyway.
     */
    private fun mayBrowse(controller: ControllerInfo): Boolean {
        if (controller.uid == Process.myUid() || controller.isTrusted) return true
        if (checkPermission(LibraryRepository.PERMISSION, -1, controller.uid) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
        return try {
            val info = packageManager.getApplicationInfo(controller.packageName, 0)
            info.uid == controller.uid && info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun button(icon: Int, name: Int, command: SessionCommand, slot: Int) = CommandButton.Builder(icon)
        .setDisplayName(getString(name))
        .setSessionCommand(command)
        .setSlots(slot, CommandButton.SLOT_OVERFLOW)
        .build()

    /** Shown in the car, and next to previous and next in the notification. */
    private fun buttons(): List<CommandButton> {
        val path = player.currentMediaItem?.mediaId
        val favorite = path != null &&
            app.playlists.state.value.any { p -> p.id == FAVORITES && p.entries.any { it.path == path } }
        return listOfNotNull(
            button(
                if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
                R.string.shuffle,
                SHUFFLE,
                CommandButton.SLOT_BACK_SECONDARY,
            ),
            button(
                if (favorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
                if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites,
                FAVORITE,
                CommandButton.SLOT_FORWARD_SECONDARY,
            ).takeIf { path in app.library.state.value.byPath },
            button(
                when (player.repeatMode) {
                    Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
                    Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
                    else -> CommandButton.ICON_REPEAT_OFF
                },
                R.string.repeat,
                REPEAT,
                CommandButton.SLOT_OVERFLOW,
            ),
        )
    }

    private fun updateButtons() {
        val buttons = buttons()
        if (buttons != session.mediaButtonPreferences) session.setMediaButtonPreferences(buttons)
    }

    private fun toggleFavorite() {
        val track = app.library.state.value.byPath[player.currentMediaItem?.mediaId] ?: return
        val favorite = app.playlists.state.value
            .any { p -> p.id == FAVORITES && p.entries.any { it.path == track.path } }
        app.playlists.setFavorite(track.toEntry(), !favorite)
    }

    /** Something picked from the lists in the car, or asked for by voice. */
    private suspend fun find(item: MediaItem): MediaItemsWithStartPosition? {
        val words = item.requestMetadata.searchQuery
        val found = when {
            words == null -> car.select(item.mediaId)
            words.isNotBlank() -> car.spoken(words)
            // "Play music": whatever was on.
            player.mediaItemCount > 0 ->
                return MediaItemsWithStartPosition(items(), player.currentMediaItemIndex, player.currentPosition)
            else -> withTimeoutOrNull(8_000) { loadSaved() }?.let { return adopt(it) } ?: car.everything()
        } ?: return null
        if (found.shuffle) player.shuffleModeEnabled = true
        return ordered(found.tracks.map { it.toMediaItem() }, found.start ?: C.INDEX_UNSET, 0)
    }

    private fun <T> answer(make: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        scope.launch {
            try {
                result.set(make())
            } catch (e: CancellationException) {
                result.cancel(false)
                throw e
            } catch (e: NoSuchElementException) {
                result.setException(e)
            }
        }
        return result
    }

    private fun page(items: List<MediaItem>, page: Int, size: Int): List<MediaItem> {
        val from = page.toLong() * size
        return if (from >= items.size) emptyList() else items.drop(from.toInt()).take(size)
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: ControllerInfo): ConnectionResult {
            if (!mayBrowse(controller)) {
                return ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailableSessionCommands(ConnectionResult.DEFAULT_UNTRUSTED_SESSION_COMMANDS)
                    .build()
            }
            if (controller.uid != Process.myUid()) CoverProvider.allow(this@PlaybackService, controller.packageName)
            val commands = ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SHUFFLE).add(REPEAT).add(FAVORITE).build()
            return ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .setAvailablePlayerCommands(ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand) {
                SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                REPEAT -> player.repeatMode = nextRepeatMode(player.repeatMode)
                FAVORITE -> toggleFavorite()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            LibraryResult.ofItem(
                car.root,
                LibraryParams.Builder()
                    .setExtras(
                        Bundle().apply {
                            putAll(car.root.mediaMetadata.extras ?: Bundle.EMPTY)
                            putBoolean(SEARCH_SUPPORTED, true)
                        },
                    )
                    .build(),
            ),
        )

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = answer {
            car.item(mediaId)?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer {
            shown.remove(parentId)
            shown.add(parentId)
            if (shown.size > MAX_SHOWN) shown.remove(shown.first())
            car.children(parentId)?.let { LibraryResult.ofItemList(page(it, page, pageSize), params) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            scope.launch { session.notifySearchResultChanged(browser, query, car.search(query).size, params) }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            answer { LibraryResult.ofItemList(page(car.search(query), page, pageSize), params) }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFuture(resolve(mediaItems, controller))

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            asked = true
            val single = mediaItems.singleOrNull()
            if (single != null && (single.requestMetadata.searchQuery != null || single.mediaId.startsWith(Spot.PREFIX))) {
                // Without a result, what is playing goes on.
                return answer { find(single) ?: throw NoSuchElementException("nothing found") }
            }
            val wanted = mediaItems.getOrNull(startIndex)?.mediaId
            val before = mediaItems.take(startIndex.coerceAtLeast(0)).count { it.mediaId == wanted }
            val items = resolve(mediaItems, controller)
            val start = if (wanted == null) {
                C.INDEX_UNSET
            } else {
                items.withIndex().filter { it.value.mediaId == wanted }.getOrNull(before)?.index
                    ?: C.INDEX_UNSET
            }
            return Futures.immediateFuture(ordered(items, start, startPositionMs))
        }

        /**
         * Play was pressed on a headset or the lock screen with nothing loaded, or
         * Android only wants to show what that would play.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> = answer {
            val saved = withTimeoutOrNull(8_000) { loadSaved() } ?: throw NoSuchElementException("nothing to resume")
            if (isForPlayback) {
                adopt(saved)
            } else {
                MediaItemsWithStartPosition(saved.tracks.map { it.toMediaItem() }, saved.index, saved.positionMs)
            }
        }
    }

    // Kept between runs

    private suspend fun loadSaved(): RestoredQueue? {
        if (queueStore == null) {
            val (queue, position) = withContext(Dispatchers.IO) {
                Pair(
                    JsonStore(filesDir.resolve("queue.json"), SavedQueue.serializer(), SavedQueue(), app.scope),
                    JsonStore(
                        filesDir.resolve("position.json"), SavedPosition.serializer(), SavedPosition(), app.scope,
                    ),
                )
            }
            if (queueStore == null) {
                queueStore = queue
                positionStore = position
            }
        }
        val queue = queueStore!!.value
        val position = positionStore!!.value
        if (queue.paths.isEmpty()) return null
        return restoreQueue(queue, position, app.library.awaitLoaded().byPath)
    }

    private fun adopt(saved: RestoredQueue): MediaItemsWithStartPosition {
        val items = saved.tracks.map { it.toMediaItem() }
        original = saved.original.orEmpty().map { items[it].queueId }
        player.repeatMode = queueStore!!.value.repeat.takeIf { it in 0..2 } ?: Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = saved.original != null
        // It was saved in the order it is heard.
        handler.removeCallbacks(applyShuffle)
        return MediaItemsWithStartPosition(items, saved.index, saved.positionMs)
    }

    private fun saveQueue() {
        val store = queueStore ?: return
        // An empty queue at the start means that the saved one is still being read.
        if (player.mediaItemCount == 0) return
        // A shuffle about to be applied will be saved then, with the order before it.
        if (handler.hasCallbacks(applyShuffle)) return
        // An opened file cannot be opened again later: what was playing before is kept.
        val items = items()
        if (hasOpenedFile) return
        val place = items.withIndex().associate { it.value.queueId to it.index }
        val saved = SavedQueue(
            paths = items.map { it.mediaId },
            original = if (player.shuffleModeEnabled) original.mapNotNull(place::get) else null,
            repeat = player.repeatMode,
        )
        store.update { saved }
    }

    private fun savePosition() {
        val path = player.currentMediaItem?.mediaId ?: return
        if (hasOpenedFile) return
        val at = SavedPosition(player.currentMediaItemIndex, path, player.currentPosition)
        positionStore?.update { at }
    }

    private fun updateWidget(playing: Boolean = player.playWhenReady && player.playbackState in ACTIVE) {
        val item = player.currentMediaItem ?: return
        val data = item.mediaMetadata
        val state = WidgetState(item.mediaId, data.title?.toString().orEmpty(), data.artist?.toString(), playing)
        // Goes on when the service ends.
        app.scope.launch(Dispatchers.Main) { PlayerWidget.update(app, state) }
    }

    private fun countListen() {
        val path = listeningTo?.takeUnless(::isOpenedFile) ?: return
        if (!listened.due(SystemClock.elapsedRealtime())) return
        app.plays.update { all ->
            all + (path to Plays((all[path]?.count ?: 0) + 1, System.currentTimeMillis()))
        }
    }

    private suspend fun runSleepTimer() = app.sleepTimer.state.collectLatest { sleep ->
        player.pauseAtEndOfMediaItems = sleep == Sleep.EndOfTrack
        if (sleep is Sleep.Until) {
            while (SystemClock.elapsedRealtime() < sleep.at) delay(1000)
            player.pause()
            app.sleepTimer.cancel()
        }
    }

    private inner class PlayerListener : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            // Not in here: the session must first hear of this change alone.
            handler.removeCallbacks(applyShuffle)
            handler.post(applyShuffle)
        }

        /** With shuffle and repeat on, each round has an order of its own. */
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val last = player.mediaItemCount - 1
            val round = player.repeatMode == Player.REPEAT_MODE_ALL && last > 1 &&
                old.mediaItemIndex == last && new.mediaItemIndex == 0 &&
                (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason == Player.DISCONTINUITY_REASON_SEEK)
            if (round && player.shuffleModeEnabled) {
                handler.removeCallbacks(nextRound)
                handler.post(nextRound)
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                hasOpenedFile = items().any { isOpenedFile(it.mediaId) }
            }
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                saveQueue()
            }
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                updateButtons()
            }
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_IS_PLAYING_CHANGED,
                )
            ) {
                savePosition()
            }
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )
            ) {
                updateWidget()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            countListen()
            listeningTo = mediaItem?.mediaId
            val duration = app.library.state.value.byPath[listeningTo]?.durationMs ?: 0
            listened.start(duration, SystemClock.elapsedRealtime())
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            listened.playing(isPlaying, SystemClock.elapsedRealtime())
            countListen()
            ticker?.cancel()
            if (!isPlaying) return
            failures = 0
            ticker = scope.launch {
                while (isActive) {
                    delay(5000)
                    savePosition()
                    countListen()
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) app.sleepTimer.cancel()
        }

        override fun onTracksChanged(tracks: Tracks) {
            val path = player.currentMediaItem?.mediaId ?: return
            if (tracks.isEmpty) return
            val text = tracks.groups.firstNotNullOfOrNull { group ->
                (0 until group.length).firstNotNullOfOrNull { i ->
                    group.getTrackFormat(i).metadata?.let(LyricsRepository::inTags)
                }
            }
            app.lyrics.embedded.value = path to text
        }

        /** Goes on with the next track, unless everything fails. */
        override fun onPlayerError(error: PlaybackException) {
            Log.w("Playback", "could not play a track: ${error.errorCodeName}", error)
            val title = player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
            app.events.reportUnplayable(title)
            failures++
            if (player.playWhenReady && player.hasNextMediaItem() &&
                failures < minOf(player.mediaItemCount, MAX_FAILURES)
            ) {
                player.seekToNextMediaItem()
                player.prepare()
            } else {
                player.pause()
            }
        }
    }

    private companion object {
        const val MAX_FAILURES = 20
        const val MAX_SHOWN = 50

        /** Tells Android Auto to show its search button. */
        const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"

        val SHUFFLE = SessionCommand("vip.vanguardarts.neutrino.SHUFFLE", Bundle.EMPTY)
        val REPEAT = SessionCommand("vip.vanguardarts.neutrino.REPEAT", Bundle.EMPTY)
        val FAVORITE = SessionCommand("vip.vanguardarts.neutrino.FAVORITE", Bundle.EMPTY)
        val ACTIVE = setOf(Player.STATE_BUFFERING, Player.STATE_READY)
    }
}

/** Only plays sound, and runs it through the equalizer. */
private class Renderers(context: Context, private val equalizer: EqAudioProcessor) :
    DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean,
    ): AudioSink = TagReadingSink(
        DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(equalizer))
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .build(),
        equalizer,
    )
}

/**
 * Hands the loudness tags to the equalizer. The sink is told of a track before
 * its first sound, and flushes the equalizer right in between the two, so that
 * the loudness changes at the right moment in gapless playback too.
 */
private class TagReadingSink(sink: AudioSink, private val equalizer: EqAudioProcessor) : ForwardingAudioSink(sink) {
    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        equalizer.nextTags = gainTags(audioSinkConfig.format.metadata?.namedTags().orEmpty())
        super.configure(audioSinkConfig)
    }
}
