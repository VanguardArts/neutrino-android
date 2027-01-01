package vip.vanguardarts.neutrino.ui

import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vip.vanguardarts.neutrino.NeutrinoApp
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.data.Backup
import vip.vanguardarts.neutrino.data.movedTo
import vip.vanguardarts.neutrino.data.readBackup
import vip.vanguardarts.neutrino.data.writeBackup
import vip.vanguardarts.neutrino.neutrino

private const val MAX_BACKUP_BYTES = 50 * 1024 * 1024

private fun NeutrinoApp.backup() = Backup(settings = settings.value, playlists = playlists.state.value, plays = plays.value)

private fun NeutrinoApp.restore(backup: Backup) {
    // Android's permission for the lyrics folders is not part of a backup.
    settings.update { backup.settings.copy(lyricsFolders = it.lyricsFolders) }
    playlists.replaceAll(backup.playlists)
    plays.update { backup.plays }
}

@Composable
fun BackupSettings(actions: Actions) {
    val app = LocalContext.current.neutrino
    val resources = LocalResources.current
    var found by remember { mutableStateOf<Backup?>(null) }

    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        if (uri != null) {
            actions.launch {
                val done = withContext(Dispatchers.IO) {
                    try {
                        app.contentResolver.openOutputStream(uri, "wt")
                            ?.use { it.write(writeBackup(app.backup()).toByteArray()) } != null
                    } catch (e: IOException) {
                        Log.w("Backup", "could not write", e)
                        false
                    }
                }
                actions.say(resources.getString(if (done) R.string.backup_done else R.string.export_failed))
            }
        }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) {
            actions.launch {
                val backup = withContext(Dispatchers.IO) {
                    try {
                        val bytes = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        if (bytes == null || bytes.size > MAX_BACKUP_BYTES) throw IOException("no data, or too much")
                        readBackup(bytes.decodeToString()).movedTo(app.library.awaitLoaded().tracks)
                    } catch (e: IOException) {
                        Log.w("Backup", "could not read", e)
                        null
                    }
                }
                if (backup == null) actions.say(resources.getString(R.string.restore_failed)) else found = backup
            }
        }
    }

    SectionCaption(stringResource(R.string.backup), Modifier.padding(top = 16.dp))
    SheetRow(R.drawable.ic_export_file, stringResource(R.string.backup_save)) {
        save.launch("Neutrino backup ${LocalDate.now()}.json")
    }
    SheetRow(R.drawable.ic_import_file, stringResource(R.string.backup_restore)) { open.launch(arrayOf("*/*")) }
    Text(
        stringResource(R.string.backup_text),
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )

    found?.let { backup ->
        val close = { found = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.restore_title)) },
            text = {
                val count = backup.playlistCount
                Text(pluralStringResource(R.plurals.restore_text, count, count))
            },
            confirmButton = {
                TextButton({
                    close()
                    val before = app.backup()
                    app.restore(backup)
                    actions.say(resources.getString(R.string.restore_done), resources.getString(R.string.undo)) {
                        app.restore(before)
                    }
                }) { Text(stringResource(R.string.restore)) }
            },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
