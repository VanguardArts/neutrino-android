package vip.vanguardarts.neutrino.ui

import android.text.format.Formatter
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.data.Updater
import vip.vanguardarts.neutrino.neutrino

/** Checks when the app is opened, and shows what comes of it on any screen. */
@Composable
fun UpdateHost(actions: Actions) {
    val updater = LocalContext.current.neutrino.updater
    val resources = LocalResources.current
    val activity = LocalActivity.current
    val state by updater.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(Unit) {
        updater.checkQuietly()
        onStopOrDispose {}
    }
    LaunchedEffect(Unit) {
        updater.messages.collect { actions.say(resources.getString(it)) }
    }
    val confirm = state.confirm
    LaunchedEffect(confirm) {
        if (confirm != null) {
            updater.confirmShown()
            activity?.startActivity(confirm)
        }
    }

    val release = state.release
    if (!actions.updateDialog || release == null) return
    val progress = state.progress
    val close = { actions.updateDialog = false }
    AlertDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton(updater::install, enabled = progress == null) { Text(stringResource(R.string.update)) }
        },
        dismissButton = {
            TextButton(close) { Text(stringResource(if (progress == null) R.string.later else R.string.close)) }
        },
        title = { Text(stringResource(R.string.update_title, release.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
                if (release.notes.isNotBlank()) Text(release.notes)
                Text(
                    stringResource(R.string.update_text, Formatter.formatShortFileSize(LocalContext.current, release.size)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                if (state.failed) {
                    Text(
                        stringResource(R.string.update_failed),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
    )
}

/** Shown in the library when there is an update. */
@Composable
fun UpdateButton(actions: Actions) {
    val state by LocalContext.current.neutrino.updater.state.collectAsStateWithLifecycle()
    if (state.release == null) return
    Button(
        { actions.updateDialog = true },
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) { Text(stringResource(R.string.update)) }
}

@Composable
fun UpdateSettings(actions: Actions) {
    if (!Updater.SUPPORTED) return
    val app = LocalContext.current.neutrino
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val state by app.updater.state.collectAsStateWithLifecycle()
    SectionCaption(stringResource(R.string.updates), Modifier.padding(top = 16.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(settings.autoUpdateCheck, role = Role.Switch) { on ->
                app.settings.update { it.copy(autoUpdateCheck = on) }
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.update_auto), Modifier.weight(1f))
        Switch(settings.autoUpdateCheck, null)
    }
    val release = state.release
    if (release != null) {
        SheetRow(R.drawable.ic_update, stringResource(R.string.update_title, release.version), MaterialTheme.colorScheme.primary) {
            actions.updateDialog = true
        }
    } else {
        SheetRow(
            R.drawable.ic_update,
            stringResource(if (state.checking) R.string.update_checking else R.string.update_check),
        ) { app.updater.check() }
    }
}
