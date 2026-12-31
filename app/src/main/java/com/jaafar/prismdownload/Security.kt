package com.jaafar.prismdownload

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/**
 * Central security policy (2026-12-20 audit fixes). Pure helpers live in
 * [SecurityPolicy] so unit tests can cover them without Android; the
 * AndroidKeyStore wrappers live in [SecretVault].
 */
object SecurityPolicy {
    private val SENSITIVE_HEADERS = setOf(
        "cookie", "authorization", "proxy-authorization", "x-api-key"
    )

    fun hostOf(url: String?): String =
        runCatching { URL(url.orEmpty()).host ?: "" }.getOrDefault("")
            .lowercase(Locale.US)

    fun schemeOf(url: String?): String =
        runCatching { URL(url.orEmpty()).protocol ?: "" }.getOrDefault("")
            .lowercase(Locale.US)

    /** True when following [to] from [from] would drop TLS. */
    fun isHttpsDowngrade(from: String?, to: String?): Boolean =
        schemeOf(from) == "https" && schemeOf(to) == "http"

    fun sameHost(a: String?, b: String?): Boolean {
        val ha = hostOf(a)
        return ha.isNotBlank() && ha == hostOf(b)
    }

    /** HTTP credentials belong to an origin, not merely a host name. */
    fun sameOrigin(a: String?, b: String?): Boolean {
        val first = runCatching { URL(a.orEmpty()) }.getOrNull() ?: return false
        val second = runCatching { URL(b.orEmpty()) }.getOrNull() ?: return false
        fun effectivePort(url: URL): Int = if (url.port >= 0) url.port else when (url.protocol.lowercase(Locale.US)) {
            "http" -> 80
            "https" -> 443
            "ftp" -> 21
            "ftps" -> 990
            else -> -1
        }
        return first.protocol.equals(second.protocol, ignoreCase = true) &&
            first.host.equals(second.host, ignoreCase = true) &&
            effectivePort(first) == effectivePort(second)
    }

    /**
     * Multi-label public suffixes (ICANN section, common cases). The
     * generic ccTLD rule below covers the long tail (com.sy, net.lb,
     * org.eg, ...): a generic second-level label under a two-letter
     * country TLD is a public suffix, so a.com.sy and b.com.sy are
     * different sites. This list keeps the well-known ones explicit.
     */
    private val MULTI_LABEL_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au",
        "org.au", "co.nz", "com.br", "com.tr", "co.jp", "co.kr",
        "com.cn", "com.tw", "com.hk", "co.in", "com.mx", "com.ar",
        "com.co", "com.eg", "com.sa", "com.ae", "co.za", "com.sy",
        "net.sy", "org.sy", "gov.sy", "edu.sy", "com.lb", "net.lb",
        "org.lb", "gov.lb", "edu.lb", "com.jo", "com.iq", "com.kw",
        "com.qa", "com.bh", "com.om", "com.ye", "com.ps", "com.ly",
        "com.dz", "com.tn", "com.ma", "com.sd", "co.il", "org.il",
        "ac.il", "gov.il", "k12.ca.us", "k12.ny.us"
    )

    /** Generic second-level labels that are public suffixes under ccTLDs. */
    private val GENERIC_CC_SLD = setOf(
        "com", "net", "org", "gov", "edu", "ac", "co", "ne", "or",
        "go", "mil", "info", "biz", "name", "pro", "sch", "school",
        "k12", "gob", "govt", "res", "firm", "ind", "gen", "asso"
    )

    /**
     * Private-section public suffixes: shared hosting/CDN platforms
     * where each tenant subdomain is a different site. A cookie for
     * one tenant must never follow to another (a.github.io is not
     * b.github.io; bucket1.s3.amazonaws.com is not bucket2...).
     */
    private val PRIVATE_SUFFIXES = setOf(
        "github.io", "gitlab.io", "bitbucket.io", "sourceforge.io",
        "vercel.app", "netlify.app", "pages.dev", "workers.dev",
        "r2.dev", "herokuapp.com", "firebaseapp.com", "web.app",
        "appspot.com", "azurewebsites.net", "cloudapp.azure.com",
        "cloudfront.net", "azureedge.net", "akamaihd.net",
        "s3.amazonaws.com", "s3-website-us-east-1.amazonaws.com",
        "s3-website-us-west-1.amazonaws.com",
        "s3-website-us-west-2.amazonaws.com",
        "s3-website-eu-west-1.amazonaws.com",
        "blob.core.windows.net", "file.core.windows.net",
        "queue.core.windows.net", "table.core.windows.net",
        "deno.dev", "fly.dev", "railway.app", "onrender.com",
        "repl.co", "replit.dev", "glitch.me", "surge.sh",
        "githubusercontent.com", "gitlab-static.net",
        "storage.googleapis.com", "googleusercontent.com",
        "blogspot.com", "wordpress.com", "tumblr.com",
        "duckdns.org", "no-ip.org", "dyndns.org", "ngrok.io",
        "ngrok-free.app", "trycloudflare.com", "loca.lt"
    )

    /**
     * Registrable domain (eTLD+1) for cookie scoping. Handles common
     * multi-label ICANN suffixes, the generic ccTLD second-level rule
     * (com.sy etc.), and private hosting suffixes (github.io,
     * vercel.app, s3.amazonaws.com, ...), so unrelated tenants of a
     * shared platform are never treated as the same site. Unknown
     * exotic suffixes fall back to the last two labels; cookies still
     * never cross to a wholly unrelated registrable domain.
     */
    fun registrableDomain(host: String?): String {
        val clean = host.orEmpty().trim().trim('.').lowercase(Locale.US)
        if (clean.isBlank() || clean.all { it.isDigit() || it == '.' } ||
            ':' in clean
        ) return clean
        val labels = clean.split('.').filter { it.isNotBlank() }
        if (labels.size <= 2) return labels.joinToString(".")

        // Private suffix: registrable = one label + the suffix.
        // Longest match wins (blob.core.windows.net over windows.net).
        val privateSuffix = PRIVATE_SUFFIXES
            .filter { clean == it || clean.endsWith(".$it") }
            .maxByOrNull { it.length }
        if (privateSuffix != null) {
            if (clean == privateSuffix) return clean
            val suffixLabels = privateSuffix.split('.').size
            return labels.takeLast(suffixLabels + 1).joinToString(".")
        }
        // Regional S3 endpoints: bucket.s3.<region>.amazonaws.com and
        // bucket.s3-<region>.amazonaws.com are per-bucket sites.
        if (labels.size >= 5 && labels[labels.size - 2] == "amazonaws" &&
            labels.last() == "com" &&
            (labels[labels.size - 4] == "s3" ||
                labels[labels.size - 4].startsWith("s3-"))
        ) {
            return labels.takeLast(5).joinToString(".")
        }

        val suffix2 = labels.takeLast(2).joinToString(".")
        val isCcMultiLabel = labels.last().length == 2 &&
            labels[labels.size - 2] in GENERIC_CC_SLD
        return if (suffix2 in MULTI_LABEL_SUFFIXES || isCcMultiLabel) {
            labels.takeLast(3).joinToString(".")
        } else suffix2
    }

    /**
     * Same site (same registrable domain), e.g. media.example.com and
     * cdn.example.com. Cookies are domain-scoped in browsers, so a
     * captured Cookie may follow HLS/DASH segments to a sibling CDN
     * host; Authorization/API keys remain exact-host only.
     */
    fun sameSite(a: String?, b: String?): Boolean {
        val da = registrableDomain(hostOf(a))
        return da.isNotBlank() && da == registrableDomain(hostOf(b))
    }

    fun sameSiteHosts(a: String?, b: String?): Boolean {
        val da = registrableDomain(a)
        return da.isNotBlank() && da == registrableDomain(b)
    }

    fun isSensitiveHeader(name: String): Boolean =
        name.trim().lowercase(Locale.US) in SENSITIVE_HEADERS

    /** Remove Cookie/Authorization-style lines from a header block. */
    fun stripSensitiveHeaders(headers: String): String =
        headers.lines().filter { line ->
            val name = line.substringBefore(':', "").trim()
            name.isNotBlank() && !isSensitiveHeader(name)
        }.joinToString("\n")

    /**
     * Headers safe to send to [targetUrl] for a download whose own URL is
     * [itemUrl]. Authorization/API keys are exact-host only. A captured
     * Cookie may follow to a sibling CDN host on the same registrable
     * domain (browser cookie scope), which keeps legitimate HLS/DASH
     * segment downloads working; unrelated hosts receive neither.
     * Host/Content-Length are never taken from stored header text.
     */
    fun headersForTarget(
        headers: String,
        itemUrl: String,
        targetUrl: String
    ): List<Pair<String, String>> {
        val exactOrigin = sameOrigin(itemUrl, targetUrl)
        val cookieAllowed = (exactOrigin || sameSite(itemUrl, targetUrl)) &&
            !isHttpsDowngrade(itemUrl, targetUrl)
        return headers.lines().mapNotNull { line ->
            val parts = line.split(":", limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val name = parts[0].trim()
            val value = parts[1].trim()
            if (name.isBlank() || value.isBlank()) return@mapNotNull null
            val lower = name.lowercase(Locale.US)
            if (lower == "host" || lower == "content-length" ||
                lower == "connection" || lower == "transfer-encoding"
            ) return@mapNotNull null
            if (isSensitiveHeader(name)) {
                val allowed = if (lower == "cookie") cookieAllowed else exactOrigin
                if (!allowed) return@mapNotNull null
            }
            name to value
        }
    }

    /**
     * A torrent-supplied relative path is safe only when it cannot escape
     * the save directory: no absolute paths, no drive letters, no `..`
     * segment, no backslash traversal, no NUL.
     */
    fun isSafeTorrentPath(path: String?): Boolean {
        val raw = path?.trim().orEmpty()
        if (raw.isBlank() || raw.contains('\u0000')) return false
        if (raw.startsWith("/") || raw.startsWith("\\")) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(raw)) return false
        val segments = raw.replace('\\', '/').split('/')
        return segments.none { it == ".." } &&
            segments.any { it.isNotBlank() && it != "." }
    }

    /** Canonical containment check (symlinks resolved where possible). */
    fun isPathInside(child: File, parent: File): Boolean {
        val childPath = runCatching { child.canonicalPath }
            .getOrDefault(child.absolutePath)
        val parentPath = runCatching { parent.canonicalPath }
            .getOrDefault(parent.absolutePath)
        return childPath == parentPath ||
            childPath.startsWith(parentPath + File.separator)
    }

    /** Join [relative] under [parent], or null when it would escape. */
    fun safeChild(parent: File, relative: String): File? {
        if (!isSafeTorrentPath(relative)) return null
        val child = File(parent, relative.replace('\\', '/'))
        return if (isPathInside(child, parent) &&
            runCatching { child.canonicalPath }.getOrDefault("") !=
            runCatching { parent.canonicalPath }.getOrDefault("")
        ) child else null
    }

    /** Read at most [maxBytes]; null when the stream is larger. */
    fun readLimited(input: InputStream, maxBytes: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            if (out.size() + read > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}

/** Sliding-window limiter for exported activities (share/VIEW floods). */
class RateLimiter(
    private val maxEvents: Int,
    private val windowMs: Long
) {
    private val events = HashMap<String, ArrayDeque<Long>>()

    @Synchronized
    fun allow(key: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val deque = events.getOrPut(key) { ArrayDeque() }
        while (deque.isNotEmpty() && nowMs - deque.first() >= windowMs) {
            deque.removeFirst()
        }
        if (deque.size >= maxEvents) return false
        deque.addLast(nowMs)
        return true
    }
}

object ExternalIntents {
    // Generous for real sharing, tight enough to stop an app flooding
    // the share sheet / confirmation dialog in a loop.
    private val limiter = RateLimiter(maxEvents = 10, windowMs = 60_000L)

    fun allow(key: String): Boolean = limiter.allow(key)
}

/**
 * Vault PIN verifier: PBKDF2-HMAC-SHA256 with a per-device random salt.
 * Record format: pbkdf2-sha256$<iterations>$<salt b64>$<hash b64>.
 * Legacy records were a single SHA-256 of "jaafar-prism:<pin>"; they are
 * verified once by [verifyLegacy] and upgraded on success by the caller.
 */
object PinHasher {
    const val ITERATIONS = 310_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    fun createRecord(pin: String, iterations: Int = ITERATIONS): String {
        // An empty PIN can never be hashed: Android's BouncyCastle PBKDF2
        // throws IllegalArgumentException("password empty"), which used to
        // crash the app from a button tap (vc1009 crash, 2026-12-31).
        if (pin.isEmpty()) return ""
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val hash = derive(pin, salt, iterations)
        val encoder = Base64.getEncoder()
        return "pbkdf2-sha256\$$iterations\$" +
            encoder.encodeToString(salt) + "\$" + encoder.encodeToString(hash)
    }

    fun verify(pin: String, record: String?): Boolean {
        // Never hand PBKDF2 an empty password (crash guard, 2026-12-31).
        if (pin.isEmpty()) return false
        val parts = record?.split('$') ?: return false
        if (parts.size != 4 || parts[0] != "pbkdf2-sha256") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations !in 1..2_000_000) return false
        val salt = runCatching { Base64.getDecoder().decode(parts[2]) }
            .getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[3]) }
            .getOrNull() ?: return false
        if (salt.isEmpty() || expected.isEmpty()) return false
        return MessageDigest.isEqual(expected, derive(pin, salt, iterations))
    }

    fun verifyLegacy(pin: String, legacyHash: String?): Boolean {
        if (legacyHash.isNullOrBlank()) return false
        val actual = Checksums.sha256Text("jaafar-prism:$pin")
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            legacyHash.toByteArray(Charsets.UTF_8)
        )
    }

    /**
     * Security answer ("forgot PIN"): stored hashed with its own salt and
     * never in plain text. Comparison normalises the text first so that
     * spacing, Latin case, Arabic alef/ya/ta-marbuta forms and diacritics
     * do not matter.
     */
    fun createAnswerRecord(answer: String, iterations: Int = ITERATIONS): String =
        createRecord(normalizeAnswer(answer), iterations)

    fun verifyAnswer(answer: String, record: String?): Boolean {
        val normalised = normalizeAnswer(answer)
        if (normalised.isEmpty()) return false
        return runCatching { verify(normalised, record) }.getOrDefault(false)
    }

    fun normalizeAnswer(raw: String): String {
        val lower = raw.trim().lowercase()
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            when (ch) {
                '\u0623', '\u0625', '\u0622', '\u0671' -> sb.append('\u0627')
                '\u0649' -> sb.append('\u064A')
                '\u0629' -> sb.append('\u0647')
                '\u0640' -> Unit
                in '\u064B'..'\u0652' -> Unit
                in '\u06D6'..'\u06ED' -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    /** Recovery code (2026-12-31): 12 chars in 3 groups, no 0/O/1/I. */
    fun generateRecoveryCode(): String {
        val random = SecureRandom()
        val sb = StringBuilder(14)
        for (i in 0 until 12) {
            if (i > 0 && i % 4 == 0) sb.append('-')
            sb.append(RECOVERY_ALPHABET[random.nextInt(RECOVERY_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun normalizeRecovery(raw: String): String =
        raw.uppercase().filter { it.isLetterOrDigit() }

    fun createRecoveryRecord(code: String): String =
        createRecord(normalizeRecovery(code))

    fun verifyRecovery(code: String, record: String?): Boolean {
        val normalised = normalizeRecovery(code)
        if (normalised.isEmpty()) return false
        return runCatching { verify(normalised, record) }.getOrDefault(false)
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        if (pin.isEmpty() || salt.isEmpty()) return ByteArray(0)
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            runCatching {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).encoded
            }.getOrDefault(ByteArray(0))
        } finally {
            spec.clearPassword()
        }
    }
}

/**
 * Chunked AES-256-GCM file encryption for the vault. Current format:
 * magic "TRSMV2\n", then repeated [12-byte IV][4-byte length][ciphertext]
 * chunks of at most 1 MiB of plaintext. The vault file name and chunk
 * index are bound as GCM AAD, so swapping two encrypted files (or
 * reordering chunks) fails authentication. Legacy "TRSMV1\n" files
 * (no AAD) still decrypt and are upgraded when next encrypted.
 * Streaming: memory use stays bounded for large files.
 */
object VaultCrypto {
    private val MAGIC_V1 = "TRSMV1\n".toByteArray(Charsets.UTF_8)
    private val MAGIC_V2 = "TRSMV2\n".toByteArray(Charsets.UTF_8)
    private const val CHUNK_BYTES = 1024 * 1024
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isEncrypted(file: File): Boolean {
        if (!file.isFile || file.length() < MAGIC_V2.size) return false
        return runCatching {
            file.inputStream().use { input ->
                val head = ByteArray(MAGIC_V2.size)
                var read = 0
                while (read < head.size) {
                    val n = input.read(head, read, head.size - read)
                    if (n <= 0) break
                    read += n
                }
                read == head.size &&
                    (head.contentEquals(MAGIC_V2) ||
                        head.contentEquals(MAGIC_V1))
            }
        }.getOrDefault(false)
    }

    private fun aad(boundName: String, chunkIndex: Long): ByteArray =
        "TRSMV2\n$boundName\n$chunkIndex".toByteArray(Charsets.UTF_8)

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        boundName: String
    ) {
        require(boundName.isNotBlank()) { "vault file name required" }
        output.write(MAGIC_V2)
        var chunkIndex = 0L
        val buffer = ByteArray(CHUNK_BYTES)
        while (true) {
            var filled = 0
            while (filled < buffer.size) {
                val read = input.read(buffer, filled, buffer.size - filled)
                if (read <= 0) break
                filled += read
            }
            if (filled == 0) break
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            // No IV supplied: the provider (AndroidKeyStore included,
            // which requires randomized encryption) generates a fresh one.
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(aad(boundName, chunkIndex++))
            val iv = cipher.iv
            require(iv != null && iv.size == IV_BYTES) { "unexpected GCM IV" }
            val ciphertext = cipher.doFinal(buffer, 0, filled)
            output.write(iv)
            output.write(
                byteArrayOf(
                    (ciphertext.size ushr 24).toByte(),
                    (ciphertext.size ushr 16).toByte(),
                    (ciphertext.size ushr 8).toByte(),
                    ciphertext.size.toByte()
                )
            )
            output.write(ciphertext)
            if (filled < buffer.size) break
        }
        output.flush()
    }

    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        boundName: String
    ) {
        val magic = ByteArray(MAGIC_V2.size)
        readFully(input, magic)
        val version2 = magic.contentEquals(MAGIC_V2)
        require(version2 || magic.contentEquals(MAGIC_V1)) {
            "not an encrypted vault file"
        }
        if (version2) {
            require(boundName.isNotBlank()) { "vault file name required" }
        }
        var chunkIndex = 0L
        while (true) {
            val iv = ByteArray(IV_BYTES)
            val first = input.read()
            if (first < 0) break
            iv[0] = first.toByte()
            readFully(input, iv, 1, IV_BYTES - 1)
            val lengthBytes = ByteArray(4)
            readFully(input, lengthBytes)
            val length = ((lengthBytes[0].toInt() and 0xff) shl 24) or
                ((lengthBytes[1].toInt() and 0xff) shl 16) or
                ((lengthBytes[2].toInt() and 0xff) shl 8) or
                (lengthBytes[3].toInt() and 0xff)
            require(length in 1..(CHUNK_BYTES + 64)) { "corrupt vault chunk" }
            val ciphertext = ByteArray(length)
            readFully(input, ciphertext)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, key,
                GCMParameterSpec(TAG_BITS, iv)
            )
            if (version2) cipher.updateAAD(aad(boundName, chunkIndex))
            chunkIndex++
            // doFinal verifies the GCM tag: tampered bytes throw here.
            output.write(cipher.doFinal(ciphertext))
        }
        output.flush()
    }

    private fun readFully(
        input: InputStream,
        buffer: ByteArray,
        offset: Int = 0,
        length: Int = buffer.size
    ) {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, offset + read, length - read)
            if (n <= 0) throw IOException("truncated vault file")
            read += n
        }
    }
}

/**
 * AndroidKeyStore-backed AES-256-GCM keys. Two aliases: one encrypts
 * stored download secrets (passwords, cookies, auth headers) inside
 * downloads.json, one encrypts vault files. Keys never leave the
 * keystore; no new dependency is needed. Every call is fail-soft
 * (null) so a keystore problem can never crash a download — callers
 * then simply do not persist the secret.
 */
object SecretVault {
    private const val SECRETS_ALIAS = "trism_secrets_key"
    private const val VAULT_ALIAS = "trism_vault_key"

    @Volatile private var secretsKey: SecretKey? = null
    @Volatile private var vaultKey: SecretKey? = null

    private fun keyFor(alias: String): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return@runCatching it }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }.getOrNull()

    private fun secretsKey(): SecretKey? =
        secretsKey ?: keyFor(SECRETS_ALIAS)?.also { secretsKey = it }

    fun vaultKey(): SecretKey? =
        vaultKey ?: keyFor(VAULT_ALIAS)?.also { vaultKey = it }

    /** "v1:<iv b64>:<ciphertext b64>", or null when encryption is unavailable. */
    fun encryptText(plain: String): String? {
        if (plain.isEmpty()) return ""
        val key = secretsKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv ?: return@runCatching null
            val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val encoder = Base64.getEncoder()
            "v1:" + encoder.encodeToString(iv) + ":" +
                encoder.encodeToString(ciphertext)
        }.getOrNull()
    }

    /**
     * Decrypted secret, "" when none was stored, or null when stored
     * ciphertext exists but cannot be decrypted (keystore reset /
     * restored backup). Callers must surface null and preserve the
     * ciphertext instead of silently treating the secret as empty.
     */
    fun decryptText(stored: String?): String? {
        if (stored.isNullOrEmpty()) return ""
        if (!stored.startsWith("v1:")) return null
        val key = secretsKey() ?: return null
        return runCatching {
            val parts = stored.split(':', limit = 3)
            if (parts.size != 3) return@runCatching null
            val decoder = Base64.getDecoder()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, key,
                GCMParameterSpec(128, decoder.decode(parts[1]))
            )
            String(cipher.doFinal(decoder.decode(parts[2])), Charsets.UTF_8)
        }.getOrNull()
    }
}

/**
 * HttpURLConnection with manual redirect handling: https -> http
 * downgrades are refused, only http/https targets are followed, and
 * sensitive headers are dropped when a redirect crosses to another
 * host. The returned connection is already connected (response code
 * read); callers read its body/headers and disconnect as before.
 */
object SafeHttp {
    fun open(
        url: String,
        headers: List<Pair<String, String>> = emptyList(),
        method: String = "GET",
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 15_000,
        maxRedirects: Int = 5
    ): HttpURLConnection {
        val originalHost = SecurityPolicy.hostOf(url)
        var current = url
        var currentMethod = method
        repeat(maxRedirects + 1) { hop ->
            val scheme = SecurityPolicy.schemeOf(current)
            require(scheme == "http" || scheme == "https") {
                "unsupported scheme: $scheme"
            }
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.requestMethod = currentMethod
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            val currentHost = SecurityPolicy.hostOf(current)
            val exactHost = currentHost == originalHost
            val cookieAllowed = exactHost ||
                SecurityPolicy.sameSiteHosts(originalHost, currentHost)
            headers.forEach { (name, value) ->
                if (SecurityPolicy.isSensitiveHeader(name)) {
                    val allowed = if (
                        name.trim().lowercase(Locale.US) == "cookie"
                    ) cookieAllowed else exactHost
                    if (!allowed) return@forEach
                }
                runCatching { connection.setRequestProperty(name, value) }
            }
            val code = connection.responseCode
            val location = connection.getHeaderField("Location")
            if (code !in setOf(301, 302, 303, 307, 308) ||
                location.isNullOrBlank() || hop == maxRedirects
            ) {
                return connection
            }
            val next = runCatching {
                URI(current).resolve(location).toString()
            }.getOrDefault(location)
            connection.disconnect()
            if (SecurityPolicy.isHttpsDowngrade(current, next)) {
                throw IOException("blocked https to http redirect")
            }
            if (code == 303) currentMethod = "GET"
            current = next
        }
        throw IOException("too many redirects")
    }
}
