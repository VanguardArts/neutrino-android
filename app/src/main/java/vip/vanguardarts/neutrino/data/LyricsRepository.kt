@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import vip.vanguardarts.neutrino.core.Lyrics
import vip.vanguardarts.neutrino.core.decodeText
import vip.vanguardarts.neutrino.core.decodeUslt
import vip.vanguardarts.neutrino.core.parseLyrics

/** Android's own files, as the file picker shows them. */
const val STORAGE_DOCUMENTS = "com.android.externalstorage.documents"

/**
 * The lyrics of a track: an `.lrc` file of the same name next to it, or else
 * those in its tags. Android lets an app read `.lrc` files only in folders the
 * user has opened for it.
 */
class LyricsRepository(private val context: Context, private val settings: JsonStore<Settings>) {
    /** Lyrics in the tags of the playing file, found by the player: path and text. */
    val embedded = MutableStateFlow<Pair<String, String?>?>(null)

    suspend fun load(path: String, embedded: String?): Lyrics? = withContext(Dispatchers.IO) {
        (fromFile(path) ?: embedded)?.let(::parseLyrics)
    }

    private fun fromFile(path: String): String? {
        val wanted = documentId(path.substringBeforeLast('.') + ".lrc") ?: return null
        for (folder in settings.value.lyricsFolders) {
            val tree = folder.toUri()
            val root = DocumentsContract.getTreeDocumentId(tree)
            if (!wanted.startsWith(root.trimEnd('/') + if (root.endsWith(":")) "" else "/")) continue
            try {
                val uri = DocumentsContract.buildDocumentUriUsingTree(tree, wanted)
                val bytes = context.contentResolver.openInputStream(uri)
                    ?.use { it.readNBytesCompat(MAX_BYTES) } ?: continue
                return decodeText(bytes)
            } catch (_: FileNotFoundException) {
                // Most tracks have none.
            } catch (e: IOException) {
                Log.w("Lyrics", "could not read a lyrics file", e)
            } catch (_: SecurityException) {
                // The folder is no longer open to the app.
            } catch (_: IllegalArgumentException) {
                // What some Android versions say when the file is missing.
            }
        }
        return null
    }

    companion object {
        private const val MAX_BYTES = 1024 * 1024

        private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (out.size() < max) {
                val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        /** `/storage/emulated/0/Music/a` is `primary:Music/a` to the file picker. */
        fun documentId(path: String): String? {
            val rest = path.removePrefix("/storage/").takeIf { it != path } ?: return null
            return if (rest.startsWith("emulated/")) {
                "primary:" + rest.removePrefix("emulated/").substringAfter('/', "")
            } else {
                rest.substringBefore('/') + ":" + rest.substringAfter('/', "")
            }
        }

        /** The folder that a file the user picked is in, if it is on the phone itself. */
        fun folderOf(document: Uri): String? {
            if (document.authority != STORAGE_DOCUMENTS) return null
            return pathOf(DocumentsContract.getDocumentId(document)).substringBeforeLast('/')
        }

        /** The reverse of [documentId]. */
        fun pathOf(documentId: String): String {
            val volume = documentId.substringBefore(':')
            val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
            return root + "/" + documentId.substringAfter(':')
        }

        /** Where the folder picker starts. */
        val musicFolder: Uri = DocumentsContract.buildDocumentUri(STORAGE_DOCUMENTS, "primary:Music")

        fun isOnPhone(tree: Uri) = tree.authority == STORAGE_DOCUMENTS

        /** Lyrics among the tags of a file, in any of the usual places. */
        fun inTags(metadata: Metadata): String? {
            for (i in 0 until metadata.length()) {
                val text = when (val entry = metadata[i]) {
                    is BinaryFrame -> if (entry.id == "USLT") decodeUslt(entry.data) else null
                    is TextInformationFrame -> entry.values.firstOrNull().takeIf {
                        entry.id == "USLT" || (entry.id == "TXXX" && isLyrics(entry.description))
                    }
                    is VorbisComment -> entry.value.takeIf { isLyrics(entry.key) }
                    else -> null
                }
                if (!text.isNullOrBlank()) return text
            }
            return null
        }

        /** FFmpeg puts lyrics into a free text field that it calls USLT. */
        private fun isLyrics(name: String?) =
            name?.uppercase() in setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "USLT")
    }
}
