@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.data

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment

/** The free-form tags of a file, by name: from MP3, FLAC, Ogg, Opus and M4A. */
fun Metadata.namedTags(): Map<String, String> = buildMap {
    for (i in 0 until this@namedTags.length()) {
        when (val entry: Metadata.Entry = this@namedTags[i]) {
            is TextInformationFrame ->
                if (entry.id == "TXXX") entry.values.firstOrNull()?.let { put(entry.description.orEmpty(), it) }
            is VorbisComment -> put(entry.key, entry.value)
            is InternalFrame -> put(entry.description, entry.text)
            else -> {}
        }
    }
}
