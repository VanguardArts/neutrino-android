@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Covers stored in the music files, which Android extracts and caches. */
class ArtworkLoader(private val resolver: ContentResolver) : BitmapLoader {
    private val cache = object : LruCache<Pair<Uri, Int>, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt(),
    ) {
        override fun sizeOf(key: Pair<Uri, Int>, value: Bitmap) = value.byteCount
    }

    /** Tracks known to have no cover, so that scrolling does not ask again and again. */
    private val none = LruCache<Uri, Unit>(5000)
    private val slots = Semaphore(4)
    private val executor =
        MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())

    fun cached(uri: Uri, size: Int): Bitmap? = cache[uri to size]

    suspend fun load(uri: Uri, size: Int): Bitmap? =
        cached(uri, size) ?: withContext(Dispatchers.IO) { slots.withPermit { read(uri, size) } }

    fun forget() {
        cache.evictAll()
        none.evictAll()
    }

    private fun read(uri: Uri, size: Int): Bitmap? {
        if (none[uri] != null) return null
        return try {
            resolver.loadThumbnail(uri, Size(size, size), null).also { cache.put(uri to size, it) }
        } catch (_: IOException) {
            none.put(uri, Unit)
            null
        } catch (_: RuntimeException) { // some files crash the system's decoder
            none.put(uri, Unit)
            null
        }
    }

    // For the notification and the lock screen.

    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        executor.submit(Callable { decode(data) ?: throw IOException("not an image") })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        cached(uri, SESSION_SIZE)?.let { return Futures.immediateFuture(it) }
        return executor.submit(Callable { read(uri, SESSION_SIZE) ?: throw IOException("no cover") })
    }

    private fun decode(data: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SESSION_SIZE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }

    private companion object {
        const val SESSION_SIZE = 512
    }
}
