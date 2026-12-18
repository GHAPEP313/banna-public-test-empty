package com.jaafar.prismdownload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PureLogicTest {
    @Test
    fun categoryDetection() {
        assertEquals("فيديو", FileTypes.categoryFor("https://example.com/movie.MP4?x=1"))
        assertEquals("أرشيف", FileTypes.categoryFor("backup.zip"))
        assertEquals("تطبيقات", FileTypes.categoryFor("app.apk"))
        assertEquals("أخرى", FileTypes.categoryFor("file.unknown"))
    }

    @Test
    fun fileNameSanitization() {
        assertEquals("my_file_.zip", FileTypes.sanitize("my:file?.zip"))
        assertEquals("download.bin", FileTypes.fileNameFromUrl("https://example.com/path/"))
    }

    @Test
    fun formatting() {
        assertEquals("1.00 KB", Format.bytes(1024))
        assertEquals("غير معروف", Format.bytes(-1))
    }

    @Test
    fun checksumKnownValue() {
        val file = File.createTempFile("checksum", ".txt")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                Checksums.hash(file, "SHA-256")
            )
            assertEquals("900150983cd24fb0d6963f7d28e17f72", Checksums.hash(file, "MD5"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun downloadableDetection() {
        assertTrue(isLikelyDownloadable("https://example.com/video.mp4?token=1"))
        assertTrue(isLikelyDownloadable("https://example.com/live.m3u8"))
        assertTrue(isLikelyDownloadable("https://example.com/manifest.mpd"))
    }

    @Test
    fun youTubeFormatInference() {
        val media = inferMedia(
            "https://rr1.googlevideo.com/videoplayback?itag=137&mime=video%2Fmp4&clen=999&range=0-100&rn=3",
            "network", "My Video"
        )
        assertEquals("1080p", media?.quality)
        assertEquals("MP4", media?.format)
        assertEquals(999L, media?.sizeBytes)
        assertTrue(media?.url?.contains("range=") == false)
        assertTrue(media?.note?.contains("بلا صوت") == true)
    }

    @Test
    fun instagramDuplicatesCollapse() {
        // Same rendition captured with a fresh signature and again as a
        // byte-range window: one entry, not identical-looking duplicates.
        val full = DetectedMedia(
            "https://scontent.cdninstagram.com/v/t50.2886-16/123_456_n.mp4?oh=aaa&oe=65F00000"
        )
        val ranged = DetectedMedia(
            "https://scontent.cdninstagram.com/v/t50.2886-16/123_456_n.mp4?oh=bbb&oe=65F00000&bytestart=0&byteend=999"
        )
        assertEquals(full.key, ranged.key)
        // Merging keeps the full-file URL, not the range window.
        assertEquals(full.url, ranged.mergedWith(full).url)
        // A different rendition (different path) stays a separate entry.
        val other = DetectedMedia(
            "https://scontent.cdninstagram.com/v/t50.2886-16/789_456_n.mp4?oh=aaa&oe=65F00000"
        )
        assertTrue(full.key != other.key)
        // Quality is read from the base64 efg vencode_tag.
        val media = inferMedia(
            "https://scontent.cdninstagram.com/v/t50.2886-16/123_456_n.mp4" +
                "?efg=eyJ2ZW5jb2RlX3RhZyI6Imluc3RhZ3JhbS5jbGlwcy43MjBwIn0%3D&oh=aaa",
            "network", "Instagram"
        )
        assertEquals("720p", media?.quality)
    }

    @Test
    fun videoplaybackLabelAndDuplicates() {
        // Extension-less googlevideo path must not label as COM/VIDEOPLAYBACK.
        val bare = inferMedia(
            "https://rr1.googlevideo.com/videoplayback?id=abc&itag=18&expire=1",
            "network", "Short"
        )
        assertEquals("MP4", bare?.format)
        assertEquals("360p", bare?.quality)
        // Same video+itag captured with different signed params collapses.
        val again = DetectedMedia(
            "https://rr2.googlevideo.com/videoplayback?id=abc&itag=18&expire=2&sig=zzz"
        )
        assertEquals(bare?.key, again.key)
        val otherItag = DetectedMedia(
            "https://rr2.googlevideo.com/videoplayback?id=abc&itag=22&expire=2"
        )
        assertTrue(bare?.key != otherItag.key)
    }

    @Test
    fun sharedAndCopiedVideoLinks() {
        // Share text from Facebook/Instagram carries the link inside prose.
        assertEquals(
            "https://www.facebook.com/reel/123456",
            extractFirstUrl("شاهد هذا https://www.facebook.com/reel/123456 من فضلك")
        )
        assertTrue(isVideoPageUrl("https://www.instagram.com/reel/ABC123/"))
        assertTrue(isVideoPageUrl("https://fb.watch/xyz/"))
        assertTrue(isVideoPageUrl("https://www.youtube.com/watch?v=abc"))
        assertTrue(!isVideoPageUrl("https://example.com/article"))
        assertTrue(isDirectFileUrl("https://cdn.example.com/movie.mp4?token=1"))
        assertTrue(!isDirectFileUrl("https://www.instagram.com/reel/ABC123/"))
    }

    @Test
    fun audioConversionFormats() {
        assertEquals("mp3", AudioFormats.byId("mp3-128")?.extension)
        assertEquals("libmp3lame", AudioFormats.byId("mp3-320")?.codec)
        assertEquals("m4a", AudioFormats.byId("m4a")?.extension)
        assertEquals("libvorbis", AudioFormats.byId("ogg")?.codec)
        assertEquals("libopus", AudioFormats.byId("opus")?.codec)
        assertEquals("flac", AudioFormats.byId("flac")?.codec)
        assertEquals("wav", AudioFormats.byId("wav")?.extension)
        assertEquals(null, AudioFormats.byId("nope"))
    }

    @Test
    fun hlsVariantExpansion() {
        val playlist = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()
        val variants = parseHlsVariants("https://cdn.example.com/master.m3u8", playlist, "Clip")
        assertEquals(2, variants.size)
        assertEquals("1080p", variants.first().quality)
        assertEquals("https://cdn.example.com/high/index.m3u8", variants.first().url)
    }

    @Test
    fun dashRepresentationEntries() {
        val manifest = """
            <MPD><Period>
              <AdaptationSet mimeType="video/mp4">
                <Representation id="v720" bandwidth="2000000" width="1280" height="720"/>
                <Representation id="v1080" bandwidth="5000000" width="1920" height="1080"/>
              </AdaptationSet>
              <AdaptationSet mimeType="audio/mp4">
                <Representation id="a1" bandwidth="128000"/>
              </AdaptationSet>
            </Period></MPD>
        """.trimIndent()
        val entries = dashEntries("https://cdn.example.com/manifest.mpd", manifest, "Clip")
        assertEquals(3, entries.size)
        assertEquals("1080p", entries.first().quality)
        assertEquals("v1080", entries.first().dashRepresentationId)
    }

    @Test
    fun shareLinksAllNetworks() {
        // Schemeless + prose shares from Facebook / Instagram / TikTok.
        assertEquals(
            "https://www.facebook.com/share/r/AbC123/",
            extractSharedUrl(listOf("شاهد fb.watch/AbC123/ الآن"))?.let {
                normalizeSharedPageUrl("https://www.facebook.com/share/r/AbC123/?mibextid=xyz")
            }
        )
        assertEquals(
            "https://www.facebook.com/reel/123",
            extractSharedUrl(listOf("www.facebook.com/reel/123?mibextid=abc"))
        )
        assertEquals(
            "https://www.instagram.com/reel/XYZ/",
            extractSharedUrl(listOf("https://www.instagram.com/reel/XYZ/?igsh=abc123"))
        )
        assertEquals(
            "https://vm.tiktok.com/ZMabc123/",
            extractSharedUrl(listOf("Check this out vm.tiktok.com/ZMabc123/"))
        )
        assertEquals(
            "https://www.tiktok.com/@user/video/123",
            extractSharedUrl(listOf("https://www.tiktok.com/@user/video/123?_t=abc&_r=1"))
        )
        // Short links keep host+code exactly; the server redirect
        // resolves them. Moving the code to www.tiktok.com is a 404.
        assertEquals(
            "https://vt.tiktok.com/ZSxyz789/",
            extractSharedUrl(listOf("شوف vt.tiktok.com/ZSxyz789/"))
        )
        assertEquals(
            "https://vm.tiktok.com/ZMabc123/?_t=abc",
            extractSharedUrl(listOf("https://vm.tiktok.com/ZMabc123/?_t=abc"))
        )
        assertEquals(
            "https://www.tiktok.com/t/ZTcode42/?_t=abc",
            extractSharedUrl(listOf("https://www.tiktok.com/t/ZTcode42/?_t=abc"))
        )
        assertEquals(
            "https://vm.tiktok.com/ZMabc123/",
            rewriteAppSchemeUrl("tiktok://vm.tiktok.com/ZMabc123/")
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=42",
            extractSharedUrl(
                listOf("https://l.facebook.com/l.php?u=https%3A%2F%2Fwww.facebook.com%2Fwatch%2F%3Fv%3D42")
            )
        )
    }

    @Test
    fun fakeMediaRejected() {
        val html = "<!DOCTYPE html><html><head></head><body>login</body></html>"
            .toByteArray(Charsets.UTF_8)
        assertTrue(validateMediaBytes(html, 892, "mp4") != null)
        assertTrue(validateMediaBytes(ByteArray(100), 100, "mp4") != null)
        val mp4Head = byteArrayOf(0, 0, 0, 24) + "ftypisom".toByteArray(Charsets.US_ASCII)
        assertEquals(null, validateMediaBytes(mp4Head, 6_500_000, "mp4"))
        assertTrue(isHtmlContentType("text/html; charset=utf-8"))
        assertTrue(!isHtmlContentType("video/mp4"))
    }
}
