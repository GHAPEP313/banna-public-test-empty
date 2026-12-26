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

    private fun muxInternal(video: File, audio: File, output: File): Boolean {
        if (!video.isFile || video.length() == 0L) return false
        if (!audio.isFile || audio.length() == 0L) return false
        if (video.absolutePath == output.absolutePath ||
            audio.absolutePath == output.absolutePath) return false
        output.parentFile?.mkdirs()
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
                    "merge-fail transcode=" + (if (transcodeAudioToAac) 1 else 0) +
                        " rc=" + session.returnCode +
                        " why=" + why.take(200)
                )
            }
            if (output.exists()) output.delete()
        }
        return false
    }
}
