package vip.vanguardarts.neutrino.data

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A value kept in a small file. Changes show at once and are written in the background. */
class JsonStore<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    default: T,
    scope: CoroutineScope,
) {
    private val mutable = MutableStateFlow(read(file, serializer) ?: default)
    val state: StateFlow<T> = mutable.asStateFlow()
    val value: T get() = state.value

    init {
        var saved = mutable.value
        scope.launch(Dispatchers.IO) {
            mutable.collect {
                if (it != saved) {
                    write(it)
                    saved = it
                }
            }
        }
    }

    fun update(change: (T) -> T) = mutable.update(change)

    /** Through a second file, so that a crash cannot leave half of one. */
    private fun write(value: T) {
        val next = File(file.path + ".new")
        try {
            FileOutputStream(next).use {
                it.write(json.encodeToString(serializer, value).toByteArray())
                it.fd.sync()
            }
            Files.move(
                next.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: IOException) {
            Log.e(TAG, "could not save ${file.name}", e)
        } catch (e: SerializationException) {
            Log.e(TAG, "could not save ${file.name}", e)
        }
    }

    companion object {
        private const val TAG = "JsonStore"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun <T> read(file: File, serializer: KSerializer<T>): T? {
            if (!file.exists()) return null
            return try {
                json.decodeFromString(serializer, file.readText())
            } catch (e: IOException) {
                Log.w(TAG, "could not read ${file.name}", e)
                null
            } catch (e: IllegalArgumentException) { // also SerializationException
                Log.w(TAG, "${file.name} is damaged; it is kept as ${file.name}.bad", e)
                file.renameTo(File(file.path + ".bad"))
                null
            }
        }
    }
}
