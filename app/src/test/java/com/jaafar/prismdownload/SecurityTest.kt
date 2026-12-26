package com.jaafar.prismdownload

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.KeyGenerator

/** Pure-logic tests for the 2026-12-20 security audit fixes. */
class SecurityTest {

    @Test
    fun httpsDowngradeDetected() {
        assertTrue(
            SecurityPolicy.isHttpsDowngrade(
                "https://example.com/file.zip", "http://example.com/file.zip"
            )
        )
        assertFalse(
            SecurityPolicy.isHttpsDowngrade(
                "http://example.com/file.zip", "https://example.com/file.zip"
            )
        )
        assertFalse(
            SecurityPolicy.isHttpsDowngrade(
                "https://example.com/a", "https://cdn.example.com/a"
            )
        )
    }

    @Test
    fun credentialsRequireTheSameOrigin() {
        val headers = "Authorization: Bearer secret\nProxy-Authorization: Basic secret\nX-API-Key: secret\nCookie: session=secret"
        assertTrue(SecurityPolicy.sameOrigin("https://example.com/file", "https://example.com:443/other"))
        assertFalse(SecurityPolicy.sameOrigin("https://example.com/file", "https://example.com:8443/other"))
        assertFalse(SecurityPolicy.sameOrigin("https://example.com/file", "http://example.com/file"))

        val differentPort = SecurityPolicy.headersForTarget(
            headers, "https://example.com/file", "https://example.com:8443/other"
        ).map { it.first.lowercase() }
        assertFalse("authorization" in differentPort)
        assertFalse("proxy-authorization" in differentPort)
        assertFalse("x-api-key" in differentPort)

        val downgrade = SecurityPolicy.headersForTarget(
            headers, "https://example.com/file", "http://example.com/file"
        ).map { it.first.lowercase() }
        assertFalse("cookie" in downgrade)
    }

    @Test
    fun sensitiveHeadersOnlyForDownloadHost() {
        val headers = "User-Agent: Test\nReferer: https://page.example/\n" +
            "Cookie: session=abc\nAuthorization: Basic xyz\nHost: evil.example"
        val sameHost = SecurityPolicy.headersForTarget(
            headers,
            "https://media.example.com/movie.mp4",
            "https://media.example.com/movie.mp4"
        ).map { it.first }
        assertTrue("Cookie" in sameHost)
        assertTrue("Authorization" in sameHost)
        assertFalse("Host" in sameHost)

        // Sibling CDN host on the same registrable domain: the
        // domain-scoped Cookie follows (legitimate HLS/DASH segments),
        // Authorization does not.
        val siblingCdn = SecurityPolicy.headersForTarget(
            headers,
            "https://media.example.com/movie.mp4",
            "https://cdn.example.com/segment.ts"
        ).map { it.first }
        assertTrue("Cookie" in siblingCdn)
        assertFalse("Authorization" in siblingCdn)

        // Unrelated host: cookies and credentials stay behind.
        val otherHost = SecurityPolicy.headersForTarget(
            headers,
            "https://media.example.com/movie.mp4",
            "https://cdn.other.example/segment.ts"
        ).map { it.first }
        assertFalse("Cookie" in otherHost)
        assertFalse("Authorization" in otherHost)
        assertTrue("User-Agent" in otherHost)
        assertTrue("Referer" in otherHost)

        assertEquals(
            "example.co.uk",
            SecurityPolicy.registrableDomain("cdn.example.co.uk")
        )
        assertFalse(
            SecurityPolicy.sameSite(
                "https://media.example.com/a",
                "https://media.example.com.evil.example/a"
            )
        )

        // Shared-platform tenants and ccTLD second-level domains are
        // different sites: cookies must not cross between them.
        val unrelatedTenants = listOf(
            "https://a.com.sy/movie.mp4" to "https://b.com.sy/segment.ts",
            "https://a.github.io/movie.mp4" to "https://b.github.io/segment.ts",
            "https://a.vercel.app/movie.mp4" to "https://b.vercel.app/segment.ts",
            "https://a.netlify.app/movie.mp4" to "https://b.netlify.app/segment.ts",
            "https://bucket1.s3.amazonaws.com/movie.mp4" to
                "https://bucket2.s3.amazonaws.com/segment.ts",
            "https://bucket1.s3.eu-west-1.amazonaws.com/movie.mp4" to
                "https://bucket2.s3.eu-west-1.amazonaws.com/segment.ts",
            "https://d111.cloudfront.net/movie.mp4" to
                "https://d222.cloudfront.net/segment.ts"
        )
        for ((from, to) in unrelatedTenants) {
            assertFalse(
                "cookie crossed tenants: $from -> $to",
                SecurityPolicy.sameSite(from, to)
            )
            val sent = SecurityPolicy.headersForTarget(headers, from, to)
                .map { it.first }
            assertFalse("Cookie" in sent)
            assertFalse("Authorization" in sent)
        }
        assertEquals(
            "a.com.sy", SecurityPolicy.registrableDomain("cdn.a.com.sy")
        )
        assertEquals(
            "a.github.io", SecurityPolicy.registrableDomain("cdn.a.github.io")
        )
        // Legitimate sibling CDN on the same registrable domain still
        // receives the domain-scoped cookie.
        assertTrue(
            SecurityPolicy.sameSite(
                "https://media.example.com.sy/a",
                "https://cdn.example.com.sy/a"
            )
        )
    }

    @Test
    fun stripSensitiveHeadersKeepsTheRest() {
        val stripped = SecurityPolicy.stripSensitiveHeaders(
            "User-Agent: Test\nCookie: a=b\nReferer: https://x.example/"
        )
        assertEquals("User-Agent: Test\nReferer: https://x.example/", stripped)
    }

    @Test
    fun torrentPathsMustStayInside() {
        assertTrue(SecurityPolicy.isSafeTorrentPath("movie/movie.mp4"))
        assertTrue(SecurityPolicy.isSafeTorrentPath("file.txt"))
        assertFalse(SecurityPolicy.isSafeTorrentPath("../evil.txt"))
        assertFalse(SecurityPolicy.isSafeTorrentPath("a/../../evil.txt"))
        assertFalse(SecurityPolicy.isSafeTorrentPath("/etc/passwd"))
        assertFalse(SecurityPolicy.isSafeTorrentPath("C:\\evil.txt"))
        assertFalse(SecurityPolicy.isSafeTorrentPath("..\\evil.txt"))
        assertFalse(SecurityPolicy.isSafeTorrentPath(""))
        assertFalse(SecurityPolicy.isSafeTorrentPath(null))
    }

    @Test
    fun safeChildRejectsEscape() {
        val parent = File.createTempFile("vault-parent", "").let {
            it.delete(); it.mkdirs(); it
        }
        try {
            assertEquals(
                File(parent, "a/b.txt").canonicalPath,
                SecurityPolicy.safeChild(parent, "a/b.txt")?.canonicalPath
            )
            assertNull(SecurityPolicy.safeChild(parent, "../outside.txt"))
            assertTrue(
                SecurityPolicy.isPathInside(File(parent, "x.txt"), parent)
            )
            assertFalse(
                SecurityPolicy.isPathInside(
                    File(parent.parentFile, "outside.txt"), parent
                )
            )
        } finally {
            parent.deleteRecursively()
        }
    }

    @Test
    fun pinHasherSaltedPbkdf2AndLegacy() {
        // Low iteration count keeps the unit test fast; production
        // records use PinHasher.ITERATIONS.
        val record = PinHasher.createRecord("1234", iterations = 5_000)
        assertTrue(record.startsWith("pbkdf2-sha256\$5000\$"))
        assertTrue(PinHasher.verify("1234", record))
        assertFalse(PinHasher.verify("9999", record))
        // Per-record random salt: same PIN, different record.
        assertNotEquals(record, PinHasher.createRecord("1234", 5_000))
        assertFalse(PinHasher.verify("1234", "garbage"))
        assertFalse(PinHasher.verify("1234", null))
        // Legacy single-SHA-256 verifier still recognised for upgrade.
        val legacy = Checksums.sha256Text("jaafar-prism:1234")
        assertTrue(PinHasher.verifyLegacy("1234", legacy))
        assertFalse(PinHasher.verifyLegacy("9999", legacy))
    }

    @Test
    fun vaultCryptoRoundTripAndTamperDetection() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }
            .generateKey()
        val plain = ByteArray(2_500_000) { (it % 251).toByte() }
        val encrypted = ByteArrayOutputStream()
        VaultCrypto.encryptStream(
            ByteArrayInputStream(plain), encrypted, key, "movie.mp4.enc"
        )
        val encryptedBytes = encrypted.toByteArray()
        assertTrue(encryptedBytes.size > plain.size)
        assertFalse(
            String(encryptedBytes, Charsets.ISO_8859_1).contains("TRSMV1\n" + "x")
        )
        val decrypted = ByteArrayOutputStream()
        VaultCrypto.decryptStream(
            ByteArrayInputStream(encryptedBytes), decrypted, key,
            "movie.mp4.enc"
        )
        assertArrayEquals(plain, decrypted.toByteArray())

        // Flip a ciphertext byte: GCM tag verification must reject it.
        val tampered = encryptedBytes.copyOf()
        tampered[tampered.size - 1] =
            (tampered[tampered.size - 1].toInt() xor 1).toByte()
        try {
            VaultCrypto.decryptStream(
                ByteArrayInputStream(tampered), ByteArrayOutputStream(), key,
                "movie.mp4.enc"
            )
            fail("tampered vault data must not decrypt")
        } catch (expected: Exception) {
            // AEAD tag failure, as required.
        }
    }

    @Test
    fun vaultCryptoBindsFileNameAsAad() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }
            .generateKey()
        val encrypted = ByteArrayOutputStream()
        VaultCrypto.encryptStream(
            ByteArrayInputStream("secret".toByteArray()), encrypted, key,
            "a.txt.enc"
        )
        // Same bytes under another vault file name (swap attack) fail.
        try {
            VaultCrypto.decryptStream(
                ByteArrayInputStream(encrypted.toByteArray()),
                ByteArrayOutputStream(), key, "b.txt.enc"
            )
            fail("swapped vault file must not decrypt")
        } catch (expected: Exception) {
            // AAD mismatch, as required.
        }
    }

    @Test
    fun rateLimiterWindow() {
        val limiter = RateLimiter(maxEvents = 3, windowMs = 60_000L)
        assertTrue(limiter.allow("share", nowMs = 0L))
        assertTrue(limiter.allow("share", nowMs = 1_000L))
        assertTrue(limiter.allow("share", nowMs = 2_000L))
        assertFalse(limiter.allow("share", nowMs = 3_000L))
        // Other keys are independent; the window slides.
        assertTrue(limiter.allow("main", nowMs = 3_000L))
        assertTrue(limiter.allow("share", nowMs = 61_000L))
    }

    @Test
    fun readLimitedCapsSize() {
        assertArrayEquals(
            byteArrayOf(1, 2, 3),
            SecurityPolicy.readLimited(
                ByteArrayInputStream(byteArrayOf(1, 2, 3)), maxBytes = 3
            )
        )
        assertNull(
            SecurityPolicy.readLimited(
                ByteArrayInputStream(ByteArray(10)), maxBytes = 3
            )
        )
    }

    @Test
    fun referrerPackageIsNotTrusted() {
        // Claiming to be WhatsApp no longer earns the social sheet for
        // a non-social link; only the link itself decides.
        assertFalse(
            useSnapTubeShareSheet(
                "https://download2389.mediafire.com/file.mp4", "com.whatsapp"
            )
        )
        assertTrue(
            useSnapTubeShareSheet("https://www.instagram.com/reel/ABC/", null)
        )
    }

    @Test
    fun vaultItemsStayOutOfTheLibrary() {
        val visible = DownloadItem(url = "https://example.com/a", fileName = "a.bin")
        val hidden = DownloadItem(
            url = "https://example.com/b",
            fileName = "secret.bin",
            hiddenInVault = true
        )
        assertEquals(listOf(visible), listOf(visible, hidden).visibleLibrary())
    }

    @Test
    fun vaultLockoutGrowsAfterRepeatedFailures() {
        assertEquals(0L, VaultLockout.lockMsAfterFailures(4))
        assertEquals(30_000L, VaultLockout.lockMsAfterFailures(5))
        assertEquals(60_000L, VaultLockout.lockMsAfterFailures(8))
        assertEquals(5 * 60_000L, VaultLockout.lockMsAfterFailures(12))
    }
}
