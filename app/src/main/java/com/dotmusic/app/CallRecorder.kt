package com.dotmusic.app

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records the call to a file on this phone.
 *
 * Android only lets privileged apps capture both sides of a call, so the recorder asks for the
 * call's own audio first and steps down to the communication stream, then the microphone. On phones
 * that refuse the first two, the recording holds what the microphone can hear — your side — until
 * the platform allows more. Files live in the app's own storage and never leave the phone unless you
 * send them.
 */
object CallRecorder {
    private var recorder: MediaRecorder? = null
    private var target: File? = null

    val active: Boolean get() = recorder != null

    fun dir(c: Context): File = File(c.filesDir, "recordings").apply { mkdirs() }

    fun list(c: Context): List<File> =
        dir(c).listFiles { f -> f.isFile && f.length() > 0L }?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun title(file: File): String =
        SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(file.lastModified()))

    @Suppress("DEPRECATION")
    private fun make(c: Context): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(c) else MediaRecorder()

    fun start(c: Context): Boolean {
        if (recorder != null) return false
        val file = File(dir(c), "call-" + System.currentTimeMillis() + ".m4a")
        val audio = arrayOf(
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in audio) {
            val r = make(c)
            val ok = runCatching {
                r.setAudioSource(source)
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioChannels(1)
                r.setAudioSamplingRate(44100)
                r.setAudioEncodingBitRate(96000)
                r.setOutputFile(file.absolutePath)
                r.prepare()
                r.start()
            }.isSuccess
            if (ok) {
                recorder = r
                target = file
                return true
            }
            runCatching { r.release() }
            runCatching { file.delete() }
        }
        return false
    }

    /** Stops the recording and returns the file, or null when nothing usable was written. */
    fun stop(c: Context): File? {
        val r = recorder ?: return null
        recorder = null
        runCatching { r.stop() }
        runCatching { r.release() }
        val file = target
        target = null
        if (file == null || !file.exists() || file.length() == 0L) {
            file?.delete()
            return null
        }
        return file
    }

    fun delete(c: Context, file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)
}
