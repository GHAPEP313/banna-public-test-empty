package com.jaafar.prismdownload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun publicDownloadPathsByType() {
        assertEquals(
            "Download/TRISM+/فيديو",
            DownloadPaths.relativePath("TRISM+", null, "movie.mp4")
        )
        assertEquals(
            "Download/TRISM+/صوت",
            DownloadPaths.relativePath("", null, "song.mp3")
        )
        assertEquals(
            "Download/TRISM+/صور",
            DownloadPaths.relativePath("JaafarPrism", null, "photo.jpg")
        )
        assertEquals(
            "Download/TRISM+/مستندات",
            DownloadPaths.relativePath(null, null, "book.pdf")
        )
        assertEquals(
            "Download/TRISM+/أرشيف",
            DownloadPaths.relativePath(null, null, "backup.zip")
        )
        assertEquals(
            "Download/TRISM+/تطبيقات",
            DownloadPaths.relativePath(null, null, "app.apk")
        )
        assertEquals(
            "Download/TRISM+/تورنت/Show/Season 1",
            DownloadPaths.relativePath(
                null, "تورنت", "episode.mkv", "Show/Season 1"
            )
        )
        assertEquals("TRISM+", DownloadPaths.appFolder("JaafarPrism"))
        assertEquals("TRISM+", DownloadPaths.appFolder(""))
        assertEquals("video/mp4", DownloadPaths.mimeType("movie.mp4"))
        assertEquals("audio/mpeg", DownloadPaths.mimeType("song.mp3"))
        assertEquals("image/jpeg", DownloadPaths.mimeType("photo.jpg"))
        assertTrue(DownloadPaths.isGalleryMedia("movie.mp4"))
        assertTrue(DownloadPaths.isGalleryMedia("song.mp3"))
        assertTrue(DownloadPaths.isGalleryMedia("photo.jpg"))
        assertFalse(DownloadPaths.isGalleryMedia("backup.zip"))
    }

    @Test
    fun fileNameSanitization() {
        assertEquals("my_file_.zip", FileTypes.sanitize("my:file?.zip"))
        assertEquals("download.bin", FileTypes.fileNameFromUrl("https://example.com/path/"))
    }

    @Test
    fun formatting() {
        assertEquals("\u20661.00 KB\u2069", Format.bytes(1024))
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
    fun directFilesOnSocialDomainsUseTheDownloadDialog() {
        assertTrue(useSnapTubeShareSheet("https://www.youtube.com/watch?v=abc"))
        assertFalse(useSnapTubeShareSheet("https://www.youtube.com/file.mp4"))
        assertFalse(useSnapTubeShareSheet("https://www.facebook.com/archive.zip"))
    }

    @Test
    fun translationsSubstitutePeerAndUpdatePlaceholders() {
        val cases = mapOf(
            "en" to Triple("3 peers / 7 seeds", "TRISM+ update 1.0.32 is available", "Downloading update… 47%"),
            "fr" to Triple("3 pairs / 7 seeds", "Mise à jour TRISM+ 1.0.32 disponible", "Téléchargement de la mise à jour… 47 %"),
            "de" to Triple("3 Peers / 7 Seeds", "TRISM+-Update 1.0.32 verfügbar", "Update wird heruntergeladen… 47 %"),
            "tr" to Triple("3 eş / 7 kaynak", "TRISM+ 1.0.32 güncellemesi mevcut", "Güncelleme indiriliyor… %47")
        )
        try {
            for ((language, expected) in cases) {
                L10n.set(language)
                assertEquals(expected.first, L10n.translate("3 نظير / 7 بذرة"))
                assertEquals(expected.second, L10n.translate("يتوفر تحديث TRISM+ 1.0.32"))
                assertEquals("locale=$language current=${L10n.current}", expected.third,
                    L10n.translate("جارٍ تنزيل التحديث… 47%"))
            }
        } finally {
            L10n.set("ar")
        }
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
    fun innertubeFormatBeatsCapturedPlayerUrl() {
        // Browser discovery: same video+itag captured from the player
        // (PO-bound, 31-byte stub) and from Innertube (share path).
        // Merging either way must keep the Innertube URL/source.
        val captured = DetectedMedia(
            "https://rr1.googlevideo.com/videoplayback?id=abc&itag=18&expire=9999999999&c=MWEB",
            source = "network"
        )
        val innertube = DetectedMedia(
            "https://rr2.googlevideo.com/videoplayback?id=abc&itag=18&expire=1&c=ANDROID_VR",
            source = "innertube"
        )
        assertEquals(captured.key, innertube.key)
        assertEquals(innertube.url, captured.mergedWith(innertube).url)
        assertEquals("innertube", captured.mergedWith(innertube).source)
        assertEquals(innertube.url, innertube.mergedWith(captured).url)
        assertEquals("innertube", innertube.mergedWith(captured).source)
    }

    @Test
    fun youTubeProxyHelpers() {
        // 1.0.22: only https /stream on Jaafar's proxy host counts.
        assertTrue(isYouTubeProxyUrl(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18"))
        assertTrue(!isYouTubeProxyUrl(
            "http://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18"))
        assertTrue(!isYouTubeProxyUrl(
            "https://evil.example/stream?v=dQw4w9WgXcQ&itag=18"))
        assertTrue(!isYouTubeProxyUrl(
            "https://yt.jaafarai.cv/extract?v=dQw4w9WgXcQ"))
        assertTrue(!isYouTubeProxyUrl(
            "https://yt.jaafarai.cv.evil.example/stream?v=dQw4w9WgXcQ&itag=18"))
        // Relative stream from /extract resolves on the proxy host;
        // a missing stream is rebuilt from the contract.
        assertEquals(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=22",
            resolveYouTubeProxyStream(
                "/stream?v=dQw4w9WgXcQ&itag=22", "dQw4w9WgXcQ", "22"))
        assertEquals(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18",
            resolveYouTubeProxyStream("", "dQw4w9WgXcQ", "18"))
        assertEquals(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18",
            resolveYouTubeProxyStream(
                "/stream?v=dQw4w9WgXcQ", "dQw4w9WgXcQ", "18"))
        // Foreign host, wrong video, wrong itag, bad ids: rejected,
        // so a bad extract answer can never redirect the downloader.
        assertEquals(null, resolveYouTubeProxyStream(
            "https://evil.example/stream?v=dQw4w9WgXcQ&itag=18",
            "dQw4w9WgXcQ", "18"))
        assertEquals(null, resolveYouTubeProxyStream(
            "/stream?v=aaaaaaaaaaa&itag=18", "dQw4w9WgXcQ", "18"))
        assertEquals(null, resolveYouTubeProxyStream(
            "/stream?v=dQw4w9WgXcQ&itag=22", "dQw4w9WgXcQ", "18"))
        assertEquals(null, resolveYouTubeProxyStream(
            "/stream?v=short&itag=18", "short", "18"))
        assertEquals(null, resolveYouTubeProxyStream(
            "", "dQw4w9WgXcQ", "18x"))
        // Video id + canonical key ride in the stream URL itself.
        val proxy = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18",
            quality = "360p", format = "MP4", kind = "فيديو",
            sizeBytes = 1234567L, source = "ytproxy"
        )
        assertEquals("dQw4w9WgXcQ", youTubeVideoId("", proxy.url))
        assertEquals("ytproxy:dQw4w9WgXcQ:18", proxy.key)
        assertTrue(isMediaStreamUrl(proxy.url))
        // Same format via captured player URL: cleanShareFormats and
        // mergedWith both keep the proxy stream (first path).
        val captured = DetectedMedia(
            "https://rr1.googlevideo.com/videoplayback?id=abc&itag=18&c=MWEB",
            quality = "360p", format = "MP4", kind = "فيديو",
            sizeBytes = 1234567L, source = "network"
        )
        val cleaned = cleanShareFormats(listOf(captured, proxy))
        assertEquals(1, cleaned.size)
        assertEquals(proxy.url, cleaned.first().url)
        assertEquals("ytproxy", cleaned.first().source)
        assertEquals(proxy.url, captured.mergedWith(proxy).url)
        assertEquals(proxy.url, proxy.mergedWith(captured).url)
        // Inference labels a bare proxy stream by its itag.
        val inferred = inferMedia(proxy.url, "network", "My Video")
        assertEquals("360p", inferred?.quality)
        assertEquals("MP4", inferred?.format)
    }

@Test
    fun browserDedupeSameYouTubeFormatAcrossPaths() {
        // 1.0.23 phone bug: one format discovered as proxy +
        // captured googlevideo + Innertube listed (and queued)
        // several times. Identity is videoId+itag; proxy wins.
        val vid = "dQw4w9WgXcQ"
        val proxy = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=18",
            quality = "360p", format = "MP4", kind = "فيديو",
            note = "فيديو + صوت", sizeBytes = 1000L, source = "ytproxy"
        )
        val captured = DetectedMedia(
            "https://rr1.googlevideo.com/videoplayback?id=opaqueAAA&itag=18&c=MWEB&pot=x",
            quality = "360p", format = "MP4", kind = "فيديو",
            note = "فيديو + صوت", sizeBytes = 1000L, source = "network"
        )
        val innertube = DetectedMedia(
            "https://rr2.googlevideo.com/videoplayback?id=opaqueBBB&itag=18&c=VISIONOS",
            quality = "360p", format = "MP4", kind = "فيديو",
            note = "فيديو + صوت", sizeBytes = 1000L, source = "innertube"
        )
        val otherItag = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=22",
            quality = "720p", format = "MP4", kind = "فيديو",
            note = "فيديو + صوت", sizeBytes = 2000L, source = "ytproxy"
        )
        // Order of arrival must not matter: proxy still wins.
        for (input in listOf(
            listOf(proxy, captured, innertube, otherItag),
            listOf(innertube, captured, proxy, otherItag),
            listOf(captured, innertube, otherItag, proxy)
        )) {
            val deduped = dedupeDetectedMedia(input, vid)
            assertEquals(2, deduped.size)
            val kept18 = deduped.first {
                mediaUrlParam(it.url, "itag") == "18"
            }
            assertEquals(proxy.url, kept18.url)
            assertEquals("ytproxy", kept18.source)
        }
        // Without the page video id a googlevideo URL cannot be tied
        // to the proxy entry (its id param is opaque): both stay.
        assertEquals(
            2, dedupeDetectedMedia(listOf(proxy, captured), null).size
        )
        // A different video's proxy format never collapses into this one.
        val otherVideo = proxy.copy(
            url = "https://yt.jaafarai.cv/stream?v=aaaaaaaaaaa&itag=18"
        )
        assertEquals(
            2, dedupeDetectedMedia(listOf(proxy, otherVideo), vid).size
        )
        // Captured beats Innertube when no proxy entry exists.
        val noProxy = dedupeDetectedMedia(listOf(innertube, captured), vid)
        assertEquals(1, noProxy.size)
        assertEquals(captured.url, noProxy.first().url)
    }

    @Test
    fun browserDedupeOneRowPerKindQuality() {
        // One 720p arriving as different itags via proxy / captured /
        // Innertube is ONE row; muxed audio+video wins over a silent
        // proxy row (phone: 8 silent qualities, then audio appeared).
        val vid = "dQw4w9WgXcQ"
        val proxy720only = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=136",
            quality = "720p", format = "MP4", kind = "فيديو",
            note = "فيديو فقط — بلا صوت", sizeBytes = 2000L,
            source = "ytproxy"
        )
        val captured720prog = DetectedMedia(
            "https://rr1.googlevideo.com/videoplayback?id=a&itag=22&c=MWEB",
            quality = "720p", format = "MP4", kind = "فيديو",
            note = "فيديو + صوت", sizeBytes = 2100L, source = "network"
        )
        val innertube720webm = DetectedMedia(
            "https://rr2.googlevideo.com/videoplayback?id=b&itag=247&c=VISIONOS",
            quality = "720p", format = "WEBM", kind = "فيديو",
            note = "فيديو فقط — بلا صوت", sizeBytes = 1900L,
            source = "innertube"
        )
        val one = dedupeDetectedMedia(
            listOf(innertube720webm, captured720prog, proxy720only), vid
        )
        assertEquals(1, one.size)
        assertEquals(captured720prog.url, one.first().url)
        assertTrue(!one.first().isVideoOnlyFormat())
        // No proxy: captured player beats Innertube.
        val noProxy = dedupeDetectedMedia(
            listOf(innertube720webm, captured720prog), vid
        )
        assertEquals(1, noProxy.size)
        assertEquals(captured720prog.url, noProxy.first().url)
        // Same source, same kind+quality: progressive beats
        // video-only, so the preselected row keeps its audio.
        val proxy720prog = proxy720only.copy(
            url = "https://yt.jaafarai.cv/stream?v=$vid&itag=22",
            note = "فيديو + صوت"
        )
        val sameSource = dedupeDetectedMedia(
            listOf(proxy720only, proxy720prog), vid
        )
        assertEquals(1, sameSource.size)
        assertEquals(proxy720prog.url, sameSource.first().url)
        // Audio is its own kind; 720p60 is its own quality.
        val audio = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=140",
            quality = "128kbps", format = "M4A", kind = "صوت",
            note = "صوت فقط", sizeBytes = 500L, source = "ytproxy"
        )
        val p72060 = proxy720only.copy(
            url = "https://yt.jaafarai.cv/stream?v=$vid&itag=298",
            quality = "720p60"
        )
        assertEquals(
            3,
            dedupeDetectedMedia(
                listOf(proxy720only, audio, p72060), vid
            ).size
        )
        // Blank quality derives from the itag and still collapses.
        val proxy360 = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=18",
            quality = "360p", format = "MP4", kind = "فيديو",
            note = "فيديو + صوت", sizeBytes = 1000L, source = "ytproxy"
        )
        val capturedBlank = captured720prog.copy(
            url = "https://rr1.googlevideo.com/videoplayback?id=c&itag=18&c=MWEB",
            quality = ""
        )
        val blank = dedupeDetectedMedia(
            listOf(capturedBlank, proxy360), vid
        )
        assertEquals(1, blank.size)
        assertEquals(proxy360.url, blank.first().url)
        // Non-media file rows are unfiltered: same kind+quality
        // files both stay, next to the deduped YouTube row.
        val fileA = DetectedMedia(
            "https://example.com/a.zip", quality = "", format = "ZIP",
            kind = "ملف", source = "network"
        )
        val fileB = DetectedMedia(
            "https://example.com/b.zip", quality = "", format = "ZIP",
            kind = "ملف", source = "network"
        )
        val withFiles = dedupeDetectedMedia(
            listOf(proxy720only, captured720prog, fileA, fileB), vid
        )
        assertEquals(3, withFiles.size)
        assertEquals(
            2, withFiles.count { it.kind == "ملف" }
        )
    }

    @Test
    fun youTubeStabilizeMergesEmptySilentAndMuxed() {
        val vid = "dQw4w9WgXcQ"
        fun fmt(itag: String, quality: String, kind: String, note: String,
                source: String = "ytproxy") = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=$itag",
            quality = quality, format = if (kind == "صوت") "M4A" else "MP4",
            kind = kind, note = note, sizeBytes = 2000L, source = source
        )
        val silent1080 = fmt("137", "1080p", "فيديو", "فيديو فقط — بلا صوت")
        val silent720 = fmt("136", "720p", "فيديو", "فيديو فقط — بلا صوت")
        val audio = fmt("140", "128kbps", "صوت", "صوت فقط")
        val muxed360 = fmt("18", "360p", "فيديو", "فيديو + صوت", "innertube")
        // Empty attempt then silent-only then muxed: merged result is
        // deterministic, muxed first, silent rows labelled + paired.
        val merged = mergeYouTubeResults(
            listOf(null, "T" to listOf(silent720, audio, silent1080),
                "" to listOf(muxed360, silent720)), vid
        )!!
        assertTrue(youTubeHasMuxedFormat(merged.second))
        // Adaptive rows become composite فيديو + صوت rows paired
        // with itag 140, never silent rows alone.
        val composite = merged.second.filter {
            it.companionAudioUrl.isNotBlank()
        }
        assertEquals(listOf("137", "136"),
            composite.map { mediaUrlParam(it.url, "itag") })
        assertTrue(composite.all {
            !it.isVideoOnlyFormat() &&
                it.companionAudioItag == "140" &&
                it.note.contains("فيديو + صوت") &&
                it.note.contains("دمج تلقائي") &&
                it.sizeBytes == 4000L &&
                it.suggestedFileName("T").endsWith(".mp4")
        })
        assertTrue(merged.second.none { it.isVideoOnlyFormat() })
        // No duplicates from repeated attempts; order is stable.
        assertEquals(merged.second.map { it.url }.distinct().size,
            merged.second.size)
        val again = mergeYouTubeResults(
            listOf("T" to listOf(muxed360, silent1080, audio, silent720)), vid
        )!!
        assertEquals(merged.second.map { it.url }, again.second.map { it.url })
        // Silent-only is never reported as muxed success.
        assertTrue(!youTubeHasMuxedFormat(listOf(silent1080, audio)))
        assertNull(mergeYouTubeResults(listOf(null, "T" to emptyList()), vid))
    }

    @Test
    fun youTubeNoProgressiveShowsCompositeRowsPerQuality() {
        val vid = "dQw4w9WgXcQ"
        fun fmt(itag: String, quality: String, kind: String,
                note: String, format: String) = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=$itag",
            quality = quality, format = format, kind = kind,
            note = note, sizeBytes = 3000L, source = "ytproxy"
        )
        val rows = stabilizeYouTubeFormats(listOf(
            fmt("248", "1080p", "فيديو",
                "فيديو فقط — بلا صوت", "WEBM"),
            fmt("136", "720p", "فيديو",
                "فيديو فقط — بلا صوت", "MP4"),
            fmt("251", "160kbps", "صوت", "صوت فقط", "WEBM"),
            fmt("140", "128kbps", "صوت", "صوت فقط", "M4A")
        ), vid)
        val video = rows.filter { it.kind == "فيديو" }
        assertEquals(2, video.size)
        assertTrue(video.all { it.companionAudioUrl.isNotBlank() })
        // WEBM prefers Opus 251; MP4 prefers AAC 140 for -c copy.
        assertEquals("251", video.first {
            mediaUrlParam(it.url, "itag") == "248"
        }.companionAudioItag)
        assertEquals("140", video.first {
            mediaUrlParam(it.url, "itag") == "136"
        }.companionAudioItag)
        assertTrue(youTubeHasMuxedFormat(rows))
        assertTrue(youTubeExtractionFailureMessage()
            .contains("403/429"))
    }

    @Test
    fun youTubeSilentWithoutAudioOffersNoVideoRow() {
        val vid = "dQw4w9WgXcQ"
        fun fmt(itag: String, quality: String, kind: String,
                note: String) = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=$vid&itag=$itag",
            quality = quality, format = "MP4", kind = kind,
            note = note, sizeBytes = 3000L, source = "ytproxy"
        )
        // Video-only with NO audio track anywhere: no video row.
        val silentOnly = stabilizeYouTubeFormats(listOf(
            fmt("137", "1080p", "فيديو", "فيديو فقط — بلا صوت"),
            fmt("136", "720p", "فيديو", "فيديو فقط — بلا صوت")
        ), vid)
        assertTrue(silentOnly.none { it.kind == "فيديو" })
        assertTrue(!youTubeHasMuxedFormat(silentOnly))
        // Audio-only row remains, clearly labelled.
        val withAudio = stabilizeYouTubeFormats(listOf(
            fmt("137", "1080p", "فيديو", "فيديو فقط — بلا صوت"),
            fmt("140", "128kbps", "صوت", "صوت فقط")
        ), vid)
        assertTrue(withAudio.none { it.isVideoOnlyFormat() })
        assertTrue(withAudio.any {
            it.kind == "صوت" && it.note.contains("صوت فقط")
        })
        // Fail-fast budget: failure capped, attempt shorter.
        assertTrue(YOUTUBE_EXTRACT_PER_ATTEMPT_MS in 1..7000L)
        assertTrue(YOUTUBE_EXTRACT_TOTAL_BUDGET_MS in
            YOUTUBE_EXTRACT_PER_ATTEMPT_MS..9000L)
        assertTrue(youTubeExtractionFailureMessage()
            .contains("بلا صوت"))
    }

    @Test
    fun muxVideoAudioArgumentsCopyAndAacFallback() {
        val video = File("/tmp/video.webm")
        val audio = File("/tmp/audio.webm")
        val output = File("/tmp/out.mp4")
        val copy = muxVideoAudioArguments(video, audio, output, false)
        assertEquals(
            listOf("-y", "-i", "/tmp/video.webm",
                "-i", "/tmp/audio.webm",
                "-map", "0:v:0", "-map", "1:a:0",
                "-c:v", "copy", "-c:a", "copy",
                "-movflags", "+faststart", "/tmp/out.mp4"),
            copy
        )
        val fallback = muxVideoAudioArguments(
            video, audio, output, true
        )
        assertTrue(fallback.containsAll(
            listOf("-c:v", "copy", "-c:a", "aac", "-b:a", "160k")
        ))
    }

    @Test
    fun proxyExtractRetryOnlyOnTransientAnswers() {
        // 1.0.25 (edit 6): retry ONLY 403/408/425/429/5xx/network.
        for (code in listOf(403, 408, 425, 429, 500, 502, 503, 599)) {
            assertTrue(proxyExtractShouldRetry(code, "extraction failed"))
        }
        assertTrue(proxyExtractShouldRetry(null)) // network error
        // Definitive: 404 and every other 4xx return at once.
        for (code in listOf(400, 401, 404, 410, 416, 451)) {
            assertTrue(!proxyExtractShouldRetry(code, "not found"))
        }
        // Not-available verdict wins even on a retryable status.
        assertTrue(!proxyExtractShouldRetry(
            502, "Video unavailable"))
        assertTrue(!proxyExtractShouldRetry(
            503, "itag 18 not available for this video"))
        assertTrue(!proxyExtractShouldRetry(200, "private video"))
        // Backoff between the 3 attempts: 800ms, then 1500ms.
        assertEquals(800L, proxyExtractBackoffMs(0))
        assertEquals(1500L, proxyExtractBackoffMs(1))
        assertEquals(0L, proxyExtractBackoffMs(2))
    }

    @Test
    fun browserFormatOrderPrefersProgressiveThen720() {
        // 1.0.23: 1080p video-only must not head the list or be the
        // preselected default while progressive/<=720p exists.
        fun fmt(itag: String, quality: String, note: String) = DetectedMedia(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=$itag",
            quality = quality, format = "MP4", kind = "فيديو",
            note = note, sizeBytes = 1000L, source = "ytproxy"
        )
        val v1080 = fmt("137", "1080p", "فيديو فقط — بلا صوت")
        val v720only = fmt("136", "720p", "فيديو فقط — بلا صوت")
        val p720 = fmt("22", "720p", "فيديو + صوت")
        val p360 = fmt("18", "360p", "فيديو + صوت")
        // v8: silent rows are dropped, never listed/selectable.
        val ordered = orderBrowserFormats(listOf(v1080, v720only, p360, p720))
        assertEquals(
            listOf("22", "18"),
            ordered.map { mediaUrlParam(it.url, "itag") }
        )
        assertEquals(p720.url, preferredBrowserFormat(ordered)?.url)
        // Silent-only: no video row and no preselected default.
        assertTrue(orderBrowserFormats(listOf(v1080, v720only)).isEmpty())
        assertNull(preferredBrowserFormat(listOf(v1080, v720only)))
    }

    @Test
    fun youTubeProxyWorkerHostHelpers() {
        // 1.0.23 extract retry: workers.dev is the second host;
        // exact-host only, https /stream only, like the primary.
        assertTrue(isYouTubeProxyUrl(
            "https://trism-yt-proxy.ghapep.workers.dev/stream" +
                "?v=dQw4w9WgXcQ&itag=18"))
        assertTrue(!isYouTubeProxyUrl(
            "http://trism-yt-proxy.ghapep.workers.dev/stream" +
                "?v=dQw4w9WgXcQ&itag=18"))
        assertTrue(!isYouTubeProxyUrl(
            "https://trism-yt-proxy.ghapep.workers.dev.evil.example" +
                "/stream?v=dQw4w9WgXcQ&itag=18"))
        assertTrue(!isYouTubeProxyUrl(
            "https://evil-trism-yt-proxy.ghapep.workers.dev/stream" +
                "?v=dQw4w9WgXcQ&itag=18"))
        // Relative/missing stream from a workers.dev extract resolves
        // on workers.dev, so the download stays on the answering host.
        assertEquals(
            "https://trism-yt-proxy.ghapep.workers.dev/stream" +
                "?v=dQw4w9WgXcQ&itag=22",
            resolveYouTubeProxyStream(
                "/stream?v=dQw4w9WgXcQ&itag=22", "dQw4w9WgXcQ", "22",
                YOUTUBE_PROXY_WORKER_BASE))
        assertEquals(
            "https://trism-yt-proxy.ghapep.workers.dev/stream" +
                "?v=dQw4w9WgXcQ&itag=18",
            resolveYouTubeProxyStream(
                "", "dQw4w9WgXcQ", "18", YOUTUBE_PROXY_WORKER_BASE))
        // Absolute stream on either of Jaafar's hosts is accepted;
        // a foreign base or foreign stream host is refused.
        assertEquals(
            "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18",
            resolveYouTubeProxyStream(
                "https://yt.jaafarai.cv/stream?v=dQw4w9WgXcQ&itag=18",
                "dQw4w9WgXcQ", "18", YOUTUBE_PROXY_WORKER_BASE))
        assertEquals(null, resolveYouTubeProxyStream(
            "/stream?v=dQw4w9WgXcQ&itag=18", "dQw4w9WgXcQ", "18",
            "https://evil.example"))
        assertEquals(null, resolveYouTubeProxyStream(
            "https://evil.example/stream?v=dQw4w9WgXcQ&itag=18",
            "dQw4w9WgXcQ", "18", YOUTUBE_PROXY_WORKER_BASE))
        // Worker stream URL carries the video id like the primary.
        val worker = DetectedMedia(
            "https://trism-yt-proxy.ghapep.workers.dev/stream" +
                "?v=dQw4w9WgXcQ&itag=18",
            source = "ytproxy"
        )
        assertEquals("dQw4w9WgXcQ", youTubeVideoId("", worker.url))
        assertEquals("ytproxy:dQw4w9WgXcQ:18", worker.key)
    }

    @Test
    fun batchImagesButtonOnlyForImagePosts() {
        // 1.0.23: "تنزيل كل الصور (16)" appeared on an Instagram
        // video reel (poster/thumbnail frames). Never on video.
        assertTrue(!showBatchImagesButton(
            "https://www.instagram.com/reel/ABC123xyz/", false, 16))
        assertTrue(!showBatchImagesButton(
            "https://www.instagram.com/reels/ABC123xyz/", false, 16))
        assertTrue(!showBatchImagesButton(
            "https://www.instagram.com/tv/ABC123xyz/", false, 16))
        assertTrue(!showBatchImagesButton(
            "https://www.instagram.com/someuser/reel/ABC123xyz/",
            false, 16))
        // vc61 intentional behaviour: a stray video row (ad/preview)
        // on a photo post does not hide the batch button; only video/reel
        // page URLs (below) exclude it.
        assertTrue(showBatchImagesButton(
            "https://www.instagram.com/p/ABC123xyz/", true, 16))
        assertTrue(showBatchImagesButton(
            "https://www.facebook.com/somepage/posts/123", true, 5))
        assertTrue(!showBatchImagesButton(
            "https://www.facebook.com/reel/123456", false, 5))
        assertTrue(!showBatchImagesButton(
            "https://fb.watch/abc123/", false, 5))
        // Image posts keep the button: IG carousel, FB photo post.
        assertTrue(showBatchImagesButton(
            "https://www.instagram.com/p/ABC123xyz/", false, 4))
        assertTrue(showBatchImagesButton(
            "https://www.facebook.com/somepage/posts/123", false, 5))
        assertTrue(showBatchImagesButton(
            "https://www.facebook.com/photo/?fbid=123", false, 3))
        // One image is not a batch.
        assertTrue(!showBatchImagesButton(
            "https://www.instagram.com/p/ABC123xyz/", false, 1))
    }

    @Test
    fun googleVideoFreshUrlHelpers() {
        val url = "https://rr1.googlevideo.com/videoplayback?id=abc&itag=18&expire=100&clen=999&range=0-5"
        assertTrue(isExpiredGoogleVideoUrl(url, nowEpochSec = 200L))
        assertTrue(!isExpiredGoogleVideoUrl(url, nowEpochSec = 50L))
        val ranged = googleVideoRangeUrl(url, 10L, 20L)
        assertTrue(ranged.endsWith("&range=10-20"))
        assertEquals(1, ranged.split("range=").size - 1)
        val html = "var ytInitialPlayerResponse = {" +
            "\"streamingData\":{\"formats\":[{\"itag\":18,\"url\":" +
            "\"https://rr2.googlevideo.com/videoplayback?id=abc&itag=18&expire=9999999999\"}]}};"
        assertEquals(
            "https://rr2.googlevideo.com/videoplayback?id=abc&itag=18&expire=9999999999",
            freshYouTubeFormatUrl(html, "18")
        )
        assertEquals(null, freshYouTubeFormatUrl(html, "22"))
        // Share links and old queue items (no source page) still heal:
        assertEquals("dQw4w9WgXcQ", youTubeVideoId("https://youtu.be/dQw4w9WgXcQ?si=x"))
        assertEquals(
            "dQw4w9WgXcQ",
            youTubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            youTubeVideoId("", "https://rr1.googlevideo.com/videoplayback?id=dQw4w9WgXcQ&itag=18")
        )
        assertEquals(null, youTubeVideoId("https://example.com/watch?v=abc"))
        // The googlevideo `id` param is a ~46-char opaque media id,
        // NOT the 11-char video id. Sending it to Innertube returns
        // playabilityStatus ERROR and the download dies with 403.
        assertEquals(
            null,
            youTubeVideoId(
                "",
                "https://rr1.googlevideo.com/videoplayback?id=o-AN9D3E8RPL0DnWo9FmG-HK92cTtYVZoRRlgiXNtcvo5m&itag=18"
            )
        )
        assertEquals(
            "abcDEF123_-",
            youTubeVisitorData("{\"VISITOR_DATA\":\"abcDEF123_-\"}")
        )
        // Captured MWEB itag-18 URLs must go out with a mobile-web
        // UA, not the VR UA: the mismatch 403s at 0% while fresh.
        assertEquals(
            "MWEB",
            googleVideoClient("https://rr3.googlevideo.com/videoplayback?itag=18&c=MWEB")
        )
        assertEquals(YOUTUBE_MWEB_UA, youTubeUaForClient("MWEB"))
        assertEquals(YOUTUBE_VR_UA, youTubeUaForClient("ANDROID_VR"))
        assertEquals(YOUTUBE_VR_UA, youTubeUaForClient(null))
        assertEquals(YOUTUBE_VISIONOS_UA, youTubeUaForClient("VISIONOS"))
        assertEquals(YOUTUBE_IOS_PRODUCER_UA, youTubeUaForClient("IOS_PRODUCER"))
        assertEquals(
            listOf("VISIONOS", "IOS_PRODUCER", "ANDROID_VR"),
            YOUTUBE_INNERTUBE_CLIENTS.map { it.name }
        )
        // 1.0.18: LOGIN_REQUIRED responses carry responseContext
        // visitorData (URL-encoded); retrying VISIONOS with the
        // decoded token is what restores formats.
        assertEquals("abc=", decodeYouTubeVisitorData("abc%3D"))
        assertEquals(null, decodeYouTubeVisitorData(""))
        assertEquals(null, decodeYouTubeVisitorData(null))
        assertEquals(
            true,
            isInnertubeGoogleVideoUrl(
                "https://rr1.googlevideo.com/videoplayback?itag=134&c=VISIONOS"
            )
        )
        assertEquals(
            false,
            isInnertubeGoogleVideoUrl(
                "https://rr1.googlevideo.com/videoplayback?itag=18&c=MWEB"
            )
        )
        // Only VR-minted URLs take the VR UA / no-cookie path;
        // captured MWEB/WEB URLs keep the WebView session headers.
        assertTrue(isVrGoogleVideoUrl(
            "https://rr1.googlevideo.com/videoplayback?itag=18&c=ANDROID_VR"))
        assertTrue(!isVrGoogleVideoUrl(
            "https://rr1.googlevideo.com/videoplayback?itag=18&c=MWEB"))
        assertTrue(!isVrGoogleVideoUrl(
            "https://rr1.googlevideo.com/videoplayback?itag=18"))
        // Row timer counts active download time only: frozen for
        // failed/paused/cancelled, advancing while downloading.
        val frozen = DownloadItem(url = "https://x/y", fileName = "y",
            status = DownloadStatus.FAILED, activeMillis = 20_000L, activeSince = 1_000L)
        assertEquals(20_000L, frozen.elapsedActiveMillis(now = 999_000L))
        val running = DownloadItem(url = "https://x/y", fileName = "y",
            status = DownloadStatus.DOWNLOADING, activeMillis = 20_000L, activeSince = 1_000L)
        assertEquals(25_000L, running.elapsedActiveMillis(now = 6_000L))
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
    fun snapTubeSheetOnlyForSocialShares() {
        assertTrue(useSnapTubeShareSheet("https://www.instagram.com/reel/ABC/", null))
        assertTrue(useSnapTubeShareSheet("https://vm.tiktok.com/ZMabc/", null))
        assertTrue(useSnapTubeShareSheet("https://x.com/user/status/123", null))
        assertTrue(useSnapTubeShareSheet("https://fb.watch/xyz/", null))
        assertTrue(useSnapTubeShareSheet("https://youtu.be/dQw4w9WgXcQ", null))
        // The referrer package is not trusted (any app can claim to be
        // WhatsApp): a direct file link gets the normal dialog whoever
        // shared it; only social page links get the music/video sheet.
        assertTrue(!useSnapTubeShareSheet(
            "https://download2389.mediafire.com/file.mp4", "com.whatsapp"))
        // The same MediaFire link from an external app / browser is a
        // normal 1DM+-style download, never the music/video list.
        assertTrue(!useSnapTubeShareSheet(
            "https://download2389.mediafire.com/file.mp4", "com.example.anime"))
        assertTrue(!useSnapTubeShareSheet(
            "https://download2389.mediafire.com/file.mp4", "com.android.chrome"))
        assertTrue(!useSnapTubeShareSheet("https://example.com/movie.mp4", null))
        assertTrue(!useSnapTubeShareSheet(null, null))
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
    fun loginWallTitlesIgnored() {
        // The hidden WebView often lands on a login wall AFTER the real
        // formats were extracted; its title must never replace them.
        assertTrue(isLoginPageTitle("Facebook - log in or sign up"))
        assertTrue(isLoginPageTitle("Login • Instagram"))
        assertTrue(isLoginPageTitle("تسجيل الدخول إلى فيسبوك"))
        assertTrue(isLoginPageTitle(""))
        assertTrue(!isLoginPageTitle("DKhoon Box.Orlux shop"))
        assertTrue(!isLoginPageTitle("Elk mode - YouTube"))
    }

    @Test
    fun completeOnDiskResumeNeverRedownloads() {
        fun item(
            total: Long = 11_460_000L,
            downloaded: Long = 11_460_000L,
            segments: MutableList<Long> = mutableListOf(),
            hls: Boolean = false,
            hlsNext: Int = 0,
            hlsTotal: Int = 0
        ) = DownloadItem(
            url = "https://example.com/movie.mp4",
            fileName = "movie.mp4",
            status = DownloadStatus.PAUSED,
            totalBytes = total,
            downloadedBytes = downloaded,
            localPath = "/tmp/movie.mp4",
            segmentProgress = segments,
            isHls = hls,
            hlsNextSegment = hlsNext,
            hlsTotalSegments = hlsTotal
        )
        // Final file already landed before the process died.
        assertTrue(isDownloadCompleteOnDisk(item(), finalLength = 11_460_000L, partLength = -1L))
        // Single-connection .part at 100% (segment list holds the total).
        assertTrue(
            isDownloadCompleteOnDisk(
                item(segments = mutableListOf(11_460_000L)),
                finalLength = -1L, partLength = 11_460_000L
            )
        )
        // Multi-part .part is preallocated to full size but has holes:
        // saved offsets do not add up, so it is NOT complete.
        assertFalse(
            isDownloadCompleteOnDisk(
                item(downloaded = 5_000_000L, segments = mutableListOf(2_500_000L, 2_500_000L)),
                finalLength = -1L, partLength = 11_460_000L
            )
        )
        // Multi-part offsets complete even if downloadedBytes lagged.
        assertTrue(
            isDownloadCompleteOnDisk(
                item(downloaded = 5_000_000L, segments = mutableListOf(5_730_000L, 5_730_000L)),
                finalLength = -1L, partLength = 11_460_000L
            )
        )
        // Partial final copy + complete .part: still complete via .part.
        assertTrue(
            isDownloadCompleteOnDisk(
                item(segments = mutableListOf(11_460_000L)),
                finalLength = 100L, partLength = 11_460_000L
            )
        )
        // Nothing on disk: not complete.
        assertFalse(isDownloadCompleteOnDisk(item(), finalLength = -1L, partLength = -1L))
        // HLS: all segments landed.
        assertTrue(
            isDownloadCompleteOnDisk(
                item(total = -1L, downloaded = 900L, hls = true, hlsNext = 9, hlsTotal = 9),
                finalLength = -1L, partLength = 900L
            )
        )
        assertFalse(
            isDownloadCompleteOnDisk(
                item(total = -1L, downloaded = 800L, hls = true, hlsNext = 8, hlsTotal = 9),
                finalLength = -1L, partLength = 800L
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

    @Test
    fun tiktokInstagramExtractionHelpers() {
        // Instagram embed page for reel/post shortcodes.
        assertEquals(
            "https://www.instagram.com/reel/ABC123/embed/",
            instagramEmbedUrl("https://www.instagram.com/reel/ABC123/?igsh=x")
        )
        assertEquals(
            "https://www.instagram.com/p/XYZ789/embed/",
            instagramEmbedUrl("https://www.instagram.com/p/XYZ789/")
        )
        assertEquals(null, instagramEmbedUrl("https://www.tiktok.com/@u/video/1"))
        // TikTok resolved id + short-link detection.
        assertEquals(
            "7300000000000000000",
            tiktokVideoId("https://www.tiktok.com/@user/video/7300000000000000000")
        )
        assertTrue(isShortShareLink("https://vm.tiktok.com/ZMabc/"))
        assertTrue(isShortShareLink("https://vt.tiktok.com/ZSxyz/"))
        assertTrue(!isShortShareLink("https://www.tiktok.com/@user/video/123"))
        // Extension-less TikTok CDN rendition is a media stream.
        assertTrue(
            isMediaStreamUrl(
                "https://v16-webapp-prime.tiktok.com/video/tos/alisg/tos-alisg-pve-0037/abc/?mime_type=video_mp4"
            )
        )
        // TikTok universal-data bitrateInfo with escaped URLs.
        val tiktokHtml = """
            <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
            {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"itemInfo":{"itemStruct":{
            "video":{"playAddr":"https:\/\/v16-webapp-prime.tiktok.com\/video\/tos\/x\/?mime_type=video_mp4\u0026a=1",
            "bitrateInfo":[{"GearName":"normal_720_0","Width":720,"Height":1280,
            "UrlList":["https:\/\/v16-webapp-prime.tiktok.com\/video\/tos\/hd\/?mime_type=video_mp4"]},
            {"GearName":"normal_360_0","Width":360,"Height":640,
            "UrlList":["https:\/\/v16-webapp-prime.tiktok.com\/video\/tos\/sd\/?mime_type=video_mp4"]}]}}}}}}
            </script>
        """.trimIndent()
        val tiktok = parseEmbeddedMedia(tiktokHtml, "TikTok")
        assertTrue(tiktok.any { it.quality == "720p" })
        assertTrue(tiktok.any { it.url.contains("mime_type=video_mp4") })
        assertTrue(tiktok.none { it.url.contains("\\u0026") })
        // Instagram embed video_versions with heights.
        val igHtml = """
            {"video_versions":[{"width":720,"height":1280,"url":"https:\/\/scontent.cdninstagram.com\/v\/t50\/hd.mp4?oh=a"},
            {"width":360,"height":640,"url":"https:\/\/scontent.cdninstagram.com\/v\/t50\/sd.mp4?oh=b"}]}
        """.trimIndent()
        val ig = parseEmbeddedMedia(igHtml, "Instagram")
        assertEquals(2, ig.size)
        assertTrue(ig.any { it.quality == "720p" })

        // TikTok watermark: playAddr clean, downloadAddr labelled.
        val wmHtml = """
            {"playAddr":"https:\/\/v16-webapp-prime.tiktok.com\/video\/tos\/clean\/?mime_type=video_mp4",
            "downloadAddr":"https:\/\/v16-webapp-prime.tiktok.com\/video\/tos\/wm\/?mime_type=video_mp4"}
        """.trimIndent()
        val wm = parseEmbeddedMedia(wmHtml, "TikTok")
        assertTrue(wm.any { it.url.contains("/clean/") && it.note.contains("بدون علامة") })
        assertTrue("parsed TikTok formats: $wm",
            wm.any { it.url.contains("/wm/") && it.note.contains("بعلامة مائية") })

        // Current TikTok serving escapes every slash as \u002F; the
        // rendition must still be extracted (share + engine refresh).
        val escapedHtml = """
            {"playAddr":"https:\u002F\u002Fv16-webapp-prime.us.tiktok.com\u002Fvideo\u002Ftos\u002Fuseast5\u002Fx\u002F?mime_type=video_mp4",
            "downloadAddr":"https:\u002F\u002Fv16-webapp-prime.us.tiktok.com\u002Fvideo\u002Ftos\u002Fwm\u002F?mime_type=video_mp4",
            "bitrateInfo":[{"GearName":"normal_540_0","Width":576,"Height":1024,
            "UrlList":["https:\u002F\u002Fv16-webapp-prime.us.tiktok.com\u002Fvideo\u002Ftos\u002Fhd\u002F?mime_type=video_mp4"]}]}
        """.trimIndent()
        val escaped = parseEmbeddedMedia(escapedHtml, "TikTok")
        assertTrue(escaped.any {
            it.url.startsWith("https://v16-webapp-prime.us.tiktok.com/video/tos/")
        })
        assertTrue(escaped.none { it.url.contains("\\u002") })
        assertTrue(escaped.any { it.quality == "576p" })
        // Session-cookie merge: fresh page cookies win per name, the
        // rest of the captured cookies survive.
        assertEquals(
            setOf("ttwid=new", "tt_chain_token=abc", "other=1"),
            mergeCookieValues(
                "ttwid=old; other=1",
                cookieHeaderFromSetCookie(
                    listOf(
                        "ttwid=new; Domain=.tiktok.com; Path=/; Secure",
                        "tt_chain_token=abc; Path=/"
                    )
                )
            ).split("; ").toSet()
        )

        // X/Twitter: canonical link, variants mp4, dimension quality.
        assertEquals(
            "https://x.com/user/status/123",
            extractSharedUrl(listOf("https://twitter.com/user/status/123?s=20&t=abc"))
        )
        val xHtml = """
            {"video_info":{"variants":[
            {"content_type":"application/x-mpegURL","url":"https:\/\/video.twimg.com\/ext_tw_video\/1\/pu\/pl\/x.m3u8"},
            {"content_type":"video/mp4","bit_rate":2176000,"url":"https:\/\/video.twimg.com\/ext_tw_video\/1\/pu\/vid\/720x1280\/hi.mp4?tag=12"},
            {"content_type":"video/mp4","bit_rate":832000,"url":"https:\/\/video.twimg.com\/ext_tw_video\/1\/pu\/vid\/360x640\/lo.mp4?tag=12"}]}}
        """.trimIndent()
        val x = parseEmbeddedMedia(xHtml, "X")
        assertTrue(x.any { it.url.contains("hi.mp4") && it.quality == "720p" })
        assertTrue(x.any { it.url.contains("lo.mp4") && it.quality == "360p" })
        assertTrue(x.none { it.note.contains("بعلامة مائية") })

        // Facebook photo post: every post image once, largest
        // rendition per photo, profile/emoji assets dropped.
        val fbHtml = """
            <meta property="og:image" content="https://scontent.xx.fbcdn.net/v/t39.30808-6/111111111_222_333_n.jpg?_nc_cat=1">
            {"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/s320x320\/111111111_222_333_n.jpg?_nc_cat=1",
             "uri2":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/444444444_555_666_n.jpg?_nc_cat=1",
             "uri3":"https:\/\/scontent.xx.fbcdn.net\/v\/t1.6435-9\/777777777_888_999_n.jpg",
             "uri4":"https:\/\/static.xx.fbcdn.net\/emoji.png"}
        """.trimIndent()
        val fbImages = parseFacebookPostImages(fbHtml, "Post")
        assertEquals(2, fbImages.size)
        assertTrue(fbImages.all { it.kind == "صورة" })
        assertTrue(fbImages.none { it.url.contains("s320x320") })
        val fbAll = parseEmbeddedMedia(fbHtml, "Post")
        assertEquals(2, fbAll.count { it.kind == "صورة" })
    }

    @Test
    fun facebookLazyLoadedFourteenPhotoPostMergesOnlyUniquePhotos() {
        val files = (1..14).map { index ->
            "900000000_${800000000 + index}_${700000000 + index}_n.jpg"
        }
        val snapshots = files.chunked(5).map { batch ->
            batch.joinToString("\n") { file ->
                """<img src="https://scontent.xx.fbcdn.net/v/t39.30808-6/$file?_nc_cat=1">
                   <img src="https://scontent.xx.fbcdn.net/v/t39.30808-6/s320x320/$file?_nc_cat=1&amp;thumb=1">"""
            } + """
                <img src="https://scontent.xx.fbcdn.net/v/t1.6435-9/777777777_888_999_n.jpg">
                <img src="https://static.xx.fbcdn.net/emoji.png">
            """.trimIndent()
        }
        val merged = linkedMapOf<String, DetectedMedia>()
        snapshots.forEach { html ->
            parseFacebookPostImages(html, "Post").forEach { image ->
                merged[image.key] = merged[image.key]?.mergedWith(image) ?: image
            }
        }

        assertEquals(14, merged.size)
        assertEquals(14, merged.values.map { postPhotoId(it.url) }.toSet().size)
        assertTrue(merged.values.none { it.url.contains("/s320x320/") })
        assertEquals(
            14,
            parseEmbeddedMedia(snapshots.joinToString("\n"), "Post")
                .count { it.kind == "صورة" }
        )
        assertTrue(isFacebookPhotoPostUrl("https://www.facebook.com/share/p/abc123/"))
        assertTrue(isFacebookPhotoPostUrl("https://www.facebook.com/photo/?fbid=123&set=a.456"))
        // vc83: a reel/video share is a post too, so the media scope
        // applies to it (was assertFalse before the scope was widened).
        assertTrue(isFacebookPhotoPostUrl("https://www.facebook.com/reel/123"))
    }

    @Test
    fun tiktokFreshUrlPicking() {
        // Signed CDN rendition vs watch page.
        assertTrue(isTikTokCdnUrl(
            "https://v16-webapp-prime.tiktok.com/video/tos/alisg/x/?mime_type=video_mp4&a=1"
        ))
        assertTrue(isTikTokCdnUrl(
            "https://v19.tiktokcdn-us.com/abc/video/tos/useast2a/x/?mime_type=video_mp4"
        ))
        assertFalse(isTikTokCdnUrl("https://www.tiktok.com/@user/video/7692410020398370080"))
        assertTrue(isTikTokPageUrl("https://www.tiktok.com/@user/video/7692410020398370080"))
        assertTrue(isTikTokPageUrl("https://vm.tiktok.com/ZMabc/"))
        assertFalse(isTikTokPageUrl(
            "https://v16-webapp-prime.tiktok.com/video/tos/x/?mime_type=video_mp4"
        ))

        val old = "https://v16-webapp-prime.tiktok.com/video/tos/old/?mime_type=video_mp4"
        val candidates = listOf(
            DetectedMedia(
                url = old, quality = "720p", note = "بدون علامة مائية", sizeBytes = 1000
            ),
            DetectedMedia(
                url = "https://v16-webapp-prime.tiktok.com/video/tos/wm/?mime_type=video_mp4",
                quality = "720p", note = "بعلامة مائية", sizeBytes = 1000
            ),
            DetectedMedia(
                url = "https://v16-webapp-prime.tiktok.com/video/tos/clean360/?mime_type=video_mp4",
                quality = "360p", note = "بدون علامة مائية", sizeBytes = 500
            ),
            DetectedMedia(
                url = "https://v16-webapp-prime.tiktok.com/video/tos/clean720/?mime_type=video_mp4",
                quality = "720p", note = "بدون علامة مائية", sizeBytes = 1000
            )
        )
        // Clean + chosen quality wins; the dead URL is never re-adopted
        // and the watermarked rendition never outranks a clean one.
        val picked = pickFreshTikTokMedia(candidates, old, "720p", 1000)
        assertTrue(picked?.url?.contains("/clean720/") == true)
        // Watermarked is only the last resort.
        val wmOnly = pickFreshTikTokMedia(candidates.take(2), old, "720p", 1000)
        assertTrue(wmOnly?.url?.contains("/wm/") == true)
        assertEquals(null, pickFreshTikTokMedia(candidates.take(1), old, "720p", 1000))
    }

    @Test
    fun linkProbeFillsNameExtensionSizeType() {
        // MediaFire-style long signed link: name from the URL tail.
        val mf = linkProbeFromHeaders(
            "https://download2389.mediafire.com/abc/def/1563_12_FHD.mp4",
            null, "video/mp4", -1L, "bytes 0-0/12345678"
        )
        assertEquals("1563_12_FHD.mp4", mf.fileName)
        assertEquals("mp4", mf.extension)
        assertEquals(12345678L, mf.sizeBytes)
        assertEquals("video/mp4", mf.contentType)
        // Content-Disposition wins over the URL tail.
        val cd = linkProbeFromHeaders(
            "https://example.com/download?id=9",
            "attachment; filename*=UTF-8''My%20Movie.mkv",
            "application/octet-stream", 999L, null
        )
        assertEquals("My Movie.mkv", cd.fileName)
        assertEquals("mkv", cd.extension)
        assertEquals(999L, cd.sizeBytes)
        // No extension anywhere: content type supplies the format.
        val typed = linkProbeFromHeaders(
            "https://example.com/get/12345", null, "audio/mpeg", 42L, null
        )
        assertEquals("mp3", typed.extension)
        assertTrue(typed.fileName.endsWith(".mp3"))
        // Save-as name + extension fields round-trip.
        assertEquals("movie" to "mp4", splitFileName("movie.mp4"))
        assertEquals("movie.mp4", joinFileName("movie", ".MP4"))
        assertEquals("archive.tar.gz", joinFileName("archive.tar", "gz"))
        // Resume support: Range answer / Accept-Ranges settle yes/no.
        assertEquals(true, linkProbeFromHeaders(
            "https://example.com/a.mp4", null, "video/mp4", -1L,
            "bytes 0-0/999", null, 206, true
        ).supportsResume)
        assertEquals(true, linkProbeFromHeaders(
            "https://example.com/a.mp4", null, "video/mp4", 999L,
            null, "bytes", 200, false
        ).supportsResume)
        assertEquals(false, linkProbeFromHeaders(
            "https://example.com/a.mp4", null, "video/mp4", 999L,
            null, null, 200, true
        ).supportsResume)
        assertEquals(null, linkProbeFromHeaders(
            "https://example.com/a.mp4", null, "video/mp4", 999L,
            null, null, 200, false
        ).supportsResume)
    }

    @Test
    fun shareFormatsDropFakeTinyAndDuplicates() {
        // Instagram phantom rows: 17B MP4 duplicates next to the real
        // 2.0MB rendition, plus a true duplicate of the real one.
        val real = DetectedMedia(
            url = "https://cdninstagram.com/v/real.mp4",
            format = "MP4", kind = "فيديو", sizeBytes = 2_000_000L
        )
        val fake1 = DetectedMedia(
            url = "https://cdninstagram.com/v/fake1.mp4",
            format = "MP4", kind = "فيديو", sizeBytes = 17L
        )
        val fake2 = DetectedMedia(
            url = "https://cdninstagram.com/v/fake2.mp4",
            format = "MP4", kind = "فيديو", sizeBytes = 17L
        )
        val dupe = DetectedMedia(
            url = "https://cdninstagram.com/v/real2.mp4",
            format = "MP4", kind = "فيديو", sizeBytes = 2_000_000L
        )
        val unknown = DetectedMedia(
            url = "https://cdninstagram.com/v/unknown.mp4",
            format = "MP4", kind = "فيديو", quality = "720p"
        )
        val cleaned = cleanShareFormats(listOf(fake1, real, fake2, dupe, unknown))
        assertEquals(2, cleaned.size)
        assertTrue(cleaned.any { it.sizeBytes == 2_000_000L })
        assertTrue(cleaned.none { it.sizeBytes in 1..1023 })
        // Size learned later by the size check also filters the fake.
        val lateFake = DetectedMedia(
            url = "https://cdninstagram.com/v/late.mp4",
            format = "MP4", kind = "فيديو"
        )
        val late = cleanShareFormats(
            listOf(lateFake, real), mapOf(lateFake.key to 17L)
        )
        assertEquals(1, late.size)
        assertEquals(2_000_000L, late.first().sizeBytes)
    }

    @Test
    fun rowActionPauseResume() {
        assertEquals(RowAction.PAUSE, rowActionFor(DownloadStatus.DOWNLOADING))
        assertEquals(RowAction.PAUSE, rowActionFor(DownloadStatus.CONVERTING))
        assertEquals(RowAction.PAUSE, rowActionFor(DownloadStatus.QUEUED))
        assertEquals(RowAction.RESUME, rowActionFor(DownloadStatus.PAUSED))
        assertEquals(RowAction.RESUME, rowActionFor(DownloadStatus.FAILED))
        assertEquals(RowAction.NONE, rowActionFor(DownloadStatus.COMPLETED))
    }

    @Test
    fun selectionToggle() {
        assertEquals(setOf("a"), toggleSelection(emptySet(), "a"))
        assertEquals(setOf("a", "b"), toggleSelection(setOf("a"), "b"))
        assertEquals(setOf("b"), toggleSelection(setOf("a", "b"), "a"))
        assertEquals(emptySet<String>(), toggleSelection(setOf("a"), "a"))
    }

    @Test
    fun rowMenuOptionsEveryState() {
        // Failed rows keep the full rescue set.
        val failed = rowMenuOptions(DownloadStatus.FAILED, isTorrent = false, hasFile = false)
        assertTrue(RowMenuOption.UPDATE_LINK in failed)
        assertTrue(RowMenuOption.START in failed)
        assertTrue(RowMenuOption.RETRY in failed)
        assertTrue(RowMenuOption.DETAILS in failed)
        assertTrue(RowMenuOption.COPY_LINK in failed)
        assertTrue(RowMenuOption.DELETE_FROM_LIST in failed)
        assertTrue(RowMenuOption.DELETE_FILE in failed)
        // Every state keeps rename/copy/details/both deletes.
        DownloadStatus.values().forEach { status ->
            val options = rowMenuOptions(status, isTorrent = false, hasFile = true)
            assertTrue(RowMenuOption.RENAME in options)
            assertTrue(RowMenuOption.COPY_LINK in options)
            assertTrue(RowMenuOption.DETAILS in options)
            assertTrue(RowMenuOption.DELETE_FROM_LIST in options)
            assertTrue(RowMenuOption.DELETE_FILE in options)
            assertTrue(RowMenuOption.OPEN in options)
            assertTrue(RowMenuOption.SHARE in options)
        }
        val running = rowMenuOptions(DownloadStatus.DOWNLOADING, isTorrent = false, hasFile = false)
        assertTrue(RowMenuOption.PAUSE in running)
        assertTrue(RowMenuOption.CANCEL in running)
        assertTrue(RowMenuOption.VAULT !in running)
        val done = rowMenuOptions(DownloadStatus.COMPLETED, isTorrent = false, hasFile = true)
        assertTrue(RowMenuOption.UPDATE_LINK !in done)
        assertTrue(RowMenuOption.VAULT in done)
        val torrent = rowMenuOptions(DownloadStatus.FAILED, isTorrent = true, hasFile = false)
        assertTrue(RowMenuOption.UPDATE_LINK !in torrent)
        assertTrue(RowMenuOption.RETRY in torrent)
    }

    @Test
    fun browserHomeAddressEmptyAndClipboardLink() {
        assertEquals("", displayAddress("https://www.google.com"))
        assertEquals("", displayAddress("https://google.com/webhp"))
        assertEquals("https://example.com/a", displayAddress("https://example.com/a"))
        assertEquals(
            "https://download.example.com/file.mp4",
            clipboardLink("شوف هاد https://download.example.com/file.mp4.")
        )
        assertNull(clipboardLink("نص بدون رابط"))
        assertNull(clipboardLink(null))
    }

    @Test
    fun pauseIsNotFailure() {
        // Error racing a user pause (segment 403 after pause) -> PAUSED.
        assertEquals(
            DownloadStatus.PAUSED,
            statusAfterRunError(pauseRequested = true, DownloadStatus.DOWNLOADING, canRetry = false)
        )
        assertEquals(
            DownloadStatus.PAUSED,
            statusAfterRunError(pauseRequested = true, DownloadStatus.FAILED, canRetry = false)
        )
        // Cancel/completed are never overwritten by a late error.
        assertEquals(
            DownloadStatus.CANCELLED,
            statusAfterRunError(pauseRequested = true, DownloadStatus.CANCELLED, canRetry = false)
        )
        assertEquals(
            DownloadStatus.COMPLETED,
            statusAfterRunError(pauseRequested = false, DownloadStatus.COMPLETED, canRetry = false)
        )
        // Genuine errors still fail / requeue.
        assertEquals(
            DownloadStatus.FAILED,
            statusAfterRunError(pauseRequested = false, DownloadStatus.DOWNLOADING, canRetry = false)
        )
        assertEquals(
            DownloadStatus.QUEUED,
            statusAfterRunError(pauseRequested = false, DownloadStatus.DOWNLOADING, canRetry = true)
        )
    }

    @Test
    fun legacyCompletedMigrationEligibility() {
        fun item(
            status: DownloadStatus = DownloadStatus.COMPLETED,
            localPath: String =
                "/storage/emulated/0/Android/data/com.jaafar.prismdownload" +
                    "/files/Download/JaafarPrism/movie.mp4",
            stagingPath: String = "",
            mediaUri: String = "",
            mediaUris: MutableList<String> = mutableListOf(),
            hidden: Boolean = false,
            torrent: Boolean = false
        ) = DownloadItem(
            url = "https://example.com/movie.mp4",
            fileName = "movie.mp4",
            status = status,
            localPath = localPath,
            stagingPath = stagingPath,
            mediaUri = mediaUri,
            mediaUris = mediaUris,
            hiddenInVault = hidden,
            isTorrent = torrent
        )
        fun eligible(
            candidate: DownloadItem,
            inside: Boolean = true,
            exists: Boolean = true,
            directory: Boolean = false,
            size: Long = 5_000_000L
        ) = LegacyMigration.isEligible(
            candidate, inside, exists, directory, size
        )

        // Pre-1.0.5 completed item trapped in Android/data migrates.
        assertTrue(eligible(item()))
        // 1.0.5 staging leftover migrates too (staging wins as source).
        val staging = item(
            localPath = "/storage/emulated/0/Download/TRISM+/فيديو/movie.mp4",
            stagingPath = "/storage/emulated/0/Android/data/" +
                "com.jaafar.prismdownload/files/Download/TRISM+/" +
                ".staging/فيديو/movie.mp4"
        )
        assertEquals(staging.stagingPath, LegacyMigration.sourcePath(staging))
        assertTrue(eligible(staging))
        // Already published: rerunning must never duplicate.
        assertFalse(eligible(item(mediaUri = "content://media/1")))
        assertFalse(
            eligible(item(mediaUris = mutableListOf("content://media/1")))
        )
        // Vault, incomplete and non-completed items never migrate.
        assertFalse(eligible(item(hidden = true)))
        assertFalse(eligible(item(status = DownloadStatus.PAUSED)))
        assertFalse(eligible(item(status = DownloadStatus.QUEUED)))
        assertFalse(eligible(item(status = DownloadStatus.FAILED)))
        assertFalse(eligible(item(status = DownloadStatus.DOWNLOADING)))
        assertFalse(
            eligible(item(localPath = "/data/data/x/files/movie.mp4.part"))
        )
        // Public / user-chosen locations stay exactly where they are.
        assertFalse(eligible(item(), inside = false))
        // Missing or zero-byte files are left untouched.
        assertFalse(eligible(item(), exists = false))
        assertFalse(eligible(item(), size = 0L))
        // Only torrents may migrate as a directory tree.
        assertFalse(eligible(item(), directory = true))
        assertTrue(eligible(item(torrent = true), directory = true))
    }

    @Test
    fun updateManifestParsingAndTrust() {
        val sha = "a".repeat(64)
        val good = """{"versionCode":15,"versionName":"1.0.14",""" +
            """"apkUrl":"https://jaafarai.cv/trism/TRISM-1.0.14.apk",""" +
            """"sha256":"$sha","notes":"إصلاحات\nجديد","sizeBytes":12345678}"""
        val info = AppUpdate.parseManifest(good)
        assertEquals(15L, info?.versionCode)
        assertEquals("1.0.14", info?.versionName)
        assertEquals(sha, info?.sha256)
        assertEquals("إصلاحات\nجديد", info?.notes)
        assertEquals(12345678L, info?.sizeBytes)

        // Only HTTPS on Jaafar's own domain is trusted.
        assertTrue(AppUpdate.isAllowedUrl("https://jaafarai.cv/trism/x.apk"))
        assertFalse(AppUpdate.isAllowedUrl("http://jaafarai.cv/trism/x.apk"))
        assertFalse(AppUpdate.isAllowedUrl("https://evil.example/x.apk"))
        assertFalse(AppUpdate.isAllowedUrl("https://sub.jaafarai.cv/x.apk"))
        assertFalse(AppUpdate.isAllowedUrl("https://jaafarai.cv.evil.example/x.apk"))
        assertFalse(AppUpdate.isAllowedUrl("https://user@jaafarai.cv/x.apk"))

        // Foreign APK host, bad hash, or missing fields: rejected.
        assertNull(AppUpdate.parseManifest(good.replace("jaafarai.cv", "evil.example")))
        assertNull(AppUpdate.parseManifest(good.replace(sha, "xyz")))
        assertNull(AppUpdate.parseManifest("{}"))
        assertNull(AppUpdate.parseManifest("not json"))
    }

    @Test
    fun containerSniffingAcceptsMisnamedRealVideo() {
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(64)
        assertEquals("webm", detectedContainerExtension(webm))
        assertNull(validateMediaBytes(webm, 4_770_000L, "mp4"))
        val html = "<html><head></head><body>x</body></html>".toByteArray()
        assertNull(detectedContainerExtension(html))
        assertTrue(validateMediaBytes(html, 4_770_000L, "mp4") != null)
    }

    @Test
    fun audit121Regressions() {
        // Fragmented MP4 (moof first) is real video, not fake.
        val moof = byteArrayOf(0, 0, 0, 24) + "moof".toByteArray() + ByteArray(64)
        assertEquals("mp4", detectedContainerExtension(moof))
        assertNull(validateMediaBytes(moof, 4_770_000L, "mp4"))
        // Instagram username/share embed forms.
        assertEquals(
            "https://www.instagram.com/reel/ABC123/embed/",
            instagramEmbedUrl("https://www.instagram.com/some.user/reel/ABC123/")
        )
        assertEquals(
            "https://www.instagram.com/p/XYZ789/embed/",
            instagramEmbedUrl("https://www.instagram.com/share/p/XYZ789/")
        )
        // Two different Facebook photos with identical byte size
        // must both survive cleaning (batch download).
        val img1 = DetectedMedia(
            "https://scontent.fbcdn.net/v/t39.30808-6/111111111_1_n.jpg",
            "Post", "", "JPG", "صورة", "", 500_000L, "facebook-post"
        )
        val img2 = DetectedMedia(
            "https://scontent.fbcdn.net/v/t39.30808-6/222222222_1_n.jpg",
            "Post", "", "JPG", "صورة", "", 500_000L, "facebook-post"
        )
        assertEquals(2, cleanShareFormats(listOf(img1, img2)).size)
    }

    @Test
    fun instagramShareExtraction122() {
        // Every shortcode shape a share can carry.
        val shapes = listOf(
            "https://www.instagram.com/reel/C8abcDEF12_/?igsh=xyz",
            "https://www.instagram.com/reels/C8abcDEF12_/",
            "https://m.instagram.com/some.user/reel/C8abcDEF12_/",
            "https://www.instagram.com/share/reel/C8abcDEF12_/",
            "https://www.instagram.com/reel/C8abcDEF12_/embed/captioned/",
            "https://instagr.am/reel/C8abcDEF12_/",
            "instagram://reel/C8abcDEF12_",
            "instagram://media?shortcode=C8abcDEF12_",
            "https://www.instagram.com/accounts/login/?next=%2Freel%2FC8abcDEF12_%2F"
        )
        for (shape in shapes) {
            assertEquals(
                "https://www.instagram.com/reel/C8abcDEF12_/",
                instagramCanonicalUrl(shape)
            )
            assertEquals(
                "https://www.instagram.com/reel/C8abcDEF12_/embed/",
                instagramEmbedUrl(shape)
            )
        }
        assertEquals(
            "https://www.instagram.com/p/XYZ789abc/embed/captioned/",
            instagramEmbedCaptionedUrl("https://www.instagram.com/share/p/XYZ789abc/")
        )
        // A bare /share/<token> is a redirect token, not a shortcode.
        assertNull(instagramShortcode("https://www.instagram.com/share/BAabc123token/"))
        assertTrue(isShortShareLink("https://www.instagram.com/share/BAabc123token/"))
        assertFalse(isShortShareLink("https://www.instagram.com/share/reel/C8abcDEF12_/"))
        assertNull(instagramShortcode("https://www.instagram.com/stories/user/123456789/"))
        // Schemeless + deep-link shares normalize to the canonical page.
        assertEquals(
            "https://www.instagram.com/reel/C8abcDEF12_/",
            extractSharedUrl(listOf("شوف هاد instagr.am/reel/C8abcDEF12_/?igsh=x"))
        )
        assertEquals(
            "https://www.instagram.com/reel/C8abcDEF12_/",
            extractSharedUrl(listOf("instagram://media?shortcode=C8abcDEF12_"))
        )
        // Shortcode -> numeric media id for the /api/v1/media/<id>/info/ rung.
        assertEquals(
            "3394145943868104127",
            instagramMediaId("https://www.instagram.com/reel/C8abcDEF12_/")
        )

        // Embed page double-escaped contextJSON: video_versions inside
        // an escaped string must still yield both renditions.
        val embedHtml = """<script>window.__additionalDataLoaded('extra',""" +
            """{"contextJSON":"{\"video_versions\":[{\"width\":720,""" +
            """\"height\":1280,\"url\":\"https:\\/\\/scontent.cdninstagram.com""" +
            """\\/v\\/t50.2886-16\\/111_222_n.mp4?oh=a\\u0026oe=65F0\"},""" +
            """{\"width\":360,\"height\":640,\"url\":\"https:\\/\\/""" +
            """scontent.cdninstagram.com\\/v\\/t50.2886-16\\/333_222_n.mp4?oh=b\"}]}"});</script>"""
        val embed = parseEmbeddedMedia(embedHtml, "Instagram")
        assertEquals(2, embed.count { it.kind == "فيديو" })
        assertTrue(embed.any { it.quality == "720p" })
        assertTrue(embed.none { it.url.contains("\\") })

        // Crawler view: og:video wins, lone og:image poster is dropped.
        val crawlerHtml = """
            <meta property="og:image" content="https://scontent.cdninstagram.com/v/t51.2885-15/111111111_1_n.jpg?oh=p">
            <meta content="https://scontent.cdninstagram.com/v/t50.2886-16/111_222_n.mp4?oh=v" property="og:video">
        """.trimIndent()
        val crawler = parseEmbeddedMedia(crawlerHtml, "Instagram")
        assertEquals(1, crawler.size)
        assertEquals("فيديو", crawler[0].kind)

        // Photo post: og:image alone is a real format, not a failure.
        val photoHtml = """
            <meta property="og:image" content="https://scontent.cdninstagram.com/v/t51.2885-15/111111111_1_n.jpg?oh=p">
        """.trimIndent()
        val photo = parseEmbeddedMedia(photoHtml, "Instagram")
        assertEquals(1, photo.size)
        assertEquals("صورة", photo[0].kind)

        // Carousel via image_versions2: largest rendition per photo,
        // every photo kept, profile pic excluded.
        val carouselHtml = """
            {"carousel_media":[
              {"image_versions2":{"candidates":[
                {"width":320,"height":320,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/s320x320\/111111111_1_n.jpg?oh=a"},
                {"width":1080,"height":1080,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/111111111_1_n.jpg?oh=b"}]}},
              {"image_versions2":{"candidates":[
                {"width":1080,"height":1350,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/222222222_1_n.jpg?oh=c"}]}},
              {"video_versions":[{"width":720,"height":1280,"url":"https:\/\/scontent.cdninstagram.com\/v\/t50.2886-16\/333_1_n.mp4?oh=d"}]}
            ],
             "owner":{"profile_pic_url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-19\/999999999_1_n.jpg?oh=e"}}
        """.trimIndent()
        val carousel = parseEmbeddedMedia(carouselHtml, "Instagram")
        assertEquals(2, carousel.count { it.kind == "صورة" })
        assertEquals(1, carousel.count { it.kind == "فيديو" })
        assertTrue(carousel.none { it.url.contains("999999999") })
        assertTrue(carousel.none { it.url.contains("s320x320") })

        // oEmbed JSON: thumbnail is the fallback image format.
        val oembed = parseEmbeddedMedia(
            """{"thumbnail_url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/111111111_1_n.jpg?oh=t","title":"x"}""",
            "Instagram"
        )
        assertEquals(1, oembed.size)
        assertEquals("صورة", oembed[0].kind)

        // dash_manifest BaseURL + extension-less Meta video path.
        val dashHtml = """{"dash_manifest":"&lt;MPD&gt;&lt;BaseURL&gt;""" +
            """https://scontent.cdninstagram.com/v/t50.2886-16/444_1_n.mp4?oh=m""" +
            """&lt;/BaseURL&gt;&lt;/MPD&gt;"}"""
        assertTrue(
            parseEmbeddedMedia(dashHtml, "Instagram")
                .any { it.kind == "فيديو" && it.url.contains("444_1_n.mp4") }
        )
        assertTrue(
            isMediaStreamUrl(
                "https://scontent.cdninstagram.com/v/t50.2886-16/444_1_n?oh=m"
            )
        )
        assertFalse(
            isMediaStreamUrl(
                "https://scontent.cdninstagram.com/v/t51.2885-15/111111111_1_n?oh=p"
            )
        )
    }

    @Test
    fun popupTabsAreBoundedAndReturnToOpener() {
        assertTrue(popupTabAllowed(1))
        assertTrue(popupTabAllowed(MAX_BROWSER_TABS - 1))
        assertFalse(popupTabAllowed(MAX_BROWSER_TABS))
        assertFalse(popupTabAllowed(0))
        assertEquals(
            "opener",
            popupCloseTargetId(listOf("first", "opener", "last"), "opener")
        )
        assertEquals(
            "last",
            popupCloseTargetId(listOf("first", "last"), "missing")
        )
        assertNull(popupCloseTargetId(emptyList(), "opener"))
    }

    @Test
    fun desktopViewportWidensAndRestoresOriginal() {
        val on = desktopViewportScript(true)
        // Desktop CSS width, fit-to-screen scale, zoom still allowed.
        assertTrue(on.contains("width=$DESKTOP_VIEWPORT_WIDTH"))
        assertEquals(1280, DESKTOP_VIEWPORT_WIDTH)
        assertTrue(on.contains("initial-scale="))
        assertTrue(on.contains("user-scalable=yes"))
        // Original viewport is saved once and the meta is reused,
        // never duplicated, even if the page had none.
        assertTrue(on.contains("__trismViewportRestore"))
        assertTrue(on.contains("querySelector('meta[name=\"viewport\"]')"))
        assertTrue(on.contains("createElement('meta')"))
        val off = desktopViewportScript(false)
        // Mobile mode restores the saved original (or removes the
        // meta we created) and clears the marker.
        assertTrue(off.contains("r.existed"))
        assertTrue(off.contains("m.remove()"))
        assertTrue(off.contains("delete w.__trismViewportRestore"))
        assertFalse(off.contains("width=$DESKTOP_VIEWPORT_WIDTH, initial-scale="))
        // Real WebView CSS width is injected and the scale is recomputed
        // every run, so an already-widened innerWidth cannot crop it.
        val fitted = desktopViewportScript(true, 412)
        assertTrue(fitted.contains("var vw=412;"))
        assertTrue(fitted.contains("vw/$DESKTOP_VIEWPORT_WIDTH"))
        assertFalse(fitted.contains("scale:scale"))
    }

    @Test
    fun instagramReelVideoBeatsPosterImages() {
        // Reel via modern extension-less CDN paths (no .mp4, no t50
        // code), nested object inside a video_versions entry, and
        // two poster renditions: video first, posters dropped.
        val reelHtml = """
            {"media_type":2,"product_type":"clips",
             "image_versions2":{"candidates":[
               {"width":1080,"height":1920,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/111111111_1_n.jpg?oh=p1"},
               {"width":320,"height":568,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/222222222_1_n.jpg?oh=p2"}]},
             "video_versions":[
               {"type":101,"width":720,"height":1280,"url":"https:\/\/scontent.cdninstagram.com\/o1\/v\/t2\/f2\/m86\/AQhd720?oh=v1","audio":{"codec":"aac"}},
               {"type":102,"width":360,"height":640,"url":"https:\/\/scontent.cdninstagram.com\/o1\/v\/t2\/f2\/m69\/AQsd360?oh=v2"}],
             "clips_metadata":{"music_info":{"title":"x"}}}
        """.trimIndent()
        val reel = parseEmbeddedMedia(reelHtml, "Instagram")
        assertEquals(2, reel.count { it.kind == "فيديو" })
        assertEquals(0, reel.count { it.kind == "صورة" })
        assertEquals("فيديو", reel.first().kind)
        assertEquals("720p", reel.first().quality)
        assertTrue(reel.none { it.url.contains("t51.") })

        // Same rendition via video_versions and dash manifest under
        // different paths collapses to one row per quality (reel).
        val dupe = cleanShareFormats(
            reel + DetectedMedia(
                url = "https://scontent.cdninstagram.com/v/t50.2886-16/999_1_n.mp4?oh=d",
                quality = "720p", format = "MP4", kind = "فيديو"
            ),
            dedupeMetaVideoByQuality = true
        )
        assertEquals(1, dupe.count { it.quality == "720p" })
        assertEquals(2, dupe.size)

        // dash_manifest escaped as \u003C, video_dash_manifest raw:
        // BaseURL renditions with Representation quality, declared
        // video even extension-less; audio representation kept apart
        // only by its own URL, never a thumbnail.
        val dashHtml = "{\"video_dash_manifest\":\"" +
            "\\u003CMP D\\u003E" +
            "\\u003CRepresentation width=\\\"720\\\" height=\\\"1280\\\" mimeType=\\\"video/mp4\\\"\\u003E" +
            "\\u003CBaseURL\\u003Ehttps://scontent.cdninstagram.com/o1/v/t2/f2/m86/AQdash720?oh=m1\\u003C/BaseURL\\u003E" +
            "\\u003C/Representation\\u003E" +
            "\\u003CRepresentation width=\\\"360\\\" height=\\\"640\\\" mimeType=\\\"video/mp4\\\"\\u003E" +
            "\\u003CBaseURL\\u003Ehttps://scontent.cdninstagram.com/o1/v/t2/f2/m69/AQdash360?oh=m2\\u003C/BaseURL\\u003E" +
            "\\u003C/Representation\\u003E\\u003C/MPD\\u003E\"}"
        val dash = parseEmbeddedMedia(dashHtml, "Instagram")
        assertEquals(2, dash.count { it.kind == "فيديو" })
        assertTrue(dash.any { it.quality == "720p" })
        assertTrue(dash.any { it.quality == "360p" })

        // Mixed carousel: batch images kept next to the video,
        // exact counts, video first.
        val mixedHtml = """
            {"carousel_media":[
              {"image_versions2":{"candidates":[
                {"width":1080,"height":1080,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/111111111_1_n.jpg?oh=a"}]}},
              {"video_versions":[{"width":720,"height":720,"url":"https:\/\/scontent.cdninstagram.com\/o1\/v\/t2\/f2\/m86\/AQcar720?oh=b"}]},
              {"image_versions2":{"candidates":[
                {"width":1080,"height":1080,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/222222222_1_n.jpg?oh=c"}]}}
            ]}
        """.trimIndent()
        val mixed = parseEmbeddedMedia(mixedHtml, "Instagram")
        assertEquals(1, mixed.count { it.kind == "فيديو" })
        assertEquals(2, mixed.count { it.kind == "صورة" })
        assertEquals("فيديو", mixed.first().kind)

        // Image-only carousel: every image kept, no fake video.
        val imagesHtml = """
            {"carousel_media":[
              {"image_versions2":{"candidates":[
                {"width":1080,"height":1080,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/111111111_1_n.jpg?oh=a"}]}},
              {"image_versions2":{"candidates":[
                {"width":1080,"height":1080,"url":"https:\/\/scontent.cdninstagram.com\/v\/t51.2885-15\/222222222_1_n.jpg?oh=c"}]}}
            ]}
        """.trimIndent()
        val images = parseEmbeddedMedia(imagesHtml, "Instagram")
        assertEquals(2, images.size)
        assertTrue(images.all { it.kind == "صورة" })

        // Modern Meta video paths are media; t51 images never are.
        assertTrue(isMediaStreamUrl(
            "https://scontent.cdninstagram.com/o1/v/t2/f2/m86/AQhd?oh=v"
        ))
        assertTrue(isMediaStreamUrl(
            "https://scontent.cdninstagram.com/v/t51.2885-15/x.jpg?stp=dst-mp4"
        ).not())
    }

    @Test
    fun vc85PagePostPfbidAndSingleVideoUrls() {
        // vc85: a page post now carries an opaque id instead of a number.
        assertEquals(
            "pfbid0AbCdEf1234567890",
            facebookPostIdFromUrl(
                "https://www.facebook.com/AiInstinct/posts/pfbid0AbCdEf1234567890"
            )
        )
        assertEquals(
            "pfbid0AbCdEf1234567890",
            facebookPostIdFromUrl(
                "https://www.facebook.com/permalink.php?story_fbid=pfbid0AbCdEf1234567890&id=100"
            )
        )
        assertEquals(
            "123456789012345",
            facebookPostIdFromUrl("https://www.facebook.com/group/123/posts/123456789012345/")
        )
        assertTrue(
            isFacebookPhotoPostUrl("https://www.facebook.com/AiInstinct/posts/pfbid0AbCdEf1234567890")
        )
        assertTrue(isFacebookSingleVideoUrl("https://www.facebook.com/reel/1234567890"))
        assertTrue(isFacebookSingleVideoUrl("https://www.facebook.com/watch/?v=1234567890"))
        assertFalse(
            isFacebookSingleVideoUrl("https://www.facebook.com/AiInstinct/posts/pfbid0AbCdEf1234567890")
        )
        assertFalse(isFacebookSingleVideoUrl("https://www.youtube.com/watch?v=12345678901"))
    }

    @Test
    fun facebookSubattachmentsExtractionIsScopedAndOrdered() {
        val payload = """
            {"unrelated":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/999999999_1_n.jpg"},
             "story":{"attachments":[{"styles":{"attachment":{"all_subattachments":{
               "count":3,
               "nodes":[
                 {"title":"brace } in string","media":{"image":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/111111111_1_s320x320_n.jpg?a=1"}}},
                 {"media":{"image":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/111111111_1_n.jpg?a=2"}}},
                 {"media":{"image":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/222222222_1_n.jpg"}}},
                 {"media":{"image":{"uri":"https:\/\/static.xx.fbcdn.net\/rsrc.php\/v3\/icon.png"}}},
                 {"media":{"image":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/333333333_1_n.jpg"}}}
               ]
             }}}}]},
             "trailing":{"uri":"https:\/\/scontent.xx.fbcdn.net\/v\/t39.30808-6\/888888888_1_n.jpg"}}
        """.trimIndent()
        val parsed = extractFacebookSubattachments(payload)
        assertEquals(3, parsed.count)
        assertEquals(3, parsed.uris.size)
        assertTrue(parsed.uris[0].contains("111111111_1_n.jpg"))
        assertTrue(parsed.uris[1].contains("222222222_1_n.jpg"))
        assertTrue(parsed.uris[2].contains("333333333_1_n.jpg"))
        assertTrue(parsed.uris.none { it.contains("999999999") || it.contains("888888888") || it.contains("rsrc.php") })
    }


    // ===== vc111: the silent-YouTube block is decided by this one function =====
    // Each case is named after the outcome Jaafar asked for: a progressive or
    // unknown format must download, and only a format the metadata knows to be
    // picture-only with no audio path at all may be blocked.

    private fun vc111Row(
        itag: String,
        url: String = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=" + itag,
        quality: String = "",
        preMerged: Boolean = false,
        muxAudioUrl: String = "",
        muxAudioItag: String = ""
    ) = DownloadItem(
        url = url,
        fileName = "video.mp4",
        sourceItag = itag,
        sourceQuality = quality,
        preMergedFormat = preMerged,
        muxAudioUrl = muxAudioUrl,
        muxAudioItag = muxAudioItag
    )

    /** 1) itag 18 (360p progressive): sound is inside the file → download. */
    @Test
    fun vc111Itag18ProgressiveIsNeverBlocked() {
        assertFalse(
            "itag 18 carries its own audio and must download",
            vc111Row("18").isCertainlyVideoOnly()
        )
    }

    /** 2) every other progressive itag → download. */
    @Test
    fun vc111AllProgressiveItagsAreNeverBlocked() {
        for (itag in listOf("22", "37", "38", "43", "44", "45", "46")) {
            assertFalse(
                "progressive itag " + itag + " must download",
                vc111Row(itag).isCertainlyVideoOnly()
            )
        }
    }

    /** 3) a video-only stream with companion audio → download and mux. */
    @Test
    fun vc111VideoOnlyWithCompanionAudioIsNeverBlocked() {
        assertFalse(
            "video-only itag 137 with muxAudioUrl must download and mux",
            vc111Row(
                "137",
                muxAudioUrl = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=140",
                muxAudioItag = "140"
            ).isCertainlyVideoOnly()
        )
        assertFalse(
            "a muxAudioItag alone is still an audio path",
            vc111Row("248", muxAudioItag = "251").isCertainlyVideoOnly()
        )
    }

    /** 4) known video-only itags with no audio path at all → the only block. */
    @Test
    fun vc111KnownVideoOnlyWithoutAnyAudioPathIsBlocked() {
        val videoOnly = listOf(
            "133", "134", "135", "136", "137", "160", "242", "243", "244",
            "247", "248", "271", "272", "278", "298", "299", "302", "303",
            "308", "313", "315", "337", "394", "395", "396", "397"
        )
        for (itag in videoOnly) {
            assertTrue(
                "video-only itag " + itag + " with no audio path must be blocked",
                vc111Row(itag).isCertainlyVideoOnly()
            )
        }
    }

    /** 5) an itag we do not know → download (a wrong block is the worse bug). */
    @Test
    fun vc111UnknownItagIsNeverBlocked() {
        assertFalse(
            "unknown itag 999 must download",
            vc111Row("999").isCertainlyVideoOnly()
        )
    }

    /** 6) no itag at all → download. */
    @Test
    fun vc111BlankItagIsNeverBlocked() {
        assertFalse(
            "blank itag must download",
            vc111Row("", url = "https://example.com/video.mp4").isCertainlyVideoOnly()
        )
    }

    /** The stored pre-merged flag always means the file has sound → download. */
    @Test
    fun vc111PreMergedFormatIsNeverBlocked() {
        assertFalse(
            "preMergedFormat means audio is inside the file",
            vc111Row("137", preMerged = true).isCertainlyVideoOnly()
        )
    }


    // ===== vc113: YouTube rows that cannot be downloaded are never offered =====
    // The failures on 2026-12-27 were: the ladder answered LOGIN_REQUIRED (no
    // formats at all), the page answer carried formats with no url (SABR), and
    // the rows that were offered from the web player answered HTTP 403 at 0
    // bytes. Each case below is named after the outcome the sheet must show.

    private fun vc113Format(json: String) = org.json.JSONObject(json)

    /** (a) a SABR answer (ranges, no url) never becomes a row; a real one does. */
    @Test
    fun vc113SabrAnswerWithoutUrlNeverBecomesARow() {
        val sabr = vc113Format(
            "{\"itag\":137,\"mimeType\":\"video/mp4\"," +
                "\"initRange\":{\"start\":\"0\",\"end\":\"740\"}," +
                "\"indexRange\":{\"start\":\"741\",\"end\":\"1462\"}}"
        )
        assertNull(
            "a format with no url has nothing to download",
            youTubeFormatUrl(sabr)
        )
        val cipher = vc113Format(
            "{\"itag\":137,\"signatureCipher\":\"s=abc&url=https%3A%2F%2Fx\"}"
        )
        assertNull("signatureCipher is never deciphered", youTubeFormatUrl(cipher))
        val plain = vc113Format(
            "{\"itag\":18,\"url\":\"https://rr1---sn-x.googlevideo.com/videoplayback?itag=18&c=ANDROID_VR\"}"
        )
        assertTrue(
            "a format with a direct url does become a row",
            youTubeFormatUrl(plain)?.startsWith("https://rr1---sn-x.googlevideo.com") == true
        )
    }

    /** (b) a web-player URL with no PO token and no captured request is not offered. */
    @Test
    fun vc113WebPlayerUrlWithoutPotIsNotOffered() {
        val web = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=134&c=WEB&nocap=1"
        val mweb = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=243&c=MWEB&nocap=1"
        assertTrue(
            "c=WEB with no pot cannot be fetched outside the player session",
            youTubeUrlNeedsPlayerSession(web)
        )
        assertTrue(
            "c=MWEB with no pot is the same case",
            youTubeUrlNeedsPlayerSession(mweb)
        )
        assertTrue(
            "and with nothing captured there is no way to fetch it",
            youTubeRowNeedsCapture(web)
        )
    }

    /** (b2) the player's own captured request makes that row downloadable. */
    @Test
    fun vc113CapturedRequestMakesTheRowDownloadable() {
        val url = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=134&c=WEB&cap=1"
        rememberYouTubeMediaRequest(
            url,
            mapOf(
                "User-Agent" to "player-ua",
                "Cookie" to "SID=abc",
                "Range" to "bytes=0-1023",
                "Referer" to "https://www.youtube.com/"
            )
        )
        assertFalse(
            "a captured request means the row can be replayed",
            youTubeRowNeedsCapture(url)
        )
        val headers = youTubeMediaRequestHeaders(url)
        assertTrue("the player's Cookie is kept", headers.contains("Cookie: SID=abc"))
        assertTrue("the player's User-Agent is kept", headers.contains("User-Agent: player-ua"))
        assertFalse("Range is the downloader's own", headers.contains("Range:"))
    }

    /** (c) an Innertube-client URL, or a web URL that carries a PO token, is offered. */
    @Test
    fun vc113InnertubeClientUrlIsOffered() {
        for (client in listOf("ANDROID_VR", "VISIONOS", "IOS_PRODUCER")) {
            val url = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=137&c=" + client
            assertFalse(
                "c=" + client + " downloads with no session",
                youTubeUrlNeedsPlayerSession(url)
            )
            assertFalse(
                "c=" + client + " never needs a capture",
                youTubeRowNeedsCapture(url)
            )
        }
        assertFalse(
            "a web URL carrying pot is usable",
            youTubeUrlNeedsPlayerSession(
                "https://rr1---sn-x.googlevideo.com/videoplayback?itag=18&c=WEB&pot=abc"
            )
        )
    }

    /** (d) a video-only stream with companion audio is offered and muxed. */
    @Test
    fun vc113CompanionAudioRowIsOffered() {
        val row = DetectedMedia(
            url = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=137&c=ANDROID_VR",
            quality = "1080p",
            kind = "فيديو",
            companionAudioUrl = "https://rr1---sn-x.googlevideo.com/videoplayback?itag=140",
            companionAudioItag = "140"
        )
        assertFalse(
            "a row with companion audio is a full download",
            row.isVideoOnlyFormat()
        )
        assertFalse(
            "and it is not dropped as a session-bound web URL",
            youTubeUrlNeedsPlayerSession(row.url)
        )
    }


    // ===== vc113: the YouTube session rung asks only when it holds a token =====
    // The diagnostics show /yt/session answering 400 "missing_po_token" on
    // every call made with an empty token, so the app must not ask then.

    @Test
    fun vc113SessionIsSentOnlyWithAToken() {
        assertEquals(
            "a minted token is what the session call needs",
            YouTubeSessionPlan.SEND,
            youTubeSessionPlan("vd-123", "pot-abc")
        )
    }

    @Test
    fun vc113EmptyTokenNeverCallsTheService() {
        assertEquals(
            "visitorData without a token is not a session",
            YouTubeSessionPlan.NEEDS_TOKEN,
            youTubeSessionPlan("vd-123", "")
        )
        assertEquals(
            "nothing at all is not a session either",
            YouTubeSessionPlan.NO_VISITOR,
            youTubeSessionPlan("", "")
        )
    }

    // ===== vc115: every service stream goes through the proxy =====
    // A service-minted googlevideo URL is signed for the server's IP
    // (`ip=...` in the signature), so the phone's download of that URL
    // is answered 403. Video must be proxied exactly like audio.

    @Test
    fun vc115ServiceVideoStreamIsProxied() {
        val url = YouTubeService.proxiedStream("https://rr1---sn-x.googlevideo.com/videoplayback?id=o-1", "video")
        assertTrue(
            "the video stream must leave through /yt/stream",
            url.contains("/yt/stream?kind=video&url=")
        )
    }

    @Test
    fun vc115ServiceAudioStreamIsProxied() {
        val url = YouTubeService.proxiedStream("https://rr1---sn-x.googlevideo.com/videoplayback?id=o-2", "audio")
        assertTrue(
            "the audio stream must leave through /yt/stream",
            url.contains("/yt/stream?kind=audio&url=")
        )
    }
}
