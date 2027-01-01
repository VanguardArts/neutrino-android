@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ControllerInfo
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.util.UUID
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
import vip.vanguardarts.neutrino.core.ListenCounter
import vip.vanguardarts.neutrino.core.PlayOrder
import vip.vanguardarts.neutrino.core.Plays
import vip.vanguardarts.neutrino.core.RestoredQueue
import vip.vanguardarts.neutrino.core.SavedPosition
import vip.vanguardarts.neutrino.core.SavedQueue
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.gainTags
import vip.vanguardarts.neutrino.core.restoreQueue
import vip.vanguardarts.neutrino.data.JsonStore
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
class PlaybackService : MediaSessionService() {
    private lateinit var app: NeutrinoApp
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val equalizer = EqAudioProcessor()

    /** Opened off the main thread, before anything is saved. */
    private var queueStore: JsonStore<SavedQueue>? = null
    private var positionStore: JsonStore<SavedPosition>? = null

    /** With shuffle on: the ids of the queue as it was before. */
    private var original: List<String> = emptyList()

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
        session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .setSessionActivity(open)
            .setBitmapLoader(app.artwork)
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
        scope.launch {
            val saved = loadSaved()
            if (saved != null && player.mediaItemCount == 0) {
                val start = adopt(saved)
                player.setMediaItems(start.mediaItems, start.startIndex, start.startPositionMs)
                player.prepare()
            }
        }
    }

    override fun onGetSession(controllerInfo: ControllerInfo): MediaSession = session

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

    private inner class Callback : MediaSession.Callback {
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
            val wanted = mediaItems.getOrNull(startIndex)?.mediaId
            val before = mediaItems.take(startIndex.coerceAtLeast(0)).count { it.mediaId == wanted }
            val items = resolve(mediaItems, controller)
            // The new list is put in order below.
            handler.removeCallbacks(applyShuffle)
            val start = if (wanted == null) {
                C.INDEX_UNSET
            } else {
                items.withIndex().filter { it.value.mediaId == wanted }.getOrNull(before)?.index
                    ?: C.INDEX_UNSET
            }
            if (!player.shuffleModeEnabled || items.isEmpty()) {
                original = emptyList()
                return Futures.immediateFuture(MediaItemsWithStartPosition(items, start, startPositionMs))
            }
            original = items.map { it.queueId }
            val byId = items.associateBy { it.queueId }
            val shuffled = PlayOrder.shuffle(original, start).map(byId::getValue)
            return Futures.immediateFuture(MediaItemsWithStartPosition(shuffled, 0, startPositionMs))
        }

        /** Play was pressed on a headset or the lock screen with nothing loaded. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaItemsWithStartPosition>()
            scope.launch {
                val saved = withTimeoutOrNull(8_000) { loadSaved() }
                if (saved != null) {
                    result.set(adopt(saved))
                } else {
                    result.setException(IllegalStateException("nothing to resume"))
                }
            }
            return result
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
