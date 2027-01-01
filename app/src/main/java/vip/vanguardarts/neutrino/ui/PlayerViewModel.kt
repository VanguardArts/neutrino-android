package vip.vanguardarts.neutrino.ui

import android.app.Application
import android.content.ComponentName
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.util.concurrent.ExecutionException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.data.isOpenedFile
import vip.vanguardarts.neutrino.playback.PlaybackService
import vip.vanguardarts.neutrino.playback.nextRepeatMode
import vip.vanguardarts.neutrino.playback.queueId

data class QueueEntry(val id: String, val path: String, val title: String, val artist: String?)

data class PlayerState(
    val queue: List<QueueEntry> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val durationMs: Long = 0,
) {
    val current: QueueEntry? get() = queue.getOrNull(index)
}

/** The screens' side of the playback service. */
class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val mutable = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = mutable.asStateFlow()

    private var controller: MediaController? = null
    private val waiting = mutableListOf<(MediaController) -> Unit>()

    private val future = MediaController.Builder(
        app,
        SessionToken(app, ComponentName(app, PlaybackService::class.java)),
    ).buildAsync()

    init {
        future.addListener({
            val c = try {
                future.get()
            } catch (_: ExecutionException) {
                return@addListener
            } catch (_: java.util.concurrent.CancellationException) {
                return@addListener
            }
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) =
                    update(player, events.contains(Player.EVENT_TIMELINE_CHANGED))
            })
            update(c, true)
            waiting.forEach { it(c) }
            waiting.clear()
        }, ContextCompat.getMainExecutor(app))
    }

    override fun onCleared() = MediaController.releaseFuture(future)

    private fun update(p: Player, queueChanged: Boolean) {
        val queue = if (queueChanged) {
            List(p.mediaItemCount) { i ->
                val item = p.getMediaItemAt(i)
                QueueEntry(
                    id = item.queueId,
                    path = item.mediaId,
                    title = item.mediaMetadata.title?.toString().orEmpty(),
                    artist = item.mediaMetadata.artist?.toString(),
                )
            }
        } else {
            mutable.value.queue
        }
        mutable.value = PlayerState(
            queue = queue,
            index = p.currentMediaItemIndex,
            playing = p.playWhenReady && p.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY),
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            durationMs = p.duration.coerceAtLeast(0),
        )
    }

    private fun run(action: (MediaController) -> Unit) {
        controller?.let(action) ?: waiting.add(action)
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0

    private fun items(tracks: List<Track>) = tracks.map {
        val item = MediaItem.Builder().setMediaId(it.path)
        // The service knows the rest of what is in the library.
        if (isOpenedFile(it.path)) {
            item.setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(it.title)
                    .setArtist(it.artist)
                    .setAlbumTitle(it.album)
                    .setDurationMs(it.durationMs.takeIf { ms -> ms > 0 })
                    .build(),
            )
        }
        item.build()
    }

    /** Plays a list from the given place. Without one it starts at the top, or anywhere when shuffling. */
    fun play(tracks: List<Track>, at: Int? = null) = run {
        if (tracks.isEmpty()) return@run
        val start = at ?: if (it.shuffleModeEnabled) tracks.indices.random() else 0
        it.setMediaItems(items(tracks), start, 0)
        it.prepare()
        it.play()
    }

    /** Plays what someone asked for by voice; with no words, whatever was on. */
    fun playSpoken(words: String) = run {
        it.setMediaItem(
            MediaItem.Builder()
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(words).build())
                .build(),
        )
        it.prepare()
        it.play()
    }

    fun playShuffled(tracks: List<Track>) = run {
        if (tracks.isEmpty()) return@run
        it.shuffleModeEnabled = true
        it.setMediaItems(items(tracks), tracks.indices.random(), 0)
        it.prepare()
        it.play()
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun togglePlay() = run { Util.handlePlayPauseButtonAction(it) }

    fun next() = run { it.seekToNext() }
    fun previous() = run { it.seekToPrevious() }
    fun seekTo(ms: Long) = run { it.seekTo(ms) }
    fun toggleShuffle() = run { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = run {
        it.repeatMode = nextRepeatMode(it.repeatMode)
    }

    fun playNext(tracks: List<Track>) = run {
        it.addMediaItems(if (it.mediaItemCount == 0) 0 else it.currentMediaItemIndex + 1, items(tracks))
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
    }

    fun addToQueue(tracks: List<Track>) = run {
        it.addMediaItems(items(if (it.shuffleModeEnabled) tracks.shuffled() else tracks))
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
    }

    fun jumpTo(id: String) = run { c ->
        val i = state.value.queue.indexOfFirst { it.id == id }
        if (i < 0) return@run
        c.seekToDefaultPosition(i)
        c.prepare()
        c.play()
    }

    fun move(id: String, to: Int) = run { c ->
        val i = state.value.queue.indexOfFirst { it.id == id }
        if (i >= 0 && i != to && to in 0 until c.mediaItemCount) c.moveMediaItem(i, to)
    }

    fun removeFromQueue(id: String) = run { c ->
        val i = state.value.queue.indexOfFirst { it.id == id }
        if (i >= 0) c.removeMediaItem(i)
    }

    fun clearUpcoming() = run { it.removeMediaItems(it.currentMediaItemIndex + 1, it.mediaItemCount) }
}
