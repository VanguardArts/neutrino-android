package vip.vanguardarts.neutrino.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import vip.vanguardarts.neutrino.MainActivity
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.SavedPosition
import vip.vanguardarts.neutrino.data.JsonStore
import vip.vanguardarts.neutrino.data.contentUri
import vip.vanguardarts.neutrino.neutrino
import vip.vanguardarts.neutrino.playback.PlaybackService

/** What the widget shows. */
data class WidgetState(val path: String, val title: String, val artist: String?, val playing: Boolean)

/** The player on the home screen. */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async(context) {
        draw(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action in BUTTONS) async(context) { press(context, action!!) } else super.onReceive(context, intent)
    }

    /** Keeps the app alive until [block] is done. */
    private fun async(context: Context, block: suspend () -> Unit) {
        val pending = goAsync()
        context.neutrino.scope.launch(Dispatchers.Main) {
            try {
                withTimeoutOrNull(8_000) { block() }
            } finally {
                pending?.finish()
            }
        }
    }

    private suspend fun press(context: Context, action: String) {
        val app = context.neutrino
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        try {
            val player = suspendCancellableCoroutine { done ->
                future.addListener({ done.resumeWith(runCatching { future.get() }) }, context.mainExecutor)
            }
            // A service that was not running first reads what was playing.
            val loaded = withTimeoutOrNull(5_000) { while (player.mediaItemCount == 0) delay(50) }
            if (loaded == null) return
            when (action) {
                PREVIOUS -> player.seekToPrevious()
                NEXT -> player.seekToNext()
                else -> if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
                    player.pause()
                } else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                }
            }
            // For the service to take over before this lets go of it.
            delay(700)
        } catch (e: java.util.concurrent.ExecutionException) {
            Log.w("Widget", "could not reach the player", e)
        } finally {
            MediaController.releaseFuture(future)
        }
    }

    companion object {
        private const val PREVIOUS = "vip.vanguardarts.neutrino.widget.PREVIOUS"
        private const val TOGGLE = "vip.vanguardarts.neutrino.widget.TOGGLE"
        private const val NEXT = "vip.vanguardarts.neutrino.widget.NEXT"
        private val BUTTONS = setOf(PREVIOUS, TOGGLE, NEXT)
        private const val COVER_SIZE = 240

        private var lastState: WidgetState? = null
        private val drawing = Mutex()

        /** Called by the playback service when something changes. */
        suspend fun update(context: Context, state: WidgetState) {
            if (state == lastState) return
            lastState = state
            draw(context)
        }

        /** One at a time, and always the latest state: loading a cover can take longer than the next change. */
        private suspend fun draw(context: Context) = drawing.withLock {
            show(context, lastState ?: savedState(context))
        }

        /** What was playing when the app last ran. */
        private suspend fun savedState(context: Context): WidgetState? {
            val app = context.neutrino
            if (!app.library.hasPermission()) return null
            val saved = JsonStore.read(app.filesDir.resolve("position.json"), SavedPosition.serializer())
            val track = app.library.awaitLoaded().byPath[saved?.path] ?: return null
            return WidgetState(track.path, track.title, track.artist, playing = false)
        }

        private suspend fun show(context: Context, state: WidgetState?) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val name = ComponentName(context, PlayerWidget::class.java)
            if (manager.getAppWidgetIds(name).isEmpty()) return
            val app = context.neutrino
            val cover = state?.let { app.library.state.value.byPath[it.path] }
                ?.let { app.artwork.load(it.contentUri(), COVER_SIZE) }
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            views.setTextViewText(R.id.title, state?.title ?: context.getString(R.string.app_name))
            views.setTextViewText(
                R.id.artist,
                if (state == null) context.getString(R.string.widget_empty) else state.artist ?: context.getString(R.string.unknown_artist),
            )
            if (cover == null) {
                views.setImageViewResource(R.id.cover, R.drawable.widget_no_cover)
            } else {
                views.setImageViewBitmap(R.id.cover, cover)
            }
            val playing = state?.playing == true
            views.setImageViewResource(R.id.toggle, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            views.setContentDescription(R.id.toggle, context.getString(if (playing) R.string.pause else R.string.play))
            val buttons = if (state == null) View.GONE else View.VISIBLE
            for ((id, action) in listOf(R.id.previous to PREVIOUS, R.id.toggle to TOGGLE, R.id.next to NEXT)) {
                views.setViewVisibility(id, buttons)
                views.setOnClickPendingIntent(
                    id,
                    PendingIntent.getBroadcast(
                        context,
                        0,
                        Intent(context, PlayerWidget::class.java).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                        PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            }
            views.setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context,
                    1,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            manager.updateAppWidget(name, views)
        }
    }
}
