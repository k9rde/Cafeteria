package com.example.data.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.jar.JarFile

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String,
    val releaseDate: String = "",
    val apkSizeMb: String = "",
    val changelogItems: List<String> = emptyList()
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object UpToDate : AppUpdateState
    data class Available(val info: AppUpdateInfo) : AppUpdateState
    data class Downloading(
        val info: AppUpdateInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateState
    data class NeedsInstallPermission(val info: AppUpdateInfo, val apkFile: File) : AppUpdateState
    data class ReadyToInstall(val info: AppUpdateInfo, val apkFile: File) : AppUpdateState
    data class SignatureMismatch(val info: AppUpdateInfo, val apkFile: File) : AppUpdateState
    data class Error(val message: String, val info: AppUpdateInfo? = null) : AppUpdateState
}

class AppUpdateManager(private val context: Context) {

    companion object {
        private const val PAGES_VERSION_URL =
            "https://k9rde.github.io/Cafeteria/version.json"
        private const val GITHUB_LATEST_RELEASE_API_URL =
            "https://api.github.com/repos/k9rde/Cafeteria/releases/latest"
        private const val DEFAULT_APK_URL =
            "https://github.com/k9rde/Cafeteria/releases/latest/download/Cafeteria-POS.apk"
        private const val DEFAULT_NOTES =
            "تحسينات في الأداء والسلاسة وإصلاحات عامة دون حذف أي بيانات."

        fun compareSemanticVersions(remoteVersion: String, localVersion: String): Int {
            val remoteParts = parseVersionSegments(remoteVersion)
            val localParts = parseVersionSegments(localVersion)
            val maxLen = maxOf(remoteParts.size, localParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val l = localParts.getOrElse(i) { 0 }
                if (r != l) return r.compareTo(l)
            }
            return 0
        }

        fun isNewerVersion(
            remoteCode: Int,
            remoteName: String,
            localCode: Int = BuildConfig.VERSION_CODE,
            localName: String = BuildConfig.VERSION_NAME
        ): Boolean {
            val semVerCmp = compareSemanticVersions(remoteName, localName)
            if (semVerCmp > 0) return true
            if (semVerCmp == 0 && remoteCode > localCode) return true
            return false
        }

        fun appendCacheBustParam(rawUrl: String, timestamp: Long = System.currentTimeMillis()): String {
            val separator = if ('?' in rawUrl) "&" else "?"
            return "${rawUrl}${separator}t=${timestamp}"
        }

        @Volatile
        private var instance: AppUpdateManager? = null

        fun getInstance(context: Context): AppUpdateManager {
            return instance ?: synchronized(this) {
                instance ?: AppUpdateManager(context.applicationContext).also { instance = it }
            }
        }

        private fun parseVersionSegments(version: String): List<Int> {
            val normalized = version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            if (normalized.isBlank()) return listOf(0)
            return normalized.split('.').map { segment ->
                segment.trim().takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    private var autoCheckDone = false
    private var cleanupDone = false
    private var activeCheckIsManual = false

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _postponedUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val postponedUpdate: StateFlow<AppUpdateInfo?> = _postponedUpdate.asStateFlow()

    private val _isDialogVisible = MutableStateFlow(false)
    val isDialogVisible: StateFlow<Boolean> = _isDialogVisible.asStateFlow()

    fun cleanupOldUpdateFiles() {
        if (cleanupDone || _state.value !is AppUpdateState.Idle) return
        cleanupDone = true
        scope.launch(Dispatchers.IO) {
            runCatching {
                val updatesDir = File(context.cacheDir, "updates")
                if (updatesDir.exists()) {
                    updatesDir.listFiles()?.forEach { file ->
                        file.delete()
                    }
                }
            }
        }
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (!manual && autoCheckDone) return
        val current = _state.value
        if (current is AppUpdateState.Downloading ||
            current is AppUpdateState.ReadyToInstall ||
            current is AppUpdateState.NeedsInstallPermission
        ) {
            if (manual) _isDialogVisible.value = true
            return
        }
        if (checkJob?.isActive == true) {
            if (manual) {
                activeCheckIsManual = true
                _state.value = AppUpdateState.Checking
                _isDialogVisible.value = true
            }
            return
        }

        autoCheckDone = true
        activeCheckIsManual = manual

        checkJob = scope.launch {
            if (manual) {
                _state.value = AppUpdateState.Checking
                _isDialogVisible.value = true
            }
            val result = withContext(Dispatchers.IO) {
                fetchLatestUpdateInfo()
            }

            val isManualCheck = activeCheckIsManual
            result.onSuccess { remote ->
                if (remote != null && isNewerVersion(remote.versionCode, remote.versionName)) {
                    _postponedUpdate.value = remote
                    _state.value = AppUpdateState.Available(remote)
                    _isDialogVisible.value = true
                } else {
                    _postponedUpdate.value = null
                    _state.value = if (isManualCheck) AppUpdateState.UpToDate else AppUpdateState.Idle
                    if (isManualCheck) _isDialogVisible.value = true
                }
            }.onFailure {
                if (isManualCheck) {
                    _state.value = AppUpdateState.Error(
                        message = "تعذر الاتصال للتحقق من التحديثات. تأكد من توفر الإنترنت ثم حاول مجدداً.",
                        info = null
                    )
                    _isDialogVisible.value = true
                }
            }
        }
    }

    fun reopenPostponedUpdate() {
        val pending = _postponedUpdate.value
        if (pending != null) {
            if (_state.value !is AppUpdateState.Downloading &&
                _state.value !is AppUpdateState.ReadyToInstall &&
                _state.value !is AppUpdateState.NeedsInstallPermission
            ) {
                _state.value = AppUpdateState.Available(pending)
            }
            _isDialogVisible.value = true
        } else {
            checkForUpdates(manual = true)
        }
    }

    fun postponeUpdate() {
        val current = _state.value
        if (current is AppUpdateState.Downloading) return
        if (current is AppUpdateState.Available) {
            _postponedUpdate.value = current.info
        } else if (current is AppUpdateState.Error && current.info != null) {
            _postponedUpdate.value = current.info
        }
        _isDialogVisible.value = false
        when (current) {
            is AppUpdateState.Error, is AppUpdateState.UpToDate -> {
                _state.value = AppUpdateState.Idle
            }
            is AppUpdateState.Checking -> {
                checkJob?.cancel()
                checkJob = null
                _state.value = AppUpdateState.Idle
            }
            else -> Unit
        }
    }

    fun dismissDialogOnly() {
        _isDialogVisible.value = false
    }

    fun startUpdateDownload(info: AppUpdateInfo) {
        downloadJob?.cancel()
        downloadJob = scope.launch {
            _state.value = AppUpdateState.Downloading(
                info = info,
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = -1L
            )
            _isDialogVisible.value = true

            try {
                val apkFile = withContext(Dispatchers.IO) {
                    downloadBestCompatibleApk(info) { downloaded, total ->
                        val progress = if (total > 0L) {
                            (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            -1f
                        }
                        _state.value = AppUpdateState.Downloading(
                            info = info,
                            progress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total
                        )
                    }
                }

                when (inspectApkCompatibility(apkFile, expectedMinCode = BuildConfig.VERSION_CODE.toLong())) {
                    ApkCompatibility.COMPATIBLE -> {
                        if (canInstallPackages()) {
                            _state.value = AppUpdateState.ReadyToInstall(info, apkFile)
                            launchInstaller(apkFile)
                        } else {
                            _state.value = AppUpdateState.NeedsInstallPermission(info, apkFile)
                        }
                    }
                    ApkCompatibility.SIGNATURE_MISMATCH -> {
                        _state.value = AppUpdateState.SignatureMismatch(info, apkFile)
                    }
                    ApkCompatibility.VERSION_DOWNGRADE -> {
                        apkFile.delete()
                        _state.value = AppUpdateState.Error(
                            message = "ملف التحديث المتوفر حالياً يحمل رقماً أقدم من الإصدار المثبت لديك. يرجى المحاولة بعد دقائق ريثما يكتمل نشر التحديث.",
                            info = info
                        )
                    }
                    ApkCompatibility.INVALID_PACKAGE -> {
                        apkFile.delete()
                        _state.value = AppUpdateState.Error(
                            message = "ملف التحديث المحمل غير متوافق أو تالف. يرجى إعادة المحاولة.",
                            info = info
                        )
                    }
                }
            } catch (_: CancellationException) {
                _state.value = AppUpdateState.Available(info)
            } catch (e: Exception) {
                _state.value = AppUpdateState.Error(
                    message = "تعذر تحميل ملف التحديث: ${e.localizedMessage ?: "خطأ في الاتصال"}",
                    info = info
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        val pending = _postponedUpdate.value
        if (pending != null) {
            _state.value = AppUpdateState.Available(pending)
        } else {
            _state.value = AppUpdateState.Idle
            _isDialogVisible.value = false
        }
    }

    fun canInstallPackages(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun onHostResumed() {
        val current = _state.value
        if (current is AppUpdateState.NeedsInstallPermission && canInstallPackages()) {
            _state.value = AppUpdateState.ReadyToInstall(current.info, current.apkFile)
            launchInstaller(current.apkFile)
        }
    }

    fun installDownloadedApk(apkFile: File, info: AppUpdateInfo) {
        if (!apkFile.exists()) {
            startUpdateDownload(info)
            return
        }
        when (inspectApkCompatibility(apkFile, expectedMinCode = BuildConfig.VERSION_CODE.toLong())) {
            ApkCompatibility.COMPATIBLE -> {
                if (canInstallPackages()) {
                    _state.value = AppUpdateState.ReadyToInstall(info, apkFile)
                    launchInstaller(apkFile)
                } else {
                    _state.value = AppUpdateState.NeedsInstallPermission(info, apkFile)
                }
            }
            ApkCompatibility.SIGNATURE_MISMATCH -> {
                _state.value = AppUpdateState.SignatureMismatch(info, apkFile)
            }
            ApkCompatibility.VERSION_DOWNGRADE, ApkCompatibility.INVALID_PACKAGE -> {
                startUpdateDownload(info)
            }
        }
    }

    suspend fun exportApkToUri(apkFile: File, destUri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (!apkFile.exists()) return@runCatching false
            context.contentResolver.openOutputStream(destUri)?.use { output ->
                apkFile.inputStream().use { input ->
                    input.copyTo(output)
                    output.flush()
                }
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    private fun launchInstaller(apkFile: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { err ->
            val currentInfo = when (val s = _state.value) {
                is AppUpdateState.ReadyToInstall -> s.info
                is AppUpdateState.NeedsInstallPermission -> s.info
                else -> _postponedUpdate.value
            }
            _state.value = AppUpdateState.Error(
                message = "تعذر فتح مثبت النظام: ${err.localizedMessage ?: "يرجى المحاولة مرة أخرى"}",
                info = currentInfo
            )
        }
    }

    private fun fetchLatestUpdateInfo(): Result<AppUpdateInfo?> {
        var lastError: Exception? = null
        var pagesCandidate: AppUpdateInfo? = null

        // Primary Source: GitHub Pages docs/version.json (no-cache + timestamp)
        try {
            pagesCandidate = fetchFromPagesManifest()
            if (pagesCandidate != null && isNewerVersion(pagesCandidate.versionCode, pagesCandidate.versionName)) {
                return Result.success(pagesCandidate)
            }
        } catch (e: Exception) {
            lastError = e
        }

        // Secondary Fallback: GitHub Releases API (no-cache + timestamp)
        try {
            val githubCandidate = fetchFromGitHubReleasesApi()
            if (githubCandidate != null) {
                return Result.success(githubCandidate)
            }
        } catch (e: Exception) {
            lastError = e
        }

        return if (pagesCandidate != null) {
            Result.success(pagesCandidate)
        } else {
            Result.failure(lastError ?: IllegalStateException("Failed to check update"))
        }
    }

    private fun fetchFromPagesManifest(): AppUpdateInfo? {
        val urlWithCacheBust = appendCacheBustParam(PAGES_VERSION_URL)
        val conn = openFollowingRedirects(urlWithCacheBust, readTimeoutMs = 15_000)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val remoteCode = json.optInt("versionCode", 0)
            val remoteName = json.optString("versionName", "")
                .removePrefix("v")
                .removePrefix("V")
                .trim()
            if (remoteName.isBlank() && remoteCode <= 0) return null

            val apkUrl = json.optString("apkUrl", DEFAULT_APK_URL)
                .takeIf { it.startsWith("https://") } ?: DEFAULT_APK_URL
            val notes = json.optString("releaseNotes", DEFAULT_NOTES)
                .ifBlank { DEFAULT_NOTES }
            val releaseDate = json.optString("releaseDate", "").trim()
            val apkSizeMb = json.optString("apkSizeMb", "").trim()
            val changelog = parseChangelogArray(json.optJSONArray("changelog"), notes)

            return AppUpdateInfo(
                versionCode = remoteCode,
                versionName = remoteName.ifBlank { "1.0.0" },
                apkUrl = apkUrl,
                releaseNotes = notes,
                releaseDate = releaseDate,
                apkSizeMb = apkSizeMb,
                changelogItems = changelog
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchFromGitHubReleasesApi(): AppUpdateInfo? {
        val urlWithCacheBust = appendCacheBustParam(GITHUB_LATEST_RELEASE_API_URL)
        val conn = openFollowingRedirects(
            urlWithCacheBust,
            readTimeoutMs = 15_000,
            acceptHeader = "application/vnd.github+json"
        )
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub API HTTP $code")
            }
            val bodyText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(bodyText)
            val rawTag = json.optString("tag_name", "").trim()
            val cleanVersion = rawTag.removePrefix("v").removePrefix("V").trim()
            if (cleanVersion.isBlank()) return null

            val publishedAt = json.optString("published_at", "").take(10)
            val rawNotes = json.optString("body", "").trim()

            var apkAssetUrl: String? = null
            var apkAssetBytes = 0L
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkAssetUrl = asset.optString("browser_download_url", "").takeIf { it.startsWith("https://") }
                        apkAssetBytes = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            val sizeLabel = if (apkAssetBytes > 0L) {
                String.format(Locale.US, "%.1f MB", apkAssetBytes / (1024f * 1024f))
            } else {
                ""
            }
            val notes = rawNotes.ifBlank { DEFAULT_NOTES }
            val bullets = rawNotes.lines()
                .map { it.trim().removePrefix("-").removePrefix("*").removePrefix("•").trim() }
                .filter { it.isNotBlank() && !it.startsWith("**Full Changelog**") }
                .ifEmpty { listOf(DEFAULT_NOTES) }

            return AppUpdateInfo(
                versionCode = 0,
                versionName = cleanVersion,
                apkUrl = apkAssetUrl ?: DEFAULT_APK_URL,
                releaseNotes = notes,
                releaseDate = publishedAt,
                apkSizeMb = sizeLabel,
                changelogItems = bullets.take(6)
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun parseChangelogArray(array: JSONArray?, fallbackNotes: String): List<String> {
        if (array != null && array.length() > 0) {
            val items = buildList {
                for (i in 0 until array.length()) {
                    val text = array.optString(i, "").trim()
                    if (text.isNotBlank()) add(text)
                }
            }
            if (items.isNotEmpty()) return items
        }
        return fallbackNotes.lines()
            .map { it.trim().removePrefix("-").removePrefix("*").removePrefix("•").trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(DEFAULT_NOTES) }
    }

    private suspend fun downloadBestCompatibleApk(
        info: AppUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File {
        val primaryUrl = info.apkUrl
        val firstTry = runCatching {
            downloadApkFromUrl(primaryUrl, info.versionName, onProgress)
        }
        val firstFile = firstTry.getOrNull()
        if (firstFile != null) {
            val archiveMeta = readArchiveMeta(firstFile)
            val expectedCode = maxOf(BuildConfig.VERSION_CODE.toLong(), info.versionCode.toLong())
            val isStaleCode = archiveMeta != null && archiveMeta.first < expectedCode
            val isStaleName = archiveMeta?.second?.let { archivedName ->
                compareSemanticVersions(info.versionName, archivedName) > 0
            } ?: false
            if ((!isStaleCode && !isStaleName) || primaryUrl == DEFAULT_APK_URL) {
                return firstFile
            }
            // Primary URL (e.g., GitHub Pages CDN) served a stale APK; fallback to Releases
            firstFile.delete()
        }

        if (primaryUrl != DEFAULT_APK_URL) {
            return downloadApkFromUrl(DEFAULT_APK_URL, info.versionName, onProgress)
        }
        throw firstTry.exceptionOrNull() ?: IllegalStateException("تعذر تحميل ملف التحديث")
    }

    private suspend fun downloadApkFromUrl(
        rawUrl: String,
        versionName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val fileTag = versionName.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val tempFile = File(updatesDir, "cafeteria-update-$fileTag.tmp")
        val targetFile = File(updatesDir, "cafeteria-update-$fileTag.apk")
        if (tempFile.exists()) tempFile.delete()
        if (targetFile.exists()) targetFile.delete()

        val freshApkUrl = appendCacheBustParam(rawUrl)
        val conn = openFollowingRedirects(freshApkUrl, readTimeoutMs = 35_000)
        try {
            val statusCode = conn.responseCode
            if (statusCode !in 200..299) {
                throw IllegalStateException("فشل التحميل (رمز $statusCode)")
            }

            val totalBytes = conn.contentLengthLong
            var downloadedBytes = 0L
            var lastReportedBytes = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (downloadedBytes - lastReportedBytes >= 64 * 1024 || downloadedBytes == totalBytes) {
                            lastReportedBytes = downloadedBytes
                            onProgress(downloadedBytes, totalBytes)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloadedBytes, totalBytes)
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }

        if (!isValidApkFile(tempFile)) {
            tempFile.delete()
            throw IllegalStateException("الملف المحمل غير صالح أو غير مكتمل")
        }

        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
        return targetFile
    }

    private enum class ApkCompatibility {
        COMPATIBLE,
        SIGNATURE_MISMATCH,
        VERSION_DOWNGRADE,
        INVALID_PACKAGE
    }

    private fun inspectApkCompatibility(apkFile: File, expectedMinCode: Long): ApkCompatibility {
        if (!isValidApkFile(apkFile)) return ApkCompatibility.INVALID_PACKAGE
        val pm = context.packageManager
        val archiveInfo = getArchivePackageInfoCompat(pm, apkFile.absolutePath, legacySignatures = false)
            ?: getArchivePackageInfoCompat(pm, apkFile.absolutePath, legacySignatures = true)

        if (archiveInfo != null && archiveInfo.packageName != context.packageName) {
            return ApkCompatibility.INVALID_PACKAGE
        }

        val installedInfo = getInstalledPackageInfoCompat(pm, context.packageName, legacySignatures = false)
        val installedCode = installedInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: expectedMinCode
        val minRequiredCode = maxOf(expectedMinCode, installedCode)
        if (archiveInfo != null) {
            val archiveCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
            if (archiveCode < minRequiredCode) {
                return ApkCompatibility.VERSION_DOWNGRADE
            }
        }

        var archiveSigners = archiveInfo?.let { extractSignerDigests(it) }.orEmpty()
        if (archiveSigners.isEmpty()) {
            getArchivePackageInfoCompat(pm, apkFile.absolutePath, legacySignatures = true)?.let { legacyArchive ->
                archiveSigners = extractSignerDigests(legacyArchive)
            }
        }
        if (archiveSigners.isEmpty()) {
            archiveSigners = extractJarSignerDigests(apkFile)
        }

        var installedSigners = installedInfo?.let { extractSignerDigests(it) }.orEmpty()
        if (installedSigners.isEmpty()) {
            getInstalledPackageInfoCompat(pm, context.packageName, legacySignatures = true)?.let { legacyInstalled ->
                installedSigners = extractSignerDigests(legacyInstalled)
            }
        }

        if (archiveSigners.isNotEmpty() && installedSigners.isNotEmpty()) {
            val sharesSigner = archiveSigners.any { it in installedSigners }
            if (!sharesSigner) {
                return ApkCompatibility.SIGNATURE_MISMATCH
            }
        }
        return ApkCompatibility.COMPATIBLE
    }

    internal fun extractJarSignerDigests(apkFile: File): Set<String> = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        val digests = linkedSetOf<String>()
        JarFile(apkFile, true).use { jar ->
            val entries = jar.entries()
            val buffer = ByteArray(8192)
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name
                if (name.startsWith("META-INF/")) continue
                jar.getInputStream(entry).use { stream ->
                    while (stream.read(buffer) != -1) {
                        // Drain first non-META-INF entry so JarFile verifies & attaches certificates
                    }
                }
                val certs = entry.certificates
                    ?: entry.codeSigners?.mapNotNull { it.signerCertPath?.certificates?.firstOrNull() }?.toTypedArray()
                if (!certs.isNullOrEmpty()) {
                    certs.forEach { cert ->
                        digests.add(md.digest(cert.encoded).joinToString(":") { b -> "%02X".format(b) })
                    }
                    break
                }
            }
        }
        digests
    }.getOrDefault(emptySet())

    private fun readArchiveMeta(apkFile: File): Pair<Long, String?>? {
        val pm = context.packageManager
        val info = getArchivePackageInfoCompat(pm, apkFile.absolutePath, legacySignatures = false)
            ?: getArchivePackageInfoCompat(pm, apkFile.absolutePath, legacySignatures = true)
            ?: return null
        return PackageInfoCompat.getLongVersionCode(info) to info.versionName
    }

    private fun getArchivePackageInfoCompat(
        pm: PackageManager,
        path: String,
        legacySignatures: Boolean
    ): PackageInfo? {
        return runCatching {
            if (!legacySignatures && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val combinedFlags = PackageManager.GET_SIGNING_CERTIFICATES.toLong() or
                    PackageManager.GET_SIGNATURES.toLong()
                pm.getPackageArchiveInfo(
                    path,
                    PackageManager.PackageInfoFlags.of(combinedFlags)
                )
            } else if (!legacySignatures && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(
                    path,
                    PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull()
    }

    private fun getInstalledPackageInfoCompat(
        pm: PackageManager,
        packageName: String,
        legacySignatures: Boolean
    ): PackageInfo? {
        return runCatching {
            if (!legacySignatures && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val combinedFlags = PackageManager.GET_SIGNING_CERTIFICATES.toLong() or
                    PackageManager.GET_SIGNATURES.toLong()
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(combinedFlags)
                )
            } else if (!legacySignatures && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(
                    packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull()
    }

    private fun extractSignerDigests(pkgInfo: PackageInfo): Set<String> {
        val rawCerts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            if (signingInfo != null) {
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.signatures
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return rawCerts.map { sig ->
            md.digest(sig.toByteArray()).joinToString(":") { b -> "%02X".format(b) }
        }.toSet()
    }

    private fun isValidApkFile(file: File): Boolean {
        if (!file.exists() || file.length() < 512_000L) return false
        return runCatching {
            file.inputStream().use { stream ->
                val header = ByteArray(2)
                val count = stream.read(header)
                count == 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)
    }

    private fun openFollowingRedirects(
        startUrl: String,
        readTimeoutMs: Int,
        acceptHeader: String = "*/*"
    ): HttpURLConnection {
        var currentUrl = URL(startUrl)
        repeat(6) {
            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                useCaches = false
                defaultUseCaches = false
                connectTimeout = 12_000
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate")
                setRequestProperty("Pragma", "no-cache")
                setRequestProperty("Expires", "0")
                setRequestProperty("User-Agent", "CafeteriaPOS/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("إعادة توجيه غير صالحة من الخادم")
                }
                currentUrl = URL(currentUrl, location)
            } else {
                return conn
            }
        }
        throw IllegalStateException("تجاوز عدد التحويلات المسموح")
    }
}
