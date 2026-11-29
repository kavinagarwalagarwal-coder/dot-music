package com.dotmusic.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper

/**
 * Moves the dot grid with the ringtone while a call is coming in.
 *
 * Where Android lets an app listen to the output mix (the recording permission is granted), the
 * grid pulses on the actual beats it hears. Without it, it falls back to a steady ring rhythm so the
 * screen still breathes with the ring. Nothing here touches audio unless the screen is ringing.
 */
class RingBeat(private val matrix: DotMatrix) {
    private val handler = Handler(Looper.getMainLooper())
    private var visualizer: Visualizer? = null
    private var waveform: ByteArray? = null
    private var running = false
    private var lastBeat = 0L
    private var lastLevel = 0f

    private val fallback = object : Runnable {
        override fun run() {
            if (!running || visualizer != null) return
            matrix.beat(0.8f)
            handler.postDelayed(this, 1180L)
        }
    }

    fun start(context: Context) {
        if (running) return
        running = true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVisualizer()
        }
        if (visualizer == null) handler.postDelayed(fallback, 220L)
    }

    private fun startVisualizer() {
        runCatching {
            val v = Visualizer(0)
            val size = Visualizer.getCaptureSizeRange()[1].coerceAtLeast(128)
            v.captureSize = size
            waveform = ByteArray(size)
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(
                    visualizer: Visualizer?,
                    bytes: ByteArray?,
                    samplingRate: Int
                ) {
                    if (bytes == null) return
                    var sum = 0.0
                    for (b in bytes) {
                        val s = (b.toInt() and 0xFF) - 128
                        sum += (s * s).toDouble()
                    }
                    val rms = (Math.sqrt(sum / bytes.size) / 128.0).toFloat()
                    onLevel(rms)
                }

                override fun onFftDataCapture(
                    visualizer: Visualizer?,
                    bytes: ByteArray?,
                    samplingRate: Int
                ) = Unit
            }, Visualizer.getMaxCaptureRate() / 3, true, false)
            v.enabled = true
            if (!v.enabled) {
                runCatching { v.release() }
                visualizer = null
            } else {
                visualizer = v
            }
        }.onFailure { visualizer = null }
    }

    /** A beat is a sharp rise in loudness with enough quiet since the last one. */
    private fun onLevel(level: Float) {
        val now = System.currentTimeMillis()
        if (level > 0.18f && level > lastLevel * 1.55f && now - lastBeat > 200L) {
            lastBeat = now
            matrix.beat((0.35f + level * 1.5f).coerceIn(0.35f, 1f))
        }
        lastLevel = level * 0.72f
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        visualizer?.let { v ->
            runCatching { v.enabled = false }
            runCatching { v.release() }
        }
        visualizer = null
        waveform = null
        lastLevel = 0f
    }
}
