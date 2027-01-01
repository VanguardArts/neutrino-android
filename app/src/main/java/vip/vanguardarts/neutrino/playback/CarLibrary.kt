@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.playback

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import vip.vanguardarts.neutrino.NeutrinoApp
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.Browse
import vip.vanguardarts.neutrino.core.BrowseItem
import vip.vanguardarts.neutrino.core.Place
import vip.vanguardarts.neutrino.core.Selection
import vip.vanguardarts.neutrino.core.Spot
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.data.CoverProvider
import vip.vanguardarts.neutrino.data.Library
import vip.vanguardarts.neutrino.data.folderName

/** The library as Android Auto shows it. See [Browse] for what is where. */
class CarLibrary(private val app: NeutrinoApp) {
    private var made: Pair<Library, Browse>? = null

    /** Emits when lists that were handed out may be out of date. */
    val changes: Flow<Unit> =
        combine(app.library.state, app.playlists.state, app.plays.state) { _, _, _ -> }.drop(1)

    val root: MediaItem = browsable(Spot(Place.ROOT).id, app.getString(R.string.app_name))

    /** Without access to the music this stays `null`. */
    private suspend fun browse(): Browse? {
        if (!app.library.hasPermission()) return null
        // Access may have been given since it was last tried.
        if (!app.library.state.value.loaded) app.library.refresh()
        val library = withTimeoutOrNull(LOAD_MS) { app.library.awaitLoaded() } ?: return null
        synchronized(this) {
            made?.let { (from, browse) -> if (from === library) return browse }
            return Browse(
                library.tracks,
                library.folders,
                { app.playlists.state.value },
                { app.plays.value },
                app.getString(R.string.favorites),
            ).also { made = library to it }
        }
    }

    private suspend fun <T> reading(read: (Browse) -> T?): T? =
        withContext(Dispatchers.Default) { browse()?.let(read) }

    suspend fun children(id: String): List<MediaItem>? {
        if (!app.library.hasPermission()) {
            val note = browsable(NO_ACCESS, app.getString(R.string.car_no_access))
            return if (id == root.mediaId) listOf(note) else emptyList()
        }
        return reading { it.children(id)?.map(::item) }
    }

    suspend fun search(words: String): List<MediaItem> = reading { it.search(words).map(::item) }.orEmpty()

    suspend fun item(id: String): MediaItem? = when {
        id == root.mediaId -> root
        '|' in id -> reading { b ->
            b.select(id)?.let { s -> s.start?.let { item(BrowseItem.Song(Spot(Place.SONGS), s.tracks[it])) } }
        }?.buildUpon()?.setMediaId(id)?.build()
        // The name of a part does not matter here.
        else -> reading { b -> Spot.of(id.substringBefore('#'))?.let(b::group)?.let(::item) }
            ?.buildUpon()?.setMediaId(id)?.build()
    }

    suspend fun select(id: String): Selection? = reading { it.select(id) }

    suspend fun spoken(words: String): Selection? = reading { it.spoken(words) }

    suspend fun everything(): Selection? = reading { it.select(Spot(Place.SONGS).id + "|") }

    private fun item(item: BrowseItem): MediaItem = when (item) {
        is BrowseItem.Group -> group(item)
        is BrowseItem.Part -> browsable(
            item.id,
            app.getString(R.string.car_part, title(item.first), title(item.last)),
        )
        is BrowseItem.Shuffle -> playable(item.id, app.getString(R.string.shuffle_all)) {
            setArtworkUri(icon(R.drawable.ic_shuffle))
        }
        is BrowseItem.Song -> playable(item.id, item.track.title) {
            setArtist(item.track.artist)
            setSubtitle(item.track.artist)
            setAlbumTitle(item.track.album)
            setDurationMs(item.track.durationMs)
            setArtworkUri(cover(item.track))
            setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            if (item.heading != null) {
                setExtras(
                    Bundle().apply {
                        putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, item.heading)
                    },
                )
            }
        }
    }

    private fun title(item: BrowseItem): String = when (item) {
        is BrowseItem.Group -> title(item)
        is BrowseItem.Song -> item.track.title
        is BrowseItem.Part -> title(item.first)
        is BrowseItem.Shuffle -> app.getString(R.string.shuffle_all)
    }

    private fun title(group: BrowseItem.Group): String = when (group.spot.place) {
        Place.ROOT -> app.getString(R.string.app_name)
        Place.PLAYLISTS -> app.getString(R.string.playlists)
        Place.ALBUMS -> app.getString(R.string.albums)
        Place.ARTISTS -> app.getString(R.string.artists)
        Place.FOLDERS -> app.getString(R.string.folders)
        Place.SONGS -> app.getString(R.string.songs)
        Place.RECENT -> app.getString(R.string.recently_added)
        Place.MOST_PLAYED -> app.getString(R.string.most_played)
        Place.ALBUM -> group.title.ifEmpty { app.getString(R.string.no_album) }
        Place.ARTIST -> group.title.ifEmpty { app.getString(R.string.unknown_artist) }
        Place.FOLDER -> app.folderName(group.spot.key)
        Place.PLAYLIST, Place.SEARCH -> group.title
    }

    private fun group(group: BrowseItem.Group): MediaItem {
        val place = group.spot.place
        val songs = app.resources.getQuantityString(R.plurals.song_count, group.tracks.size, group.tracks.size)
        val covers = setOf(Place.ALBUMS, Place.ARTISTS)
        return browsable(group.id, title(group), grid = place in covers) {
            when (place) {
                Place.ALBUM -> setSubtitle(group.artist ?: app.getString(R.string.various_artists))
                Place.PLAYLISTS, Place.ALBUMS, Place.ARTISTS, Place.FOLDERS -> Unit
                else -> setSubtitle(songs)
            }
            setArtworkUri(
                when (place) {
                    Place.PLAYLISTS -> icon(R.drawable.ic_list_music)
                    Place.ALBUMS -> icon(R.drawable.ic_disc)
                    Place.ARTISTS -> icon(R.drawable.ic_artist)
                    Place.FOLDERS, Place.FOLDER -> icon(R.drawable.ic_folder)
                    Place.SONGS -> icon(R.drawable.ic_music_note)
                    Place.RECENT -> icon(R.drawable.ic_clock)
                    Place.MOST_PLAYED -> icon(R.drawable.ic_chart)
                    Place.PLAYLIST, Place.ALBUM, Place.ARTIST -> group.tracks.firstOrNull()?.let(::cover)
                    Place.ROOT, Place.SEARCH -> null
                },
            )
        }
    }

    private fun cover(track: Track): Uri = CoverProvider.uri(app, track)

    private fun icon(@DrawableRes id: Int): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(app.packageName)
        .appendPath(app.resources.getResourceTypeName(id))
        .appendPath(app.resources.getResourceEntryName(id))
        .build()

    private fun browsable(
        id: String,
        title: String,
        grid: Boolean = false,
        more: MediaMetadata.Builder.() -> Unit = {},
    ): MediaItem {
        val style = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                if (grid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
            )
        }
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).setExtras(style).apply(more).build(),
        ).build()
    }

    private fun playable(id: String, title: String, more: MediaMetadata.Builder.() -> Unit): MediaItem =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setIsBrowsable(false).setIsPlayable(true).apply(more).build(),
        ).build()

    private companion object {
        const val LOAD_MS = 8_000L
        const val NO_ACCESS = "no-access"
    }
}
