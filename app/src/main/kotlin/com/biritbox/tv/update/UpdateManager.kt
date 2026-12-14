package com.biritbox.tv.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apk: String,
    val sha256: String? = null,
    val sizeBytes: Long? = null,
    val notes: String? = null,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val versionName: String) : UpdateState
    data class Available(val manifest: UpdateManifest) : UpdateState
    data class Downloading(
        val manifest: UpdateManifest,
        val progress: Int,
        val bytes: Long,
        val total: Long,
    ) : UpdateState
    data class Ready(val manifest: UpdateManifest) : UpdateState
    data class NeedsPermission(val manifest: UpdateManifest) : UpdateState
    data class Installing(val manifest: UpdateManifest) : UpdateState
    data class Failed(val message: String, val manifest: UpdateManifest? = null) : UpdateState
}

/**
 * Checks the stable `version.json` asset on the latest GitHub release, downloads
 * the APK, verifies its digest and signing certificate, then opens the system
 * package installer. Android does not allow a sideloaded app to install silently.
 */
class UpdateManager(context: Context) {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager
    private val packageName = appContext.packageName
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val fileProviderAuthority = "$packageName.updates"
    private val mainHandler = Handler(Looper.getMainLooper())

    val currentVersionCode: Long = installedPackageInfo().longVersionCode
    val currentVersionName: String = installedPackageInfo().versionName ?: "unknown"

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    @Volatile
    private var manifestUrl = DEFAULT_MANIFEST_URL

    @Volatile
    private var checkJob: Job? = null

    @Volatile
    private var downloadJob: Job? = null

    @Volatile
    private var downloadedFile: File? = null

    init {
        val cached = prefs.getString(KEY_MANIFEST, null)
            ?.let { runCatching { json.decodeFromString<UpdateManifest>(it) }.getOrNull() }
        if (cached != null && cached.versionCode > currentVersionCode) {
            _state.value = UpdateState.Available(cached)
        }
    }

    fun start() {
        scope.launch {
            while (true) {
                delay(CHECK_INTERVAL_MS)
                check(force = false)
            }
        }
    }

    /** Re-check whenever the host app comes back to the foreground. */
    fun checkOnForeground() {
        when (_state.value) {
            is UpdateState.Idle,
            is UpdateState.Available,
            is UpdateState.Failed,
            is UpdateState.UpToDate,
            -> _state.value = UpdateState.Checking
            else -> Unit
        }
        check(force = true)
    }

    /** Development-only override for the manifest URL. */
    fun setManifestUrlOverride(value: String?) {
        val trimmed = value?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        manifestUrl = trimmed ?: DEFAULT_MANIFEST_URL
        if (trimmed != null) {
            checkJob?.cancel()
            check(force = true)
        }
    }

    fun check(force: Boolean = true) {
        if (checkJob?.isActive == true) return
        checkJob = scope.launch { checkNow(force) }
    }

    fun downloadAndInstall() {
        if (downloadJob?.isActive == true) return
        val manifest = when (val current = _state.value) {
            is UpdateState.Available -> current.manifest
            is UpdateState.Failed -> current.manifest
            is UpdateState.Ready -> current.manifest
            is UpdateState.NeedsPermission -> current.manifest
            is UpdateState.Installing -> current.manifest
            else -> null
        } ?: return
        if (_state.value is UpdateState.Ready || _state.value is UpdateState.NeedsPermission ||
            _state.value is UpdateState.Installing
        ) {
            installDownloaded()
            return
        }
        downloadJob = scope.launch { download(manifest) }
    }

    fun installDownloaded() {
        val manifest = when (val current = _state.value) {
            is UpdateState.Ready -> current.manifest
            is UpdateState.NeedsPermission -> current.manifest
            is UpdateState.Installing -> current.manifest
            else -> null
        } ?: return
        val file = downloadedFile?.takeIf { it.isFile }
        if (file == null) {
            _state.value = UpdateState.Failed("The update file is missing. Download it again.", manifest)
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(manifest)
            openInstallSettings()
            return
        }
        launchInstaller(file, manifest)
    }

    fun openInstallSettings() {
        mainHandler.post {
            val intents = listOf(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
            for (intent in intents) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(packageManager) != null) {
                    runCatching { appContext.startActivity(intent) }.onSuccess { return@post }
                }
            }
        }
    }

    fun releasePageUrl(): String = RELEASE_PAGE_URL

    private suspend fun checkNow(force: Boolean) {
        val requestUrl = manifestUrl
        val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (!force && System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS) return
        if (_state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
        if (_state.value is UpdateState.Ready || _state.value is UpdateState.NeedsPermission) return

        _state.value = UpdateState.Checking
        val startedAt = SystemClock.elapsedRealtime()
        val result = runCatching { fetchManifest(requestUrl) }
        if (manifestUrl != requestUrl) return
        val manifest = result.getOrNull()
        holdChecking(startedAt)
        if (manifest == null) {
            val error = result.exceptionOrNull()
            val cached = cachedManifest()
            _state.value = if (cached != null && cached.versionCode > currentVersionCode) {
                UpdateState.Available(cached)
            } else {
                UpdateState.Failed(
                    error?.message ?: "Could not check for updates.",
                    cached,
                )
            }
            return
        }
        prefs.edit()
            .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            .putString(KEY_MANIFEST, json.encodeToString(manifest))
            .apply()
        _state.value = if (manifest.versionCode > currentVersionCode) {
            UpdateState.Available(manifest)
        } else {
            UpdateState.UpToDate(currentVersionName)
        }
    }

    private suspend fun holdChecking(startedAt: Long) {
        val remaining = MIN_CHECKING_MS - (SystemClock.elapsedRealtime() - startedAt)
        if (remaining > 0) delay(remaining)
    }

    private fun cachedManifest(): UpdateManifest? {
        val raw = prefs.getString(KEY_MANIFEST, null) ?: return null
        return runCatching { json.decodeFromString<UpdateManifest>(raw) }.getOrNull()
    }

    private suspend fun fetchManifest(url: String): UpdateManifest = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Update check failed (HTTP $code).")
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            json.decodeFromString<UpdateManifest>(text)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun download(manifest: UpdateManifest) = withContext(Dispatchers.IO) {
        val requestUrl = manifestUrl
        val directory = File(appContext.filesDir, UPDATES_DIR).apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val safeVersion = manifest.versionName
            .filter { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }
            .ifBlank { manifest.versionCode.toString() }
        val target = File(directory, "BiritBox-$safeVersion.apk")
        val partial = File(directory, "${target.name}.part")
        _state.value = UpdateState.Downloading(manifest, 0, 0, manifest.sizeBytes ?: 0L)

        try {
            val apkUrl = resolveApkUrl(requestUrl, manifest.apk)
            val connection = URL(apkUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code).")
                }
                val total = connection.contentLengthLong.takeIf { it > 0 }
                    ?: manifest.sizeBytes?.takeIf { it > 0 }
                    ?: 0L
                var copied = 0L
                var lastPercent = -1
                connection.inputStream.use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            val percent = if (total > 0) {
                                ((copied * 100) / total).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (percent != lastPercent) {
                                lastPercent = percent
                                _state.value = UpdateState.Downloading(manifest, percent, copied, total)
                            }
                        }
                    }
                }
                if (total > 0 && copied != total) {
                    throw IllegalStateException("Download stopped early. Try again.")
                }
                verifyFile(partial, manifest)
                if (target.exists()) target.delete()
                if (!partial.renameTo(target)) {
                    partial.copyTo(target, overwrite = true)
                    partial.delete()
                }
                downloadedFile = target
                _state.value = UpdateState.Ready(manifest)
                installDownloaded()
            } finally {
                connection.disconnect()
            }
        } catch (error: Throwable) {
            partial.delete()
            _state.value = UpdateState.Failed(
                error.message ?: "The update download failed.",
                manifest,
            )
        }
    }

    private fun verifyFile(file: File, manifest: UpdateManifest) {
        if (manifest.sizeBytes != null && manifest.sizeBytes > 0 && file.length() != manifest.sizeBytes) {
            throw IllegalStateException("The downloaded update has the wrong size.")
        }
        val expected = manifest.sha256?.replace(":", "")?.trim()?.lowercase()
        if (!expected.isNullOrBlank()) {
            val actual = sha256(file)
            if (actual != expected) {
                throw IllegalStateException("The downloaded update failed its checksum.")
            }
        }
        val archive = packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: throw IllegalStateException("The downloaded file is not a valid APK.")
        if (archive.packageName != packageName) {
            throw IllegalStateException("The downloaded APK belongs to a different app.")
        }
        if (archive.longVersionCode != manifest.versionCode.toLong()) {
            throw IllegalStateException("The downloaded APK does not match the release metadata.")
        }
        if (archive.longVersionCode <= currentVersionCode) {
            throw IllegalStateException("This update is not newer than the installed app.")
        }
        val installedDigest = signingDigest(installedPackageInfo())
            ?: throw IllegalStateException("Could not read the installed app signature.")
        val updateDigest = signingDigest(archive)
            ?: throw IllegalStateException("Could not read the downloaded app signature.")
        if (!installedDigest.contentEquals(updateDigest)) {
            throw IllegalStateException("The update is signed with a different key. Uninstall BiritBox first.")
        }
    }

    private fun launchInstaller(file: File, manifest: UpdateManifest) {
        mainHandler.post {
            try {
                val uri = FileProvider.getUriForFile(appContext, fileProviderAuthority, file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(intent)
                _state.value = UpdateState.Installing(manifest)
            } catch (error: Throwable) {
                _state.value = UpdateState.Failed(
                    error.message ?: "Could not open the package installer.",
                    manifest,
                )
            }
        }
    }

    private fun installedPackageInfo(): PackageInfo =
        packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)

    private fun signingDigest(info: PackageInfo): ByteArray? {
        val signatures = info.signingInfo?.apkContentsSigners ?: info.signatures ?: return null
        val signature = signatures.firstOrNull() ?: return null
        return MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun resolveApkUrl(manifestUrl: String, apk: String): String {
        if (apk.startsWith("http://") || apk.startsWith("https://")) return apk
        val base = manifestUrl.substringBeforeLast('/', missingDelimiterValue = manifestUrl)
        return "$base/${apk.trimStart('/')}"
    }

    private companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/kmcalda/biritbox/releases/latest/download/version.json"
        const val RELEASE_PAGE_URL = "https://github.com/kmcalda/biritbox/releases/latest"
        const val USER_AGENT = "BiritBox-Update"
        const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1_000
        const val MIN_CHECKING_MS = 700L
        const val PREFS = "biritbox_updates"
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_MANIFEST = "manifest"
        const val UPDATES_DIR = "updates"
    }
}
