package vip.vanguardarts.neutrino.data

import android.content.Context
import android.os.storage.StorageManager
import java.io.File
import vip.vanguardarts.neutrino.core.storageRoot

/** The folder's name; for a storage, what Android calls it, such as "SD card". */
fun Context.folderName(path: String): String {
    val storage = if (path == storageRoot(path)) {
        getSystemService(StorageManager::class.java)?.getStorageVolume(File(path))?.getDescription(this)
    } else {
        null
    }
    return storage ?: path.substringAfterLast('/')
}
