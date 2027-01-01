package vip.vanguardarts.neutrino

import android.app.SearchManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vip.vanguardarts.neutrino.data.ThemeMode
import vip.vanguardarts.neutrino.ui.NeutrinoTheme
import vip.vanguardarts.neutrino.ui.PlayerViewModel
import vip.vanguardarts.neutrino.ui.Root

class MainActivity : ComponentActivity() {
    private val player: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Not again when the screen is turned.
        if (savedInstanceState == null) take(intent)
        setContent {
            val settings by neutrino.settings.state.collectAsStateWithLifecycle()
            val dark = when (settings.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
            }
            NeutrinoTheme(dark) { Root(player) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    /** Takes a file that another app wants to open, or a request such as "play jazz on Neutrino". */
    private fun take(intent: Intent) {
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "content" && !fromHistory }
        if (uri != null) neutrino.toOpen.value = uri
        if (intent.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH && !fromHistory) {
            player.playSpoken(intent.getStringExtra(SearchManager.QUERY).orEmpty())
        }
    }
}
