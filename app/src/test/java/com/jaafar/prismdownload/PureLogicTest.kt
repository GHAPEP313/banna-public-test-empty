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
    }
}
