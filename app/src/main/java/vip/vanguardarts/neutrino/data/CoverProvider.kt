package vip.vanguardarts.neutrino.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.runBlocking
import vip.vanguardarts.neutrino.core.Track
import vip.vanguardarts.neutrino.neutrino

/** Gives a car the covers of the music it lists. Other apps have no access. */
class CoverProvider : ContentProvider() {
    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/jpeg"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val id = uri.lastPathSegment?.toLongOrNull()
        val app = context?.neutrino
        if (id == null || app == null || mode != "r") throw FileNotFoundException()
        // Called on a thread of its own, never the main one.
        val cover = runBlocking { app.artwork.load(trackUri(id), SIZE) } ?: throw FileNotFoundException("no cover")
        return openPipeHelper(uri, "image/jpeg", null, cover) { pipe, _, _, _, bitmap ->
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe).use {
                    bitmap?.compress(Bitmap.CompressFormat.JPEG, 88, it)
                }
            } catch (_: IOException) { // the car has scrolled on
            }
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0

    companion object {
        private const val SIZE = 320

        private fun root(context: Context): Uri = "content://${context.packageName}.covers/".toUri()

        fun uri(context: Context, track: Track): Uri =
            Uri.withAppendedPath(root(context), track.mediaId.toString())

        /** Lets another app read covers until the phone restarts. */
        fun allow(context: Context, packageName: String) = context.grantUriPermission(
            packageName,
            root(context),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
        )
    }
}
