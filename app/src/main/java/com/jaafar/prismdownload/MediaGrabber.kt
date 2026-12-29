package com.jaafar.prismdownload

import org.json.JSONObject
import java.io.File
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

/**
 * Original in-page media grabber for TRISM+.
 *
 * It only uses what the loaded page itself exposes to the WebView:
 * <video>/<audio>/<source> elements, OpenGraph/Twitter stream metadata,
 * resource-timing entries for requests the page already made, media URLs
 * embedded in page scripts/JSON, and YouTube's own player response
 * (ytInitialPlayerResponse) when the page provides direct format URLs.
 *
 * It deliberately does NOT decipher signatureCipher values, bypass DRM,
 * or extract anything the page does not expose. Those cases surface as
 * honest notices in the detected-files dialog instead of fake downloads.
 */
data class DetectedMedia(
    val url: String,
    val title: String = "",
    val quality: String = "",
    val format: String = "",
    val kind: String = "فيديو", // فيديو / صوت / ملف / بث HLS / بث DASH
    val note: String = "",
    val sizeBytes: Long = -1L,
    val source: String = "",
    // Stable identity for one photo across rescans and renditions: the
    // CDN file name without its size marker. Empty for everything else,
    // which keeps the canonical-key behaviour unchanged.
    val dedupeKey: String = "",
    val downloadable: Boolean = true,
    val dashRepresentationId: String = "",
    // vc107: the id of the item this URL belongs to, when the page names
    // it near the URL (TikTok). Empty means the page did not tie the
    // file to an item, so it can only be trusted from a source that is
    // itself tied to the id (the embed page for that id).
    val pageItemId: String = "",
    // Composite YouTube row: this video-only stream plus the best
    // separate audio stream, muxed on-device after both download.
    val companionAudioUrl: String = "",
    val companionAudioItag: String = "",
    val companionAudioBytes: Long = -1L
) {
    /**
     * Unique selection key: one DASH manifest can yield several qualities.
     * Otherwise the canonical media key, so the same file captured again
     * with a fresh signed query or a byte-range window (Instagram/Meta CDN
     * does both constantly) collapses into one entry instead of a list of
     * identical-looking duplicates.
     */
    val key: String
        get() = when {
            dedupeKey.isNotBlank() -> dedupeKey
            dashRepresentationId.isBlank() -> canonicalMediaKey(url)
            else -> "$url#dash=$dashRepresentationId"
        }

    val streamType: String
        get() = when {
            kind.contains("DASH") || isDashUrl(url) -> "dash"
            kind.contains("HLS") || isHlsUrl(url) -> "hls"
            else -> ""
        }

    /**
     * vc103: a row that is one file with picture and sound already inside
     * (a progressive MP4, or a reel/post's og:video) must never enter a
     * mux path — there is nothing to merge, and running the muxer on it is
     * what produced "الفيديو نزل بلا صوت" after a format labelled merged.
     */
    fun isPreMergedFormat(): Boolean {
        val s = source.lowercase(Locale.US)
        if (s == "yt-svc-premerged") return true
        return s == "og_video" || s == "browser_native_hd_url" ||
            s == "browser_native_sd_url" || s == "hd_src" || s == "sd_src"
    }

    fun qualityRank(): Int {
        // vc74: these two patterns used to be compiled on every call, and
        // this runs inside the sheet's sort comparator; hoisted to file
        // level so a sort no longer recompiles them (behaviour unchanged).
        val fromQuality = QUALITY_RANK_P.find(quality)?.groupValues?.get(1)?.toIntOrNull()
        if (fromQuality != null) return fromQuality
        val height = QUALITY_RANK_DIM.find(quality)
            ?.groupValues?.get(2)?.toIntOrNull()
        return height ?: 0
    }

    fun suggestedFileName(pageTitle: String): String {
        // A Facebook/Instagram post's title arrives as escaped markup
        // ("&amp;#x62d;…"), which used to become the file name verbatim.
        val base = decodeHtmlEntities(title.ifBlank { pageTitle })
            .replace(Regex("(?i)\\s*-\\s*YouTube\\s*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        val ext = extensionFor(this)
        val stem = when {
            base.isNotBlank() && !base.startsWith("http") -> base
            else -> detectedStemFromUrl(url)
        }
        val qualityPart = quality.substringBefore(' ').takeIf { it.matches(Regex("\\d{3,4}p")) }
        val name = listOf(stem, qualityPart).filter { !it.isNullOrBlank() }.joinToString(" - ")
        return FileTypes.sanitize("$name.$ext")
    }

    /** Prefer the entry carrying richer metadata when the same file repeats. */
    fun mergedWith(other: DetectedMedia): DetectedMedia = copy(
        // Innertube formats are the proven download path; a captured
        // player URL for the same itag must never replace them (it is
        // PO-bound and lands as a 403 / 31-byte stub in the browser).
        url = when {
            // 1.0.22: the yt.jaafarai.cv proxy stream is the first
            // YouTube path; it beats Innertube and captured-player
            // URLs for the same format whenever entries merge.
            other.source == "ytproxy" && source != "ytproxy" -> other.url
            source == "ytproxy" && other.source != "ytproxy" -> url
            // Player capture with PO token beats any token-less URL.
            !mediaUrlParam(other.url, "pot").isNullOrBlank() &&
                mediaUrlParam(url, "pot").isNullOrBlank() -> other.url
            !mediaUrlParam(url, "pot").isNullOrBlank() &&
                mediaUrlParam(other.url, "pot").isNullOrBlank() -> url
            other.source == "innertube" && source != "innertube" -> other.url
            source == "innertube" && other.source != "innertube" -> url
            mediaUrlScore(other.url) > mediaUrlScore(url) -> other.url
            else -> url
        },
        title = title.ifBlank { other.title },
        quality = quality.ifBlank { other.quality },
        format = format.ifBlank { other.format },
        kind = if (kind == "ملف") other.kind else kind,
        note = note.ifBlank { other.note },
        sizeBytes = if (sizeBytes > 0) sizeBytes else other.sizeBytes,
        source = when {
            source == "ytproxy" || other.source == "ytproxy" -> "ytproxy"
            source == "innertube" || other.source == "innertube" -> "innertube"
            else -> source.ifBlank { other.source }
        },
        downloadable = downloadable && other.downloadable,
        companionAudioUrl = if (isPreMergedFormat() || other.isPreMergedFormat()) ""
        else companionAudioUrl.ifBlank { other.companionAudioUrl },
        companionAudioItag = companionAudioItag.ifBlank {
            other.companionAudioItag
        },
        companionAudioBytes = if (companionAudioBytes > 0) {
            companionAudioBytes
        } else other.companionAudioBytes
    )
}

/**
 * Clean the social-share format list: drop fake/tiny renditions and
 * duplicates, keep only real formats with their true sizes.
 *
 * Instagram/Meta capture regularly yields phantom MP4 rows whose
 * "size" is a 17-byte error page, next to the real 2.0MB rendition.
 * A known size under 10KB cannot be a real social video/audio format,
 * so it is dropped whenever a real (or unknown-size) format of the
 * same kind exists; if every format is tiny the largest is kept so
 * the sheet never empties itself. Duplicates — same kind, quality,
 * format and known size, or the same canonical key — collapse to the
 * best entry (clean before watermarked, richer metadata first).
 * Unknown-size renditions are kept: no size is not a fake size.
 */
fun cleanShareFormats(
    items: List<DetectedMedia>,
    sizes: Map<String, Long> = emptyMap(),
    // Instagram reel/tv only: the same rendition arrives via
    // video_versions AND the dash manifest under different CDN
    // paths with unknown sizes, listing identical "720p" rows.
    // Collapse Meta video rows by quality+format there; carousel
    // posts (several real videos) never pass this flag.
    dedupeMetaVideoByQuality: Boolean = false
): List<DetectedMedia> {
    fun effectiveSize(media: DetectedMedia): Long =
        sizes[media.key]?.takeIf { it > 0 } ?: media.sizeBytes
    val tinyThreshold = 10L * 1024L
    val byKind = items.groupBy { it.kind }
    val kept = items.filter { media ->
        val size = effectiveSize(media)
        if (media.kind == "صورة" || media.streamType.isNotEmpty() || size <= 0 || size >= tinyThreshold) {
            true
        } else {
            // Tiny known size: fake when any sibling is real/unknown.
            val siblings = byKind[media.kind].orEmpty()
            val hasReal = siblings.any {
                val other = effectiveSize(it)
                other <= 0 || other >= tinyThreshold
            }
            if (hasReal) false
            else size == siblings.maxOf { effectiveSize(it) }
        }
    }
    val best = linkedMapOf<String, DetectedMedia>()
    for (media in kept) {
        val size = effectiveSize(media)
        val dedupeKey = if (dedupeMetaVideoByQuality &&
            media.kind == "فيديو" && media.quality.isNotBlank() &&
            (media.url.contains("cdninstagram.com") ||
                media.url.contains("fbcdn.net"))
        ) {
            listOf(
                media.kind, media.quality.trim().lowercase(Locale.US),
                media.format.trim().lowercase(Locale.US),
                media.note.contains("بعلامة مائية").toString()
            ).joinToString("|")
        } else if ((isYouTubeProxyUrl(media.url) ||
                isGoogleVideoUrl(media.url)) &&
            media.kind != "صورة" && media.quality.isNotBlank()) {
            // Composite row size = video+audio; a raw silent row of
            // the same quality must collapse into it, not duplicate.
            listOf(
                media.kind, media.quality.trim().lowercase(Locale.US),
                "youtube"
            ).joinToString("|")
        } else if (size > 0 && media.kind != "صورة") {
            listOf(
                media.kind, media.quality.trim().lowercase(Locale.US),
                media.format.trim().lowercase(Locale.US), size.toString(),
                media.note.contains("بعلامة مائية").toString()
            ).joinToString("|")
        } else {
            "key|" + media.key
        }
        val existing = best[dedupeKey]
        best[dedupeKey] = when {
            existing == null -> media
            media.companionAudioUrl.isNotBlank() &&
                existing.companionAudioUrl.isBlank() -> media
            existing.companionAudioUrl.isNotBlank() &&
                media.companionAudioUrl.isBlank() -> existing
            // Same format from the proxy and from a captured player /
            // Innertube URL: keep the proxy stream (1.0.22 first path).
            media.source == "ytproxy" && existing.source != "ytproxy" -> media
            existing.source == "ytproxy" && media.source != "ytproxy" -> existing
            existing.note.contains("بعلامة مائية") &&
                !media.note.contains("بعلامة مائية") -> media
            media.quality.isNotBlank() && existing.quality.isBlank() -> media
            effectiveSize(media) > effectiveSize(existing) &&
                existing.quality == media.quality -> media.mergedWith(existing)
            else -> existing.mergedWith(media)
        }
    }
    return best.values.toList()
}

/** Source priority when the same YouTube format arrives via several paths. */
private fun detectedSourcePriority(media: DetectedMedia): Int = when {
    media.source == "ytproxy" || isYouTubeProxyUrl(media.url) -> 0
    isGoogleVideoUrl(media.url) && media.source != "innertube" -> 1
    media.source == "innertube" -> 2
    else -> 3
}

/**
 * 1.0.25 (كعبورة edit 5): ONE row per kind+quality for YouTube
 * formats in Browser.detectedFor. 1.0.23 collapsed by videoId+itag,
 * so the same 720p still listed several times when it arrived as
 * different itags (progressive 22, video-only 136, WEBM 247, ...)
 * through the proxy / captured player / Innertube paths. Identity
 * for a YouTube format is now videoId+kind+normalized quality; the
 * winner is by source priority — proxy first, then the captured
 * player URL, then Innertube — and only within one source does a
 * progressive (audio+video) row beat a video-only row of the same
 * quality. Missing metadata is filled from the losers.
 * Non-media file rows (kind ملف, and صورة / HLS / DASH rows) are
 * unfiltered: they collapse only by their canonical key as before,
 * never by kind+quality. A googlevideo URL with no known page
 * video id cannot be tied to a video, so it also stays by key
 * rather than merging with an unrelated video's same quality.
 * Pure: unit-tested.
 */
fun dedupeDetectedMedia(
    items: List<DetectedMedia>,
    pageVideoId: String? = null
): List<DetectedMedia> {
    fun isYouTubeFormat(media: DetectedMedia): Boolean {
        if (media.kind == "ملف" || media.kind == "صورة" ||
            media.kind.contains("HLS") || media.kind.contains("DASH")) {
            return false
        }
        return isYouTubeProxyUrl(media.url) || isGoogleVideoUrl(media.url) ||
            media.source == "ytproxy" || media.source == "innertube"
    }
    fun qualityKey(media: DetectedMedia, itag: String?): String? {
        var raw = media.quality.trim().lowercase(Locale.US)
            .replace(" ", "")
        if (raw.isBlank() && itag != null) {
            raw = youTubeItagInfo(itag)?.first
                ?.lowercase(Locale.US).orEmpty()
        }
        if (raw.isBlank()) {
            // Unknown quality: keep distinct itags distinct instead
            // of collapsing every unlabelled format into one row.
            return itag?.let { "itag:$it" }
        }
        val dims = Regex("^(\\d{3,4})[x×](\\d{3,4})$").find(raw)
        if (dims != null) {
            val shortSide = minOf(
                dims.groupValues[1].toInt(), dims.groupValues[2].toInt()
            )
            return "${shortSide}p"
        }
        if (raw.matches(Regex("\\d{3,4}")) && media.kind != "صوت") {
            return raw + "p"
        }
        // "720p" and "720p60" stay distinct rows; "128kbps" as-is.
        return raw
    }
    fun identity(media: DetectedMedia): String {
        if (isYouTubeFormat(media)) {
            val itag = googleVideoItag(media.url)
                .takeIf { it.isNotBlank() && it.all { c -> c.isDigit() } }
            val videoId = when {
                isYouTubeProxyUrl(media.url) || media.source == "ytproxy" ->
                    mediaUrlParam(media.url, "v")
                        ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
                        ?: pageVideoId?.takeIf {
                            it.matches(Regex("[A-Za-z0-9_-]{11}"))
                        }
                else -> pageVideoId?.takeIf {
                    it.matches(Regex("[A-Za-z0-9_-]{11}"))
                }
            }
            val quality = qualityKey(media, itag)
            if (videoId != null && quality != null) {
                val kind = media.kind.trim().ifBlank {
                    if (itag != null &&
                        youTubeItagInfo(itag)?.third == tr("صوت فقط")
                    ) "صوت" else "فيديو"
                }
                return "yt:$videoId:$kind:$quality"
            }
        }
        return "key:" + media.key
    }
    fun formatRank(media: DetectedMedia): Int =
        when (media.format.trim().uppercase(Locale.US)) {
            "MP4", "M4A" -> 0
            "WEBM" -> 1
            else -> 2
        }
    val groups = linkedMapOf<String, MutableList<DetectedMedia>>()
    items.forEach { media ->
        groups.getOrPut(identity(media)) { mutableListOf() } += media
    }
    return groups.values.map { group ->
        val ranked = group.sortedWith(
            compareByDescending<DetectedMedia> { it.downloadable }
                // Audio wins over source: a silent proxy row must
                // never hide a muxed row of the same quality.
                .thenBy { it.isVideoOnlyFormat() }
                .thenBy { detectedSourcePriority(it) }
                .thenBy { formatRank(it) }
                .thenByDescending { it.sizeBytes }
                .thenByDescending { mediaUrlScore(it.url) }
        )
        var best = ranked.first()
        ranked.drop(1).forEach { other ->
            // Fill blanks from the losers, but the winner keeps its
            // url/source/downloadable: mergedWith would AND the
            // downloadable flags and could hide a working format.
            best = best.mergedWith(other).copy(
                url = best.url,
                source = best.source,
                downloadable = best.downloadable,
                dashRepresentationId = best.dashRepresentationId
            )
        }
        best
    }
}

private val PROGRESSIVE_YOUTUBE_ITAGS =
    setOf("18", "22", "37", "38", "43", "44", "45", "46")

private fun isVideoOnlyNote(text: String): Boolean {
    val lower = text.lowercase(Locale.US)
    return text.contains("بلا صوت") || lower.contains("no audio") ||
        lower.contains("sans son") || lower.contains("ohne ton") ||
        lower.contains("sessiz")
}

/** True when this video format is known to carry no audio track. */
fun DetectedMedia.isVideoOnlyFormat(): Boolean {
    if (companionAudioUrl.isNotBlank()) return false
    if (kind == "صوت" || kind == "ملف" || kind == "صورة") return false
    val itag = googleVideoItag(url)
    if (itag in PROGRESSIVE_YOUTUBE_ITAGS) return false
    if (isVideoOnlyNote(note)) return true
    // Known adaptive itag with a blank note: video-only by itag.
    return (isGoogleVideoUrl(url) || isYouTubeProxyUrl(url)) &&
        itag.isNotBlank() && itag.all { it.isDigit() } &&
        youTubeItagInfo(itag)?.third?.let { isVideoOnlyNote(it) } == true
}

/**
 * 1.0.23 browser format order: progressive (audio+video) first —
 * best up to 720p, then the closest above 720p — then video-only up
 * to 720p, then video-only above 720p. A 1080p video-only row must
 * never head the list or be the preselected default while a
 * progressive or <=720p choice exists. Every format stays listed;
 * only the order (and therefore the default) changes. Pure.
 */
fun browserFormatBucket(media: DetectedMedia): Int {
    val rank = media.qualityRank()
    return when {
        media.kind == "صوت" -> 6
        media.kind == "ملف" || media.kind == "صورة" -> 7
        media.isVideoOnlyFormat() -> when {
            rank in 1..720 -> 3
            rank > 720 -> 4
            else -> 5
        }
        else -> when {
            rank in 1..720 -> 0
            rank > 720 -> 1
            else -> 2
        }
    }
}

val browserFormatComparator: Comparator<DetectedMedia> =
    compareBy<DetectedMedia> { browserFormatBucket(it) }
        .thenBy {
            // <=720p buckets: highest first. Above-720p buckets:
            // closest to 720p first (1080p before 2160p).
            val rank = it.qualityRank()
            if (browserFormatBucket(it) in setOf(1, 4)) rank else -rank
        }
        .thenBy { detectedSourcePriority(it) }
        .thenByDescending { it.sizeBytes }

fun orderBrowserFormats(items: List<DetectedMedia>): List<DetectedMedia> =
    // Jaafar v8: a silent video row is never listed or selectable.
    // Composite rows carry companionAudioUrl, so isVideoOnlyFormat()
    // is false for them and they stay.
    items.filterNot { it.kind == "فيديو" && it.isVideoOnlyFormat() }
        .sortedWith(browserFormatComparator)

/** The format the browser preselects: first in [orderBrowserFormats]. */
fun preferredBrowserFormat(items: List<DetectedMedia>): DetectedMedia? =
    items.filter { it.downloadable && it.kind != "صوت" && it.kind != "ملف" &&
            !it.isVideoOnlyFormat() }
        .minWithOrNull(browserFormatComparator)
        ?: items.firstOrNull { it.downloadable && !it.isVideoOnlyFormat() }
        ?: items.firstOrNull { !it.isVideoOnlyFormat() }

/** True when at least one downloadable muxed audio+video row exists. */
fun youTubeHasMuxedFormat(items: List<DetectedMedia>): Boolean =
    items.any { it.downloadable && it.kind == "فيديو" && !it.isVideoOnlyFormat() }

/**
 * Best separate audio to mux with an adaptive video row. MP4 video
 * prefers AAC itags (140/141) so FFmpeg can stream-copy; WEBM video
 * prefers Opus (251/250/249). Falls back to highest bitrate. Pure.
 */
fun bestYouTubeCompanionAudio(
    video: DetectedMedia,
    audioRows: List<DetectedMedia>
): DetectedMedia? {
    if (audioRows.isEmpty()) return null
    val webm = video.format.contains("WEBM", true) ||
        googleVideoItag(video.url) in setOf(
            "242", "243", "244", "245", "246", "247", "248", "271",
            "278", "302", "303", "308", "313", "315"
        )
    val preferred = if (webm) {
        listOf("251", "250", "249", "140", "141", "139")
    } else {
        listOf("140", "141", "251", "250", "249", "139")
    }
    for (itag in preferred) {
        audioRows.firstOrNull {
            googleVideoItag(it.url) == itag
        }?.let { return it }
    }
    return audioRows.maxWithOrNull(compareBy<DetectedMedia> {
        Regex("(\\d+)").find(it.quality)?.groupValues?.get(1)
            ?.toIntOrNull() ?: 0
    }.thenBy { it.sizeBytes })
}

/** Clear Arabic sheet message after the automatic YouTube retry. */
fun youTubeExtractionFailureMessage(): String =
    tr("ما وصلت صيغ فيديو مع صوت بسرعة (403/429 أو رد فارغ) — " +
        "ما رح نعرض فيديو بلا صوت. كبس إعادة المحاولة بعد شوي.")

/**
 * Deterministic YouTube presentation: dedupe, muxed video first
 * (highest quality first), then clearly-labelled video-only rows
 * paired in their note with the best separate audio track, then
 * audio. Arrival/client order never changes the result.
 */
fun stabilizeYouTubeFormats(
    items: List<DetectedMedia>,
    videoId: String? = null
): List<DetectedMedia> {
    val deduped = dedupeDetectedMedia(items, videoId)
    val audioRows = deduped.filter { it.kind == "صوت" && it.downloadable }
    val labelled = deduped.mapNotNull { media ->
        if (media.kind == "فيديو" && media.isVideoOnlyFormat()) {
            val audio = bestYouTubeCompanionAudio(media, audioRows)
            if (audio == null) {
                // Jaafar v8: no audio track = no video row at all.
                // A silent download is never offered; an audio-only
                // row (when present) is the only fallback.
                null
            } else {
                // Composite row, never a silent row alone: the
                // companion audio downloads with it and FFmpeg muxes
                // both before the download may complete.
                media.copy(
                    note = tr("فيديو + صوت") + " — دمج تلقائي (" +
                        audio.quality.ifBlank { audio.format } + ")",
                    sizeBytes = if (media.sizeBytes > 0 &&
                        audio.sizeBytes > 0) {
                        media.sizeBytes + audio.sizeBytes
                    } else media.sizeBytes,
                    companionAudioUrl = audio.url,
                    companionAudioItag =
                        googleVideoItag(audio.url),
                    companionAudioBytes = audio.sizeBytes
                )
            }
        } else media
    }
    fun bucket(media: DetectedMedia): Int = when {
        media.kind == "فيديو" && !media.isVideoOnlyFormat() -> 0
        media.kind == "فيديو" -> 1
        media.kind == "صوت" -> 2
        else -> 3
    }
    return labelled.filterNot {
        it.kind == "فيديو" && it.isVideoOnlyFormat()
    }.sortedWith(
        compareByDescending<DetectedMedia> { it.downloadable }
            .thenBy { bucket(it) }
            .thenByDescending { it.qualityRank() }
            .thenByDescending {
                Regex("(\\d+)").find(it.quality)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            }
            .thenBy { detectedSourcePriority(it) }
            .thenByDescending { it.sizeBytes }
            .thenBy { it.url }
    )
}

/** Union several extraction answers into one stable format list. */
fun mergeYouTubeResults(
    results: List<Pair<String, List<DetectedMedia>>?>,
    videoId: String
): Pair<String, List<DetectedMedia>>? {
    val present = results.filterNotNull().filter { it.second.isNotEmpty() }
    if (present.isEmpty()) return null
    val title = present.firstOrNull { it.first.isNotBlank() }?.first ?: ""
    val formats = stabilizeYouTubeFormats(present.flatMap { it.second }, videoId)
    return if (formats.isEmpty()) null else title to formats
}

/**
 * 1.0.23: the "download all images" batch button belongs to image
 * posts only (Facebook photo posts, Instagram carousels). On a video
 * reel the extractor also surfaces poster/thumbnail frames — 16 of
 * them on Jaafar's phone — and the batch button offered to download
 * the reel's thumbnails as if they were a photo album. Gate: more
 * than one image, NO video format in the list, and the page itself
 * is not a reel/video URL (so the button cannot flash up before the
 * video format arrives). Pure: unit-tested.
 */
fun showBatchImagesButton(
    pageUrl: String?,
    hasVideo: Boolean,
    imageCount: Int
): Boolean {
    // A video row on a photo post (an ad, a preview) must not hide the
    // batch button: two or more images is the whole condition, and the
    // video/reel PAGE check below still excludes real video pages.
    if (imageCount <= 1) return false
    val url = pageUrl?.trim().orEmpty()
    if (url.isBlank()) return true
    val parsed = runCatching { URL(url) }.getOrNull() ?: return true
    val host = (parsed.host ?: "").lowercase(Locale.US)
    val path = (parsed.path ?: "").lowercase(Locale.US)
    // vc131 (Jaafar, 2026-12-29): an Instagram carousel can arrive as a
    // /share/ token or a profile link, so the strict /p/ rule hid the
    // button. Reels and IGTV stay excluded (their poster frames are not
    // an album); anything else on Instagram is decided by the count
    // above, whatever the post holds (2, 12, 50, 100).
    if (isInstagramHost(host)) {
        if (path.contains("/reel/") || path.contains("/reels/") ||
            path.contains("/tv/")
        ) return false
        return imageCount > 1
    }
    if (host == "fb.watch" || host.endsWith(".fb.watch")) return false
    if (host == "facebook.com" || host.endsWith(".facebook.com")) {
        if (path.contains("/reel/") || path.contains("/reels/") ||
            path.contains("/watch") || path.contains("/videos/")
        ) return false
    }
    return true
}

data class PageScanResult(
    val pageUrl: String,
    val pageTitle: String,
    val items: List<DetectedMedia>,
    val notices: List<String>
)

private val VIDEO_EXTS = listOf(".mp4", ".m4v", ".webm", ".mkv", ".mov", ".avi", ".3gp", ".ogv")
private val AUDIO_EXTS = listOf(".mp3", ".m4a", ".aac", ".ogg", ".oga", ".wav", ".flac", ".opus")
private val SEGMENT_EXTS = listOf(".ts", ".m4s", ".cmfv", ".cmfa")

fun isHlsUrl(url: String): Boolean {
    val clean = url.substringBefore('#').lowercase(Locale.US)
    return clean.substringBefore('?').endsWith(".m3u8") ||
        clean.contains("mime=application%2fx-mpegurl") ||
        clean.contains("mime=application/x-mpegurl") ||
        clean.contains("/manifest/hls")
}

fun isDashUrl(url: String): Boolean {
    val clean = url.substringBefore('#').lowercase(Locale.US)
    return clean.substringBefore('?').endsWith(".mpd") ||
        clean.contains("mime=application%2fdash") ||
        clean.contains("mime=application/dash") ||
        clean.contains("/manifest/dash")
}

/** Facebook/Instagram CDN host (the signed media host of both apps). */
fun isMetaCdnUrl(url: String): Boolean {
    val host = runCatching { URL(url).host }.getOrNull()
        ?.lowercase(Locale.US) ?: return false
    return host == "fbcdn.net" || host.endsWith(".fbcdn.net") ||
        host == "cdninstagram.com" || host.endsWith(".cdninstagram.com")
}

fun isGoogleVideoUrl(url: String): Boolean {
    val lower = url.lowercase(Locale.US)
    return lower.contains("googlevideo.com/videoplayback") ||
        lower.contains("/videoplayback?") ||
        lower.contains("/videoplayback/")
}

/** True for a signed TikTok CDN rendition URL (extension-less). */
fun isTikTokCdnUrl(url: String): Boolean {
    val parsed = runCatching { URL(url) }.getOrNull() ?: return false
    val host = (parsed.host ?: "").lowercase(Locale.US)
    val path = (parsed.path ?: "").lowercase(Locale.US)
    if (host.contains("tiktokcdn")) return true
    if ((host == "tiktok.com" || host.endsWith(".tiktok.com")) &&
        (path.contains("/video/tos/") || path.contains("/video/") &&
            !Regex("/@[^/]+/video/\\d+").containsMatchIn(path))
    ) return true
    return host.contains("tiktok") &&
        url.lowercase(Locale.US).contains("mime_type=video")
}

/**
 * vc107: true for a TikTok ad or static-object asset, which is never a
 * video rendition. The page ships promo creatives (e.g.
 * sf16-va.tiktokcdn.com/obj/eden-va2/.../download/apk_new_8.mp4) next to
 * the real renditions; they carry no watermark and sit on a tiktokcdn
 * host, so the clean-rendition rule picked one and he got an
 * advertisement under the requested video's name.
 */
fun isTikTokAdAssetUrl(url: String): Boolean {
    val parsed = runCatching { URL(url) }.getOrNull() ?: return false
    val host = (parsed.host ?: "").lowercase(Locale.US)
    val path = (parsed.path ?: "").lowercase(Locale.US)
    if (!host.contains("tiktok")) return false
    // Real renditions live under /video/tos/ on a v*-webapp host.
    if (path.contains("/video/tos/")) return false
    if (path.contains("/obj/")) return true
    if (host.startsWith("sf")) return true
    return false
}

/**
 * Merge Cookie header values, later values winning per cookie name.
 * TikTok's CDN only serves the file (instead of an HTML 403 page)
 * when the watch page's session cookies (ttwid / tt_chain_token)
 * ride along; those are set on www.tiktok.com, so a cookie lookup
 * for the CDN host alone misses them and they must be merged in
 * from the page host — same registrable domain, no wider leak.
 */
fun mergeCookieValues(vararg values: String?): String {
    val byName = linkedMapOf<String, String>()
    for (value in values) {
        value.orEmpty().split(';').forEach { part ->
            val pair = part.trim()
            val name = pair.substringBefore('=', "").trim()
            if (name.isNotBlank() && '=' in pair) byName[name] = pair
        }
    }
    return byName.values.joinToString("; ")
}

/** Cookie header value from raw Set-Cookie response headers. */
fun cookieHeaderFromSetCookie(headers: List<String>): String =
    mergeCookieValues(
        headers.joinToString("; ") { it.substringBefore(';').trim() }
    )

/** True for a TikTok watch/share page (not a CDN rendition). */
fun isTikTokPageUrl(url: String): Boolean {
    val parsed = runCatching { URL(url) }.getOrNull() ?: return false
    val host = (parsed.host ?: "").lowercase(Locale.US)
    return (host == "tiktok.com" || host.endsWith(".tiktok.com")) &&
        !isTikTokCdnUrl(url)
}

/**
 * Pick the fresh TikTok rendition to adopt after the signed URL went
 * stale (HTML page / 403 / expired). Clean (no-watermark) renditions
 * always beat the watermarked downloadAddr, the originally chosen
 * quality beats other qualities, and a known size match beats both
 * guesses. The dead URL itself is never re-adopted.
 */
/**
 * vc107: a candidate may only be adopted when it provably belongs to the
 * video the row was queued for. A region page, a feed or a "video
 * unavailable" page can carry someone else's rendition in the same HTML;
 * adopting it produced a finished file that was a different video under
 * the requested name.
 */
fun tiktokCandidateAllowed(
    media: DetectedMedia,
    requiredVideoId: String,
    idBoundSource: Boolean
): Boolean {
    if (requiredVideoId.isBlank()) return true
    val id = media.pageItemId
    if (id.isNotBlank()) return id == requiredVideoId
    // The page never said which item this file is: acceptable only when
    // the page itself is the requested item's page.
    return idBoundSource
}

fun pickFreshTikTokMedia(
    candidates: List<DetectedMedia>,
    oldUrl: String,
    sourceQuality: String = "",
    totalBytes: Long = -1L,
    requiredVideoId: String = "",
    idBoundSource: Boolean = false
): DetectedMedia? {
    val targetRank = Regex("(\\d{3,4})p").find(sourceQuality)
        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val usable = candidates.filter {
        it.downloadable && it.streamType.isEmpty() &&
            it.url.startsWith("http") && it.url != oldUrl &&
            !isTikTokAdAssetUrl(it.url) &&
            (isTikTokCdnUrl(it.url) || isMediaStreamUrl(it.url)) &&
            tiktokCandidateAllowed(it, requiredVideoId, idBoundSource)
    }
    if (usable.isEmpty()) return null
    fun qualityPenalty(media: DetectedMedia): Int {
        val rank = media.qualityRank()
        return when {
            targetRank > 0 && rank > 0 -> kotlin.math.abs(rank - targetRank)
            targetRank > 0 -> 9999
            rank in 1..720 -> -rank
            rank > 720 -> rank
            else -> 5000
        }
    }
    fun sizePenalty(media: DetectedMedia): Long = when {
        totalBytes <= 0L -> 0L
        media.sizeBytes > 0L -> kotlin.math.abs(media.sizeBytes - totalBytes)
        else -> Long.MAX_VALUE / 4
    }
    return usable.sortedWith(
        compareBy<DetectedMedia> { it.note.contains("بعلامة مائية") }
            .thenBy { sizePenalty(it) }
            .thenBy { qualityPenalty(it) }
            .thenByDescending { it.sizeBytes }
    ).first()
}

/** True for a playable/downloadable media or manifest URL (not a segment). */
fun isMediaStreamUrl(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    if (SEGMENT_EXTS.any { path.endsWith(it) }) return false
    if (VIDEO_EXTS.any { path.endsWith(it) } || AUDIO_EXTS.any { path.endsWith(it) }) return true
    if (isHlsUrl(url) || isDashUrl(url) || isGoogleVideoUrl(url)) return true
    if (isYouTubeProxyUrl(url)) return true
    val lower = url.lowercase(Locale.US)
    if (lower.contains("mime=video%2f") || lower.contains("mime=video/") ||
        lower.contains("mime=audio%2f") || lower.contains("mime=audio/") ||
        lower.contains("mime_type=video") || lower.contains("mime_type=audio")
    ) return true
    // TikTok CDN renditions are extension-less:
    // v16-webapp-prime.tiktok.com/video/tos/...?mime_type=video_mp4
    val host = runCatching { URL(url).host ?: "" }.getOrDefault("").lowercase(Locale.US)
    if ((host.contains("tiktokcdn") || host.endsWith("tiktok.com")) &&
        (path.contains("/video/tos/") || path.contains("/video/"))
    ) return true
    // Meta CDN video renditions sometimes arrive extension-less:
    // cdninstagram /v/t50.2886-16/<id> and fbcdn /v/t42.<...>/<id>
    // are the video type codes (t51.* is images, never video).
    if ((host.endsWith("cdninstagram.com") || host.endsWith("fbcdn.net")) &&
        Regex("/v/t(50|42)\\.").containsMatchIn(path)
    ) return true
    // Current Instagram renditions also arrive extension-less under
    // /o1/v/t2/f2/m86|m69|m78/ (and stp=dst-mp4): no .mp4, no t50
    // code, so a reel extracted only its poster images. Image codes
    // (t51.*) stay excluded above and below.
    if ((host.endsWith("cdninstagram.com") || host.endsWith("fbcdn.net")) &&
        !path.contains("/t51.") &&
        (Regex("/o1/v/t2/f2/m(69|78|86)/").containsMatchIn(path) ||
            lower.contains("stp=dst-mp4") || lower.contains("stp=dst-video"))
    ) return true
    return false
}

/** One decoded query parameter of a media URL, or null. */
fun mediaUrlParam(url: String, name: String): String? = queryParams(url)[name]

/**
 * vc120: googlevideo carries its itag and expiry in the PATH as often as in
 * the query — /videoplayback/.../itag/140/.../expire/1766.../. Reading only
 * the query made every path-style URL look like "no itag", which sent the
 * refresh ladder down the wrong branch and printed itag=- in the traces.
 */
fun mediaUrlPathParam(url: String, name: String): String? {
    val path = url.substringBefore('?').substringBefore('#')
    val marker = "/" + name + "/"
    val at = path.indexOf(marker, ignoreCase = true)
    if (at < 0) return null
    val value = path.substring(at + marker.length).substringBefore('/')
    return value.takeIf { it.isNotBlank() }
}

/** vc120: the itag from the path or the query, "" when neither has one. */
fun googleVideoItag(url: String): String =
    mediaUrlParam(url, "itag") ?: mediaUrlPathParam(url, "itag") ?: ""

/** vc120: the signed expiry from the path or the query, null when absent. */
fun googleVideoExpire(url: String): Long? =
    (mediaUrlParam(url, "expire") ?: mediaUrlPathParam(url, "expire"))
        ?.toLongOrNull()

/**
 * Video id for re-extracting a fresh googlevideo URL, from the source
 * page only. A direct googlevideo link carries no video id (its `id`
 * parameter is an opaque media id), so such items cannot refresh.
 */
fun youTubeVideoId(sourceUrl: String, mediaUrl: String = ""): String? {
    val host = runCatching { URL(sourceUrl).host ?: "" }
        .getOrDefault("").lowercase(Locale.US)
    val isYouTubePage = host == "youtu.be" || host == "youtube.com" ||
        host.endsWith(".youtube.com") || host == "youtube-nocookie.com" ||
        host.endsWith(".youtube-nocookie.com")
    // A real YouTube video id is 11 chars. The `id` parameter inside a
    // googlevideo URL is a different, ~46-char opaque media id: sending
    // it to Innertube as videoId returns playabilityStatus ERROR, the
    // refresh fails, and the original PO-bound URL then dies with 403.
    val patterns = if (!isYouTubePage) emptyList() else listOf(
        Regex("[?&]v=([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])"),
        Regex("youtu\\.be/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])"),
        Regex("/(?:shorts|embed|live|v|clip)/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])")
    )
    for (pattern in patterns) {
        pattern.find(sourceUrl)?.groupValues?.get(1)?.let { return it }
    }
    if (isGoogleVideoUrl(mediaUrl)) {
        mediaUrlParam(mediaUrl, "id")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?.let { return it }
    }
    // 1.0.22 proxy stream URLs carry the real video id in `v`.
    if (isYouTubeProxyUrl(mediaUrl)) {
        mediaUrlParam(mediaUrl, "v")?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?.let { return it }
    }
    return null
}

/** True when a googlevideo signed URL is already past its `expire`. */
fun isExpiredGoogleVideoUrl(url: String, nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean {
    if (!isGoogleVideoUrl(url)) return false
    val expire = googleVideoExpire(url) ?: return false
    return expire <= nowEpochSec + 30L
}

/** Visitor token the watch/embed page publishes for Innertube. */
fun youTubeVisitorData(html: String): String? =
    Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)

/** Visitor token a player response publishes in responseContext,
 *  present even when playability is LOGIN_REQUIRED (2026-12-21). */
fun decodeYouTubeVisitorData(raw: String?): String? =
    raw?.takeIf { it.isNotBlank() }
        ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }

fun youTubeResponseVisitorData(root: JSONObject): String? =
    decodeYouTubeVisitorData(
        root.optJSONObject("responseContext")?.optString("visitorData")
    )

/**
 * googlevideo serves byte windows via the `range` QUERY parameter (what
 * the player itself sends); a Range header on a fresh signed URL is
 * answered 403 by some edges. Returns the URL asking for [start]-[end].
 */
fun googleVideoRangeUrl(url: String, start: Long, end: Long): String {
    val clean = normalizeMediaUrl(url)
    val sep = if (clean.contains('?')) "&" else "?"
    return clean + sep + "range=" + start + "-" + end
}

/**
 * Pull a fresh direct format URL for [itag] out of a YouTube watch/embed
 * page's ytInitialPlayerResponse. Only formats the page itself exposes
 * with a plain `url` are used; signatureCipher is never deciphered.
 */
fun freshYouTubeFormatUrl(html: String, itag: String): String? {
    val marker = html.indexOf("ytInitialPlayerResponse")
    if (marker < 0) return null
    val start = html.indexOf('{', marker)
    if (start < 0) return null
    var depth = 0; var inString = false; var escaped = false; var end = -1
    for (i in start until html.length) {
        val c = html[i]
        if (inString) {
            if (escaped) escaped = false
            else if (c == '\\') escaped = true
            else if (c == '"') inString = false
        } else when (c) {
            '"' -> inString = true
            '{' -> depth++
            '}' -> { depth--; if (depth == 0) { end = i; break } }
        }
    }
    if (end < 0) return null
    val root = runCatching { JSONObject(html.substring(start, end + 1)) }.getOrNull() ?: return null
    val streaming = root.optJSONObject("streamingData") ?: return null
    for (key in listOf("formats", "adaptiveFormats")) {
        val array = streaming.optJSONArray(key) ?: continue
        for (i in 0 until array.length()) {
            val format = array.optJSONObject(i) ?: continue
            if (format.optInt("itag", -1).toString() != itag) continue
            val url = format.optString("url")
            if (url.startsWith("http")) return normalizeMediaUrl(url)
        }
    }
    return null
}

private fun queryParams(url: String): Map<String, String> {
    val query = url.substringAfter('?', "").substringBefore('#')
    if (query.isBlank()) return emptyMap()
    return query.split('&').mapNotNull { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) null
        else {
            val key = runCatching { URLDecoder.decode(part.substring(0, eq), "UTF-8") }.getOrDefault(part.substring(0, eq))
            val value = runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrDefault(part.substring(eq + 1))
            key to value
        }
    }.toMap()
}

/** Compiled once: qualityRank() runs inside a sort comparator. */
private val QUALITY_RANK_P = Regex("(\\d{3,4})p")
private val QUALITY_RANK_DIM = Regex("(\\d{3,4})\\s*[x×]\\s*(\\d{3,4})")

/**
 * Identity of a media file for de-duplication, ignoring how it was captured.
 *
 * Meta's CDN (Instagram/Facebook) serves the same rendition under many
 * signed URLs: the query carries a fresh signature/expiry each time and
 * playback adds bytestart/byteend range windows, while host+path already
 * identify the exact rendition. Keying on the full URL therefore listed
 * the same 2.8 MB file five times. For other hosts only the byte-range
 * window parameters are dropped; signed parameters stay part of the key.
 */
fun canonicalMediaKey(rawUrl: String): String {
    val url = normalizeMediaUrl(rawUrl)
    val parsed = runCatching { URL(url) }.getOrNull() ?: return url
    val host = (parsed.host ?: "").lowercase(Locale.US)
    if (isYouTubeProxyUrl(url)) {
        val params = queryParams(url)
        val v = params["v"] ?: ""
        val itag = params["itag"] ?: ""
        if (v.isNotBlank() && itag.isNotBlank()) return "ytproxy:$v:$itag"
    }
    if (isGoogleVideoUrl(url)) {
        // Same YouTube format captured twice (player response + network)
        // carries different signed/range params; video id + itag identify it.
        val params = queryParams(url)
        val id = params["id"] ?: ""
        val itag = params["itag"] ?: ""
        if (id.isNotBlank() && itag.isNotBlank()) return "googlevideo:$id:$itag"
    }
    if (host.endsWith("cdninstagram.com") || host.endsWith("fbcdn.net")) {
        return "$host${parsed.path}"
    }
    val query = parsed.query ?: return url.substringBefore('#')
    val kept = query.split('&').filter { part ->
        part.substringBefore('=').lowercase(Locale.US) !in setOf("bytestart", "byteend")
    }
    val base = url.substringBefore('?').substringBefore('#')
    return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
}

/** Higher is a better URL to actually download from. */
private fun mediaUrlScore(url: String): Long {
    val params = queryParams(url)
    var score = 0L
    if ("bytestart" !in params && "byteend" !in params) score += 1_000_000_000L
    // PO token present: the player-minted URL googlevideo honours.
    if (!params["pot"].isNullOrBlank()) score += 2_000_000_000L
    // Meta CDN expiry is a hex epoch; later expiry survives longer.
    score += params["oe"]?.toLongOrNull(16)?.let { it / 1_000_000L } ?: 0L
    // googlevideo: a later `expire` is a fresher signed URL; never keep
    // an older capture over a newer one for the same video+itag.
    score += params["expire"]?.toLongOrNull()?.let { it / 1_000L } ?: 0L
    return score
}

/**
 * A media request captured mid-playback often carries a byte-range window
 * (YouTube: range/rn/rbuf/sq). Dropping those parameters turns the captured
 * request back into the full-file URL; signature parameters are kept.
 */
fun normalizeMediaUrl(raw: String): String {
    var url = raw.trim()
        .replace("\\/", "/")
        .replace("\\u0026", "&")
        .replace("&amp;", "&")
    // vc67: Meta's CDN (Facebook/Instagram) adds bytestart/byteend
    // windows while the player streams, and the same signed URL
    // without them serves the whole file. Keeping them downloaded 893
    // bytes of a 54.7 MB Facebook video and called it complete.
    if (isMetaCdnUrl(url)) {
        val base = url.substringBefore('?')
        val kept = url.substringAfter('?', "").substringBefore('#')
            .split('&')
            .filter {
                it.isNotBlank() &&
                    it.substringBefore('=').lowercase(Locale.US) !in
                    setOf("bytestart", "byteend")
            }
        return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
    }
    if (!isGoogleVideoUrl(url)) return url
    val drop = setOf("range", "rn", "rbuf", "sq", "ump", "srfvp")
    val base = url.substringBefore('?')
    val kept = url.substringAfter('?', "").substringBefore('#')
        .split('&')
        .filter { it.isNotBlank() && it.substringBefore('=') !in drop }
    url = if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
    return url
}

/** UA of the Innertube client whose direct URLs the share sheet uses. */
const val YOUTUBE_MWEB_UA =
    "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
const val YOUTUBE_VR_UA =
    "com.google.android.apps.youtube.vr.oculus/1.60.19 " +
        "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
const val YOUTUBE_VISIONOS_UA =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/26.0 Safari/605.1.15"
const val YOUTUBE_IOS_PRODUCER_UA =
    "com.google.ios.youtubeproducer/0.147.945 " +
        "(iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"

/** One Innertube client identity that returns plain direct URLs. */
data class YouTubeInnertubeClient(
    val name: String,
    val version: String,
    val id: String,
    val userAgent: String,
    val extra: Map<String, Any>
)

/**
 * Client ladder (1.0.17, 2026-12-21): VISIONOS first, then
 * IOS_PRODUCER, ANDROID_VR last. YouTube leashed ANDROID_VR in
 * Aug 2026 (GVS PO-token required): its URLs serve the first bytes
 * then answer HTTP 403, which is the 0% failure Jaafar hit on
 * 1.0.16. VISIONOS still serves direct URLs honoured for the whole
 * file with no PO token and no n parameter. Every candidate is
 * still deep-probed before adoption.
 */
val YOUTUBE_INNERTUBE_CLIENTS = listOf(
YouTubeInnertubeClient(
        "VISIONOS", "1.02", "101", YOUTUBE_VISIONOS_UA,
        mapOf(
            "deviceMake" to "Apple", "deviceModel" to "RealityDevice17,1",
            "osName" to "visionOS", "osVersion" to "26.5.23O471"
        )
    ),
YouTubeInnertubeClient(
        "IOS_PRODUCER", "0.147.945", "92", YOUTUBE_IOS_PRODUCER_UA,
        mapOf(
            "deviceMake" to "Apple", "deviceModel" to "iPhone16,2",
            "osName" to "iPhone", "osVersion" to "18.3.2.22D82"
        )
    ),
    YouTubeInnertubeClient(
        "ANDROID_VR", "1.60.19", "28", YOUTUBE_VR_UA,
        mapOf(
            "deviceMake" to "Oculus", "deviceModel" to "Quest 3",
            "androidSdkVersion" to 32, "osName" to "Android",
            "osVersion" to "12L"
        )
    )
)

/**
 * UA matching the client a googlevideo URL was minted for (`c` param).
 * A captured MWEB (mobile-web player) URL sent with the VR UA — or a
 * VR URL sent with a browser UA — is answered HTTP 403 at 0% even
 * while fresh; the player that minted it is the only client shape
 * googlevideo accepts for it.
 */
fun youTubeUaForClient(client: String?): String = when (client?.uppercase(Locale.US)) {
    "MWEB", "WEB", "WEB_REMIX", "WEB_CREATOR" -> YOUTUBE_MWEB_UA
    "VISIONOS" -> YOUTUBE_VISIONOS_UA
    "IOS_PRODUCER" -> YOUTUBE_IOS_PRODUCER_UA
    else -> YOUTUBE_VR_UA
}

fun googleVideoClient(url: String): String =
    mediaUrlParam(url, "c")?.uppercase(Locale.US) ?: ""

/**
 * True only for googlevideo URLs minted for the ANDROID_VR Innertube
 * client. Those download with the VR UA and no browser cookies.
 * Every other captured URL (MWEB/WEB player in the WebView) is bound
 * to the WebView session that minted it: it must go out with that
 * session's exact UA and its googlevideo-host cookies, exactly as
 * the player sent it — that is the behaviour that worked on
 * 2026-12-19 00:18. Replacing the UA with a synthetic one and
 * stripping the cookies (later "hardening") made fresh captured
 * URLs answer HTTP 403 at 0% on the phone while the same code
 * worked from a desktop-class network.
 */
fun isVrGoogleVideoUrl(url: String): Boolean =
    isGoogleVideoUrl(url) && googleVideoClient(url) == "ANDROID_VR"

/** True for googlevideo URLs minted by any Innertube client above:
 *  they download with that client's UA and no browser cookies. */
fun isInnertubeGoogleVideoUrl(url: String): Boolean =
    isGoogleVideoUrl(url) && googleVideoClient(url) in
        setOf("ANDROID_VR", "VISIONOS", "IOS_PRODUCER")

/**
 * Deep-probe a googlevideo URL at the start, middle and end. A
 * one-byte probe at offset 0 is not proof: PO-gated URLs serve the
 * first bytes and 403 later, which is exactly how fresh downloads
 * failed at 0% after a passing probe. Blocking: call off-main.
 */
fun googleVideoDeepProbeOk(url: String, ua: String, videoId: String): Boolean {
    val clen = mediaUrlParam(url, "clen")?.toLongOrNull() ?: -1L
    val offsets = if (clen > 2) listOf(0L, clen / 2, clen - 1)
        else listOf(0L)
    for (offset in offsets) {
        val ok = runCatching {
            val conn = java.net.URL(googleVideoRangeUrl(url, offset, offset))
                .openConnection() as java.net.HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 2500
            conn.readTimeout = 2500
            conn.setRequestProperty("User-Agent", ua)
            conn.setRequestProperty(
                "Referer", "https://www.youtube.com/watch?v=" + videoId
            )
            conn.setRequestProperty("Origin", "https://www.youtube.com")
            val code = conn.responseCode
            conn.disconnect()
            code == 200 || code == 206
        }.getOrDefault(false)
        if (!ok) return false
    }
    return true
}

/**
 * Direct YouTube formats via the Innertube player endpoint as an
 * ANDROID_VR client. The share sheet used to take formats from the
 * watch page / hidden WebView; those URLs carry a PO-token bound to
 * the web player and googlevideo answers them 403 from the downloader
 * (sharing from the YouTube app failed while the in-app browser,
 * which plays the video, worked). VR-client URLs download normally.
 * Only plain `url` formats are used; signatureCipher is never
 * deciphered and DRM is never bypassed. Blocking: call off-main.
 */
fun fetchInnertubeYouTubeFormats(videoId: String): Pair<String, List<DetectedMedia>>? {
    // v8 fail-fast: all clients race in parallel, one attempt each.
    // No serial visitorData rounds and no watch-page fetch — that
    // dead PO-token path is what made failure slower than success.
    val executor = youTubeExtractExecutor()
    try {
        val completion = java.util.concurrent.ExecutorCompletionService<
            Pair<String, List<DetectedMedia>>?>(executor)
        YOUTUBE_INNERTUBE_CLIENTS.forEach { client ->
            completion.submit(java.util.concurrent.Callable {
                runCatching {
                    fetchInnertubeOnce(videoId, client, null).result
                }.getOrNull()
            })
        }
        val results = mutableListOf<Pair<String, List<DetectedMedia>>?>()
        val deadline = System.currentTimeMillis() +
            YOUTUBE_EXTRACT_PER_ATTEMPT_MS
        repeat(YOUTUBE_INNERTUBE_CLIENTS.size) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return@repeat
            val done = runCatching {
                completion.poll(remaining,
                    java.util.concurrent.TimeUnit.MILLISECONDS)
            }.getOrNull() ?: return@repeat
            results += runCatching { done.get() }.getOrNull()
            val merged = mergeYouTubeResults(results, videoId)
            if (merged != null && youTubeHasMuxedFormat(merged.second)) {
                return merged
            }
        }
        return mergeYouTubeResults(results, videoId)
    } finally {
        executor.shutdownNow()
    }
}

/** One Innertube attempt: formats when OK, plus the visitorData the
 *  player response itself published (present even on LOGIN_REQUIRED). */
private class InnertubeAttempt(
    val result: Pair<String, List<DetectedMedia>>?,
    val visitorData: String?
)

private fun fetchInnertubeOnce(
    videoId: String,
    client: YouTubeInnertubeClient,
    visitorData: String?
): InnertubeAttempt {
    val payload = JSONObject().apply {
        put("videoId", videoId)
        put("context", JSONObject().put("client", JSONObject().apply {
            put("clientName", client.name)
            put("clientVersion", client.version)
            put("hl", "en")
            put("gl", "US")
            put("userAgent", client.userAgent)
            for ((k, v) in client.extra) put(k, v)
            if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
        }))
        put("playbackContext", JSONObject().put(
            "contentPlaybackContext",
            JSONObject().put("html5Preference", "HTML5_PREF_WANTS")
        ))
        put("racyCheckOk", true)
        put("contentCheckOk", true)
    }
    val body = runCatching {
        val conn = java.net.URL(
            "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        ).openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"
        conn.instanceFollowRedirects = false
        conn.doOutput = true
        conn.connectTimeout = 2500
        conn.readTimeout = 5000
        conn.setRequestProperty("User-Agent", client.userAgent)
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("X-YouTube-Client-Name", client.id)
        conn.setRequestProperty("X-YouTube-Client-Version", client.version)
        conn.setRequestProperty("Origin", "https://www.youtube.com")
        conn.setRequestProperty("Referer", "https://www.youtube.com/watch?v=$videoId")
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        if (conn.responseCode !in 200..299) { conn.disconnect(); return@runCatching null }
        val bytes = conn.inputStream.use {
            SecurityPolicy.readLimited(it, 8 * 1024 * 1024)
        }
        conn.disconnect()
        bytes?.let { String(it, Charsets.UTF_8) }
    }.getOrNull() ?: return InnertubeAttempt(null, null)
    val root = runCatching { JSONObject(body) }.getOrNull() ?: return InnertubeAttempt(null, null)
    val responseVisitor = youTubeResponseVisitorData(root)
    val status = root.optJSONObject("playabilityStatus")?.optString("status") ?: ""
    if (status.isNotBlank() && status != "OK") {
        return InnertubeAttempt(null, responseVisitor)
    }
    val title = root.optJSONObject("videoDetails")?.optString("title") ?: ""
    val streaming = root.optJSONObject("streamingData")
        ?: return InnertubeAttempt(null, responseVisitor)
    val out = mutableListOf<DetectedMedia>()
    for ((listKey, progressive) in listOf("formats" to true, "adaptiveFormats" to false)) {
        val array = streaming.optJSONArray(listKey) ?: continue
        for (i in 0 until array.length()) {
            val format = array.optJSONObject(i) ?: continue
            val url = format.optString("url")
            if (!url.startsWith("http") || isExpiredGoogleVideoUrl(url)) continue
            val mime = format.optString("mimeType")
            val isAudio = mime.startsWith("audio/")
            val height = format.optInt("height", 0)
            val quality = when {
                isAudio -> {
                    val kbps = format.optInt("averageBitrate", 0) / 1000
                    if (kbps > 0) "$kbps kbps" else "صوت"
                }
                height > 0 -> "${height}p"
                else -> format.optString("qualityLabel")
            }
            val ext = when {
                mime.contains("mp4") -> "MP4"
                mime.contains("webm") -> "WEBM"
                mime.contains("3gpp") -> "3GP"
                else -> ""
            }
            out += DetectedMedia(
                url = normalizeMediaUrl(url),
                title = title,
                quality = quality,
                format = ext,
                kind = if (isAudio) "صوت" else "فيديو",
                note = when {
                    progressive -> tr("فيديو + صوت")
                    isAudio -> tr("صوت فقط")
                    else -> tr("فيديو فقط — بلا صوت")
                },
                sizeBytes = format.optString("contentLength").toLongOrNull()
                    ?: mediaUrlParam(url, "clen")?.toLongOrNull() ?: -1L,
                source = "innertube"
            )
        }
    }
    if (out.isEmpty()) return InnertubeAttempt(null, responseVisitor)
    // Deep-probe before presenting the list: PO-gated URLs serve
    // byte 0 and 403 later, so a shallow probe presented formats
    // that died at 0% in the downloader and locked the sheet.
    val probeTargets = (listOfNotNull(
        out.firstOrNull { googleVideoItag(it.url) == "18" }
    ) + out.filter { it.kind == "فيديو" } + out).distinctBy { it.url }.take(2)
    if (probeTargets.none {
            googleVideoDeepProbeOk(it.url, client.userAgent, videoId)
        }) {
        return InnertubeAttempt(null, responseVisitor)
    }
    return InnertubeAttempt(title to out, responseVisitor)
}

/** 1.0.22: Jaafar's YouTube proxy — the FIRST YouTube path. */
const val YOUTUBE_PROXY_BASE = "https://yt.jaafarai.cv"

/** 1.0.23: the same proxy on its workers.dev host (extract retry). */
const val YOUTUBE_PROXY_WORKER_BASE =
    "https://trism-yt-proxy.ghapep.workers.dev"

/** The only two hosts a proxy stream URL may live on (exact match). */
private val YOUTUBE_PROXY_HOSTS =
    setOf("yt.jaafarai.cv", "trism-yt-proxy.ghapep.workers.dev")

/** True only for a stream URL on one of Jaafar's own proxy hosts. */
fun isYouTubeProxyUrl(url: String): Boolean {
    val parsed = runCatching { URL(url) }.getOrNull() ?: return false
    return parsed.protocol.equals("https", true) &&
        (parsed.host ?: "").lowercase(Locale.US) in YOUTUBE_PROXY_HOSTS &&
        (parsed.path ?: "") == "/stream"
}

/**
 * Validate/resolve a proxy `stream` value to an absolute stream URL.
 * Only a same-host https /stream URL for this exact video (and itag,
 * when the value carries one) is accepted: a compromised or buggy
 * extract answer must never turn the downloader loose on a foreign
 * host with the item's headers. A missing stream is rebuilt from the
 * documented contract (/stream?v=&itag=). Pure: unit-tested.
 */
fun resolveYouTubeProxyStream(
    stream: String?,
    videoId: String,
    itag: String,
    base: String = YOUTUBE_PROXY_BASE
): String? {
    if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
    if (itag.isBlank() || !itag.all { it.isDigit() }) return null
    // Only Jaafar's two proxy bases may anchor a relative/missing
    // stream; anything else is refused, never resolved against.
    val anchor = when (base.trimEnd('/')) {
        YOUTUBE_PROXY_BASE -> YOUTUBE_PROXY_BASE
        YOUTUBE_PROXY_WORKER_BASE -> YOUTUBE_PROXY_WORKER_BASE
        else -> return null
    }
    val raw = stream?.trim().orEmpty()
    if (raw.isBlank()) return "$anchor/stream?v=$videoId&itag=$itag"
    val resolved = runCatching {
        java.net.URI("$anchor/").resolve(raw).toString()
    }.getOrNull() ?: return null
    if (!isYouTubeProxyUrl(resolved)) return null
    if (mediaUrlParam(resolved, "v") != videoId) return null
    val streamItag = googleVideoItag(resolved)
    if (!streamItag.isNullOrBlank() && streamItag != itag) return null
    return if (streamItag.isNullOrBlank()) {
        resolved + (if (resolved.contains('?')) "&" else "?") + "itag=" + itag
    } else resolved
}

/**
 * 1.0.25 (كعبورة edit 6): is one proxy extract answer worth another
 * attempt? Retry ONLY on a transient answer — HTTP 403 / 408 / 425 /
 * 429 / 5xx, or a network error (no status at all). A definitive
 * answer returns immediately with no retry: 404, any other 4xx, or
 * a not-available response (the error text says the video is
 * unavailable / private / removed — that verdict wins even when it
 * rides on a 5xx). Pure: unit-tested.
 */
fun proxyExtractShouldRetry(statusCode: Int?, errorText: String? = null): Boolean {
    val text = errorText?.lowercase(Locale.US).orEmpty()
    val notAvailable = listOf(
        "not available", "unavailable", "no longer available",
        "private video", "video is private", "does not exist",
        "has been removed", "video removed"
    ).any { it in text }
    if (notAvailable) return false
    if (statusCode == null) return true // network error: no answer
    return statusCode in setOf(403, 408, 425, 429) ||
        statusCode in 500..599
}

/** Pause before the next extract attempt, by the attempt just made. */
fun proxyExtractBackoffMs(failedAttemptIndex: Int): Long =
    when (failedAttemptIndex) {
        0 -> 800L
        1 -> 1500L
        else -> 0L
    }

private sealed class ProxyExtractOutcome {
    class Success(
        val result: Pair<String, List<DetectedMedia>>
    ) : ProxyExtractOutcome()
    object Retryable : ProxyExtractOutcome()
    object Terminal : ProxyExtractOutcome()
}

/**
 * YouTube formats from Jaafar's proxy (1.0.22, first path):
 * GET https://yt.jaafarai.cv/extract?v=VIDEOID ->
 * {ok,title,formats:[{itag,quality,mime,size,hasAudio,hasVideo,stream}]}
 * where stream is the relative /stream?v=&itag= download URL (Range
 * resume supported server-side). Returns null on any failure —
 * unreachable, non-200, ok!=true, empty/invalid formats — so callers
 * fall back to the on-device player-link + Innertube paths exactly as
 * before. No cookies or account headers are ever sent to the proxy.
 * Blocking: call off-main.
 */
fun fetchYouTubeProxyFormats(videoId: String): Pair<String, List<DetectedMedia>>? {
    if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
    // v8 fail-fast: both proxy hosts race in parallel; first answer
    // carrying video+audio (progressive or pairable) wins at once.
    val executor = youTubeExtractExecutor()
    try {
        val completion = java.util.concurrent.ExecutorCompletionService<
            Pair<String, List<DetectedMedia>>?>(executor)
        listOf(YOUTUBE_PROXY_BASE, YOUTUBE_PROXY_WORKER_BASE)
            .forEach { base ->
                completion.submit(java.util.concurrent.Callable {
                    val outcome = runCatching {
                        fetchYouTubeProxyFormatsFrom(base, videoId)
                    }.getOrNull()
                    (outcome as? ProxyExtractOutcome.Success)?.result
                })
            }
        val results = mutableListOf<Pair<String, List<DetectedMedia>>?>()
        val deadline = System.currentTimeMillis() +
            YOUTUBE_EXTRACT_PER_ATTEMPT_MS
        repeat(2) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) return@repeat
            val done = runCatching {
                completion.poll(remaining,
                    java.util.concurrent.TimeUnit.MILLISECONDS)
            }.getOrNull() ?: return@repeat
            results += runCatching { done.get() }.getOrNull()
            val merged = mergeYouTubeResults(results, videoId)
            if (merged != null && youTubeHasMuxedFormat(merged.second)) {
                return merged
            }
        }
        return mergeYouTubeResults(results, videoId)
    } finally {
        executor.shutdownNow()
    }
}

private fun fetchYouTubeProxyFormatsFrom(
    base: String,
    videoId: String
): ProxyExtractOutcome {
    val statusCode: Int
    val body: String?
    try {
        val conn = SafeHttp.open(
            "$base/extract?v=$videoId",
            listOf(
                "User-Agent" to YOUTUBE_MWEB_UA,
                "Accept" to "application/json"
            ),
            connectTimeoutMs = 2500, readTimeoutMs = 6500
        )
        statusCode = conn.responseCode
        // Read the error body too: a not-available verdict can ride
        // on a 5xx, and it must stop the retry, not feed it.
        val stream = if (statusCode in 200..299) {
            runCatching { conn.inputStream }.getOrNull()
        } else {
            conn.errorStream
        }
        val bytes = stream?.use {
            SecurityPolicy.readLimited(it, 2 * 1024 * 1024)
        }
        conn.disconnect()
        body = bytes?.let { String(it, Charsets.UTF_8) }
    } catch (_: Exception) {
        // Network error (connect/read/timeout): transient, retry on
        // the next host. No status was ever received.
        return if (proxyExtractShouldRetry(null)) {
            ProxyExtractOutcome.Retryable
        } else {
            ProxyExtractOutcome.Terminal
        }
    }
    val root = body?.let {
        runCatching { JSONObject(it) }.getOrNull()
    }
    val errorText = listOf(
        root?.optString("error").orEmpty(),
        root?.optString("status").orEmpty(),
        root?.optString("reason").orEmpty()
    ).joinToString(" ")
    if (statusCode !in 200..299 || root == null ||
        !root.optBoolean("ok", false)) {
        // 404 / other 4xx / not-available / a malformed or ok!=true
        // 200: definitive, no retry. Only the transient statuses
        // in proxyExtractShouldRetry earn another attempt.
        return if (proxyExtractShouldRetry(statusCode, errorText)) {
            ProxyExtractOutcome.Retryable
        } else {
            ProxyExtractOutcome.Terminal
        }
    }
    val safeRoot = root ?: return ProxyExtractOutcome.Terminal
    val title = safeRoot.optString("title")
    val array = safeRoot.optJSONArray("formats")
        ?: return ProxyExtractOutcome.Retryable
    val byItag = linkedMapOf<String, DetectedMedia>()
    for (i in 0 until array.length()) {
        val format = array.optJSONObject(i) ?: continue
        val itag = when {
            format.has("itag") && !format.isNull("itag") ->
                format.opt("itag")?.toString()?.trim().orEmpty()
            else -> ""
        }
        val streamUrl = resolveYouTubeProxyStream(
            format.optString("stream"), videoId, itag, base
        ) ?: continue
        val mime = format.optString("mime").lowercase(Locale.US)
        val itagInfo = youTubeItagInfo(itag)
        val hasVideo = if (format.has("hasVideo") &&
            !format.isNull("hasVideo")) {
            format.optBoolean("hasVideo")
        } else !mime.startsWith("audio/") &&
            itagInfo?.third != tr("صوت فقط")
        val hasAudio = if (format.has("hasAudio") &&
            !format.isNull("hasAudio")) {
            format.optBoolean("hasAudio")
        } else mime.startsWith("audio/") ||
            itagInfo?.third == tr("فيديو + صوت") ||
            itagInfo?.third == tr("صوت فقط")
        if (!hasVideo && !hasAudio) continue
        val isAudio = !hasVideo && hasAudio
        var quality = format.optString("quality").trim()
        if (quality.isBlank()) quality = itagInfo?.first ?: ""
        if (!isAudio && quality.matches(Regex("\\d{3,4}"))) quality += "p"
        val ext = when {
            mime.contains("webm") -> "WEBM"
            mime.contains("3gpp") -> "3GP"
            mime.contains("mp4") && isAudio -> "M4A"
            mime.contains("mp4") -> "MP4"
            mime.contains("m4a") -> "M4A"
            else -> itagInfo?.second ?: if (isAudio) "M4A" else "MP4"
        }
        val size = when {
            format.has("size") && !format.isNull("size") ->
                format.opt("size")?.toString()?.toLongOrNull() ?: -1L
            else -> -1L
        }
        // A known size of a few bytes is an error stub, not a format.
        if (size in 1 until 16 * 1024L) continue
        val media = DetectedMedia(
            url = streamUrl,
            title = title,
            quality = quality,
            format = ext,
            kind = if (isAudio) "صوت" else "فيديو",
            note = when {
                hasVideo && hasAudio -> tr("فيديو + صوت")
                isAudio -> tr("صوت فقط")
                else -> tr("فيديو فقط — بلا صوت")
            },
            sizeBytes = if (size > 0) size else -1L,
            source = "ytproxy"
        )
        val existing = byItag[itag]
        if (existing == null || media.sizeBytes > existing.sizeBytes) {
            byItag[itag] = media
        }
    }
    // Empty format list is the intermittent phone failure, not a
    // definitive verdict: retry the next host.
    if (byItag.isEmpty()) return ProxyExtractOutcome.Retryable
    return ProxyExtractOutcome.Success(title to byItag.values.toList())
}


/**
 * 1.0.22 YouTube format ladder, shared by share sheet and browser:
 * Jaafar's proxy FIRST; only when it fails or is unreachable does the
 * on-device Innertube ladder run (and the captured player link stays
 * available in the browser / HTML fallback in the share sheet).
 * Blocking: call off-main.
 */
/** v8 fail-fast extraction budget (Jaafar: failure must not take
 *  longer than success). One attempt is capped, the whole sheet
 *  extraction is capped, and a cached success returns instantly. */
const val YOUTUBE_EXTRACT_PER_ATTEMPT_MS = 7000L
const val YOUTUBE_EXTRACT_TOTAL_BUDGET_MS = 9000L

private fun youTubeExtractExecutor():
    java.util.concurrent.ExecutorService =
    java.util.concurrent.Executors.newFixedThreadPool(6) { runnable ->
        Thread(runnable, "trism-yt-extract").apply { isDaemon = true }
    }

/** What the WebView's own player knows about one video. */
data class YouTubePlayerCapture(
    val playerResponse: String,
    val visitorData: String,
    val poToken: String
)

private val youTubePlayerCaptures =
    java.util.concurrent.ConcurrentHashMap<String, YouTubePlayerCapture>()

/**
 * vc108: the player's own data over plain HTTP. The capture used to exist
 * only when the share sheet's WebView had put it there, so a download that
 * never passed through the sheet skipped the /yt/session and /yt/formats
 * rungs entirely and went local — which answers with video-only formats
 * and no companion audio. Blocking: call off-main.
 */
fun captureYouTubePlayerOverHttp(videoId: String): Boolean {
    if (videoId.isBlank()) return false
    if (youTubePlayerCaptures[videoId] != null) return true
    val html = runCatching {
        val conn = (URL("https://www.youtube.com/watch?v=" + videoId)
            .openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 14000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", YOUTUBE_MWEB_UA)
            setRequestProperty("Accept-Language", "en-US,en;q=0.8")
            setRequestProperty(
                "Accept",
                "text/html,application/xhtml+xml,*/*;q=0.8"
            )
        }
        val code = conn.responseCode
        val body = if (code in 200..299) {
            conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
        } else ""
        runCatching { conn.disconnect() }
        body
    }.getOrDefault("")
    if (html.isBlank()) {
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "capture-http empty id=" + videoId.takeLast(6)
            )
        }
        return false
    }
    val playerResponse = youTubePlayerResponseJson(html).orEmpty()
    val visitorData = Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""")
        .find(html)?.groupValues?.get(1).orEmpty()
    var poToken = if (playerResponse.isNotBlank()) {
        Regex(""""poToken"\s*:\s*"([^"]+)"""")
            .find(playerResponse)?.groupValues?.get(1).orEmpty()
    } else ""
    if (poToken.isBlank()) {
        poToken = Regex(""""webPoToken"\s*:\s*"([^"]+)"""")
            .find(html)?.groupValues?.get(1).orEmpty()
    }
    if (playerResponse.isBlank() && visitorData.isBlank() && poToken.isBlank()) {
        runCatching {
            Diagnostics.trace(
                "yt-svc",
                "capture-http none id=" + videoId.takeLast(6) +
                    " bytes=" + html.length
            )
        }
        return false
    }
    putYouTubePlayerCapture(videoId, playerResponse, visitorData, poToken)
    runCatching {
        Diagnostics.trace(
            "yt-svc",
            "capture-http id=" + videoId.takeLast(6) +
                " pr=" + playerResponse.length +
                " vd=" + visitorData.length +
                " pt=" + poToken.length
        )
    }
    return true
}

/** The ytInitialPlayerResponse object, brace-matched out of the page. */
fun youTubePlayerResponseJson(html: String): String? {
    // vc118: the page carries several objects named like this, and the
    // first one is a small placeholder. Taking it produced a 662-byte
    // fragment that the service answered "bad_json" to. Every candidate
    // is now brace-matched and parsed; the one with streamingData wins,
    // then the largest one that carries a playabilityStatus.
    var best: String? = null
    var bestWithStreams: String? = null
    var from = 0
    while (true) {
        val marker = html.indexOf("ytInitialPlayerResponse", from)
        if (marker < 0) break
        from = marker + 25
        val open = html.indexOf('{', marker)
        if (open < 0) continue
        var depth = 0
        var inString = false
        var escaped = false
        var close = -1
        for (k in open until minOf(html.length, open + 4_000_000)) {
            val c = html[k]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
            } else when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) { close = k; break }
                }
            }
        }
        if (close < 0) continue
        val candidate = html.substring(open, close + 1)
        val parsed = runCatching { org.json.JSONObject(candidate) }.getOrNull() ?: continue
        val streams = parsed.optJSONObject("streamingData")
        val hasStreams = streams != null &&
            ((streams.optJSONArray("adaptiveFormats")?.length() ?: 0) +
                (streams.optJSONArray("formats")?.length() ?: 0)) > 0
        if (hasStreams) {
            if (bestWithStreams == null || candidate.length > bestWithStreams!!.length) {
                bestWithStreams = candidate
            }
        } else if (parsed.has("playabilityStatus") || parsed.has("videoDetails")) {
            if (best == null || candidate.length > best!!.length) best = candidate
        }
    }
    return bestWithStreams ?: best
}

fun putYouTubePlayerCapture(
    videoId: String,
    playerResponse: String,
    visitorData: String,
    poToken: String
) {
    if (videoId.isBlank()) return
    if (playerResponse.isBlank() && visitorData.isBlank() && poToken.isBlank()) return
    youTubePlayerCaptures[videoId] = YouTubePlayerCapture(
        playerResponse, visitorData, poToken
    )
    runCatching {
        Diagnostics.trace(
            "yt-svc",
            "capture id=" + videoId.takeLast(6) +
                " pr=" + playerResponse.length +
                " vd=" + visitorData.length +
                " pt=" + poToken.length +
                " itag=" + (playerResponseItag(playerResponse) ?: "-") +
                " expire=" + (playerResponseExpire(playerResponse) ?: "-")
        )
    }
}

/** Why the last attempt for a video could not produce rows. */
private val youTubeBlockedReason =
    java.util.concurrent.ConcurrentHashMap<String, String>()

fun youTubeBlockedReason(videoId: String): String =
    youTubeBlockedReason[videoId].orEmpty()

/** Videos YouTube refuses without a session, so the sheet can say so. */
private val youTubeSignInBlocked =
    java.util.concurrent.ConcurrentHashMap<String, Long>()

fun youTubeNeedsSignIn(videoId: String): Boolean =
    youTubeSignInBlocked[videoId]?.let {
        System.currentTimeMillis() - it < 10 * 60 * 1000L
    } == true

private val youTubeServiceHeightJobs =
    java.util.concurrent.ConcurrentHashMap<String, Boolean>()

/**
 * vc104: after the best quality is shown, the other heights are asked for
 * in the background and added to the cached answer, so the next sheet
 * open already lists them without making anyone wait.
 */
private fun fillYouTubeServiceHeights(
    videoId: String,
    best: YouTubeServiceResult,
    shown: List<DetectedMedia>
) {
    if (youTubeServiceHeightJobs.putIfAbsent(videoId, true) != null) return
    runCatching {
        Thread {
            try {
                val bestHeight = best.video?.height ?: 0
                val merged = shown.toMutableList()
                listOf(2160, 1440, 1080, 720, 480, 360).forEach { height ->
                    if (height == bestHeight) return@forEach
                    val other = runCatching {
                        YouTubeService.extract(videoId, height)
                    }.getOrNull() ?: return@forEach
                    val otherHeight = other.video?.height ?: 0
                    if (otherHeight <= 0 || otherHeight == bestHeight) return@forEach
                    val rows = YouTubeService.rowsFor(other)
                    rows.forEach { row ->
                        if (merged.none { it.url == row.url }) merged += row
                    }
                }
                if (merged.size > shown.size) {
                    merged.sortByDescending { it.qualityRank() }
                    youTubeFormatCache[videoId] = YouTubeCacheEntry(
                        System.currentTimeMillis(),
                        best.title.ifBlank { videoId } to merged
                    )
                    runCatching {
                        Diagnostics.trace(
                            "yt-svc",
                            "heights id=" + videoId.takeLast(6) +
                                " rows=" + merged.size
                        )
                    }
                }
            } finally {
                youTubeServiceHeightJobs.remove(videoId)
            }
        }.apply { isDaemon = true; name = "trism-yt-heights" }.start()
    }
}

private data class YouTubeCacheEntry(
    val atMs: Long,
    val result: Pair<String, List<DetectedMedia>>
)
private val youTubeFormatCache =
    java.util.concurrent.ConcurrentHashMap<String, YouTubeCacheEntry>()
// vc93: signed links inside a cached answer die in minutes. Ten minutes
// of cache meant a "fresh" extraction handed back dead URLs, which is
// how a retry could walk the same link four times.
private const val YOUTUBE_CACHE_TTL_MS = 3 * 60 * 1000L

/** vc93: a refresh must be a real extraction, not a cached answer. */
fun dropYouTubeFormatCache(videoId: String) {
    if (videoId.isBlank()) return
    youTubeFormatCache.remove(videoId)
}

/**
 * vc119: a refresh has to ask the server again. The cached capture made
 * every retry re-post the same playerResponse and collect the same empty
 * answer, so the capture goes with the cache.
 */
fun dropYouTubePlayerCapture(videoId: String) {
    if (videoId.isBlank()) return
    youTubePlayerCaptures.remove(videoId)
    youTubeBlockedReason.remove(videoId)
}

/**
 * vc119: re-download the watch page, rebuild ytInitialPlayerResponse and
 * POST /yt/formats again. Returns the paired rows, or null with the reason
 * left in youTubeBlockedReason for the caller to surface.
 */
fun refreshYouTubeFormatsFromServer(videoId: String): List<DetectedMedia>? {
    if (videoId.isBlank()) return null
    dropYouTubeFormatCache(videoId)
    dropYouTubePlayerCapture(videoId)
    runCatching { captureYouTubePlayerOverHttp(videoId) }
    val capture = youTubePlayerCaptures[videoId] ?: return null
    if (capture.playerResponse.isBlank()) return null
    val formats = runCatching {
        YouTubeService.postFormats(capture.playerResponse, 0, videoId)
    }.getOrNull()
    val rows = formats?.result?.let { YouTubeService.rowsFor(it) }.orEmpty()
    if (rows.isEmpty()) {
        val reason = formats?.blockReason ?: "no_formats"
        youTubeBlockedReason[videoId] = reason
        runCatching {
            Diagnostics.trace(
                "yt-refresh",
                "server no-formats reason=" + reason +
                    " id=" + videoId.takeLast(6)
            )
        }
        return null
    }
    youTubeBlockedReason.remove(videoId)
    runCatching {
        Diagnostics.trace(
            "yt-refresh",
            "server ok rows=" + rows.size + " id=" + videoId.takeLast(6)
        )
    }
    return pairYouTubeAudioCompanions(rows)
}

/** vc94: nothing cached by an older build may answer a new one. */
fun clearYouTubeFormatCache(): Int {
    val size = youTubeFormatCache.size
    youTubeFormatCache.clear()
    return size
}

/**
 * vc118: the sheet and the download both go through here, so the audio
 * pairing happens once, before anything starts.
 */
fun fetchYouTubeFormats(videoId: String): Pair<String, List<DetectedMedia>>? =
    fetchYouTubeFormatsRaw(videoId)?.let { (title, rows) ->
        title to pairYouTubeAudioCompanions(rows)
    }

/** vc118: the itag a captured player response would hand out, or null. */
fun playerResponseItag(playerResponse: String): String? = runCatching {
    val root = org.json.JSONObject(playerResponse)
    val streams = root.optJSONObject("streamingData") ?: return@runCatching null
    val formats = streams.optJSONArray("formats")
        ?: streams.optJSONArray("adaptiveFormats")
        ?: return@runCatching null
    val first = formats.optJSONObject(0) ?: return@runCatching null
    first.optInt("itag", 0).takeIf { it > 0 }?.toString()
}.getOrNull()

/** vc118: the expire= the captured stream URLs carry, or null. */
fun playerResponseExpire(playerResponse: String): String? = runCatching {
    val root = org.json.JSONObject(playerResponse)
    val streams = root.optJSONObject("streamingData") ?: return@runCatching null
    val formats = streams.optJSONArray("formats")
        ?: streams.optJSONArray("adaptiveFormats")
        ?: return@runCatching null
    for (i in 0 until formats.length()) {
        val url = formats.optJSONObject(i)?.optString("url").orEmpty()
        if (url.isBlank()) continue
        googleVideoExpire(url)?.let { return@runCatching it.toString() }
    }
    null
}.getOrNull()

/**
 * vc118: every video-only row gets its audio track attached before the
 * sheet is shown, so a download never runs to the end and then discovers
 * the sound is missing. Pure: it only copies fields.
 */
fun pairYouTubeAudioCompanions(rows: List<DetectedMedia>): List<DetectedMedia> {
    val audio = rows.filter { it.kind == "صوت" && it.downloadable }
    if (audio.isEmpty()) return rows
    return rows.map { row ->
        if (row.kind != "فيديو" || row.companionAudioUrl.isNotBlank() ||
            row.isPreMergedFormat()
        ) {
            return@map row
        }
        val webm = row.format.contains("WEBM", true)
        val order = if (webm) {
            listOf("251", "250", "249", "140", "141")
        } else {
            listOf("140", "141", "251", "250", "249")
        }
        val pick = order.firstNotNullOfOrNull { itag ->
            audio.firstOrNull { googleVideoItag(it.url) == itag }
        } ?: audio.maxByOrNull { it.sizeBytes }
        if (pick == null || pick.url.isBlank()) row else row.copy(
            companionAudioUrl = pick.url,
            companionAudioItag = googleVideoItag(pick.url).orEmpty(),
            companionAudioBytes = pick.sizeBytes
        )
    }
}

fun fetchYouTubeFormatsRaw(videoId: String): Pair<String, List<DetectedMedia>>? {
    val startedAt = System.currentTimeMillis()
    // vc104: YouTube extraction runs on Jaafar's server. The best
    // quality comes back immediately so the sheet never waits; the other
    // heights are fetched in the background and merged into the cache
    // for the next look. Any service failure falls through to the local
    // extractor below, unchanged.
    val serviceOutcome = runCatching {
        YouTubeService.extractOutcome(videoId)
    }.getOrNull()
    if (serviceOutcome?.signInRequired == true) {
        // vc105: do not fall through to the local extractor — that ends
        // in a vague "no audio" row. The sheet says what YouTube wants.
        youTubeSignInBlocked[videoId] = System.currentTimeMillis()
        return null
    }
    // vc106: rung 2 — hand the service the player's own visitorData and
    // poToken, then ask again. rung 3 — post the playerResponse itself.
    if (serviceOutcome?.result == null) {
        // vc108: read the player's own data here when the sheet did not
        // leave a capture, so the session and formats rungs run for every
        // download instead of only the ones that came through the sheet.
        if (youTubePlayerCaptures[videoId] == null) {
            runCatching { captureYouTubePlayerOverHttp(videoId) }
        }
        val capture = youTubePlayerCaptures[videoId]
        if (capture != null) {
            // vc118: the service answers 400 "missing_po_token" to a session
            // without one, so asking is a wasted round trip. Formats are
            // still posted below either way.
            val sessionToken = capture.poToken.trim()
            if (sessionToken.isNotEmpty()) {
                YouTubeService.postSession(capture.visitorData, sessionToken)
                val again = runCatching {
                    YouTubeService.extractOutcome(videoId)
                }.getOrNull()?.result
                if (again != null) {
                    val rows = YouTubeService.rowsFor(again)
                    if (rows.isNotEmpty()) {
                        youTubeFormatCache[videoId] = YouTubeCacheEntry(
                            startedAt, again.title.ifBlank { videoId } to rows
                        )
                        return again.title.ifBlank { videoId } to rows
                    }
                }
            }
        }
        // vc121: /yt/formats is asked with the video id whether or not the page
        // left a playerResponse — the service answers "no_video_id" otherwise.
        if (serviceOutcome?.result == null) {
            val captured = youTubePlayerCaptures[videoId]
            val formats = runCatching {
                YouTubeService.postFormats(
                    captured?.playerResponse.orEmpty(), 0, videoId
                )
            }.getOrNull()
            val rows = formats?.result?.let { YouTubeService.rowsFor(it) }
                .orEmpty()
            if (rows.isNotEmpty()) {
                youTubeBlockedReason.remove(videoId)
                youTubeFormatCache[videoId] = YouTubeCacheEntry(
                    startedAt, videoId to rows
                )
                return videoId to rows
            }
            // vc119: a named reason stops the ladder — retrying a captured
            // link the server could not decipher is what bought four 404s. An
            // unnamed zero answer keeps the old fall-through to the
            // proxy/Innertube ladder.
            val blockReason = formats?.blockReason
            runCatching {
                Diagnostics.trace(
                    "yt-svc",
                    "blocked reason=" + (blockReason ?: "-") +
                        " rows=0 id=" + videoId.takeLast(6)
                )
            }
            if (blockReason != null) {
                youTubeBlockedReason[videoId] = blockReason
                return null
            }
        }
    }
    serviceOutcome?.result?.let { first ->
        val rows = YouTubeService.rowsFor(first)
        if (rows.isNotEmpty()) {
            val out = first.title.ifBlank { videoId } to rows
            youTubeFormatCache[videoId] = YouTubeCacheEntry(startedAt, out)
            fillYouTubeServiceHeights(videoId, first, rows)
            return out
        }
    }
    youTubeFormatCache[videoId]?.let { cached ->
        if (startedAt - cached.atMs in 0 until YOUTUBE_CACHE_TTL_MS &&
            youTubeHasMuxedFormat(cached.result.second)) {
            return cached.result // cached success: instant
        }
        youTubeFormatCache.remove(videoId)
    }
    // v8: proxy hosts + Innertube clients all race in parallel under
    // one total budget. First merged answer with video+audio wins;
    // nothing waits serially through dead paths, and a failure
    // returns within the budget with a quick-retry message instead
    // of hanging longer than a success.
    val results = mutableListOf<Pair<String, List<DetectedMedia>>?>()
    var round = 0
    while (round < 2) {
        round++
        val executor = youTubeExtractExecutor()
        try {
            val completion = java.util.concurrent
                .ExecutorCompletionService<
                    Pair<String, List<DetectedMedia>>?>(executor)
            val tasks = mutableListOf<
                java.util.concurrent.Callable<
                    Pair<String, List<DetectedMedia>>?>>()
            listOf(YOUTUBE_PROXY_BASE, YOUTUBE_PROXY_WORKER_BASE)
                .forEach { base ->
                    tasks += java.util.concurrent.Callable {
                        val outcome = runCatching {
                            fetchYouTubeProxyFormatsFrom(base, videoId)
                        }.getOrNull()
                        (outcome as? ProxyExtractOutcome.Success)?.result
                    }
                }
            if (round == 1) {
                // Innertube only in the first round, in parallel —
                // never as a serial fallback after the proxy.
                YOUTUBE_INNERTUBE_CLIENTS.forEach { client ->
                    tasks += java.util.concurrent.Callable {
                        runCatching {
                            fetchInnertubeOnce(videoId, client, null)
                                .result
                        }.getOrNull()
                    }
                }
            }
            tasks.forEach { completion.submit(it) }
            val deadline = startedAt + YOUTUBE_EXTRACT_TOTAL_BUDGET_MS
            repeat(tasks.size) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return@repeat
                val done = runCatching {
                    completion.poll(remaining,
                        java.util.concurrent.TimeUnit.MILLISECONDS)
                }.getOrNull() ?: return@repeat
                results += runCatching { done.get() }.getOrNull()
                val merged = mergeYouTubeResults(results, videoId)
                if (merged != null &&
                    youTubeHasMuxedFormat(merged.second)) {
                    youTubeFormatCache[videoId] = YouTubeCacheEntry(
                        System.currentTimeMillis(), merged
                    )
                    return merged
                }
            }
        } finally {
            executor.shutdownNow()
        }
        // One quick second proxy round only when round 1 failed
        // fast; if it already burned the budget, fail now.
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed >= YOUTUBE_EXTRACT_TOTAL_BUDGET_MS / 2) break
    }
    // No video+audio: return audio-only rows if any (labelled صوت
    // فقط), otherwise null for the quick-retry message. Silent
    // video rows were already dropped by stabilizeYouTubeFormats.
    return mergeYouTubeResults(results, videoId)
}

/** Common YouTube itag → (quality, format, note). Unknown itags stay generic. */
private fun youTubeItagInfo(itag: String): Triple<String, String, String>? = when (itag) {
    "18" -> Triple("360p", "MP4", tr("فيديو + صوت"))
    "22" -> Triple("720p", "MP4", tr("فيديو + صوت"))
    "37" -> Triple("1080p", "MP4", tr("فيديو + صوت"))
    "38" -> Triple("3072p", "MP4", tr("فيديو + صوت"))
    "43" -> Triple("360p", "WEBM", tr("فيديو + صوت"))
    "44" -> Triple("480p", "WEBM", tr("فيديو + صوت"))
    "45" -> Triple("720p", "WEBM", tr("فيديو + صوت"))
    "46" -> Triple("1080p", "WEBM", tr("فيديو + صوت"))
    "137" -> Triple("1080p", "MP4", tr("فيديو فقط — بلا صوت"))
    "136" -> Triple("720p", "MP4", tr("فيديو فقط — بلا صوت"))
    "135" -> Triple("480p", "MP4", tr("فيديو فقط — بلا صوت"))
    "134" -> Triple("360p", "MP4", tr("فيديو فقط — بلا صوت"))
    "133" -> Triple("240p", "MP4", tr("فيديو فقط — بلا صوت"))
    "160" -> Triple("144p", "MP4", tr("فيديو فقط — بلا صوت"))
    "264" -> Triple("1440p", "MP4", tr("فيديو فقط — بلا صوت"))
    "266" -> Triple("2160p", "MP4", tr("فيديو فقط — بلا صوت"))
    "298" -> Triple("720p60", "MP4", tr("فيديو فقط — بلا صوت"))
    "299" -> Triple("1080p60", "MP4", tr("فيديو فقط — بلا صوت"))
    "308" -> Triple("1440p60", "WEBM", tr("فيديو فقط — بلا صوت"))
    "315" -> Triple("2160p60", "WEBM", tr("فيديو فقط — بلا صوت"))
    "248" -> Triple("1080p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "247" -> Triple("720p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "246" -> Triple("480p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "244" -> Triple("480p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "243" -> Triple("360p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "242" -> Triple("240p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "278" -> Triple("144p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "271" -> Triple("1440p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "313" -> Triple("2160p", "WEBM", tr("فيديو فقط — بلا صوت"))
    "302" -> Triple("720p60", "WEBM", tr("فيديو فقط — بلا صوت"))
    "303" -> Triple("1080p60", "WEBM", tr("فيديو فقط — بلا صوت"))
    "394" -> Triple("144p", "MP4", tr("فيديو فقط — بلا صوت"))
    "395" -> Triple("240p", "MP4", tr("فيديو فقط — بلا صوت"))
    "396" -> Triple("360p", "MP4", tr("فيديو فقط — بلا صوت"))
    "397" -> Triple("480p", "MP4", tr("فيديو فقط — بلا صوت"))
    "398" -> Triple("720p", "MP4", tr("فيديو فقط — بلا صوت"))
    "399" -> Triple("1080p", "MP4", tr("فيديو فقط — بلا صوت"))
    "400" -> Triple("1440p", "MP4", tr("فيديو فقط — بلا صوت"))
    "401" -> Triple("2160p", "MP4", tr("فيديو فقط — بلا صوت"))
    "140" -> Triple("128kbps", "M4A", tr("صوت فقط"))
    "141" -> Triple("256kbps", "M4A", tr("صوت فقط"))
    "251" -> Triple("160kbps", "WEBM", tr("صوت فقط"))
    "250" -> Triple("70kbps", "WEBM", tr("صوت فقط"))
    "249" -> Triple("50kbps", "WEBM", tr("صوت فقط"))
    "139" -> Triple("48kbps", "M4A", tr("صوت فقط"))
    else -> null
}

private fun extensionFor(media: DetectedMedia): String {
    // A composite adaptive row is muxed into MP4 on-device.
    if (media.companionAudioUrl.isNotBlank()) return "mp4"
    val fromFormat = media.format.lowercase(Locale.US)
        .substringBefore(' ').substringBefore(';').trim()
    if (fromFormat in listOf("mp4", "webm", "mkv", "mov", "m4v", "mp3", "m4a", "aac", "ogg", "wav", "flac", "opus", "jpg", "jpeg", "png", "webp", "gif")) {
        return fromFormat
    }
    val path = media.url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val ext = path.substringAfterLast('.', "")
    if (ext in listOf("mp4", "webm", "mkv", "mov", "m4v", "3gp", "mp3", "m4a", "aac", "ogg", "wav", "flac", "opus", "zip", "rar", "7z", "apk", "pdf", "jpg", "jpeg", "png", "gif", "webp")) {
        return ext
    }
    val mime = queryParams(media.url)["mime"]?.lowercase(Locale.US) ?: ""
    return when {
        mime.contains("webm") -> "webm"
        mime.contains("mp4") && media.kind == "صوت" -> "m4a"
        mime.contains("mp4") -> "mp4"
        media.kind == "صوت" -> "m4a"
        media.streamType == "hls" -> "ts"
        else -> "mp4"
    }
}

private fun detectedStemFromUrl(url: String): String {
    val name = FileTypes.fileNameFromUrl(url).substringBeforeLast('.')
    val generic = name.lowercase(Locale.US) in
        listOf("videoplayback", "download", "file", "index", "master", "playlist", "stream", "manifest", "video")
    if (!generic && name.length >= 4) return name
    val host = runCatching { URL(url).host ?: "" }.getOrDefault("")
    return host.ifBlank { "video" }
}

/** Real file extension of a path, or null for extension-less stream paths
 *  like googlevideo.com/videoplayback (whose "extension" would otherwise
 *  read as the ugly COM/VIDEOPLAYBACK). */
private fun plausibleExtension(path: String): String? {
    val segment = path.substringAfterLast('/')
    if (!segment.contains('.')) return null
    val ext = segment.substringAfterLast('.')
    return ext.takeIf { it.length in 2..5 && it.all { c -> c.isLetterOrDigit() } }
}

/** Fill quality/format/kind/size from the URL itself when the page gave none. */
fun inferMedia(rawUrl: String, source: String = "", pageTitle: String = ""): DetectedMedia? {
    val url = normalizeMediaUrl(rawUrl)
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
    val params = queryParams(url)
    val mime = (params["mime"] ?: "").lowercase(Locale.US)
    if (mime.startsWith("image/")) return null // storyboards/thumbnails
    val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
    val size = params["clen"]?.toLongOrNull() ?: params["contentLength"]?.toLongOrNull() ?: -1L
    // vc120: nothing is rejected here. A googlevideo row keeps appearing even
    // when the itag cannot be read — a row that downloaded before must keep
    // downloading — and the itag is read from the path as well as the query.
    val itag = if (isGoogleVideoUrl(url)) googleVideoItag(url) else (params["itag"] ?: "")
    if (isGoogleVideoUrl(url)) {
        runCatching {
            Diagnostics.trace(
                "yt-row",
                "itag=" + itag.ifBlank { "-" } +
                    " src=url" +
                    " expire=" + (googleVideoExpire(url) ?: -1L) +
                    " url=" + url.hashCode().toUInt().toString(16)
            )
        }
    }
    val itagInfo = if (isGoogleVideoUrl(url) || isYouTubeProxyUrl(url)) {
        youTubeItagInfo(itag)
    } else null

    val kind: String
    var quality = ""
    var format = ""
    var note = ""
    when {
        isHlsUrl(url) -> {
            kind = "بث HLS"; format = "HLS"
            note = tr("قائمة HLS — تُنزَّل المقاطع وتُدمج في ملف .ts (غير المشفر فقط)")
        }
        isDashUrl(url) -> {
            kind = "بث DASH"; format = "DASH"
            note = tr("بيان DASH — يُنزَّل مسار الفيديو المختار فقط، وقد يحتاج دمج صوت منفصل")
        }
        mime.startsWith("audio/") || AUDIO_EXTS.any { path.endsWith(it) } -> {
            kind = "صوت"
            format = when {
                mime.contains("webm") -> "WEBM"
                mime.contains("mp4") -> "M4A"
                else -> plausibleExtension(path)?.uppercase(Locale.US) ?: "M4A"
            }
            note = tr("صوت فقط")
        }
        isMediaStreamUrl(url) -> {
            kind = "فيديو"
            format = when {
                mime.contains("webm") -> "WEBM"
                mime.contains("mp4") || isGoogleVideoUrl(url) ||
                    isYouTubeProxyUrl(url) -> "MP4"
                else -> plausibleExtension(path)?.uppercase(Locale.US) ?: "MP4"
            }
        }
        listOf(".jpg", ".jpeg", ".png", ".webp", ".gif").any { path.endsWith(it) } -> {
            kind = "صورة"
            format = plausibleExtension(path)?.uppercase(Locale.US) ?: "JPG"
        }
        else -> {
            kind = "ملف"
            format = plausibleExtension(path)?.uppercase(Locale.US) ?: ""
        }
    }
    if (itagInfo != null) {
        quality = itagInfo.first
        format = itagInfo.second
        note = itagInfo.third
        if (note == "صوت فقط") {
            return DetectedMedia(url, pageTitle, quality, format, "صوت", note, size, source)
        }
    }
    if (quality.isBlank()) {
        quality = Regex("(?i)(2160|1440|1080|720|480|360|240)p").find(url)?.value?.lowercase(Locale.US) ?: ""
    }
    if (quality.isBlank()) {
        // X/Twitter CDN paths carry dimensions: /vid/720x1280/...mp4
        // Portrait: the smaller side is the quality class.
        val dims = Regex("/(\\d{3,4})x(\\d{3,4})/").find(url)
        if (dims != null) {
            val shortSide = minOf(
                dims.groupValues[1].toInt(), dims.groupValues[2].toInt()
            )
            quality = "${shortSide}p"
        }
    }
    if (quality.isBlank()) {
        // Instagram/Meta CDN URLs hide the rendition in the base64 `efg`
        // parameter (its vencode_tag names e.g. 720p); without this every
        // quality showed as an identical unlabelled "Instagram MP4".
        quality = params["efg"]?.let { efg ->
            runCatching {
                val padded = efg.padEnd((efg.length + 3) / 4 * 4, '=')
                val bytes = runCatching { java.util.Base64.getUrlDecoder().decode(padded) }
                    .getOrElse { java.util.Base64.getDecoder().decode(padded) }
                val decoded = String(bytes, Charsets.UTF_8)
                Regex("(?i)(2160|1440|1080|720|480|360|240)p").find(decoded)
                    ?.value?.lowercase(Locale.US)
            }.getOrNull()
        } ?: ""
    }
    return DetectedMedia(url, pageTitle, quality, format, kind, note, size, source)
}

/**
 * Scroll a post once so its deferred photos load, then put the page
 * back where it was. Used only when the page's own JSON gave fewer
 * than two photos; runs at most once per post.
 */
const val SCROLL_POST_ONCE_JS = """
(async function() {
  try {
    var startY = window.scrollY || window.pageYOffset || 0;
    var step = Math.max(300, Math.round(window.innerHeight * 0.9));
    for (var i = 1; i <= 4; i++) {
      window.scrollTo(0, startY + step * i);
      await new Promise(function(r) { setTimeout(r, 700); });
    }
    window.scrollTo(0, startY);
    await new Promise(function(r) { setTimeout(r, 500); });
    return 'scrolled';
  } catch (e) { return 'scroll-failed'; }
})()
"""

/**
 * JavaScript run inside the page. Returns a JSON string:
 * {pageUrl, pageTitle, items:[{url,title,quality,format,kind,note,size,source}], notices:[]}
 */
const val MEDIA_SCAN_SCRIPT = """
(function() {
  var items = [];
  var seen = {};
  var notices = [];
  var pageTitle = document.title || '';
  function clean(u) {
    if (!u || typeof u !== 'string') return '';
    u = u.replace(/\\\//g, '/').replace(/\\u0026/g, '&').replace(/&amp;/g, '&').trim();
    if (u.indexOf('//') === 0) u = location.protocol + u;
    return u;
  }
  function add(u, meta) {
    u = clean(u);
    if (!u || (u.indexOf('http://') !== 0 && u.indexOf('https://') !== 0)) return;
    if (seen[u]) return;
    seen[u] = true;
    meta = meta || {};
    items.push({
      url: u,
      title: meta.title || '',
      quality: meta.quality || '',
      format: meta.format || '',
      kind: meta.kind || '',
      note: meta.note || '',
      size: meta.size || -1,
      source: meta.source || ''
    });
  }
  function isMediaish(u) {
    var low = u.toLowerCase();
    return /\.(mp4|m4v|webm|mkv|mov|avi|3gp|ogv|mp3|m4a|aac|ogg|oga|wav|flac|opus|m3u8|mpd)(\?|#|$)/.test(low)
      || low.indexOf('googlevideo.com/videoplayback') >= 0
      || low.indexOf('/videoplayback?') >= 0
      || low.indexOf('mime=video%2f') >= 0 || low.indexOf('mime=video/') >= 0
      || low.indexOf('mime=audio%2f') >= 0 || low.indexOf('mime=audio/') >= 0
      || low.indexOf('/manifest/hls') >= 0 || low.indexOf('/manifest/dash') >= 0
      || low.indexOf('mime_type=video') >= 0 || low.indexOf('mime_type=audio') >= 0
      || ((low.indexOf('tiktokcdn') >= 0 || low.indexOf('.tiktok.com/') >= 0)
          && (low.indexOf('/video/tos/') >= 0 || low.indexOf('/video/') >= 0))
      || ((low.indexOf('cdninstagram.com') >= 0 || low.indexOf('fbcdn.net') >= 0)
          && low.indexOf('/t51.') < 0
          && (/\/v\/t(50|42)\./.test(low)
              || /\/o1\/v\/t2\/f2\/m(69|78|86)\//.test(low)
              || low.indexOf('stp=dst-mp4') >= 0
              || low.indexOf('stp=dst-video') >= 0));
  }
  var blobSeen = false;
  try {
    document.querySelectorAll('video, audio').forEach(function(el) {
      var title = el.getAttribute('title') || el.getAttribute('aria-label') || pageTitle;
      [el.currentSrc, el.src, el.getAttribute('data-src'), el.getAttribute('data-video-src')].forEach(function(u) {
        if (u && u.indexOf('blob:') === 0) { blobSeen = true; return; }
        add(u, { title: title, source: 'element' });
      });
      el.querySelectorAll('source').forEach(function(s) {
        add(s.src || s.getAttribute('data-src'), {
          title: title,
          quality: s.getAttribute('label') || s.getAttribute('data-quality') || '',
          source: 'element'
        });
      });
    });
    document.querySelectorAll('source[src]').forEach(function(s) {
      add(s.src, { quality: s.getAttribute('label') || '', source: 'element' });
    });
    document.querySelectorAll('a[href]').forEach(function(a) {
      if (isMediaish(a.href) || /\.(zip|rar|7z|tar|gz|xz|apk|apks|pdf|jpg|jpeg|png|gif|webp|iso|exe|msi|dmg|torrent)(\?|#|$)/i.test(a.href)) {
        add(a.href, { title: (a.textContent || '').trim().slice(0, 120), source: 'link' });
      }
    });
    document.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:video:secure_url"],meta[name="twitter:player:stream"],meta[itemprop="contentUrl"]').forEach(function(m) {
      add(m.getAttribute('content'), { title: pageTitle, source: 'meta' });
    });
  } catch (e) {}
  try {
    if (window.performance && performance.getEntriesByType) {
      performance.getEntriesByType('resource').forEach(function(r) {
        if (r && r.name && isMediaish(r.name)) add(r.name, { title: pageTitle, source: 'network' });
      });
    }
  } catch (e) {}
  // ---- YouTube player response (direct URLs only; cipher stays protected) ----
  function handlePlayerResponse(pr) {
    if (!pr || typeof pr !== 'object') return false;
    var sd = pr.streamingData;
    var title = (pr.videoDetails && pr.videoDetails.title) || pageTitle;
    var found = false;
    if (sd) {
      // YouTube HLS/DASH manifests are never offered: their segment
      // URLs are PO-bound to the player and the manifest itself
      // lands as a tiny stub file. Direct formats below, or the
      // Innertube ladder in the engine, are the download path.
      var cipherCount = 0;
      function fmt(f, progressive) {
        if (!f) return;
        if (!f.url) { if (f.signatureCipher || f.cipher) cipherCount++; return; }
        var mime = (f.mimeType || '').toLowerCase();
        var isAudio = mime.indexOf('audio/') === 0;
        var quality = f.qualityLabel || (f.height ? (f.height + 'p') : '');
        if (f.fps && f.fps > 30 && quality && quality.indexOf('p') > 0 && quality.indexOf('p60') < 0) quality += '60';
        var format = mime.indexOf('webm') >= 0 ? 'WEBM' : (isAudio ? 'M4A' : 'MP4');
        var note = progressive ? 'فيديو + صوت' : (isAudio ? 'صوت فقط' : 'فيديو فقط — بلا صوت');
        add(f.url, {
          title: title, quality: quality, format: format,
          kind: isAudio ? 'صوت' : 'فيديو', note: note,
          size: parseInt(f.contentLength || '-1', 10), source: 'youtube'
        });
        found = true;
      }
      (sd.formats || []).forEach(function(f) { fmt(f, true); });
      (sd.adaptiveFormats || []).forEach(function(f) { fmt(f, false); });
      if (cipherCount > 0 && !found) {
        notices.push('يوتيوب لم يعرض روابط مباشرة لهذا الفيديو في الصفحة (روابط موقّعة محمية) — جرّب تشغيل الفيديو ثم افتح القائمة من جديد لالتقاط البث الجاري.');
      }
    }
    if (pr.playabilityStatus && pr.playabilityStatus.status && pr.playabilityStatus.status !== 'OK') {
      var reason = pr.playabilityStatus.reason || pr.playabilityStatus.status;
      notices.push('يوتيوب: ' + reason);
    }
    return found;
  }
  var ytHandled = false;
  try {
    if (window.ytInitialPlayerResponse) ytHandled = handlePlayerResponse(window.ytInitialPlayerResponse) || ytHandled;
  } catch (e) {}
  try {
    var args = window.ytplayer && ytplayer.config && ytplayer.config.args;
    if (args && args.player_response) {
      ytHandled = handlePlayerResponse(JSON.parse(args.player_response)) || ytHandled;
    }
  } catch (e) {}
  // ---- TikTok / Instagram embedded state (universal data, SIGI, versions) ----
  try {
    function walkState(obj, depth) {
      if (!obj || typeof obj !== 'object' || depth > 9) return;
      if (Array.isArray(obj)) {
        obj.slice(0, 60).forEach(function(v) { walkState(v, depth + 1); });
        return;
      }
      var h = obj.height || obj.Height || 0;
      var w = obj.width || obj.Width || 0;
      var shortSide = (w && h) ? Math.min(w, h) : (h || w);
      var q = shortSide ? (shortSide + 'p') : '';
      ['playAddr', 'playable_url', 'browser_native_hd_url',
       'browser_native_sd_url', 'video_url', 'contentUrl'].forEach(function(k) {
        if (typeof obj[k] === 'string') add(obj[k], { title: pageTitle, quality: q, source: 'state',
          note: k === 'playAddr' ? 'بدون علامة مائية' : '' });
      });
      // TikTok downloadAddr is the watermarked rendition: keep it only
      // as a labelled fallback, never preferred over playAddr/bitrate.
      if (typeof obj.downloadAddr === 'string') {
        add(obj.downloadAddr, { title: pageTitle, quality: q, source: 'state', note: 'بعلامة مائية' });
      }
      // Instagram video_versions entries are video by definition,
      // even when the CDN path is extension-less; image_versions2
      // candidates (same width/height/url shape) are NOT added here,
      // so a poster can never be mislabelled as the video.
      if (Array.isArray(obj.video_versions)) {
        obj.video_versions.forEach(function(v) {
          if (v && typeof v.url === 'string') {
            var vw = v.width || 0, vh = v.height || 0;
            var vs = (vw && vh) ? Math.min(vw, vh) : (vh || vw);
            add(v.url, { title: pageTitle, quality: vs ? (vs + 'p') : '',
              format: 'MP4', kind: 'فيديو', source: 'state' });
          }
        });
      }
      // dash_manifest / video_dash_manifest: BaseURL renditions,
      // however the MPD was escaped into the page state.
      ['dash_manifest', 'video_dash_manifest'].forEach(function(k) {
        if (typeof obj[k] === 'string') {
          var mpd = obj[k].replace(/\\u003[cC]/g, '<')
            .replace(/\\u003[eE]/g, '>').replace(/&lt;/g, '<')
            .replace(/&gt;/g, '>').replace(/&amp;/g, '&');
          var m, re = /<BaseURL>\s*(https?:\/\/[^<\s]+)\s*<\/BaseURL>/g;
          while ((m = re.exec(mpd)) !== null) {
            add(m[1], { title: pageTitle, format: 'MP4',
              kind: 'فيديو', source: 'state' });
          }
        }
      });
      if (typeof obj.url === 'string' && (obj.width || obj.height)
          && isMediaish(obj.url)) {
        add(obj.url, { title: pageTitle, quality: q, source: 'state' });
      }
      // X/Twitter video_info variants: {content_type, bit_rate, url}.
      // The served mp4 is the original file — no watermark.
      var ct = obj.content_type || obj.contentType || '';
      if (typeof obj.url === 'string' && typeof ct === 'string' &&
          ct.indexOf('video/') === 0) {
        add(obj.url, { title: pageTitle, quality: q, source: 'state' });
      }
      var list = obj.UrlList || obj.urlList || obj.url_list;
      if (Array.isArray(list) && list.length) {
        add(list[0], { title: pageTitle, quality: q, source: 'state' });
      }
      Object.keys(obj).slice(0, 120).forEach(function(k) { walkState(obj[k], depth + 1); });
    }
    ['__UNIVERSAL_DATA_FOR_REHYDRATION__', 'SIGI_STATE', '__NEXT_DATA__'].forEach(function(id) {
      var el = document.getElementById(id);
      if (el && el.textContent) {
        try { walkState(JSON.parse(el.textContent), 0); } catch (e) {}
      }
    });
    if (window.SIGI_STATE) walkState(window.SIGI_STATE, 0);
  } catch (e) {}
  // ---- Embedded media URLs in scripts / JSON (generic players) ----
  try {
    var text = '';
    document.querySelectorAll('script').forEach(function(s) {
      var t = s.textContent || '';
      if (t.length < 400000) text += '\n' + t;
    });
    if (!ytHandled && text.indexOf('ytInitialPlayerResponse') >= 0) {
      var marker = text.indexOf('ytInitialPlayerResponse');
      var start = text.indexOf('{', marker);
      if (start >= 0) {
        var depth = 0, inStr = false, esc = false, end = -1;
        for (var i = start; i < text.length && i < start + 3000000; i++) {
          var ch = text[i];
          if (inStr) {
            if (esc) esc = false;
            else if (ch === '\\') esc = true;
            else if (ch === '"') inStr = false;
          } else if (ch === '"') inStr = true;
          else if (ch === '{') depth++;
          else if (ch === '}') { depth--; if (depth === 0) { end = i; break; } }
        }
        if (end > start) {
          try { ytHandled = handlePlayerResponse(JSON.parse(text.slice(start, end + 1))) || ytHandled; } catch (e) {}
        }
      }
    }
    var matches = text.match(/https?:(?:\\?\/){2}(?:[^\s"'<>\\]|\\\/|\\u0026)+/g) || [];
    matches.forEach(function(u) {
      var c = clean(u).replace(/[),.;]+$/, '');
      if (isMediaish(c)) add(c, { title: pageTitle, source: 'script' });
    });
    // NOTE: page scripts mentioning widevine/playready/fairplay is NOT
    // evidence of DRM (YouTube's own scripts always mention Widevine);
    // that check produced a false DRM warning next to downloadable
    // formats. Real protection is reported from the manifest itself.
  } catch (e) {}
  // ---- post photos: <img>, srcset, background-image, og:image ----
  // A Facebook/Instagram post keeps its photos in the rendered DOM,
  // not in the links above: without this sweep a 14-photo post listed
  // nothing but page chrome. Runs only when no video/audio row was
  // found, so the video path is untouched.
  function photoScore(u) {
    var m = u.match(/[/_=&][sp](\d{2,4})x(\d{2,4})(?:[/_&]|$)/);
    if (m) return parseInt(m[1], 10) * parseInt(m[2], 10);
    var w = u.match(/[?&](?:width|w)=(\d{2,4})/);
    if (w) return parseInt(w[1], 10) * parseInt(w[1], 10);
    if (/_(?:s|t|q)\.(?:jpg|jpeg|png|webp)/.test(u)) return 1;
    return 1048576;
  }
  function isCdnPhoto(u) {
    var low = u.toLowerCase();
    if (low.indexOf('https://') !== 0) return false;
    if (!/\.(jpg|jpeg|png|webp)(\?|#|$)/.test(low)) return false;
    if (low.indexOf('fbcdn.net') < 0 && low.indexOf('cdninstagram.com') < 0) return false;
    var path = low.split('#')[0].split('?')[0];
    if (path.indexOf('/rsrc.php') >= 0 || path.indexOf('/static/') >= 0 ||
        path.indexOf('/cp0/') >= 0 || path.indexOf('t1.6435-') >= 0 ||
        path.indexOf('t39.30808-1/') >= 0 || path.indexOf('profile') >= 0 ||
        path.indexOf('emoji') >= 0 || path.indexOf('sticker') >= 0 ||
        path.indexOf('safe_image') >= 0 || low.indexOf('//static.') >= 0) return false;
    var d = low.match(/[/_=&][sp](\d{2,4})x(\d{2,4})(?:[/_&]|$)/);
    if (d) {
      var dw = parseInt(d[1], 10), dh = parseInt(d[2], 10);
      if (dw < 200 && dh < 200) return false;
    }
    if (/_(?:s|t|q)\.(?:jpg|jpeg|png|webp)$/.test(path)) return false;
    return true;
  }
  function photoKey(u) {
    var file = u.split('#')[0].split('?')[0].split('/').pop() || '';
    file = file.replace(/_[sptq]\d{1,4}x\d{1,4}/g, '');
    var stem = file.split('.')[0] || '';
    var nums = stem.match(/\d{6,}/g) || [];
    if (nums.length) return nums[nums.length - 1];
    return u.split('#')[0].split('?')[0];
  }
  var photoHost = (location.hostname || '').toLowerCase();
  var photoSite = photoHost.indexOf('facebook.com') >= 0 || photoHost === 'fb.watch' ||
    photoHost.indexOf('instagram.com') >= 0;
  // A video row on the page (an ad, a preview clip) must never switch
  // the photo sweep off: Jaafar's 14-photo post listed an MP4 and the
  // collector went quiet. Only a real video/reel PAGE is skipped.
  var videoPage = /\/(videos|video|reel|reels|watch|tv)\//.test(location.pathname || '');
  if (photoSite && !videoPage) {
    var photos = {};
    var addPhoto = function(u) {
      u = clean(u || '');
      if (!u || !isCdnPhoto(u)) return;
      var k = photoKey(u);
      if (!photos[k] || photoScore(u) > photoScore(photos[k])) photos[k] = u;
    };
    try {
      document.querySelectorAll('img').forEach(function(img) {
        addPhoto(img.currentSrc);
        addPhoto(img.getAttribute('src'));
        addPhoto(img.getAttribute('data-src'));
        var ss = img.getAttribute('srcset') || '';
        ss.split(',').forEach(function(part) {
          addPhoto(((part || '').trim().split(/\s+/)[0]) || '');
        });
      });
      document.querySelectorAll('[style*="background-image"]').forEach(function(el) {
        var st = el.getAttribute('style') || '';
        var re = /url\((['"]?)([^'")]+)\1\)/g;
        var mm;
        while ((mm = re.exec(st)) !== null) addPhoto(mm[2]);
      });
      document.querySelectorAll('meta[property="og:image"],meta[property="og:image:url"],meta[property="og:image:secure_url"],meta[name="twitter:image"],meta[name="twitter:image:src"]').forEach(function(m) {
        addPhoto(m.getAttribute('content'));
      });
    } catch (e) {}
    for (var pk in photos) {
      if (!photos.hasOwnProperty(pk)) continue;
      add(photos[pk], { title: pageTitle, kind: 'صورة', source: 'photo' });
    }
  }
  if (blobSeen && items.length === 0) {
    notices.push('المشغّل يستخدم بثاً داخلياً (blob/MSE) ولم تظهر روابط قابلة للتنزيل بعد — شغّل الفيديو قليلاً ثم افتح القائمة من جديد.');
  }
  return JSON.stringify({
    pageUrl: location.href,
    pageTitle: pageTitle,
    items: items.slice(0, 300),
    notices: notices
  });
})()
"""

fun parseMediaScan(rawJson: String?): PageScanResult? {
    if (rawJson.isNullOrBlank()) return null
    return try {
        val root = JSONObject(rawJson)
        val pageUrl = root.optString("pageUrl")
        // The page ships its own title escaped (sometimes twice);
        // decode here so the header, the row title, the file name and
        // the folder name all read clean text.
        val pageTitle = decodeHtmlEntities(root.optString("pageTitle"))
        val array = root.optJSONArray("items")
        val items = mutableListOf<DetectedMedia>()
        if (array != null) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = normalizeMediaUrl(obj.optString("url"))
                if (url.isBlank()) continue
                val inferred = inferMedia(url, obj.optString("source"), pageTitle) ?: continue
                val source = obj.optString("source")
                // Network/script noise: keep only real media/manifests from those.
                if ((source == "network" || source == "script") && !isMediaStreamUrl(url)) continue
                if (source == "element" && !isMediaStreamUrl(url) && !isLikelyDownloadable(url)) continue
                val row = inferred.copy(
                    title = decodeHtmlEntities(obj.optString("title"))
                        .ifBlank { inferred.title },
                    quality = obj.optString("quality").ifBlank { inferred.quality },
                    format = obj.optString("format").ifBlank { inferred.format },
                    kind = obj.optString("kind").ifBlank { inferred.kind },
                    note = obj.optString("note").ifBlank { inferred.note },
                    sizeBytes = obj.optLong("size", -1L).takeIf { it > 0 } ?: inferred.sizeBytes,
                    source = source.ifBlank { inferred.source }
                )
                // A post photo is one row however many renditions and
                // rescans produced it: key it by its photo id, not by
                // the signed URL that changes between scans.
                items += if (row.kind == "صورة" && isPostPhotoUrl(url)) {
                    row.copy(dedupeKey = "photo:" + postPhotoId(url))
                } else row
            }
        }
        val noticesArray = root.optJSONArray("notices")
        val notices = mutableListOf<String>()
        if (noticesArray != null) {
            for (i in 0 until noticesArray.length()) {
                noticesArray.optString(i).takeIf { it.isNotBlank() }?.let { notices += it }
            }
        }
        val cleanItems = items.distinctBy { it.key }.map { media ->
            if (media.format.contains('/') || media.format.length > 12) {
                media.copy(format = if (media.kind == "صوت") "M4A" else "MP4")
            } else media
        }
        val cleanNotices = if (cleanItems.any { it.downloadable }) {
            notices.filterNot { it.contains("DRM") || it.contains("blob") }
        } else notices
        PageScanResult(pageUrl, pageTitle, cleanItems, cleanNotices.distinct())
    } catch (_: Exception) {
        null
    }
}

/** Expand an HLS master playlist into one entry per variant quality. */
fun parseHlsVariants(masterUrl: String, playlist: String, title: String): List<DetectedMedia> {
    if (!playlist.contains("#EXT-X-STREAM-INF")) return emptyList()
    val variants = mutableListOf<DetectedMedia>()
    val lines = playlist.lines()
    for (index in lines.indices) {
        val line = lines[index].trim()
        if (!line.startsWith("#EXT-X-STREAM-INF")) continue
        val uri = lines.drop(index + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim() ?: continue
        val resolved = runCatching { java.net.URI(masterUrl).resolve(uri).toString() }.getOrDefault(uri)
        val resolution = Regex("RESOLUTION=(\\d+)x(\\d+)").find(line)
        val height = resolution?.groupValues?.get(2)?.toIntOrNull()
        val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull()
        val quality = when {
            height != null -> "${height}p"
            bandwidth != null -> String.format(Locale.US, "%.1f Mbps", bandwidth / 1_000_000.0)
            else -> ""
        }
        val mbps = bandwidth?.let { String.format(Locale.US, "%.1f Mbps", it / 1_000_000.0) } ?: ""
        variants += DetectedMedia(
            url = resolved,
            title = title,
            quality = quality,
            format = "HLS",
            kind = "بث HLS",
            note = listOf("جودة HLS", mbps, tr("تُدمج المقاطع في .ts")).filter { it.isNotBlank() }.joinToString(" • "),
            source = "hls-variant"
        )
    }
    return variants.distinctBy { it.key }
        .sortedByDescending { it.qualityRank() }
}

data class DashRepresentationInfo(
    val id: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val codecs: String
)

/** Lightweight representation listing for the dialog (Engine parses fully). */
fun parseDashRepresentations(manifest: String): Pair<List<DashRepresentationInfo>, Boolean> {
    val protected = manifest.contains("ContentProtection", ignoreCase = true)
    val reps = mutableListOf<DashRepresentationInfo>()
    var adaptationMime = ""
    val tagRegex = Regex("<(AdaptationSet|Representation)\\b([^>]*)>", RegexOption.IGNORE_CASE)
    fun attr(attrs: String, name: String): String =
        Regex("$name\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(attrs)?.groupValues?.get(1) ?: ""
    tagRegex.findAll(manifest).forEach { match ->
        val tag = match.groupValues[1]
        val attrs = match.groupValues[2]
        if (tag.equals("AdaptationSet", true)) {
            adaptationMime = attr(attrs, "mimeType").ifBlank { attr(attrs, "contentType") }
        } else {
            val mime = attr(attrs, "mimeType").ifBlank { adaptationMime }
            reps += DashRepresentationInfo(
                id = attr(attrs, "id"),
                bandwidth = attr(attrs, "bandwidth").toLongOrNull() ?: 0L,
                width = attr(attrs, "width").toIntOrNull() ?: 0,
                height = attr(attrs, "height").toIntOrNull() ?: 0,
                mimeType = mime,
                codecs = attr(attrs, "codecs")
            )
        }
    }
    return reps to protected
}

fun dashEntries(manifestUrl: String, manifest: String, title: String): List<DetectedMedia> {
    val (reps, protected) = parseDashRepresentations(manifest)
    if (reps.isEmpty()) return emptyList()
    val videoReps = reps.filter { it.mimeType.contains("video", true) || it.height > 0 }
    val audioReps = reps.filter { it.mimeType.contains("audio", true) }
    val chosen = (videoReps + audioReps).ifEmpty { reps }
    return chosen.map { rep ->
        val isAudio = rep.mimeType.contains("audio", true)
        val quality = when {
            rep.height > 0 -> "${rep.height}p"
            rep.bandwidth > 0 -> String.format(Locale.US, "%.1f Mbps", rep.bandwidth / 1_000_000.0)
            else -> ""
        }
        DetectedMedia(
            url = manifestUrl,
            title = title,
            quality = quality,
            format = if (rep.mimeType.contains("webm", true)) "WEBM" else if (isAudio) "M4A" else "MP4",
            kind = if (isAudio) tr("صوت") else tr("بث DASH"),
            note = when {
                protected -> tr("بث DASH محمي بـ DRM — لا يمكن تنزيله")
                isAudio -> tr("مسار صوت DASH فقط")
                else -> tr("مسار فيديو DASH فقط — قد يحتاج دمج صوت منفصل")
            },
            source = "dash-representation",
            downloadable = !protected,
            dashRepresentationId = rep.id
        )
    }.sortedWith(compareByDescending<DetectedMedia> { it.qualityRank() }.thenBy { it.kind })
}

/**
 * Guard against fake "completed" media: an expired/login-walled CDN link
 * often returns a small HTML page with HTTP 200 (Instagram.mp4 that
 * "completed" at 892 bytes). Returns an Arabic error, or null if the
 * head bytes + size look like real media for [extension].
 */
/** Real container from magic bytes, or null. */
fun detectedContainerExtension(head: ByteArray): String? {
    if (head.size >= 8) {
        val box = String(head.copyOfRange(4, 8), Charsets.US_ASCII)
        if (box in setOf("ftyp", "styp", "moov", "mdat", "free", "skip", "wide", "pnot", "moof", "sidx", "uuid", "emsg", "prft", "mfra")) return "mp4"
    }
    if (head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
        head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()) return "webm"
    if (head.size >= 4 && String(head.copyOfRange(0, 4), Charsets.US_ASCII) == "RIFF") return "avi"
    if (head.size >= 3 && String(head.copyOfRange(0, 3), Charsets.US_ASCII) == "FLV") return "flv"
    if (head.size > 188 && head[0] == 0x47.toByte() && head[188] == 0x47.toByte()) return "ts"
    if (head.size > 196 && head[4] == 0x47.toByte() && head[196] == 0x47.toByte()) return "ts"
    if (head.size >= 4 && String(head.copyOfRange(0, 4), Charsets.US_ASCII) == "OggS") return "ogv"
    return null
}

fun validateMediaBytes(head: ByteArray, totalSize: Long, extension: String): String? {
    val ext = extension.lowercase(Locale.US).trimStart('.')
    val videoExts = setOf("mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp", "ogv", "ts")
    val audioExts = setOf("mp3", "m4a", "aac", "ogg", "oga", "wav", "flac", "opus")
    if (ext !in videoExts && ext !in audioExts) return null
    if (totalSize <= 0L) return tr("الملف المنزَّل فارغ — الرابط لم يرجع فيديو حقيقياً")
    val text = String(head, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase(Locale.US)
    if (text.startsWith("<!doctype") || text.startsWith("<html") ||
        text.startsWith("<?xml") || text.contains("<head") && text.contains("<body")
    ) {
        return (if (ext in audioExts) tr("الخادم أعاد صفحة HTML بدل ملف الصوت — ")
            else tr("الخادم أعاد صفحة HTML بدل ملف الفيديو — ")) +
            tr("الرابط منتهي الصلاحية أو يحتاج تسجيل دخول. أعد المشاركة من التطبيق لاستخراج رابط جديد")
    }
    if (ext in videoExts && totalSize < 16 * 1024L) {
        return tr("الملف المنزَّل صغير جداً ($totalSize بايت) وليس فيديو حقيقياً — ") +
            tr("غالباً انتهت صلاحية الرابط. أعد الشير لاستخراج رابط جديد")
    }
    if (ext in audioExts && totalSize < 4 * 1024L) {
        return tr("الملف المنزَّل صغير جداً ($totalSize بايت) وليس صوتاً حقيقياً — ") +
            tr("غالباً انتهت صلاحية الرابط. أعد الشير لاستخراج رابط جديد")
    }
    // 1.0.19: a real video in another container misnamed .mp4
    // (Iconicma served WebM/TS bytes) is not fake: accept known
    // signatures; Engine renames the extension to match.
    if (detectedContainerExtension(head) != null) return null
    if (ext in setOf("mp4", "m4v", "mov") && head.size >= 8) {
        val box = String(head.copyOfRange(4, 8), Charsets.US_ASCII)
        if (box !in setOf("ftyp", "styp", "moov", "mdat", "free", "skip", "wide", "pnot", "moof", "sidx", "uuid", "emsg", "prft", "mfra")) {
            return tr("محتوى الملف المنزَّل ليس فيديو MP4 حقيقياً — أعد الشير لاستخراج رابط جديد")
        }
    }
    return null
}

/** True when a response Content-Type is a web page, not media bytes. */
fun isHtmlContentType(contentType: String?): Boolean {
    val type = (contentType ?: "").lowercase(Locale.US)
    return type.contains("text/html") || type.contains("application/xhtml")
}


/**
 * All photos of a Facebook post from the HTML the page itself serves:
 * og:image plus fbcdn image URLs embedded in its JSON/markup. The same
 * photo arrives in several renditions (thumbnail, preview, full); they
 * share the photo id in the CDN path, so keep only the largest-looking
 * rendition per photo. Profile pictures, emoji and static assets are
 * not post photos and are dropped. Original parsing of served markup.
 */
/**
 * Decode the HTML entities a page ships in its own text: numeric
 * (decimal and hex) and the named ones a post title uses. Runs until
 * stable, because a page can double-escape them ("&amp;#x62d;").
 */
fun decodeHtmlEntities(raw: String): String {
    if (raw.isEmpty() || raw.indexOf('&') < 0) return raw
    var out = raw
    repeat(3) {
        val before = out
        out = out
            .replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&apos;", "'").replace("&lt;", "<")
            .replace("&gt;", ">").replace("&nbsp;", " ")
        out = Regex("""&#[xX]([0-9a-fA-F]{1,6});""").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)
                ?.let { cp -> runCatching { String(Character.toChars(cp)) }.getOrNull() }
                ?: m.value
        }
        out = Regex("""&#(\d{1,7});""").replace(out) { m ->
            m.groupValues[1].toIntOrNull()
                ?.let { cp -> runCatching { String(Character.toChars(cp)) }.getOrNull() }
                ?: m.value
        }
        out = out.replace("&amp;", "&")
        if (out == before) return out
    }
    return out
}

/** Folder name for one post's photo batch: the post's own text, cleaned. */
fun postFolderName(title: String, pageTitle: String = ""): String {
    val raw = decodeHtmlEntities(title.ifBlank { pageTitle })
        .replace(Regex("""\s+"""), " ")
        .replace(
            Regex("""(?i)\s*[-–|]\s*(Facebook|Instagram|فيسبوك|انستغرام|إنستغرام)\s*$"""),
            ""
        )
        .trim()
        .take(60)
        .trim()
    return FileTypes.sanitize(raw.ifBlank { "بوست" })
}

/**
 * A folder name no earlier batch used: the post's name, then " (2)",
 * " (3)"… A post downloaded twice gets its own folder instead of
 * overwriting or merging into the first one.
 */
fun uniquePostFolder(title: String, pageTitle: String = ""): String {
    val base = postFolderName(title, pageTitle)
    val dir = runCatching {
        PublicDownloads.publicDirectory(null, "صور")
    }.getOrNull() ?: return base
    var candidate = base
    var n = 2
    while (n < 500 && File(dir, candidate).exists()) {
        candidate = base + " (" + n + ")"
        n++
    }
    return candidate
}

/**
 * True when a CDN URL is a real post photo: a jpg/png/webp on a
 * Facebook or Instagram CDN, not a UI asset (page logo, badge, emoji
 * sprite, static chrome) and not a tiny rendition. Jaafar's report:
 * a 14-photo post listed five rows of 1KB PNGs and 72KB icons from
 * the page chrome. Size markers in the path (s60x60, p200x200) and
 * the "-1" rendition family (avatars) are the give-away.
 */
/**
 * Facebook's own chrome: default avatars, badges and static assets.
 * These share the CDN host with real post photos, so the host proves
 * nothing; the path and the static subdomain do.
 */
/**
 * A Facebook post photo, proven by its CDN path: post photos live under
 * /v/t39.30808-6/, profile pictures under /v/t39.30808-1/, and page
 * chrome under rsrc.php / static. Only the first is a post photo.
 */
internal fun isFacebookPostPhoto(raw: String): Boolean {
    val url = raw.trim().lowercase(Locale.US)
    if (!url.startsWith("https://")) return false
    if (isFacebookUiAsset(url)) return false
    if (url.contains("/v/t39.30808-1/")) return false
    return url.contains("/v/t39.30808-6/")
}

/**
 * Identity of one post photo across its renditions: the numeric id pair
 * in the CDN file name (926564721_4085193411787743), so the same photo
 * offered at three sizes stays one download.
 */
internal fun facebookPhotoKey(raw: String): String {
    val file = raw.substringBefore('?').substringAfterLast('/')
    val m = Regex("""(\d{5,})_(\d{5,})""").find(file)
    if (m != null) return m.groupValues[1] + "_" + m.groupValues[2]
    return Regex("""(\d{8,})""").find(file)?.groupValues?.get(1) ?: postPhotoId(raw)
}

internal fun isFacebookUiAsset(raw: String): Boolean {
    val url = raw.trim().lowercase(Locale.US)
    if (url.isBlank()) return false
    if (url.contains("/rsrc.php/")) return true
    val host = runCatching { URL(url).host.orEmpty() }.getOrDefault("")
        .lowercase(Locale.US)
    if (host.startsWith("static.") && host.endsWith("fbcdn.net")) return true
    return false
}

internal fun isPostPhotoUrl(raw: String): Boolean {
    val url = raw.trim()
    if (!url.startsWith("https://")) return false
    val host = runCatching { URL(url).host ?: "" }.getOrDefault("")
        .lowercase(Locale.US)
    if (!host.endsWith("fbcdn.net") && !host.endsWith("cdninstagram.com")) return false
    val lower = url.lowercase(Locale.US)
    val path = lower.substringBefore('?').substringBefore('#')
    if (listOf(".jpg", ".jpeg", ".png", ".webp").none { path.endsWith(it) }) return false
    if (path.contains("/rsrc.php") || path.contains("/static/") ||
        path.contains("/cp0/") || path.contains("-c0/") ||
        path.contains("t1.6435-") || path.contains("t39.30808-1/") ||
        path.contains("t51.2885-19") ||
        path.contains("profile") || path.contains("avatar") ||
        path.contains("cover") || path.contains("group_cover") ||
        path.contains("cover_photo") || path.contains("profile_pic") ||
        path.contains("emoji") ||
        path.contains("sticker") || path.contains("safe_image") ||
        host.startsWith("static.")
    ) return false
    val dims = Regex("""[/_=&][sp](\d{2,4})x(\d{2,4})(?:[/_&]|$)""").find(lower)
    if (dims != null) {
        val w = dims.groupValues[1].toIntOrNull() ?: 0
        val h = dims.groupValues[2].toIntOrNull() ?: 0
        // Anything smaller than 300px on both sides is an icon,
        // badge or avatar rendition, not a post photo.
        if (w < 300 && h < 300) return false
    }
    if (Regex("""_(?:s|t|q)\.(?:jpg|jpeg|png|webp)$""").containsMatchIn(path)) return false
    return true
}

/** Rendition score: bigger is better, so one row survives per photo. */
internal fun postPhotoScore(url: String): Long {
    val dims = Regex("""(?:^|[/_=&])[sp](\d{2,4})x(\d{2,4})(?:[/_&]|$)""").find(url)
    if (dims != null) {
        return dims.groupValues[1].toLong() * dims.groupValues[2].toLong()
    }
    val width = Regex("""[?&](?:width|w)=(\d{2,4})""").find(url)
        ?.groupValues?.get(1)?.toLongOrNull()
    if (width != null) return width * width
    return if (Regex("""_(?:s|t|q)\.(?:jpg|jpeg|png|webp)""").containsMatchIn(url)) 1L
    else 1024L * 1024L
}

/**
 * The photo id shared by every rendition of the same photo: the CDN
 * file name without its size marker (…_s320x320, …_p64x64, …_t).
 * Keying on the whole name instead of its leading number keeps two
 * photos of one post apart even when the uploader prefix repeats.
 */
internal fun postPhotoId(url: String): String {
    // fbcdn paths look like /v/t39.30808-6/123456789_987_..._n.jpg:
    // the LAST long number is the photo's own id, and every rendition
    // of that photo carries it, so renditions collapse onto one row.
    val file = url.substringBefore('?').substringBefore('#')
        .substringAfterLast('/')
        .replace(Regex("""_[sptq]\d{1,4}x\d{1,4}"""), "")
    val stem = file.substringBeforeLast('.')
    val nums = Regex("""\d{6,}""").findAll(stem).map { it.value }.toList()
    if (nums.isNotEmpty()) return nums.last()
    return canonicalMediaKey(url)
}

/** Short stable fingerprint of a URL, safe to write to a log. */
fun shortUrlHash(url: String): String = runCatching {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(url.substringBefore('?').toByteArray(Charsets.UTF_8))
    digest.take(4).joinToString("") { String.format("%02x", it) }
}.getOrDefault("-")

/** The post's own id, so one post's photo set can be read once. */
fun socialPostId(rawUrl: String): String {
    val url = rawUrl.trim()
    if (url.isBlank()) return ""
    val parsed = runCatching { URL(url) }.getOrNull() ?: return ""
    val host = (parsed.host ?: "").lowercase(Locale.US)
    val path = parsed.path ?: ""
    val query = parsed.query ?: ""
    fun param(name: String): String? =
        Regex("(?:^|&)" + name + "=([^&]+)").find(query)?.groupValues?.get(1)
    if (host.endsWith("facebook.com") || host == "fb.watch" || host.endsWith("fb.com")) {
        param("story_fbid")?.let { return "fb:" + it }
        param("fbid")?.let { return "fb:" + it }
        Regex("""/posts/([A-Za-z0-9]+)""").find(path)
            ?.let { return "fb:" + it.groupValues[1] }
        Regex("""/photos/(?:[^/]+/)?([0-9]+)""").find(path)
            ?.let { return "fb:" + it.groupValues[1] }
        Regex("""/(?:videos|reel|watch)/([0-9]+)""").find(path)
            ?.let { return "fb:" + it.groupValues[1] }
    }
    if (host.endsWith("instagram.com")) {
        Regex("""/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)""").find(path)
            ?.let { return "ig:" + it.groupValues[1] }
    }
    return ""
}

/**
 * Post photos straight out of the page markup: every <img> (src,
 * currentSrc, data-src, srcset) and background-image URL on a
 * Facebook/Instagram CDN, one row per photo id, largest rendition.
 * The rendered DOM is where a post's photo grid actually lives; the
 * served JSON often holds only og:image.
 */
fun parseHtmlPostImages(rawHtml: String, pageTitle: String): List<DetectedMedia> {
    if (rawHtml.isBlank()) return emptyList()
    val html = rawHtml.replace("\\u002F", "/").replace("\\u002f", "/")
        .replace("\\/", "/").replace("&amp;", "&")
    fun unescape(value: String): String {
        var out = value.trim()
        if (out.startsWith("//")) out = "https:$out"
        return out
    }
    val best = linkedMapOf<String, DetectedMedia>()
    fun consider(raw: String) {
        val url = unescape(raw)
        if (!isPostPhotoUrl(url)) return
        val media = inferMedia(url, "html-img", decodeHtmlEntities(pageTitle)) ?: return
        if (media.kind != "صورة") return
        val id = postPhotoId(url)
        val existing = best[id]
        if (existing == null || postPhotoScore(url) > postPhotoScore(existing.url)) {
            best[id] = media.copy(dedupeKey = "photo:" + id)
        }
    }
    Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).forEach { tag ->
        Regex("""(?:src|data-src|currentSrc)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(tag.value).forEach { consider(it.groupValues[1]) }
        Regex("""srcset\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(tag.value)?.groupValues?.get(1)?.split(',')?.forEach { part ->
                consider(part.trim().substringBefore(' '))
            }
    }
    Regex("""background-image\s*:\s*url\(\s*['"]?([^'")]+)""", RegexOption.IGNORE_CASE)
        .findAll(html).forEach { consider(it.groupValues[1]) }
    return best.values.toList()
}

fun parseFacebookPostImages(rawHtml: String, pageTitle: String): List<DetectedMedia> {
    val html = rawHtml.replace("\\u002F", "/").replace("\\u002f", "/")
        .replace("\\\"", "\"")
    fun unescape(value: String): String {
        var out = value.replace("\\/", "/").replace("&amp;", "&")
        out = Regex("""\\u([0-9a-fA-F]{4})""").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return out.trim()
    }
    fun score(url: String): Long = postPhotoScore(url)
    fun photoId(url: String): String = postPhotoId(url)
    val best = linkedMapOf<String, DetectedMedia>()
    fun consider(raw: String) {
        val url = unescape(raw)
        if (!isPostPhotoUrl(url)) return
        val media = inferMedia(url, "facebook-post", decodeHtmlEntities(pageTitle)) ?: return
        if (media.kind != "صورة") return
        val id = photoId(url)
        val existing = best[id]
        if (existing == null || score(url) > score(existing.url)) {
            best[id] = media.copy(dedupeKey = "photo:" + id)
        }
    }
    Regex(
        """<meta[^>]+(?:property|name)=["']og:image(?::url|:secure_url)?["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    ).findAll(html).forEach { consider(it.groupValues[1]) }
    Regex(
        """https?:(?:\\?/){2}(?:[^\s"'<>\\]|\\/|\\u[0-9a-fA-F]{4})+"""
    ).findAll(html).forEach { consider(it.value.trimEnd(')', ',', ';')) }
    // A mobile or embed view renders each post photo as an <img> and
    // leaves the JSON out, so the markup is swept too, with the same
    // junk rules and the same one-row-per-photo dedupe.
    parseHtmlPostImages(html, pageTitle).forEach { media ->
        val id = postPhotoId(media.url)
        val existing = best[id]
        if (existing == null || postPhotoScore(media.url) > postPhotoScore(existing.url)) {
            best[id] = media.copy(dedupeKey = "photo:" + id)
        }
    }
    return best.values.toList()
}

/**
 * Photos of an Instagram post from the HTML/JSON the page itself
 * serves: og:image / twitter:image meta, image_versions2 candidates
 * (embed page, /api/v1/media/<id>/info/, carousel_media items),
 * display_url / display_resources / thumbnail_src (GraphQL + oEmbed),
 * and direct cdninstagram image URLs in the markup. This is what a
 * photo or carousel post offers instead of a video: without it the
 * share sheet found no format at all and declared extraction failed.
 * The same photo arrives in several renditions; they share the photo
 * id in the CDN file name, so only the largest rendition per photo
 * is kept, in first-seen (carousel) order. Profile pictures and
 * static assets are not post photos. Original parsing of served
 * markup, including the double-escaped JSON the embed page ships
 * (\"image_versions2\":{...} inside a contextJSON string).
 */
fun parseInstagramPostImages(
    rawHtml: String, pageTitle: String, pageUrl: String = ""
): List<DetectedMedia> {
    val html = rawHtml
        .replace("\\u002F", "/").replace("\\u002f", "/")
        .replace("\\\"", "\"")
    // vc131 (Jaafar, 2026-12-29): an Instagram page carries the post, its
    // suggestions, the profile grid and other reels; parsing the whole
    // HTML collected 33 "photos" for a 12-photo carousel. When the URL
    // names the post's shortcode, only that item's own block is parsed.
    // og:image still comes from the whole page.
    val wantedCode = instagramShortcode(pageUrl)?.second.orEmpty()
    val scoped = if (wantedCode.isBlank()) html else {
        val hits = Regex(""""shortcode"\s*:\s*"([A-Za-z0-9_-]{5,30})"""")
            .findAll(html).toList()
        val at = hits.firstOrNull { it.groupValues[1] == wantedCode }?.range?.first ?: -1
        if (at < 0) html else {
            val end = hits.firstOrNull { it.range.first > at }?.range?.first
                ?: minOf(html.length, at + 300_000)
            html.substring(at, end)
        }
    }
    fun unescape(value: String): String {
        var out = value.replace("\\/", "/").replace("&amp;", "&")
        out = Regex("""\\u([0-9a-fA-F]{4})""").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return out.trim()
    }
    fun score(url: String, width: Int?, height: Int?): Long {
        if (width != null && height != null && width > 0 && height > 0) {
            return width.toLong() * height.toLong()
        }
        val dims = Regex("""(?:^|[/_=&])[sp](\d{2,4})x(\d{2,4})(?:[/_&]|$)""")
            .find(url)
        if (dims != null) {
            return dims.groupValues[1].toLong() * dims.groupValues[2].toLong()
        }
        val stp = Regex("""stp=[^&]*?_s(\d{2,4})x(\d{2,4})""").find(url)
        if (stp != null) {
            return stp.groupValues[1].toLong() * stp.groupValues[2].toLong()
        }
        return 1024L * 1024L
    }
    fun photoId(url: String): String {
        // cdninstagram paths: /v/t51.2885-15/123456789_987_..._n.jpg
        val file = url.substringBefore('?').substringAfterLast('/')
        val id = Regex("""^(\d{6,})_""").find(file)?.groupValues?.get(1)
        return id ?: canonicalMediaKey(url)
    }
    val best = linkedMapOf<String, Pair<Long, DetectedMedia>>()
    fun consider(raw: String, width: Int? = null, height: Int? = null) {
        var url = unescape(raw)
        if (url.startsWith("//")) url = "https:$url"
        if (!url.startsWith("https://")) return
        val host = runCatching { URL(url).host ?: "" }.getOrDefault("")
            .lowercase(Locale.US)
        if (!host.endsWith("cdninstagram.com") &&
            host != "fbcdn.net" && !host.endsWith(".fbcdn.net")
        ) return
        val path = url.substringBefore('?').lowercase(Locale.US)
        if (!listOf(".jpg", ".jpeg", ".png", ".webp").any { path.endsWith(it) }) {
            return
        }
        // Not post photos: profile pics (t51.2885-19), emoji, stickers,
        // static UI assets.
        // fbcdn also serves Facebook posts (t39.30808 / t1.6435 are
        // Facebook type codes, already handled by the Facebook
        // parser); Instagram images there carry t51.* codes.
        if (path.contains("t51.2885-19") || path.contains("/profile") ||
            path.contains("t39.30808") || path.contains("t1.6435-") ||
            path.contains("emoji") || path.contains("sticker") ||
            path.contains("/static/") || host.startsWith("static.")
        ) return
        val media = inferMedia(url, "instagram-post", pageTitle) ?: return
        if (media.kind != "صورة") return
        val id = photoId(url)
        val value = score(url, width, height)
        val existing = best[id]
        if (existing == null || value > existing.first) {
            best[id] = value to media
        }
    }
    // og:image / twitter:image, either attribute order.
    for (pattern in listOf(
        """<meta[^>]+(?:property|name)=["'](?:og:image(?::url|:secure_url)?|twitter:image(?::src)?)["'][^>]+content=["']([^"']+)["']""",
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:image(?::url|:secure_url)?|twitter:image(?::src)?)["']"""
    )) {
        Regex(pattern, RegexOption.IGNORE_CASE).findAll(html)
            .forEach { consider(it.groupValues[1]) }
    }
    // image_versions2 / display_resources candidate objects carry
    // explicit width/height; scan a bounded window after each marker
    // (carousel items repeat the marker once per photo).
    for (markerName in listOf("image_versions2", "display_resources")) {
        var from = 0
        while (true) {
            val marker = scoped.indexOf(markerName, from, ignoreCase = true)
            if (marker < 0) break
            from = marker + markerName.length
            val window = scoped.substring(marker, minOf(scoped.length, marker + 20000))
            Regex("""\{[^{}]*\}""").findAll(window).forEach { entry ->
                val url = Regex(""""(?:url|src)"\s*:\s*"((?:https?:)?(?:\\?/){2}[^"]+)"""")
                    .find(entry.value)?.groupValues?.get(1) ?: return@forEach
                val width = Regex(""""(?:width|config_width)"\s*:\s*(\d+)""")
                    .find(entry.value)?.groupValues?.get(1)?.toIntOrNull()
                val height = Regex(""""(?:height|config_height)"\s*:\s*(\d+)""")
                    .find(entry.value)?.groupValues?.get(1)?.toIntOrNull()
                consider(url, width, height)
            }
        }
    }
    // GraphQL / oEmbed single-image keys.
    for (key in listOf("display_url", "thumbnail_url", "thumbnail_src")) {
        Regex(""""$key"\s*:\s*"((?:https?:)?(?:\\?/){2}[^"]+)"""")
            .findAll(scoped).forEach { consider(it.groupValues[1]) }
    }
    // Any direct cdninstagram image URL left in the markup/scripts.
    Regex("""https?:(?:\\?/){2}(?:[^\s"'<>\\]|\\/|\\u[0-9a-fA-F]{4})+""")
        .findAll(scoped).forEach { consider(it.value.trimEnd(')', ',', ';')) }
    return best.values.map { it.second }
}
