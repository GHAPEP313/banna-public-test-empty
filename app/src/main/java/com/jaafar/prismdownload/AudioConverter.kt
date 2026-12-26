package com.jaafar.prismdownload

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.nio.ByteBuffer

/**
 * One real audio-conversion choice offered in the download sheet.
 * [id] is stored on the download item; after the source file lands,
 * [AudioConverter] transcodes it with FFmpeg (audio package: LAME for
 * MP3, Vorbis, Opus, plus FFmpeg's native AAC/FLAC/WAV encoders).
 */
data class AudioFormatOption(
    val id: String,
    val label: String,
    val extension: String,
    val codec: String,
    val extraArgs: List<String>
)

object AudioFormats {
    val options: List<AudioFormatOption> = listOf(
        AudioFormatOption("mp3-128", tr("سريع (MP3)"), "mp3", "libmp3lame", listOf("-b:a", "128k")),
        AudioFormatOption("mp3-320", tr("تنزيل MP3 الكلاسيكي"), "mp3", "libmp3lame", listOf("-b:a", "320k")),
        AudioFormatOption("m4a", "M4A (AAC)", "m4a", "aac", listOf("-b:a", "192k")),
        AudioFormatOption("ogg", "OGG (Vorbis)", "ogg", "libvorbis", listOf("-q:a", "5")),
        AudioFormatOption("opus", "OPUS", "opus", "libopus", listOf("-b:a", "128k")),
        AudioFormatOption("flac", tr("FLAC (بدون فقدان)"), "flac", "flac", emptyList()),
        AudioFormatOption("wav", "WAV", "wav", "pcm_s16le", emptyList())
    )

    fun byId(id: String): AudioFormatOption? = options.firstOrNull { it.id == id }
}

object AudioConverter {
    /**
     * Transcodes [input]'s audio track to [format] at [output].
     * Returns true only when FFmpeg reports success and a non-empty
     * output file exists. The input file is left untouched either way;
     * the caller decides whether to delete it.
     */
    fun convert(input: File, output: File, format: AudioFormatOption): Boolean {
        // FFmpeg is native code: linkage/loading failures surface as
        // Errors, not Exceptions. Conversion is post-processing and
        // must return false instead of taking the app down.
        return try {
            convertInternal(input, output, format)
        } catch (_: Throwable) {
            false
        }
    }

    private fun convertInternal(input: File, output: File, format: AudioFormatOption): Boolean {
        if (!input.exists() || input.length() == 0L) return false
        output.parentFile?.mkdirs()
        // Same path (already an .mp3, re-encoding): convert to a temp
        // file first so the input is never deleted under FFmpeg.
        val samePath = input.absolutePath == output.absolutePath
        val target = if (samePath) {
            File(output.parentFile ?: input.parentFile ?: File("."), output.name + ".converting")
        } else {
            output
        }
        if (target.exists()) target.delete()
        val arguments = mutableListOf(
            "-y",
            "-i", input.absolutePath,
            "-vn",
            "-codec:a", format.codec
        )
        arguments.addAll(format.extraArgs)
        arguments.add(target.absolutePath)
        val session = FFmpegKit.executeWithArguments(arguments.toTypedArray())
        var ok = ReturnCode.isSuccess(session.returnCode) &&
            target.exists() && target.length() > 0L
        if (ok && samePath) {
            output.delete()
            ok = target.renameTo(output) && output.length() > 0L
        }
        if (!ok && target.exists()) target.delete()
        return ok
    }
}

/** Pure FFmpeg argument builder for the video+audio mux (unit-tested). */
fun muxVideoAudioArguments(
    video: File,
    audio: File,
    output: File,
    transcodeAudioToAac: Boolean,
    relaxedMp4: Boolean = false
): List<String> {
    val args = mutableListOf(
        "-y",
        "-i", video.absolutePath,
        "-i", audio.absolutePath,
        "-map", "0:v:0",
        "-map", "1:a:0",
        "-c:v", "copy"
    )
    if (transcodeAudioToAac) {
        // WebM/Opus audio cannot stream-copy into MP4 everywhere;
        // keep the video untouched and transcode only the audio.
        args += listOf("-c:a", "aac", "-b:a", "160k")
    } else {
        args += listOf("-c:a", "copy")
    }
    if (relaxedMp4) {
        // Allows VP9/AV1/Opus-in-MP4 and fragmented DASH inputs where
        // +faststart or strict compliance rejects the stream.
        args += listOf("-strict", "-2")
    } else {
        args += listOf("-movflags", "+faststart")
    }
    args += output.absolutePath
    return args
}

internal fun fileMagicHex(file: File, count: Int = 12): String = runCatching {
    val buf = ByteArray(count)
    val n = file.inputStream().use { it.read(buf) }
    if (n <= 0) "-" else buf.take(n).joinToString("") { "%02x".format(it) }
}.getOrDefault("-")

object VideoAudioMuxer {
    /**
     * Mux a video-only file with a separate audio file into [output]
     * (MP4). Tries:
     *  1) FFmpeg full stream copy (-c copy -movflags +faststart)
     *  2) FFmpeg video copy + AAC audio (-movflags +faststart)
     *  3) FFmpeg video copy + AAC audio (-strict -2, no +faststart)
     *  4) Android native MediaExtractor + MediaMuxer (transcoding
     *     non-AAC audio to M4A via AudioConverter first when needed).
     * Inputs are left untouched; a failed/partial output is removed.
     */
    fun muxVideoAudio(video: File, audio: File, output: File): Boolean {
        return try {
            muxInternal(video, audio, output)
        } catch (e: Throwable) {
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "mux-threw " + e.javaClass.simpleName + ": " +
                        (e.message ?: "-").replace(Regex("\\s+"), " ").take(200)
                )
            }
            runCatching { if (output.exists()) output.delete() }
            false
        }
    }

    /**
     * vc84: copy the video track and the audio track into one MP4 with
     * Android's MediaMuxer, samples interleaved by presentation time.
     * Only the codecs MP4 allows are taken; anything else returns false
     * and ffmpeg handles it.
     */
    private fun muxWithPlatformMuxer(
        video: File, audio: File, output: File
    ): Boolean = runCatching {
        val vEx = android.media.MediaExtractor()
        val aEx = android.media.MediaExtractor()
        var muxer: android.media.MediaMuxer? = null
        try {
            vEx.setDataSource(video.absolutePath)
            var vTrack = -1
            for (i in 0 until vEx.trackCount) {
                val f = vEx.getTrackFormat(i)
                val m = f.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                if (m == "video/avc" || m == "video/hevc") { vTrack = i; break }
            }
            if (vTrack < 0) return@runCatching false
            aEx.setDataSource(audio.absolutePath)
            var aTrack = -1
            for (i in 0 until aEx.trackCount) {
                val f = aEx.getTrackFormat(i)
                val m = f.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                if (m == "audio/mp4a-latm") { aTrack = i; break }
            }
            if (aTrack < 0) return@runCatching false
            vEx.selectTrack(vTrack)
            aEx.selectTrack(aTrack)
            val vFmt = vEx.getTrackFormat(vTrack)
            val aFmt = aEx.getTrackFormat(aTrack)
            val mx = android.media.MediaMuxer(
                output.absolutePath,
                android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            )
            muxer = mx
            mx.addTrack(vFmt)
            mx.addTrack(aFmt)
            mx.start()
            val buf = java.nio.ByteBuffer.allocateDirect(1 shl 20)
            val info = android.media.MediaCodec.BufferInfo()
            var vDone = false
            var aDone = false
            while (!vDone || !aDone) {
                val vTime = if (vDone) Long.MAX_VALUE else vEx.sampleTime
                val aTime = if (aDone) Long.MAX_VALUE else aEx.sampleTime
                val fromVideo = vTime <= aTime
                val ex = if (fromVideo) vEx else aEx
                if (ex.sampleTime < 0) {
                    if (fromVideo) vDone = true else aDone = true
                    continue
                }
                info.offset = 0
                info.size = ex.readSampleData(buf, 0)
                if (info.size < 0) {
                    if (fromVideo) vDone = true else aDone = true
                    continue
                }
                info.presentationTimeUs = ex.sampleTime
                info.flags = if (ex.sampleFlags and
                    android.media.MediaExtractor.SAMPLE_FLAG_SYNC != 0
                ) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                mx.writeSampleData(if (fromVideo) 0 else 1, buf, info)
                ex.advance()
            }
            mx.stop()
            mx.release()
            muxer = null
            output.isFile && output.length() > 0L
        } finally {
            runCatching { muxer?.release() }
            runCatching { vEx.release() }
            runCatching { aEx.release() }
        }
    }.getOrDefault(false)

    private fun muxInternal(video: File, audio: File, output: File): Boolean {
        if (!video.isFile || video.length() == 0L) return false
        if (!audio.isFile || audio.length() == 0L) return false
        if (video.absolutePath == output.absolutePath ||
            audio.absolutePath == output.absolutePath) return false
        output.parentFile?.mkdirs()

        runCatching {
            Diagnostics.trace(
                "mux-audio",
                "mux-start vBytes=" + video.length() +
                    " aBytes=" + audio.length() +
                    " vMagic=" + fileMagicHex(video) +
                    " aMagic=" + fileMagicHex(audio)
            )
        }

        // vc87: the extractor-driven muxer is the one that keeps the
        // extractor's own MediaFormat (csd-0 included) and the track
        // indexes addTrack returns. The hand-rolled one wrote samples to
        // track 0/1 by assumption, which silently dropped the audio.
        if (output.exists()) output.delete()
        // vc95: a unique output per mux. A stale file at a fixed name is
        // one of the ways MediaMuxer refuses to start, and an install
        // with hundreds of old rows has plenty of those.
        fun uniqueOut(dir: java.io.File?): java.io.File = File(
            dir ?: video.parentFile ?: File("."),
            "mux-" + System.nanoTime() + "-" + output.name
        )
        var tmp = uniqueOut(output.parentFile)
        var muxed = muxWithAndroidMediaMuxer(video, audio, tmp)
        if (!muxed) {
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "mux fail path=staging out=" + output.name +
                        " exists=" + (if (output.exists()) "yes" else "no") +
                        " vBytes=" + (if (video.isFile) video.length() else -1L) +
                        " aBytes=" + (if (audio.isFile) audio.length() else -1L) +
                        " aExists=" + (if (audio.isFile) "yes" else "no")
                )
            }
            runCatching { if (tmp.exists()) tmp.delete() }
            // vc95: the app cache dir is a second, always-writable home.
            val cacheDir = runCatching { File(System.getProperty("java.io.tmpdir") ?: "") }
                .getOrNull()?.takeIf { it.isDirectory }
            if (cacheDir != null) {
                runCatching { Diagnostics.trace("mux-audio", "mux retry path=cacheDir") }
                tmp = uniqueOut(cacheDir)
                muxed = muxWithAndroidMediaMuxer(video, audio, tmp)
            }
        }
        if (muxed && tmp.isFile && tmp.length() > 0L) {
            runCatching { if (output.exists()) output.delete() }
            val moved = runCatching { tmp.renameTo(output) }.getOrDefault(false) ||
                runCatching { tmp.copyTo(output, overwrite = true); true }
                    .getOrDefault(false)
            runCatching { if (tmp.exists()) tmp.delete() }
            if (moved && output.isFile && output.length() > 0L) {
                runCatching {
                    Diagnostics.trace(
                        "mux-audio", "merge-path=mediamuxer out=" + output.length()
                    )
                }
                return true
            }
        }
        runCatching { if (tmp.exists()) tmp.delete() }
        runCatching { if (output.exists()) output.delete() }
        runCatching { Diagnostics.trace("mux-audio", "merge-path=ffmpeg") }

        val attempts = listOf(
            false to false,
            true to false,
            true to true
        )
        for ((transcode, relaxed) in attempts) {
            if (output.exists()) output.delete()
            val session = runCatching {
                FFmpegKit.executeWithArguments(
                    muxVideoAudioArguments(
                        video, audio, output, transcode, relaxed
                    ).toTypedArray()
                )
            }.getOrElse { err ->
                runCatching {
                    Diagnostics.trace(
                        "mux-audio",
                        "ffmpeg-threw transcode=" + (if (transcode) 1 else 0) +
                            " relaxed=" + (if (relaxed) 1 else 0) +
                            " err=" + err.javaClass.simpleName + ":" +
                            (err.message ?: "-").take(140)
                    )
                }
                null
            }
            val ok = session != null &&
                ReturnCode.isSuccess(session.returnCode) &&
                output.isFile && output.length() > 0L
            if (ok) {
                runCatching {
                    Diagnostics.trace(
                        "mux-audio",
                        "merge-ok via=ffmpeg transcode=" + (if (transcode) 1 else 0) +
                            " relaxed=" + (if (relaxed) 1 else 0) +
                            " out=" + output.length()
                    )
                }
                return true
            }
            if (session != null) {
                runCatching {
                    val why = (session.failStackTrace ?: session.output ?: "")
                        .replace("\n", " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                    Diagnostics.trace(
                        "mux-audio",
                        "merge-fail transcode=" + (if (transcode) 1 else 0) +
                            " relaxed=" + (if (relaxed) 1 else 0) +
                            " rc=" + session.returnCode +
                            " why=" + why.take(220)
                    )
                }
            }
            if (output.exists()) output.delete()
        }

        // Fallback: Android native MediaExtractor + MediaMuxer (API 26+).
        // Works even when FFmpegKit rejects a container/codec combination.
        return muxWithAndroidMediaMuxer(video, audio, output)
    }

    private fun muxWithAndroidMediaMuxer(
        video: File,
        audio: File,
        output: File
    ): Boolean {
        val m4aTemp = File(
            output.parentFile ?: video.parentFile ?: File("."),
            output.name + ".aac.m4a"
        )
        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            if (output.exists()) output.delete()
            videoExtractor = MediaExtractor().apply { setDataSource(video.absolutePath) }
            val vTrackIndex = (0 until videoExtractor.trackCount).firstOrNull { idx ->
                videoExtractor.getTrackFormat(idx)
                    .getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: -1
            if (vTrackIndex < 0) {
                Diagnostics.trace("mux-audio", "mediamuxer-fail reason=no-video-track")
                return false
            }
            val vFormat = videoExtractor.getTrackFormat(vTrackIndex)
            val vMime = vFormat.getString(MediaFormat.KEY_MIME).orEmpty()

            var activeAudioFile = audio
            audioExtractor = MediaExtractor().apply { setDataSource(activeAudioFile.absolutePath) }
            var aTrackIndex = (0 until audioExtractor.trackCount).firstOrNull { idx ->
                audioExtractor.getTrackFormat(idx)
                    .getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: -1
            if (aTrackIndex < 0) {
                Diagnostics.trace("mux-audio", "mediamuxer-fail reason=no-audio-track")
                return false
            }
            var aFormat = audioExtractor.getTrackFormat(aTrackIndex)
            var aMime = aFormat.getString(MediaFormat.KEY_MIME).orEmpty()

            // vc87: the track facts decide a mux failure, so they are
            // written down before the muxer is opened.
            fun csd0(fmt: android.media.MediaFormat): String =
                if (fmt.containsKey("csd-0")) "yes" else "no"
            Diagnostics.trace(
                "mux-audio",
                "mux-track kind=video mime=" + vMime +
                    " csd0=" + csd0(vFormat) +
                    " tracks=" + videoExtractor.trackCount
            )
            Diagnostics.trace(
                "mux-audio",
                "mux-track kind=audio mime=" + aMime +
                    " csd0=" + csd0(aFormat) +
                    " tracks=" + audioExtractor.trackCount
            )

            // MP4 MediaMuxer accepts AAC (audio/mp4a-latm). If the audio is
            // Opus/Vorbis/WebM, transcode only the audio track to M4A first.
            val mp4CompatibleAudio = aMime.equals("audio/mp4a-latm", ignoreCase = true) ||
                aMime.equals("audio/mpeg", ignoreCase = true)
            if (!mp4CompatibleAudio) {
                val m4aOpt = AudioFormats.byId("m4a")
                if (m4aOpt != null && AudioConverter.convert(audio, m4aTemp, m4aOpt)) {
                    audioExtractor.release()
                    activeAudioFile = m4aTemp
                    audioExtractor = MediaExtractor().apply {
                        setDataSource(activeAudioFile.absolutePath)
                    }
                    aTrackIndex = (0 until audioExtractor.trackCount).firstOrNull { idx ->
                        audioExtractor.getTrackFormat(idx)
                            .getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                    } ?: -1
                    if (aTrackIndex < 0) return false
                    aFormat = audioExtractor.getTrackFormat(aTrackIndex)
                    aMime = aFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                }
            }

            videoExtractor.selectTrack(vTrackIndex)
            audioExtractor.selectTrack(aTrackIndex)
            val muxVTrackHolder = intArrayOf(-1)
            val muxATrackHolder = intArrayOf(-1)
            var mkvOutput = false

            val outFmt = if (output.name.endsWith(".webm", ignoreCase = true)) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            // vc87: MP4 refuses some codec pairs; MKV takes more of
            // them. The container is retried before the mux is given up.
            fun openMuxer(fmt: Int): MediaMuxer {
                val m = MediaMuxer(output.absolutePath, fmt)
                muxVTrackHolder[0] = m.addTrack(vFormat)
                muxATrackHolder[0] = m.addTrack(aFormat)
                m.start()
                return m
            }
            muxer = try {
                openMuxer(outFmt)
            } catch (e: Throwable) {
                runCatching {
                    Diagnostics.trace(
                        "mux-audio",
                        "mediamuxer-fallback reason=" + e.javaClass.simpleName +
                            ":" + (e.message ?: "-").take(90)
                    )
                }
                runCatching { if (output.exists()) output.delete() }
                mkvOutput = true
                openMuxer(MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM)
            }
            val muxVTrack = muxVTrackHolder[0]
            val muxATrack = muxATrackHolder[0]
            muxerStarted = true

            val buffer = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()

            fun copyTrack(extractor: MediaExtractor, muxTrack: Int) {
                while (true) {
                    buffer.clear()
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    info.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxTrack, buffer, info)
                    extractor.advance()
                }
            }

            copyTrack(videoExtractor, muxVTrack)
            copyTrack(audioExtractor, muxATrack)
            muxer.stop()
            muxerStarted = false

            val ok = output.isFile && output.length() > 0L
            Diagnostics.trace(
                "mux-audio",
                "mediamuxer-done ok=" + (if (ok) 1 else 0) +
                    " out=" + (if (output.isFile) output.length() else 0L) +
                    " vMime=" + vMime + " aMime=" + aMime
            )
            ok
        } catch (e: Throwable) {
            runCatching {
                Diagnostics.trace(
                    "mux-audio",
                    "mediamuxer-threw " + e.javaClass.simpleName + ": " +
                        (e.message ?: "-").replace(Regex("\\s+"), " ").take(180)
                )
            }
            runCatching { if (output.exists()) output.delete() }
            false
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor?.release() }
            runCatching { audioExtractor?.release() }
            runCatching { if (m4aTemp.exists()) m4aTemp.delete() }
        }
    }
}
