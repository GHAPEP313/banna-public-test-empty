package com.jaafar.prismdownload

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * In-app update (Jaafar's request, 2026-12-20): the app checks a small
 * JSON manifest on Jaafar's own domain, notifies when a newer version
 * exists, and — only after the user taps "update" — downloads the APK,
 * verifies it, and hands it to the system installer.
 *
 * Trust rules, all enforced before the installer ever opens:
 *  - manifest and APK must be HTTPS on jaafarai.cv (Jaafar's domain);
 *    redirects may not leave that host or downgrade to HTTP;
 *  - the manifest must carry the APK's SHA-256 and the download must
 *    match it byte for byte;
 *  - the downloaded APK must be this same package, a higher
 *    versionCode than installed, and signed with the exact same
 *    certificate as the installed app (so it installs over the
 *    current app and keeps its data; anything else is rejected and
 *    deleted).
 *
 * Publishing an update is Jaafar's step (see RELEASE_AR.md): upload
 * the signed APK plus update.json to jaafarai.cv/trism/. Until that
 * file exists the check simply finds nothing — auto-check stays
 * silent, the manual button says no update is published yet.
 */
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val notes: String,
    val sizeBytes: Long
)

object AppUpdate {
    const val MANIFEST_URL = "https://jaafarai.cv/trism/update.json"
    const val ALLOWED_HOST = "jaafarai.cv"
    const val EXTRA_CHECK_UPDATE = "trism_check_update"

    /** HTTPS on Jaafar's domain only — no subdomains, no other host. */
    fun isAllowedUrl(url: String): Boolean = runCatching {
        val uri = URI(url.trim())
        uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(ALLOWED_HOST, ignoreCase = true) &&
            uri.userInfo == null &&
            (uri.port == -1 || uri.port == 443)
    }.getOrDefault(false)

    /**
     * Parse update.json. Deliberately a small strict extractor for our
     * own manifest shape (no JSON dependency, unit-testable):
     * {"versionCode":15,"versionName":"1.0.14","apkUrl":"https://…",
     *  "sha256":"<64 hex>","notes":"…","sizeBytes":12345678}
     * Returns null on anything missing or untrusted.
     */
    fun parseManifest(json: String): UpdateInfo? {
        if (json.length > 64 * 1024) return null
        val versionCode = Regex(""""versionCode"\s*:\s*(\d{1,10})""")
            .find(json)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val versionName = jsonString(json, "versionName")
            ?.takeIf { it.isNotBlank() && it.length <= 32 } ?: return null
        val apkUrl = jsonString(json, "apkUrl")
            ?.takeIf { isAllowedUrl(it) && it.substringBefore('?')
                .endsWith(".apk", ignoreCase = true) } ?: return null
        val sha256 = jsonString(json, "sha256")?.lowercase()
            ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return null
        val notes = jsonString(json, "notes")?.take(2000).orEmpty()
        val sizeBytes = Regex(""""sizeBytes"\s*:\s*(\d{1,12})""")
            .find(json)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        return UpdateInfo(versionCode, versionName, apkUrl, sha256, notes, sizeBytes)
    }

    private fun jsonString(json: String, key: String): String? {
        val match = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""").find(json)
            ?: return null
        return unescapeJson(match.groupValues[1])
    }

    private fun unescapeJson(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n' -> { out.append('\n'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    'u' -> {
                        val hex = value.substring(i + 2, minOf(i + 6, value.length))
                        val code = hex.toIntOrNull(16)
                        if (code != null && hex.length == 4) {
                            out.append(code.toChar()); i += 6
                        } else { out.append(next); i += 2 }
                    }
                    else -> { out.append(next); i += 2 }
                }
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }
}

data class UpdateUiState(
    val checking: Boolean = false,
    val available: UpdateInfo? = null,
    val showDialog: Boolean = false,
    val downloading: Boolean = false,
    val progressPercent: Int = -1,
    val needsInstallPermission: Boolean = false
)

object UpdateManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state

    private const val PREFS = "app_update"
    private const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    private const val SNOOZE_MS = 24 * 60 * 60 * 1000L
    private const val MAX_APK_BYTES = 300L * 1024 * 1024

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            // Never let a redirect downgrade HTTPS to HTTP.
            .followSslRedirects(false)
            .build()
    }

    fun currentVersion(context: Context): Pair<Long, String> = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        versionCodeOf(info) to (info.versionName ?: "")
    }.getOrDefault(0L to "")

    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()

    /** Silent check on app open, at most once every 6 hours. */
    fun autoCheck(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_auto_check", 0L) < AUTO_CHECK_INTERVAL_MS) return
        prefs.edit().putLong("last_auto_check", now).apply()
        check(appContext, manual = false)
    }

    /** The settings button / update notification: always checks. */
    fun manualCheck(context: Context) = check(context.applicationContext, manual = true)

    private fun check(context: Context, manual: Boolean) {
        if (_state.value.checking || _state.value.downloading) return
        _state.value = _state.value.copy(checking = true)
        scope.launch {
            val result: UpdateInfo? = withContext(Dispatchers.IO) { fetchManifest() }
            _state.value = _state.value.copy(checking = false)
            val (currentCode, currentName) = currentVersion(context)
            when {
                result == null -> if (manual) {
                    Engine.showMessage(tr("تعذّر فحص التحديثات، تحقق من الاتصال"))
                }
                result == NOT_PUBLISHED -> if (manual) {
                    Engine.showMessage(tr("لا يوجد تحديث منشور بعد، إصدارك $currentName هو الأحدث"))
                }
                result != null && result.versionCode <= currentCode -> {
                    _state.value = _state.value.copy(available = null, showDialog = false)
                    if (manual) {
                        Engine.showMessage(tr("إصدارك $currentName هو الأحدث"))
                    }
                }
                else -> {
                    val update: UpdateInfo = result ?: return@launch
                    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    val snoozed = prefs.getLong("snoozed_version", -1L) == update.versionCode &&
                        System.currentTimeMillis() < prefs.getLong("snooze_until", 0L)
                    _state.value = _state.value.copy(
                        available = update,
                        showDialog = manual || !snoozed,
                        needsInstallPermission = false
                    )
                    // One system notification per new version, so Jaafar
                    // hears about it even if he dismisses the dialog.
                    if (prefs.getLong("notified_version", -1L) != update.versionCode &&
                        Engine.settings.value.notificationsEnabled
                    ) {
                        Notifications.updateAvailable(context, update)
                        prefs.edit().putLong("notified_version", update.versionCode).apply()
                    }
                }
            }
        }
    }

    private val NOT_PUBLISHED = UpdateInfo(-1, "", "", "", "", 0)

    private fun fetchManifest(): UpdateInfo? = runCatching {
        val request = Request.Builder().url(AppUpdate.MANIFEST_URL)
            .header("Accept", "application/json")
            .header("Cache-Control", "no-cache")
            .build()
        client.newCall(request).execute().use { response ->
            if (!AppUpdate.isAllowedUrl(response.request.url.toString())) return null
            if (response.code == 404) return NOT_PUBLISHED
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            if (body.contentLength() > 64 * 1024) return null
            AppUpdate.parseManifest(body.string())
        }
    }.getOrNull()

    /**
     * Closing the sheet (swipe, scrim, back) hides it without snoozing:
     * only «لاحقاً» postpones this version (Jaafar, 2026-12-29).
     */
    fun hideSheet() {
        _state.value = _state.value.copy(showDialog = false)
    }

    /** "Later": hide the dialog and snooze this version for a day. */
    fun snooze(context: Context) {
        val info = _state.value.available
        if (info != null) {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong("snoozed_version", info.versionCode)
                .putLong("snooze_until", System.currentTimeMillis() + SNOOZE_MS)
                .apply()
        }
        _state.value = _state.value.copy(showDialog = false)
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** Opens the system screen where Jaafar allows TRISM+ to install. */
    fun openInstallPermissionSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { Engine.showMessage(tr("تعذّر فتح إعدادات التثبيت")) }
    }

    /**
     * Download + verify + open the system installer. The installer
     * itself asks Jaafar to confirm; nothing installs silently.
     */
    fun startUpdate(context: Context) {
        val info = _state.value.available ?: return
        if (_state.value.downloading) return
        val appContext = context.applicationContext
        if (!canInstall(appContext)) {
            _state.value = _state.value.copy(needsInstallPermission = true, showDialog = true)
            return
        }
        _state.value = _state.value.copy(
            downloading = true, progressPercent = -1,
            needsInstallPermission = false, showDialog = true
        )
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                downloadAndVerify(appContext, info) { percent ->
                    _state.value = _state.value.copy(progressPercent = percent)
                }
            }
            _state.value = _state.value.copy(downloading = false, progressPercent = -1)
            outcome.fold(
                onSuccess = { apk ->
                    _state.value = _state.value.copy(showDialog = false)
                    openInstaller(context, apk)
                },
                onFailure = { error ->
                    Engine.showMessage(
                        tr("فشل التحديث: ${error.message ?: "خطأ غير معروف"}")
                    )
                }
            )
        }
    }

    /**
     * Resumable update download (Jaafar, 2026-12-21): the .part file
     * survives a network drop / app restart and the next attempt
     * continues with a Range request instead of restarting at 0%.
     * The SHA-256 is computed over the whole file (existing part is
     * re-hashed first), and a hash mismatch deletes the part.
     */
    private fun downloadAndVerify(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<File> = runCatching {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val part = File(dir, "trism-${info.versionCode}-${info.sha256.take(12)}.apk.part")
        val apk = File(dir, "trism-${info.versionCode}.apk")
        // keep a completed verified apk; only replaced after hash check
        if (info.sizeBytes > MAX_APK_BYTES) error(tr("ملف التحديث أكبر من المسموح"))
        if (part.exists() && (part.length() > MAX_APK_BYTES ||
                (info.sizeBytes > 0 && part.length() > info.sizeBytes))) {
            part.delete()
        }
        var lastError: Throwable? = null
        var complete = info.sizeBytes > 0 && part.exists() &&
            part.length() == info.sizeBytes
        var attempt = 0
        while (!complete && attempt < 6) {
            attempt++
            try {
                downloadUpdateRange(info, part, onProgress)
                complete = true
            } catch (error: java.io.IOException) {
                // Network dropped: keep the .part and resume.
                lastError = error
                if (attempt < 6) Thread.sleep(1500L * attempt)
            }
        }
        if (!complete) throw lastError ?: java.io.IOException(tr("انقطع تنزيل التحديث"))
        if (info.sizeBytes > 0 && part.length() != info.sizeBytes) {
            part.delete()
            error(tr("حجم ملف التحديث لا يطابق المنشور"))
        }
        val digest = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(info.sha256, ignoreCase = true)) {
            part.delete()
            error(tr("بصمة ملف التحديث لا تطابق المنشور، حُذف"))
        }
        if (!part.renameTo(apk)) error(tr("تعذّر تجهيز ملف التحديث"))
        try {
            verifyApk(context, apk, info)
        } catch (error: Throwable) {
            apk.delete()
            throw error
        }
        apk
    }

    /** One (resumed) transfer; throws IOException on a network drop. */
    private fun downloadUpdateRange(
        info: UpdateInfo,
        part: File,
        onProgress: (Int) -> Unit
    ) {
        val existing = if (part.exists()) part.length() else 0L
        val builder = Request.Builder().url(info.apkUrl)
        if (existing > 0) builder.header("Range", "bytes=$existing-")
        client.newCall(builder.build()).execute().use { response ->
            if (!AppUpdate.isAllowedUrl(response.request.url.toString())) {
                error(tr("رابط التحديث خارج نطاق جعفر، أُوقف"))
            }
            if (response.code == 416 && existing > 0) return // hash decides
            if (!response.isSuccessful) throw java.io.IOException(tr("الخادم أعاد ${response.code}"))
            val append = existing > 0 && response.code == 206
            val body = response.body ?: throw java.io.IOException(tr("رد فارغ من الخادم"))
            val total = when {
                info.sizeBytes > 0 -> info.sizeBytes
                body.contentLength() > 0 ->
                    body.contentLength() + if (append) existing else 0L
                else -> -1L
            }
            if (total > MAX_APK_BYTES) error(tr("ملف التحديث أكبر من المسموح"))
            var written = if (append) existing else 0L
            if (total > 0) {
                onProgress(((written * 100) / total).toInt().coerceIn(0, 100))
            }
            body.byteStream().use { input ->
                java.io.FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > MAX_APK_BYTES) {
                            error(tr("ملف التحديث أكبر من المسموح"))
                        }
                        output.write(buffer, 0, read)
                        if (total > 0) {
                            onProgress(
                                ((written * 100) / total).toInt().coerceIn(0, 100)
                            )
                        }
                    }
                }
            }
            if (total > 0 && written < total) {
                throw java.io.IOException(tr("انقطع تنزيل التحديث"))
            }
        }
    }

    /** Same package, newer version, exact same signing certificate. */
    private fun verifyApk(context: Context, apk: File, info: UpdateInfo) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: error(tr("ملف التحديث ليس APK صالحاً"))
        if (archive.packageName != context.packageName) {
            error(tr("ملف التحديث ليس لتطبيق TRISM+"))
        }
        val (currentCode, _) = currentVersion(context)
        if (versionCodeOf(archive) != info.versionCode ||
            versionCodeOf(archive) <= currentCode
        ) {
            error(tr("إصدار ملف التحديث لا يطابق المنشور"))
        }
        val installed = pm.getPackageInfo(context.packageName, flags)
        if (signingDigests(archive) != signingDigests(installed) ||
            signingDigests(archive).isEmpty()
        ) {
            error(tr("توقيع ملف التحديث مختلف عن التطبيق الحالي، حُذف"))
        }
    }

    private fun signingDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            if (signing.hasMultipleSigners()) signing.apkContentsSigners
            else signing.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION") info.signatures
        } ?: return emptySet()
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun openInstaller(context: Context, apk: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            context.startActivity(intent)
        }.onFailure { Engine.showMessage(tr("تعذّر فتح مثبت النظام")) }
    }
}
