package vip.vanguardarts.neutrino

import android.app.Application
import android.content.Context
import android.icu.text.Collator
import android.icu.text.RuleBasedCollator
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import vip.vanguardarts.neutrino.core.Plays
import vip.vanguardarts.neutrino.core.textOrder
import vip.vanguardarts.neutrino.data.ArtworkLoader
import vip.vanguardarts.neutrino.data.JsonStore
import vip.vanguardarts.neutrino.data.LibraryRepository
import vip.vanguardarts.neutrino.data.LyricsRepository
import vip.vanguardarts.neutrino.data.PlaylistRepository
import vip.vanguardarts.neutrino.data.Settings
import vip.vanguardarts.neutrino.data.Updater
import vip.vanguardarts.neutrino.playback.PlaybackEvents
import vip.vanguardarts.neutrino.playback.SleepTimer

/** Holds what the screens and the playback service share. */
class NeutrinoApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings by lazy {
        JsonStore(filesDir.resolve("settings.json"), Settings.serializer(), Settings(), scope)
    }
    val library by lazy { LibraryRepository(this, scope) }
    val playlists by lazy { PlaylistRepository(filesDir.resolve("playlists.json"), scope) }
    /** How often tracks were listened to, by path. It never leaves the phone. */
    val plays by lazy {
        JsonStore(
            filesDir.resolve("plays.json"),
            MapSerializer(String.serializer(), Plays.serializer()),
            emptyMap(),
            scope,
        )
    }
    val lyrics by lazy { LyricsRepository(this, settings) }
    val artwork by lazy { ArtworkLoader(contentResolver) }
    val updater by lazy { Updater(this, settings, scope) }
    val sleepTimer = SleepTimer()
    val events = PlaybackEvents()

    /** A file that another app opened in Neutrino, until the screens take it. */
    val toOpen = MutableStateFlow<Uri?>(null)

    override fun onCreate() {
        super.onCreate()
        val collator = Collator.getInstance()
        if (collator is RuleBasedCollator) collator.numericCollation = true
        collator.strength = Collator.PRIMARY
        // Frozen, so that several threads can use it.
        textOrder = collator.freeze().let { c -> Comparator { a, b -> c.compare(a, b) } }
    }
}

val Context.neutrino: NeutrinoApp get() = applicationContext as NeutrinoApp
