package com.jaafar.prismdownload

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File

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

/** Pure FFmpeg argument builder for the YouTube mux (unit-tested). */
fun muxVideoAudioArguments(
    video: File,
    audio: File,
    output: File,
    transcodeAudioToAac: Boolean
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
    args += listOf("-movflags", "+faststart", output.absolutePath)
    return args
}

object VideoAudioMuxer {
    /**
     * Mux a video-only file with a separate audio file into [output]
     * (MP4). First tries full stream copy
     * (-map 0:v:0 -map 1:a:0 -c copy); if that fails (Opus/WebM
     * audio, VP9-in-MP4 quirks) retries with video copy + AAC audio.
     * Inputs are left untouched; a failed/partial output is removed.
     */
    fun muxVideoAudio(video: File, audio: File, output: File): Boolean {
        return try {
            muxInternal(video, audio, output)
        } catch (e: Throwable) {
            // vc82: a 73 ms failure with no line in the log is useless.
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
     * Android's own MediaMuxer, samples interleaved by presentation
     * time. Only the codecs MP4 allows are taken; anything else returns
     * false and ffmpeg handles it.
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
            // A local non-null reference: a captured var cannot be
            // smart-cast, and the finally block captures it.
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
        // vc84: the platform muxer copies the two tracks with no ffmpeg
        // in the middle; it is the first attempt, ffmpeg is the fallback.
        if (output.exists()) output.delete()
        if (muxWithPlatformMuxer(video, audio, output)) {
            Diagnostics.trace("mux-audio", "merge-path=mediamuxer out=" + output.length())
            return true
        }
        runCatching { if (output.exists()) output.delete() }
        Diagnostics.trace("mux-audio", "merge-path=ffmpeg")
        for (transcode in listOf(false, true)) {
            if (output.exists()) output.delete()
            val session = FFmpegKit.executeWithArguments(
                muxVideoAudioArguments(
                    video, audio, output, transcode
                ).toTypedArray()
            )
            val ok = ReturnCode.isSuccess(session.returnCode) &&
                output.isFile && output.length() > 0L
            if (ok) return true
            // vc82: one line with ffmpeg's own reason, so a failed merge
            // names itself instead of only reporting ok=0.
            runCatching {
                val why = (session.failStackTrace ?: session.output ?: "")
                    .replace("\n", " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                Diagnostics.trace(
                    "mux-audio",
                    "merge-fail transcode=" + (if (transcode) 1 else 0) +
                        " rc=" + session.returnCode +
                        " why=" + why.take(200)
                )
            }
            if (output.exists()) output.delete()
        }
        return false
    }
}
