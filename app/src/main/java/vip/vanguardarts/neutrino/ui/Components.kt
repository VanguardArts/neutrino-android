package vip.vanguardarts.neutrino.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.FAVORITES
import vip.vanguardarts.neutrino.core.Playlist
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.TrackGroup
import vip.vanguardarts.neutrino.core.formatTime
import vip.vanguardarts.neutrino.data.contentUri
import vip.vanguardarts.neutrino.neutrino

object CoverSize {
    const val ROW = 160
    const val GRID = 480
    const val FULL = 1080
}

@Composable
fun Glyph(@DrawableRes icon: Int, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, label: String? = null) =
    Icon(painterResource(icon), label, modifier, tint)

@Composable
fun GlyphButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
) = IconButton(onClick, modifier, enabled) {
    val color = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        active -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Glyph(icon, Modifier.size(22.dp), color, label)
}

/** The cover of a track, or a quiet placeholder. */
@Composable
fun Cover(track: Track?, size: Int, modifier: Modifier = Modifier, placeholder: Dp = 20.dp) {
    val artwork = LocalContext.current.neutrino.artwork
    val uri = remember(track?.mediaId) { track?.contentUri() }
    val bitmap by produceState(uri?.let { artwork.cached(it, size) }, uri, size) {
        value = uri?.let { artwork.load(it, size) }
    }
    Box(
        modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        val image = bitmap
        if (image == null) {
            Glyph(R.drawable.ic_music_note, Modifier.size(placeholder), MaterialTheme.colorScheme.outline)
        } else {
            val drawn = remember(image) { image.asImageBitmap() }
            Image(drawn, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
fun SectionCaption(text: String, modifier: Modifier = Modifier) = Text(
    text.uppercase(),
    modifier
        .padding(horizontal = 16.dp, vertical = 8.dp)
        .semantics { heading() },
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = Caption,
)

/** One line of a list of music. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    /** Gives the length and the cover. */
    track: Track? = null,
    cover: Track? = track,
    number: Int? = null,
    showCover: Boolean = true,
    /** Shown in place of a cover. */
    icon: Int? = null,
    playing: Boolean = false,
    selected: Boolean = false,
    available: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .background(if (selected) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { this.selected = selected }
            .heightIn(min = 60.dp)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            selected -> Box(Modifier.size(if (showCover) 44.dp else 28.dp), Alignment.Center) {
                Glyph(R.drawable.ic_check, Modifier.size(22.dp), colors.primary)
            }
            icon != null -> Box(Modifier.size(44.dp), Alignment.Center) {
                Glyph(icon, Modifier.size(24.dp), colors.onSurfaceVariant)
            }
            showCover -> Cover(cover, CoverSize.ROW, Modifier.size(44.dp))
            else -> Box(Modifier.size(28.dp), Alignment.Center) {
                Text(number?.toString().orEmpty(), color = colors.onSurfaceVariant, style = Digits)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = when {
                    playing -> colors.primary
                    available -> colors.onSurface
                    else -> colors.onSurfaceVariant
                },
                fontWeight = if (playing) FontWeight.Medium else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (track != null) Text(formatTime(track.durationMs), color = colors.onSurfaceVariant, style = Digits)
        trailing()
    }
}

@Composable
fun playlistName(playlist: Playlist): String =
    if (playlist.id == FAVORITES) stringResource(R.string.favorites) else playlist.name

@Composable
fun groupTitle(group: TrackGroup, albums: Boolean): String = group.title.ifEmpty {
    stringResource(if (albums) R.string.no_album else R.string.unknown_artist)
}

@Composable
fun groupArtist(group: TrackGroup): String =
    group.artist ?: stringResource(if (group.variousArtists) R.string.various_artists else R.string.unknown_artist)

@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) = Column(
    modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(32.dp),
    Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    Alignment.CenterHorizontally,
) {
    Glyph(icon, Modifier.size(36.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
    )
    action()
}

/** A thin line with a round handle, as on the desktop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThinSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    onDone: () -> Unit = {},
) {
    val colors = SliderDefaults.colors(
        activeTrackColor = MaterialTheme.colorScheme.primary,
        inactiveTrackColor = MaterialTheme.colorScheme.outline,
        disabledActiveTrackColor = MaterialTheme.colorScheme.outline,
        disabledInactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
    )
    val source = remember { MutableInteractionSource() }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = onDone,
        valueRange = range,
        interactionSource = source,
        thumb = {
            val color =
                if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            Box(
                Modifier
                    .size(16.dp)
                    .background(color, CircleShape),
            )
        },
        track = {
            SliderDefaults.Track(
                sliderState = it,
                modifier = Modifier.heightIn(max = 4.dp),
                enabled = enabled,
                colors = colors,
                drawStopIndicator = null,
                thumbTrackGapSize = 0.dp,
            )
        },
    )
}

@Composable
fun NameDialog(title: String, confirm: String, initial: String = "", onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }
    val valid = name.text.isNotBlank()
    val done = {
        if (valid) {
            onDone(name.text)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(done, enabled = valid) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name,
                { name = it },
                Modifier.focusRequester(focus),
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { done() }),
            )
        },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}
