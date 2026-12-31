package com.jaafar.prismdownload

import android.os.SystemClock
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class Store(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val securePrefs: SharedPreferences = appContext.getSharedPreferences("secure_settings", Context.MODE_PRIVATE)
    private val downloadsFile = File(appContext.filesDir, "downloads.json")

    /** True when the loaded file still held plaintext secrets (pre-fix). */
    @Volatile var hadLegacyPlaintextSecrets: Boolean = false
        private set

    /** Stored secrets that could not be decrypted on the last load. */
    @Volatile var undecryptableSecretCount: Int = 0
        private set

    @Synchronized
    fun loadDownloads(): MutableList<DownloadItem> {
        // Main file first, then the temp/backup copies: a process death
        // mid-save must not lose the whole download list (or resurrect a
        // completed download as paused).
        val candidates = listOf(
            downloadsFile,
            File(appContext.filesDir, "downloads.json.tmp"),
            File(appContext.filesDir, "downloads.json.bak")
        )
        for (candidate in candidates) {
            if (!candidate.isFile || candidate.length() <= 0L) continue
            val loaded = runCatching {
                val array = JSONArray(candidate.readText())
                MutableList(array.length()) { index -> itemFromJson(array.getJSONObject(index)) }
            }.getOrNull()
            if (loaded != null) return loaded
        }
        return mutableListOf()
    }

    @Synchronized
    fun saveDownloads(items: List<DownloadItem>) {
        val array = JSONArray()
        items.forEach { array.put(itemToJson(it)) }
        val temp = File(appContext.filesDir, "downloads.json.tmp")
        val backup = File(appContext.filesDir, "downloads.json.bak")
        // Write + fsync the temp file, keep the previous good copy as a
        // backup, then rename over the main file. Never delete-then-rename:
        // a crash in that window used to erase downloads.json entirely.
        FileOutputStream(temp).use { out ->
            out.write(array.toString().toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!temp.renameTo(downloadsFile)) {
            temp.copyTo(downloadsFile, overwrite = true)
            temp.delete()
        }
        // Backup is a copy of the NEW file, never the previous one: the
        // previous file may still hold pre-fix plaintext secrets, and
        // copying it to .bak would keep them on disk after migration.
        runCatching { downloadsFile.copyTo(backup, overwrite = true) }
    }

    fun loadSettings(): AppSettings = AppSettings(
        maxConcurrent = prefs.getInt("maxConcurrent", 3).coerceIn(1, 30),
        defaultConnections = prefs.getInt("defaultConnections", 8).coerceIn(1, 32),
        globalSpeedLimitBps = prefs.getLong("globalSpeedLimitBps", 0L),
        wifiOnly = prefs.getBoolean("wifiOnly", false),
        clipboardMonitor = prefs.getBoolean("clipboardMonitor", false),
        notifySound = prefs.getBoolean("notifySound", true),
        notifyVibration = prefs.getBoolean("notifyVibration", true),
        hapticsEnabled = prefs.getBoolean("hapticsEnabled", true),
        autoRetry = prefs.getBoolean("autoRetry", true),
        maxRetries = prefs.getInt("maxRetries", 5).coerceIn(0, 100),
        retryDelaySeconds = prefs.getInt("retryDelaySeconds", 10).coerceIn(1, 3600),
        downloadFolderName = DownloadPaths.appFolder(
                prefs.getString("downloadFolderName", DownloadPaths.APP_FOLDER)
            ),
        customDownloadTreeUri = prefs.getString("customDownloadTreeUri", "") ?: "",
        customDownloadTreeLabel = prefs.getString("customDownloadTreeLabel", "") ?: "",
        advancedMethod = prefs.getBoolean("advancedMethod", false),
        useProxy = prefs.getBoolean("useProxy", false),
        torrentEnabled = prefs.getBoolean("torrentEnabled", true),
        sequentialDownload = prefs.getBoolean("sequentialDownload", false),
        wakeLock = prefs.getBoolean("wakeLock", true),
        wifiLock = prefs.getBoolean("wifiLock", true),
        notificationsEnabled = prefs.getBoolean("notificationsEnabled", true),
        theme = P.normalizeTheme(prefs.getString("theme", "system")),
        themeId = Themes.byId(prefs.getString("themeId", "original")).id,
        themeMode = Themes.normalizeMode(prefs.getString("themeMode", "auto")),
        themeStyle = Themes.normalizeStyle(prefs.getString("themeStyle", "board")),
        toastStyle = ToastStyle.normalize(prefs.getString("toastStyle", "classic")),
        language = L10n.normalize(prefs.getString("language", "ar")),
        dataLimitMb = prefs.getLong("dataLimitMb", 0L),
        autoCategorize = prefs.getBoolean("autoCategorize", true),
        restartNonResumable = prefs.getBoolean("restartNonResumable", false)
    )

    fun saveSettings(settings: AppSettings) {
        prefs.edit()
            .putInt("maxConcurrent", settings.maxConcurrent)
            .putInt("defaultConnections", settings.defaultConnections)
            .putLong("globalSpeedLimitBps", settings.globalSpeedLimitBps)
            .putBoolean("wifiOnly", settings.wifiOnly)
            .putBoolean("clipboardMonitor", settings.clipboardMonitor)
            .putBoolean("notifySound", settings.notifySound)
            .putBoolean("notifyVibration", settings.notifyVibration)
            .putBoolean("hapticsEnabled", settings.hapticsEnabled)
            .putBoolean("autoRetry", settings.autoRetry)
            .putInt("maxRetries", settings.maxRetries)
            .putInt("retryDelaySeconds", settings.retryDelaySeconds)
            .putString("downloadFolderName", settings.downloadFolderName)
            .putString("customDownloadTreeUri", settings.customDownloadTreeUri)
            .putString("customDownloadTreeLabel", settings.customDownloadTreeLabel)
            .putBoolean("advancedMethod", settings.advancedMethod)
            .putBoolean("useProxy", settings.useProxy)
            .putBoolean("torrentEnabled", settings.torrentEnabled)
            .putBoolean("sequentialDownload", settings.sequentialDownload)
            .putBoolean("wakeLock", settings.wakeLock)
            .putBoolean("wifiLock", settings.wifiLock)
            .putBoolean("notificationsEnabled", settings.notificationsEnabled)
            .putString("theme", settings.theme)
            .putString("themeId", settings.themeId)
            .putString("themeMode", settings.themeMode)
            .putString("themeStyle", settings.themeStyle)
            .putString("toastStyle", settings.toastStyle)
            .putString("language", settings.language)
            .putLong("dataLimitMb", settings.dataLimitMb)
            .putBoolean("autoCategorize", settings.autoCategorize)
            .putBoolean("restartNonResumable", settings.restartNonResumable)
            .apply()
    }

    fun bookmarks(): MutableList<String> = stringList("bookmarks")
    fun history(): MutableList<String> = stringList("history")
    fun saveBookmarks(values: List<String>) = saveStringList("bookmarks", values.distinct().take(300))
    fun saveHistory(values: List<String>) = saveStringList("history", values.distinct().take(300))

    // vc100: the browser's open tabs survive a cold start. Only the
    // URL list and the active index are stored — never cookies or any
    // session data, so restoring tabs can never sign the user out.
    fun saveTabs(urls: List<String>, activeIndex: Int) {
        saveStringList("tabs", urls.filter { it.startsWith("http") }.take(20))
        prefs.edit().putInt("tabs_active", activeIndex.coerceAtLeast(0)).apply()
    }

    fun loadTabs(): Pair<List<String>, Int> {
        val urls = stringList("tabs").filter { it.startsWith("http") }
        return urls to prefs.getInt("tabs_active", 0)
    }

    private fun stringList(key: String): MutableList<String> {
        val raw = prefs.getString(key, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { array.optString(it) }.filter { it.isNotBlank() }.toMutableList()
        } catch (_: Exception) { mutableListOf() }
    }
    private fun saveStringList(key: String, values: List<String>) {
        prefs.edit().putString(key, JSONArray(values).toString()).apply()
    }

    // Vault PIN: PBKDF2-HMAC-SHA256 with a per-device salt (PinHasher).
    // The old single-SHA-256 record is accepted once and upgraded to
    // PBKDF2 on the first successful verify, so existing PINs keep
    // working and no vault file is lost.
    fun hasVaultPin(): Boolean =
        securePrefs.contains("vault_pin_record") ||
            securePrefs.contains("vault_pin_hash")

    fun setVaultPin(pin: String) {
        // Never store a record for an empty PIN (it can never be verified
        // and PBKDF2 rejects an empty password outright).
        if (pin.isEmpty()) return
        securePrefs.edit()
            .putString("vault_pin_record", PinHasher.createRecord(pin))
            .remove("vault_pin_hash")
            .putInt("vault_fail_count", 0)
            .putLong("vault_lock_until_elapsed", 0L)
            .putLong("vault_lock_start_elapsed", 0L)
            .apply()
    }

    /**
     * vc76: the lock is measured on the monotonic clock. A wall-clock
     * lock could be skipped by changing the device time; a reboot makes
     * elapsedRealtime() smaller than the stored start, and that case
     * keeps the full lock instead of releasing it.
     */
    fun isVaultLocked(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val until = securePrefs.getLong("vault_lock_until_elapsed", 0L)
        if (until <= 0L) return false
        val start = securePrefs.getLong("vault_lock_start_elapsed", 0L)
        if (nowMs < start) return true
        return nowMs < until
    }

    /**
     * Security question for "forgot PIN" (2026-12-31). The answer is stored
     * hashed (PBKDF2, its own salt) and compared after normalisation, so the
     * plain answer never touches disk or prefs.
     */
    fun hasVaultSecurity(): Boolean =
        securePrefs.contains("vault_security_q") && securePrefs.contains("vault_security_a")

    fun vaultSecurityQuestion(): String? =
        securePrefs.getString("vault_security_q", null)?.takeIf { it.isNotBlank() }

    fun setVaultSecurity(question: String, answer: String) {
        val q = question.trim()
        if (q.isEmpty() || PinHasher.normalizeAnswer(answer).isEmpty()) return
        val record = runCatching { PinHasher.createAnswerRecord(answer) }.getOrNull()
        if (record.isNullOrEmpty()) return
        securePrefs.edit()
            .putString("vault_security_q", q)
            .putString("vault_security_a", record)
            .putInt("vault_ans_fail", 0)
            .putLong("vault_ans_lock_until", 0L)
            .putLong("vault_ans_lock_start", 0L)
            .apply()
    }

    /** 3 wrong answers in a row -> 30s wait. Never a permanent lock. */
    fun isVaultAnswerLocked(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val until = securePrefs.getLong("vault_ans_lock_until", 0L)
        if (until <= 0L) return false
        val start = securePrefs.getLong("vault_ans_lock_start", 0L)
        if (nowMs < start) return true
        return nowMs < until
    }

    fun verifyVaultAnswer(answer: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (isVaultAnswerLocked(now)) return false
        val record = securePrefs.getString("vault_security_a", null) ?: return false
        val ok = runCatching { PinHasher.verifyAnswer(answer, record) }.getOrDefault(false)
        if (ok) {
            securePrefs.edit()
                .putInt("vault_ans_fail", 0)
                .putLong("vault_ans_lock_until", 0L)
                .putLong("vault_ans_lock_start", 0L)
                .apply()
            return true
        }
        val fails = securePrefs.getInt("vault_ans_fail", 0) + 1
        val lockMs = if (fails >= 3) 30_000L else 0L
        securePrefs.edit()
            .putInt("vault_ans_fail", if (lockMs > 0L) 0 else fails)
            .putLong("vault_ans_lock_until", if (lockMs > 0L) now + lockMs else 0L)
            .putLong("vault_ans_lock_start", if (lockMs > 0L) now else 0L)
            .apply()
        return false
    }

    fun hasVaultRecovery(): Boolean =
        securePrefs.contains("vault_recovery_record")

    fun setVaultRecovery(record: String) {
        if (record.isEmpty()) return
        securePrefs.edit()
            .putString("vault_recovery_record", record)
            .putInt("vault_rec_fail", 0)
            .putLong("vault_rec_lock_until", 0L)
            .putLong("vault_rec_lock_start", 0L)
            .apply()
    }

    fun isVaultRecoveryLocked(nowMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val until = securePrefs.getLong("vault_rec_lock_until", 0L)
        if (until <= 0L) return false
        val start = securePrefs.getLong("vault_rec_lock_start", 0L)
        if (nowMs < start) return true
        return nowMs < until
    }

    fun verifyVaultRecovery(code: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (isVaultRecoveryLocked(now)) return false
        val record = securePrefs.getString("vault_recovery_record", null) ?: return false
        val ok = runCatching { PinHasher.verifyRecovery(code, record) }.getOrDefault(false)
        if (ok) {
            securePrefs.edit()
                .putInt("vault_rec_fail", 0)
                .putLong("vault_rec_lock_until", 0L)
                .putLong("vault_rec_lock_start", 0L)
                .apply()
            return true
        }
        val fails = securePrefs.getInt("vault_rec_fail", 0) + 1
        val lockMs = if (fails >= 3) 30_000L else 0L
        securePrefs.edit()
            .putInt("vault_rec_fail", if (lockMs > 0L) 0 else fails)
            .putLong("vault_rec_lock_until", if (lockMs > 0L) now + lockMs else 0L)
            .putLong("vault_rec_lock_start", if (lockMs > 0L) now else 0L)
            .apply()
        return false
    }

    /** Last resort: forget the PIN, the security question and the code. */
    fun clearVaultCredentials() {
        securePrefs.edit()
            .remove("vault_pin_record")
            .remove("vault_pin_hash")
            .remove("vault_security_q")
            .remove("vault_security_a")
            .remove("vault_recovery_record")
            .putInt("vault_fail_count", 0)
            .putInt("vault_ans_fail", 0)
            .putInt("vault_rec_fail", 0)
            .putLong("vault_lock_until_elapsed", 0L)
            .putLong("vault_lock_start_elapsed", 0L)
            .putLong("vault_ans_lock_until", 0L)
            .putLong("vault_ans_lock_start", 0L)
            .putLong("vault_rec_lock_until", 0L)
            .putLong("vault_rec_lock_start", 0L)
            .apply()
    }

    fun verifyVaultPin(pin: String): Boolean {
        if (pin.isEmpty()) return false
        val now = SystemClock.elapsedRealtime()
        if (isVaultLocked(now)) return false
        val record = securePrefs.getString("vault_pin_record", null)
        val ok = if (record != null) {
            PinHasher.verify(pin, record)
        } else {
            val legacy = securePrefs.getString("vault_pin_hash", null)
            if (!PinHasher.verifyLegacy(pin, legacy)) false
            else {
                // Correct legacy PIN: upgrade the stored verifier immediately.
                setVaultPin(pin)
                true
            }
        }
        if (ok) {
            securePrefs.edit()
                .putInt("vault_fail_count", 0)
                .putLong("vault_lock_until_elapsed", 0L)
                .putLong("vault_lock_start_elapsed", 0L)
                .apply()
            return true
        }
        val fails = securePrefs.getInt("vault_fail_count", 0) + 1
        val lockMs = VaultLockout.lockMsAfterFailures(fails)
        securePrefs.edit()
            .putInt("vault_fail_count", fails)
            .putLong(
                "vault_lock_until_elapsed",
                if (lockMs > 0L) now + lockMs else 0L
            )
            .putLong(
                "vault_lock_start_elapsed",
                if (lockMs > 0L) now else 0L
            )
            .apply()
        return false
    }

    private fun itemToJson(item: DownloadItem): JSONObject = JSONObject().apply {
        put("id", item.id); put("url", item.url); put("fileName", item.fileName)
        put("status", item.status.name); put("totalBytes", item.totalBytes)
        put("downloadedBytes", item.downloadedBytes); put("connections", item.connections)
        put("queue", item.queue); put("category", item.category); put("createdAt", item.createdAt)
        put("completedAt", item.completedAt); put("scheduledAt", item.scheduledAt)
        put("activeMillis", item.activeMillis); put("activeSince", item.activeSince)
        put("localPath", item.localPath); put("stagingPath", item.stagingPath)
        put("mediaUri", item.mediaUri); put("mediaUris", JSONArray(item.mediaUris))
        put("error", item.error); put("etag", item.etag)
        put("lastModified", item.lastModified); put("supportsRange", item.supportsRange)
        put("speedLimitBps", item.speedLimitBps)
        // Secrets (headers incl. Cookie/Authorization, credentials) are
        // stored only as AndroidKeyStore AES-GCM ciphertext. When
        // encryption is unavailable the secret is omitted rather than
        // written in plaintext; it stays in memory for this session.
        put("headers", ""); put("headersEnc", encryptOrPreserve(item.headers, item.headersEnc))
        put("username", ""); put("usernameEnc", encryptOrPreserve(item.username, item.usernameEnc))
        put("password", ""); put("passwordEnc", encryptOrPreserve(item.password, item.passwordEnc))
        put("proxyHost", item.proxyHost); put("proxyPort", item.proxyPort)
        put("proxyUsername", ""); put("proxyUsernameEnc", encryptOrPreserve(item.proxyUsername, item.proxyUsernameEnc))
        put("proxyPassword", ""); put("proxyPasswordEnc", encryptOrPreserve(item.proxyPassword, item.proxyPasswordEnc))
        put("checksumAlgorithm", item.checksumAlgorithm); put("expectedChecksum", item.expectedChecksum)
        put("actualChecksum", item.actualChecksum); put("hiddenInVault", item.hiddenInVault)
        put("isHls", item.isHls); put("hlsNextSegment", item.hlsNextSegment)
        put("hlsTotalSegments", item.hlsTotalSegments); put("retryCount", item.retryCount)
        put("isDash", item.isDash); put("dashRepresentationId", item.dashRepresentationId)
        put("dashNextSegment", item.dashNextSegment); put("dashTotalSegments", item.dashTotalSegments)
        put("segmentProgress", JSONArray(item.segmentProgress))
        put("convertToAudio", item.convertToAudio)
        put("muxAudioUrl", item.muxAudioUrl)
        put("muxAudioItag", item.muxAudioItag)
        put("muxAudioBytes", item.muxAudioBytes)
        put("sourceUrl", item.sourceUrl); put("sourceItag", item.sourceItag)
        put("sourceQuality", item.sourceQuality)
        put("sourceVideoId", item.sourceVideoId)
        put("isTorrent", item.isTorrent); put("torrentInfoHash", item.torrentInfoHash)
        put("torrentFiles", JSONArray(item.torrentFiles))
        put("torrentFileSizes", JSONArray(item.torrentFileSizes))
        put("torrentSelectedFiles", JSONArray(item.torrentSelectedFiles))
        put("torrentPeers", item.torrentPeers); put("torrentSeeds", item.torrentSeeds)
        put("torrentUploadSpeedBps", item.torrentUploadSpeedBps)
        put("wifiOnlyMode", item.wifiOnlyMode); put("autoRetryMode", item.autoRetryMode)
        put("advancedMethodMode", item.advancedMethodMode)
        put("refererUrl", item.refererUrl); put("saveFolder", item.saveFolder)
        put("subFolder", item.subFolder)
    }

    // vc74: every save re-encrypted the same headers/credentials for every
    // item through the Keystore (two reports of a ~40s main-thread stall).
    // An unchanged value now reuses its ciphertext; the cache is bounded.
    private val secretCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun encryptOrPreserve(plain: String, preserved: String): String {
        if (plain.isBlank()) return preserved
        secretCache[plain]?.let { return it }
        val fresh = SecretVault.encryptText(plain) ?: return preserved
        if (secretCache.size > 64) secretCache.clear()
        secretCache[plain] = fresh
        return fresh
    }

    private fun itemFromJson(json: JSONObject): DownloadItem {
        val segments = mutableListOf<Long>()
        val array = json.optJSONArray("segmentProgress")
        if (array != null) for (i in 0 until array.length()) segments += array.optLong(i)
        fun stringList(key: String): MutableList<String> {
            val a = json.optJSONArray(key) ?: return mutableListOf()
            return MutableList(a.length()) { a.optString(it) }
        }
        fun longList(key: String): MutableList<Long> {
            val a = json.optJSONArray(key) ?: return mutableListOf()
            return MutableList(a.length()) { a.optLong(it) }
        }
        fun intList(key: String): MutableList<Int> {
            val a = json.optJSONArray(key) ?: return mutableListOf()
            return MutableList(a.length()) { a.optInt(it) }
        }
        val preserved = HashMap<String, String>()
        fun secret(plainKey: String, encKey: String): String {
            val encrypted = json.optString(encKey)
            if (encrypted.isNotBlank()) {
                val decrypted = SecretVault.decryptText(encrypted)
                if (decrypted != null) return decrypted
                // Keystore reset / restored backup: keep the ciphertext
                // verbatim and count it so the user is told, instead of
                // the secret vanishing on the next save.
                preserved[encKey] = encrypted
                undecryptableSecretCount++
                return ""
            }
            val plain = json.optString(plainKey)
            if (plain.isNotBlank()) hadLegacyPlaintextSecrets = true
            return plain
        }
        val status = try { DownloadStatus.valueOf(json.optString("status", "QUEUED")) }
            catch (_: Exception) { DownloadStatus.QUEUED }
        val itemId = json.optString("id").takeIf { it.isNotBlank() }
            ?: java.util.UUID.randomUUID().toString()
        return DownloadItem(
            id = itemId,
            url = json.optString("url"),
            fileName = json.optString("fileName", "download.bin"),
            // A process death during DOWNLOADING becomes PAUSED so the user can resume from saved offsets.
            status = if (status == DownloadStatus.DOWNLOADING || status == DownloadStatus.CONVERTING) DownloadStatus.PAUSED else status,
            totalBytes = json.optLong("totalBytes", -1L),
            downloadedBytes = json.optLong("downloadedBytes", 0L),
            connections = json.optInt("connections", 8).coerceIn(1, 32),
            queue = json.optString("queue", "الافتراضية"),
            category = json.optString("category", "أخرى"),
            createdAt = json.optLong("createdAt", System.currentTimeMillis()),
            completedAt = json.optLong("completedAt", 0L),
            activeMillis = json.optLong("activeMillis", 0L),
            // Process death froze the download as PAUSED above; the
            // timer must not count the dead stretch, so activeSince
            // is dropped on load (progress updates fold it into
            // activeMillis continuously while running).
            activeSince = 0L,
            scheduledAt = json.optLong("scheduledAt", 0L),
            localPath = json.optString("localPath"),
            stagingPath = json.optString("stagingPath", ""),
            mediaUri = json.optString("mediaUri", ""),
            mediaUris = stringList("mediaUris"),
            error = json.optString("error"),
            etag = json.optString("etag"),
            lastModified = json.optString("lastModified"),
            supportsRange = json.optBoolean("supportsRange", false),
            speedLimitBps = json.optLong("speedLimitBps", 0L),
            headers = secret("headers", "headersEnc"),
            username = secret("username", "usernameEnc"),
            password = secret("password", "passwordEnc"),
            proxyHost = json.optString("proxyHost"),
            proxyPort = json.optInt("proxyPort", 0),
            proxyUsername = secret("proxyUsername", "proxyUsernameEnc"),
            proxyPassword = secret("proxyPassword", "proxyPasswordEnc"),
            checksumAlgorithm = json.optString("checksumAlgorithm", "SHA-256"),
            expectedChecksum = json.optString("expectedChecksum"),
            actualChecksum = json.optString("actualChecksum"),
            hiddenInVault = json.optBoolean("hiddenInVault", false),
            isHls = json.optBoolean("isHls", false),
            hlsNextSegment = json.optInt("hlsNextSegment", 0),
            hlsTotalSegments = json.optInt("hlsTotalSegments", 0),
            isDash = json.optBoolean("isDash", false),
            dashRepresentationId = json.optString("dashRepresentationId", ""),
            dashNextSegment = json.optInt("dashNextSegment", 0),
            dashTotalSegments = json.optInt("dashTotalSegments", 0),
            segmentProgress = segments,
            retryCount = json.optInt("retryCount", 0),
            convertToAudio = json.optString("convertToAudio", ""),
            muxAudioUrl = json.optString("muxAudioUrl", ""),
            muxAudioItag = json.optString("muxAudioItag", ""),
            muxAudioBytes = json.optLong("muxAudioBytes", -1L),
            sourceUrl = json.optString("sourceUrl", ""),
            sourceItag = json.optString("sourceItag", ""),
            sourceQuality = json.optString("sourceQuality", ""),
            sourceVideoId = json.optString("sourceVideoId", ""),
            isTorrent = json.optBoolean("isTorrent", false),
            torrentInfoHash = json.optString("torrentInfoHash", ""),
            torrentFiles = stringList("torrentFiles"),
            torrentFileSizes = longList("torrentFileSizes"),
            torrentSelectedFiles = intList("torrentSelectedFiles"),
            torrentPeers = json.optInt("torrentPeers", 0),
            torrentSeeds = json.optInt("torrentSeeds", 0),
            torrentUploadSpeedBps = json.optLong("torrentUploadSpeedBps", 0L),
            wifiOnlyMode = json.optInt("wifiOnlyMode", -1),
            autoRetryMode = json.optInt("autoRetryMode", -1),
            advancedMethodMode = json.optInt("advancedMethodMode", -1),
            refererUrl = json.optString("refererUrl", ""),
            saveFolder = json.optString("saveFolder", ""),
            subFolder = json.optString("subFolder", ""),
            headersEnc = preserved["headersEnc"].orEmpty(),
            usernameEnc = preserved["usernameEnc"].orEmpty(),
            passwordEnc = preserved["passwordEnc"].orEmpty(),
            proxyUsernameEnc = preserved["proxyUsernameEnc"].orEmpty(),
            proxyPasswordEnc = preserved["proxyPasswordEnc"].orEmpty()
        )
    }
}
