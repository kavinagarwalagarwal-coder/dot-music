package com.dotmusic.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

/**
 * Records a call to a file on this phone.
 *
 * Android only lets privileged apps capture both sides of a call, so the recorder asks for the
 * call's own audio first and steps down to the communication stream, then the microphone. On phones
 * that refuse the first two, the microphone is all that is left — and during a call the platform
 * often silences it, so a recording only counts when the file that was written can actually be read
 * back. The media work happens on a worker thread; the call screen only hears the result.
 */
object CallRecorder {
    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())
    private var recorder: MediaRecorder? = null
    private var target: File? = null
    private var cancelled = false

    /** The recorder is preparing, or already writing. */
    @Volatile
    var active = false
        private set

    /** The file holds the call's own audio, not just the microphone. */
    @Volatile
    var twoSided = false
        private set

    /** When the recorder actually began writing, 0 while nothing is recorded. */
    @Volatile
    var startedAt = 0L
        private set

    /** How long the file being written has been running, for the call screen's recording strip. */
    fun elapsedSeconds(): Long {
        val from = startedAt
        if (from <= 0L) return 0L
        return ((System.currentTimeMillis() - from) / 1000L).coerceAtLeast(0L)
    }

    /**
     * Loudness of the audio actually going into the file, 0..1, on the main thread. This is the
     * call's own stream rather than the media output mix — which carries the ringtone but never the
     * voices — so it is what the call screen's equaliser follows.
     */
    @Volatile
    var onLevel: ((Float) -> Unit)? = null

    @Volatile
    private var metering = false

    fun dir(c: Context): File = File(c.filesDir, "recordings").apply { mkdirs() }

    fun list(c: Context): List<File> =
        dir(c).listFiles { f -> f.isFile && f.length() > 0L }?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun title(file: File): String =
        SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(file.lastModified()))

    @Suppress("DEPRECATION")
    private fun make(c: Context): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(c) else MediaRecorder()

    /**
     * Opens a file on a worker thread and reports it once the recorder is actually writing, or null
     * when this phone would not open a source at all.
     */
    fun start(c: Context, done: (File?) -> Unit) {
        if (active) {
            done(target)
            return
        }
        val app = c.applicationContext
        active = true
        startedAt = 0L
        twoSided = false
        cancelled = false
        Thread {
            val file = open(app)
            if (file != null) startMeter()
            main.post {
                if (file == null) active = false
                done(file)
            }
        }.start()
    }

    private fun open(c: Context): File? {
        val file = File(dir(c), "call-" + System.currentTimeMillis() + ".m4a")
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_CALL to true,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to false,
            MediaRecorder.AudioSource.MIC to false
        )
        for ((source, both) in sources) {
            if (cancelled) break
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
            if (ok && !cancelled) {
                synchronized(lock) {
                    recorder = r
                    target = file
                }
                twoSided = both
                startedAt = System.currentTimeMillis()
                return file
            }
            if (ok) runCatching { r.stop() }
            runCatching { r.release() }
            runCatching { file.delete() }
        }
        return null
    }

    /**
     * Reads the recorder's peak amplitude on a worker thread while the file is being written. The
     * peak is the loudness of the source being recorded, so a quiet line stays quiet on screen and
     * the other person's voice moves the record.
     */
    private fun startMeter() {
        if (metering) return
        metering = true
        Thread {
            var peak = 0f
            while (metering) {
                val amp = synchronized(lock) { recorder }?.let { r ->
                    runCatching { r.maxAmplitude }.getOrDefault(0)
                } ?: 0
                val level = sqrt((amp / 32767f).coerceIn(0f, 1f))
                peak = if (level > peak) level else peak * 0.84f
                main.post { if (metering) onLevel?.invoke(peak) }
                runCatching { Thread.sleep(60L) }
            }
        }.start()
    }

    /**
     * Closes the file on a worker thread and reports it, or null when nothing usable was written.
     * A call the platform silenced still leaves a header on disk; that is not a recording, so the
     * file is only kept when Android can read a real duration out of it.
     */
    fun stop(c: Context, done: (File?) -> Unit) {
        cancelled = true
        metering = false
        val (r, file) = synchronized(lock) {
            val held = recorder to target
            recorder = null
            target = null
            held
        }
        active = false
        startedAt = 0L
        twoSided = false
        if (r == null && file == null) {
            done(null)
            return
        }
        Thread {
            if (r != null) {
                runCatching { r.stop() }
                runCatching { r.release() }
            }
            val kept = if (file != null && playable(file)) file else {
                file?.delete()
                null
            }
            main.post { done(kept) }
        }.start()
    }

    /** A file Android can actually play back: it has a real duration, not just a header. */
    private fun playable(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            ms >= 500L
        } catch (t: Throwable) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun delete(c: Context, file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)
}
