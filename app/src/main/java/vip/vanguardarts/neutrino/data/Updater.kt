package vip.vanguardarts.neutrino.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import vip.vanguardarts.neutrino.BuildConfig
import vip.vanguardarts.neutrino.R
import vip.vanguardarts.neutrino.core.Release
import vip.vanguardarts.neutrino.core.isNewer
import vip.vanguardarts.neutrino.neutrino

data class UpdateState(
    /** A newer version than this one, when there is one. */
    val release: Release? = null,
    val checking: Boolean = false,
    /** From 0 to 1 while the update is downloaded and installed. */
    val progress: Float? = null,
    /** Whether the last try to install it went wrong. */
    val failed: Boolean = false,
    /** Android's own question whether to install, to be shown. */
    val confirm: Intent? = null,
)

/**
 * Updates from the releases on GitHub. This is the only part of Neutrino that goes
 * online. Android refuses an update that is not signed with the key of this app.
 */
class Updater(private val context: Context, private val settings: JsonStore<Settings>, private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = mutable.asStateFlow()

    private val mutableMessages = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    /** Texts to show, as string resources. */
    val messages: SharedFlow<Int> = mutableMessages.asSharedFlow()

    private val json = Json { ignoreUnknownKeys = true }
    private var lastCheck: Long? = null

    /** When the app is opened, but not more than once in six hours. */
    fun checkQuietly() {
        val last = lastCheck
        val due = last == null || SystemClock.elapsedRealtime() - last > RECHECK_MS
        if (SUPPORTED && settings.value.autoUpdateCheck && due) check(quiet = true)
    }

    fun check(quiet: Boolean = false) {
        val before = mutable.value
        if (before.checking || before.progress != null) return
        mutable.update { it.copy(checking = true) }
        lastCheck = SystemClock.elapsedRealtime()
        scope.launch(Dispatchers.IO) {
            try {
                val release = json.decodeFromString(Release.serializer(), fetchLatest())
                if (!release.valid) throw IOException("latest.json is not valid")
                val newer = release.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
                mutable.update { it.copy(release = newer) }
                if (newer == null && !quiet) say(R.string.up_to_date)
            } catch (e: IOException) {
                failedCheck(e, quiet)
            } catch (e: IllegalArgumentException) { // also SerializationException
                failedCheck(e, quiet)
            } finally {
                mutable.update { it.copy(checking = false) }
            }
        }
    }

    private fun failedCheck(e: Exception, quiet: Boolean) {
        Log.w(TAG, "could not check for updates", e)
        if (!quiet) say(R.string.update_check_failed)
    }

    fun install() {
        val release = mutable.value.release ?: return
        if (mutable.value.progress != null) return
        mutable.update { it.copy(progress = 0f, failed = false, confirm = null) }
        scope.launch(Dispatchers.IO) {
            try {
                download(release)
            } catch (e: IOException) {
                failedInstall(e)
            } catch (e: SecurityException) {
                failedInstall(e)
            }
        }
    }

    private fun failedInstall(e: Exception) {
        Log.w(TAG, "could not install the update", e)
        mutable.update { it.copy(progress = null, failed = true) }
    }

    /** Hands the file to Android while it arrives, and drops it if it is not the published one. */
    private fun download(release: Release) {
        val installer = context.packageManager.packageInstaller
        // Left over from an update that was interrupted.
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(release.size)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        var handedOver = false
        try {
            installer.openSession(id).use { session ->
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                open("$RELEASES/download/v${release.version}/Neutrino-${release.version}.apk") { input ->
                    session.openWrite("neutrino.apk", 0, release.size).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            done += n
                            if (done > release.size) throw IOException("the file is too long")
                            digest.update(buffer, 0, n)
                            out.write(buffer, 0, n)
                            mutable.update { it.copy(progress = done.toFloat() / release.size) }
                        }
                        session.fsync(out)
                    }
                }
                val sum = digest.digest().joinToString("") { "%02x".format(it) }
                if (done != release.size || sum != release.sha256) throw IOException("the file is damaged")
                session.commit(resultSender())
                handedOver = true
            }
        } finally {
            if (!handedOver) installer.abandonSession(id)
        }
    }

    private fun resultSender() = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, UpdateReceiver::class.java),
        // Android adds the result to it.
        PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
    ).intentSender

    /** After a successful update the app is already gone, so there is nothing to do for that. */
    internal fun onResult(intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> mutable.update { it.copy(progress = null) }
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val ask = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                mutable.update { it.copy(progress = null, confirm = ask) }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> mutable.update { it.copy(progress = null) }
            else -> failedInstall(
                IOException("status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"),
            )
        }
    }

    fun confirmShown() = mutable.update { it.copy(confirm = null) }

    private fun say(@StringRes text: Int) {
        mutableMessages.tryEmit(text)
    }

    private fun fetchLatest(): String = open("$RELEASES/latest/download/latest.json") { input ->
        val buffer = ByteArray(MAX_JSON_BYTES)
        var length = 0
        while (true) {
            val n = input.read(buffer, length, buffer.size - length)
            if (n < 0) break
            length += n
            if (length == buffer.size) throw IOException("latest.json is too long")
        }
        String(buffer, 0, length, Charsets.UTF_8)
    }

    private fun <T> open(address: String, read: (java.io.InputStream) -> T): T {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.useCaches = false
            // The default would name the phone's model and Android version.
            connection.setRequestProperty("User-Agent", "Neutrino")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("the server answered ${connection.responseCode}")
            }
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        /** Test builds have their own app ID, so a release cannot update them. */
        val SUPPORTED = BuildConfig.BUILD_TYPE == "release"

        private const val TAG = "Updater"
        private const val RELEASES = "https://github.com/VanguardArts/neutrino-android/releases"
        private const val RECHECK_MS = 6 * 60 * 60 * 1000L
        private const val TIMEOUT_MS = 15_000
        private const val MAX_JSON_BYTES = 64 * 1024
    }
}

/** Receives from Android how the installation went. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.neutrino.updater.onResult(intent)
}
