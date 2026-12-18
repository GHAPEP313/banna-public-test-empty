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
}
