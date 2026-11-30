package com.dotmusic.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Listens to what the phone is playing and turns it into movement: the dot grid beats with the
 * ringtone, and on a live call the record's ring and ripples follow the voices coming out of the
 * earpiece.
 *
 * The levels are real where Android lets an app hear the output mix (the recording permission is
 * granted); the FFT is folded into [BANDS] log-spaced bands, so the ring's low dots move with a
 * voice and its high dots with hiss and cymbals. Without the permission, [steady] keeps the screen
 * breathing and the record falls back to its own pulse. Nothing here touches audio unless the call
 * screen asks it to, and every callback is delivered on the main thread.
 */
class RingBeat(
    private val matrix: DotMatrix? = null,
    private val spectrum: ((Float, FloatArray) -> Unit)? = null,
    private val steady: (() -> Unit)? = null
) {
    private val handler = Handler(Looper.getMainLooper())
    private var visualizer: Visualizer? = null
    private var running = false
    private var lastBeat = 0L
    @Volatile private var lastLevel = 0f

    private val fallback = object : Runnable {
        override fun run() {
            if (!running || visualizer != null) return
            matrix?.beat(0.8f)
            steady?.invoke()
            handler.postDelayed(this, 1180L)
        }
    }

    fun start(context: Context) {
        if (running) return
        running = true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVisualizer()
        }
        if (visualizer == null && (matrix != null || steady != null)) handler.postDelayed(fallback, 220L)
    }

    private fun startVisualizer() {
        runCatching {
            val v = Visualizer(0)
            val size = Visualizer.getCaptureSizeRange()[1].coerceAtLeast(128)
            v.captureSize = size
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer?,
                    bytes: ByteArray?,
                    samplingRate: Int
                ) {
                    if (bytes == null || bytes.isEmpty()) return
                    var sum = 0.0
                    for (b in bytes) {
                        val s = (b.toInt() and 0xFF) - 128
                        sum += (s * s).toDouble()
                    }
                    val level = (sqrt(sum / bytes.size) / 128.0).toFloat()
                    handler.post { if (running) onLevel(level) }
                }

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    fft: ByteArray?,
                    samplingRate: Int
                ) {
                    if (fft == null || fft.size < 16) return
                    val sink = spectrum ?: return
                    val levels = FloatArray(BANDS)
                    fold(fft, levels)
                    val loudness = lastLevel
                    handler.post { if (running) sink(loudness, levels) }
                }
            }, Visualizer.getMaxCaptureRate() / 3, true, true)
            v.enabled = true
            if (!v.enabled) {
                runCatching { v.release() }
                visualizer = null
            } else {
                visualizer = v
            }
        }.onFailure { visualizer = null }
    }

    /**
     * Folds the FFT into log-spaced bands, 0..1 each. The buffer is laid out as DC, Nyquist, then
     * real/imaginary pairs for every other frequency point.
     */
    private fun fold(fft: ByteArray, out: FloatArray) {
        val top = fft.size / 2
        if (top < 2) return
        for (b in out.indices) {
            val from = edge(b, top)
            val to = maxOf(from + 1, edge(b + 1, top))
            var peak = 0f
            var k = from
            while (k < to && k <= top) {
                val i = k * 2
                val mag = when {
                    k == 0 -> abs(fft[0].toFloat())
                    k == top -> abs(fft[1].toFloat())
                    i + 1 < fft.size -> hypot(fft[i].toFloat(), fft[i + 1].toFloat())
                    else -> 0f
                } / 128f
                if (mag > peak) peak = mag
                k++
            }
            out[b] = sqrt(peak.coerceIn(0f, 1f))
        }
    }

    private fun edge(band: Int, top: Int): Int {
        if (band <= 0) return 1
        if (band >= BANDS) return top
        return (exp(ln(top.toFloat()) * band / BANDS).roundToInt()).coerceIn(1, top)
    }

    /** A beat is a sharp rise in loudness with enough quiet since the last one. */
    private fun onLevel(level: Float) {
        val now = System.currentTimeMillis()
        if (level > 0.12f && level > lastLevel * 1.5f && now - lastBeat > 180L) {
            lastBeat = now
            matrix?.beat((0.35f + level * 1.6f).coerceIn(0.3f, 1f))
            steady?.invoke()
        }
        lastLevel = level * 0.7f
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        visualizer?.let { v ->
            runCatching { v.enabled = false }
            runCatching { v.release() }
        }
        visualizer = null
        lastLevel = 0f
    }

    private companion object {
        /** One level per dot of the record's equaliser ring. */
        const val BANDS = 48
    }
}
