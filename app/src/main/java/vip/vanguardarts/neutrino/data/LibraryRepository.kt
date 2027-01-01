package vip.vanguardarts.neutrino.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import vip.vanguardarts.neutrino.core.Folder
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.core.groupFolders

data class Library(
    val tracks: List<Track> = emptyList(),
    val loaded: Boolean = false,
    val byPath: Map<String, Track> = emptyMap(),
) {
    /** Worked out when first asked for, which is best done in the background. */
    val folders: Folder by lazy { groupFolders(tracks) }
}

fun Track.contentUri(): Uri = trackUri(mediaId)

/** The address of a track by its id in Android's media library. */
fun trackUri(mediaId: Long): Uri =
    ContentUris.withAppendedId(Media.getContentUri(MediaStore.VOLUME_EXTERNAL), mediaId)

/** The music Android's media library knows of. Android itself watches the files. */
class LibraryRepository(private val context: Context, scope: CoroutineScope) {
    private val mutable = MutableStateFlow(Library())
    val state: StateFlow<Library> = mutable.asStateFlow()

    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) = refresh()
    }
    private var observing = false

    init {
        scope.launch(Dispatchers.IO) {
            for (request in requests) {
                if (!hasPermission()) continue
                if (!observing) {
                    context.contentResolver.registerContentObserver(
                        Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, observer,
                    )
                    observing = true
                }
                load()
                // Copying an album reports every file; look again at most this often.
                delay(700)
            }
        }
        refresh()
    }

    fun hasPermission() =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun refresh() {
        requests.trySend(Unit)
    }

    suspend fun awaitLoaded(): Library = state.first { it.loaded }

    private fun load() {
        try {
            val tracks = query()
            val old = mutable.value
            if (!old.loaded || old.tracks != tracks) {
                mutable.value = Library(tracks, true, tracks.associateBy { it.path })
            }
        } catch (e: RuntimeException) { // the media library can be busy or restarting
            Log.e("Library", "could not read the media library", e)
        }
    }

    @Suppress("DEPRECATION") // DATA: the path is what playlists and lyrics go by.
    private fun query(): List<Track> {
        val albumArtist = if (Build.VERSION.SDK_INT >= 30) Media.ALBUM_ARTIST else null
        val columns = listOfNotNull(
            Media._ID, Media.DATA, Media.TITLE, Media.ARTIST, Media.ALBUM,
            Media.YEAR, Media.TRACK, Media.DURATION, Media.DATE_ADDED, albumArtist,
        )
        val tracks = ArrayList<Track>()
        context.contentResolver.query(
            Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
            columns.toTypedArray(),
            "${Media.IS_MUSIC} != 0",
            null,
            null,
        )?.use { c ->
            val at = columns.associateWith(c::getColumnIndexOrThrow)
            fun text(name: String) = c.getString(at.getValue(name))
                ?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }
            fun number(name: String) = c.getInt(at.getValue(name)).takeIf { it > 0 }
            while (c.moveToNext()) {
                val path = text(Media.DATA) ?: continue
                // Disc 2, track 5 is kept as 2005.
                val place = number(Media.TRACK)
                tracks += Track(
                    path = path,
                    mediaId = c.getLong(at.getValue(Media._ID)),
                    title = text(Media.TITLE)
                        ?: path.substringAfterLast('/').substringBeforeLast('.'),
                    artist = text(Media.ARTIST),
                    album = text(Media.ALBUM)?.takeUnless { isPlaceholderAlbum(it, path) },
                    albumArtist = albumArtist?.let(::text),
                    year = number(Media.YEAR),
                    trackNumber = place?.let { it % 1000 }?.takeIf { it > 0 },
                    discNumber = place?.let { it / 1000 }?.takeIf { it > 0 },
                    durationMs = c.getLong(at.getValue(Media.DURATION)),
                    addedAt = c.getLong(at.getValue(Media.DATE_ADDED)),
                )
            }
        }
        return tracks
    }

    companion object {
        /**
         * Without an album tag, Android gives the name of the folder. That helps in
         * `Music/Artist/Album`, but `Music` or `Download` is not an album.
         */
        fun isPlaceholderAlbum(album: String, path: String): Boolean {
            val folder = path.substringBeforeLast('/')
            val root = if (path.startsWith("/storage/emulated/")) 5 else 4
            return folder.count { it == '/' } < root && folder.substringAfterLast('/') == album
        }

        val PERMISSION: String =
            if (Build.VERSION.SDK_INT >= 33) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
    }
}
