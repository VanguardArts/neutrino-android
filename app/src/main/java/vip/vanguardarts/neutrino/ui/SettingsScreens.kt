package vip.vanguardarts.neutrino.ui

import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import vip.vanguardarts.neutrino.BuildConfig
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.Eq
import vip.vanguardarts.neutrino.core.GainMode
import vip.vanguardarts.neutrino.data.Settings
import vip.vanguardarts.neutrino.data.ThemeMode
import vip.vanguardarts.neutrino.neutrino

private val PRESET_NAMES =
    listOf(R.string.preset_flat, R.string.preset_bass, R.string.preset_treble, R.string.preset_vocal, R.string.preset_rock)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerScreen(actions: Actions) {
    val store = LocalContext.current.neutrino.settings
    val settings by store.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.equalizer), actions.back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(settings.eqEnabled, role = Role.Switch) { on -> store.update { it.copy(eqEnabled = on) } }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.use_equalizer), Modifier.weight(1f))
                Switch(settings.eqEnabled, null)
            }
            HorizontalDivider()
            SectionCaption(stringResource(R.string.presets), Modifier.padding(top = 8.dp))
            FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                Eq.PRESETS.forEachIndexed { i, (_, gains) ->
                    FilterChip(
                        settings.eqGains == gains,
                        { store.update { it.copy(eqGains = gains, eqEnabled = true) } },
                        { Text(stringResource(PRESET_NAMES[i])) },
                    )
                }
            }
            SectionCaption(stringResource(R.string.bands), Modifier.padding(top = 8.dp))
            Eq.FREQUENCIES.forEachIndexed { band, hz ->
                val gain = settings.eqGains.getOrElse(band) { 0f }
                val name = stringResource(R.string.band_hz, hz.toInt())
                val spoken = stringResource(R.string.decibels, signed(gain))
                Row(
                    Modifier.padding(horizontal = 16.dp),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    Text(
                        if (hz >= 1000) "${(hz / 1000).toInt()}k" else "${hz.toInt()}",
                        Modifier.width(32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = Digits,
                    )
                    ThinSlider(
                        gain,
                        { raw ->
                            // Half-decibel steps, with zero easy to find again.
                            val value = ((raw * 2).roundToInt() / 2f).let { if (it in -0.5f..0.5f) 0f else it }
                            store.update { s ->
                                s.copy(eqGains = List(Eq.BANDS) { if (it == band) value else s.eqGains.getOrElse(it) { 0f } })
                            }
                        },
                        Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = name
                                stateDescription = spoken
                            },
                        range = -Eq.MAX_DB..Eq.MAX_DB,
                        enabled = settings.eqEnabled,
                    )
                    Text(
                        signed(gain),
                        Modifier.width(44.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        style = Digits,
                    )
                }
            }
        }
    }
}

private fun signed(db: Float): String =
    if (db == 0f) "0" else String.format(Locale.getDefault(), "%+.1f", db)

@Composable
private fun Paragraph(title: String, text: String) = Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
    Text(title)
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ReplayGainSettings(settings: Settings, update: ((Settings) -> Settings) -> Unit) {
    SectionCaption(stringResource(R.string.replay_gain), Modifier.padding(top = 16.dp))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val modes = listOf(
            GainMode.OFF to R.string.off,
            GainMode.TRACK to R.string.gain_track,
            GainMode.ALBUM to R.string.gain_album,
        )
        modes.forEachIndexed { i, (mode, label) ->
            SegmentedButton(
                settings.gainMode == mode,
                { update { it.copy(gainMode = mode) } },
                SegmentedButtonDefaults.itemShape(i, modes.size, MaterialTheme.shapes.medium),
            ) { Text(stringResource(label)) }
        }
    }
    if (settings.gainMode != GainMode.OFF) {
        val name = stringResource(R.string.preamp)
        val spoken = stringResource(R.string.decibels, signed(settings.gainPreamp))
        Row(
            Modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Text(name)
            ThinSlider(
                settings.gainPreamp,
                { raw -> update { it.copy(gainPreamp = ((raw * 2).roundToInt() / 2f)) } },
                Modifier
                    .weight(1f)
                    .semantics {
                        contentDescription = name
                        stateDescription = spoken
                    },
                range = -MAX_PREAMP..MAX_PREAMP,
            )
            Text(
                signed(settings.gainPreamp),
                Modifier.width(44.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                style = Digits,
            )
        }
    }
    Text(
        stringResource(R.string.replay_gain_text),
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

private const val MAX_PREAMP = 15f

@Composable
fun SettingsScreen(actions: Actions) {
    val app = LocalContext.current.neutrino
    val settings by app.settings.state.collectAsStateWithLifecycle()
    val pick = rememberFolderPicker(actions)
    Column(Modifier.fillMaxSize()) {
        Bar(stringResource(R.string.settings), actions.back)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionCaption(stringResource(R.string.theme))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val themes = listOf(
                    ThemeMode.SYSTEM to R.string.theme_system,
                    ThemeMode.LIGHT to R.string.theme_light,
                    ThemeMode.DARK to R.string.theme_dark,
                )
                themes.forEachIndexed { i, (mode, label) ->
                    SegmentedButton(
                        settings.theme == mode,
                        { app.settings.update { it.copy(theme = mode) } },
                        SegmentedButtonDefaults.itemShape(i, themes.size, MaterialTheme.shapes.medium),
                    ) { Text(stringResource(label)) }
                }
            }
            SectionCaption(stringResource(R.string.sound), Modifier.padding(top = 16.dp))
            SheetRow(
                R.drawable.ic_equalizer,
                stringResource(R.string.equalizer),
                trailing = stringResource(if (settings.eqEnabled) R.string.on else R.string.off),
            ) { actions.open(EqualizerRoute) }
            SheetRow(R.drawable.ic_moon, stringResource(R.string.sleep_timer)) { actions.sleepMenu = true }
            ReplayGainSettings(settings) { change -> app.settings.update(change) }

            SectionCaption(stringResource(R.string.lyrics_folders), Modifier.padding(top = 16.dp))
            settings.lyricsFolders.forEach { folder ->
                val name = DocumentsContract.getTreeDocumentId(folder.toUri()).substringAfter(':').ifEmpty { "/" }
                Row(Modifier.padding(start = 24.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f))
                    GlyphButton(
                        R.drawable.ic_close,
                        stringResource(R.string.remove_folder, name),
                        {
                            app.settings.update { it.copy(lyricsFolders = it.lyricsFolders - folder) }
                            try {
                                app.contentResolver.releasePersistableUriPermission(
                                    folder.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                                )
                            } catch (_: SecurityException) {
                                // Access was already taken away in the system's settings.
                            }
                        },
                    )
                }
            }
            SheetRow(R.drawable.ic_folder, stringResource(R.string.choose_folder), onClick = pick)

            BackupSettings(actions)

            UpdateSettings(actions)

            SectionCaption(stringResource(R.string.about), Modifier.padding(top = 16.dp))
            Paragraph(stringResource(R.string.app_name), stringResource(R.string.version, BuildConfig.VERSION_NAME))
            Paragraph(stringResource(R.string.privacy), stringResource(R.string.privacy_text))
            Paragraph(stringResource(R.string.license), stringResource(R.string.license_text))
        }
    }
}
