package com.jaafar.prismdownload

/**
 * Integration points for engines that are intentionally NOT bundled in v1.
 * The UI must label these as disabled; it must not pretend that magnet/video
 * extraction works until a real engine is added and tested on a device.
 */
interface TorrentEngine {
    val isAvailable: Boolean
    fun addMagnet(magnetUri: String, saveDirectory: String): Result<String>
    fun addTorrentFile(path: String, saveDirectory: String): Result<String>
}

interface VideoExtractor {
    val isAvailable: Boolean
    suspend fun inspect(url: String): Result<List<VideoFormat>>
    suspend fun download(url: String, formatId: String, audioOnly: Boolean): Result<String>
}

data class VideoFormat(
    val id: String,
    val label: String,
    val container: String,
    val height: Int?,
    val audioOnly: Boolean
)

object DisabledTorrentEngine : TorrentEngine {
    override val isAvailable: Boolean = false
    override fun addMagnet(magnetUri: String, saveDirectory: String): Result<String> =
        Result.failure(UnsupportedOperationException(tr("محرك Torrent غير مفعّل في هذه النسخة")))
    override fun addTorrentFile(path: String, saveDirectory: String): Result<String> =
        Result.failure(UnsupportedOperationException(tr("محرك Torrent غير مفعّل في هذه النسخة")))
}

object DisabledVideoExtractor : VideoExtractor {
    override val isAvailable: Boolean = false
    override suspend fun inspect(url: String): Result<List<VideoFormat>> =
        Result.failure(UnsupportedOperationException(tr("مستخرج الفيديو/MP3 غير مفعّل في هذه النسخة")))
    override suspend fun download(url: String, formatId: String, audioOnly: Boolean): Result<String> =
        Result.failure(UnsupportedOperationException(tr("مستخرج الفيديو/MP3 غير مفعّل في هذه النسخة")))
}

/*
Suggested future dependencies, to evaluate for license/size/device support before adding:
- Torrent: libtorrent4j (native .so per ABI) or another maintained Android BitTorrent library.
  Needs foreground-service integration, DHT/peer exchange settings, file selection, seeding limits.
- Video/MP3: a maintained yt-dlp Android wrapper plus ffmpeg, or NewPipeExtractor for supported sites.
  Needs per-site legal/ToS review, format muxing, subtitles, and large native binaries.
- FTP/FTPS and DASH: add explicit protocol engines; v1 implements HTTP/HTTPS and HLS only.
*/
