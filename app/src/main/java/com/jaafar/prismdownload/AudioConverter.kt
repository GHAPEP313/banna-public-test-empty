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
