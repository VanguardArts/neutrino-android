package vip.vanguardarts.neutrino.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import vip.vanguardarts.neutrino.core.Track

/** The name of a picked or opened file. */
fun ContentResolver.nameOf(uri: Uri): String = try {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        .orEmpty()
} catch (_: RuntimeException) { // other apps answer this, and not all do it well
    ""
}

/** Whether [Track.path] is the address of a file another app opened in Neutrino. */
fun isOpenedFile(path: String) = path.startsWith("content://")

/** The track in the library that another app means by this address, if there is one. */
fun Library.find(context: Context, uri: Uri): Track? {
    if (uri.authority == STORAGE_DOCUMENTS && DocumentsContract.isDocumentUri(context, uri)) {
        LyricsRepository.pathOf(DocumentsContract.getDocumentId(uri)).let { byPath[it] }?.let { return it }
    }
    val media = try {
        if (uri.authority == MediaStore.AUTHORITY) uri else MediaStore.getMediaUri(context, uri)
    } catch (_: RuntimeException) { // not an address it knows, or no access
        null
    } ?: return null
    val id = try {
        ContentUris.parseId(media)
    } catch (_: RuntimeException) {
        return null
    }
    return tracks.firstOrNull { it.mediaId == id }
}

/** A file that is not in the library, such as an attachment. Its address takes the place of the path. */
fun readOpenedFile(context: Context, uri: Uri): Track {
    val name = context.contentResolver.nameOf(uri).substringBeforeLast('.')
    val reader = MediaMetadataRetriever()
    return try {
        reader.setDataSource(context, uri)
        fun tag(key: Int) = reader.extractMetadata(key)?.trim()?.ifEmpty { null }
        opened(uri, tag(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: name).copy(
            artist = tag(MediaMetadataRetriever.METADATA_KEY_ARTIST),
            album = tag(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            durationMs = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
        )
    } catch (_: RuntimeException) { // the player will say what is wrong with it
        opened(uri, name)
    } finally {
        reader.release()
    }
}

private fun opened(uri: Uri, title: String) =
    Track(uri.toString(), 0, title, null, null, null, null, null, null, 0)
