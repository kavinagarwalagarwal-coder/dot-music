package com.dotmusic.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telecom.Call

/**
 * Keeps a call recording alive while the screen is off.
 *
 * Android only lets an app use the microphone in the background when a foreground service is doing
 * the listening — and a call is held to the ear with the screen dark, so the file has to be written
 * from here rather than from the call screen. The service owns the recording: it starts it, keeps a
 * notification with a stop button, and closes the file when the call ends. The call screen and the
 * in-call service only start and stop it.
 */
class CallRecorderService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    /**
     * The recording belongs to a call, so this asks every couple of seconds whether one is still
     * there. If the call screen is gone and telecom has let go of the call, the microphone is closed
     * and the file saved instead of listening to an empty line.
     */
    private var missing = 0
    private val watchdog = object : Runnable {
        override fun run() {
            if (!CallRecorder.active) return
            missing = if (liveCall()) 0 else missing + 1
            // Two misses in a row: telecom rebinding the call gives one, a finished call gives both.
            if (missing >= MISSES_BEFORE_STOP) {
                stopRecording()
                return
            }
            handler.postDelayed(this, WATCHDOG_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.call_recordings),
                NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopRecording()
            else -> startRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (!foreground(getString(R.string.recording_started))) return
        if (CallRecorder.active) {
            updateNote(if (CallRecorder.twoSided) getString(R.string.recording_both_sides) else getString(R.string.recording_mic_only))
            watch()
            return
        }
        CallRecorder.start(this) { file ->
            if (file == null) {
                broadcast(running = false, saved = false, both = false)
                close()
            } else {
                updateNote(if (CallRecorder.twoSided) getString(R.string.recording_both_sides) else getString(R.string.recording_mic_only))
                broadcast(running = true, saved = false, both = CallRecorder.twoSided)
                watch()
            }
        }
    }

    private fun stopRecording() {
        if (!CallRecorder.active) {
            close()
            return
        }
        CallRecorder.stop(this) { file ->
            broadcast(running = false, saved = file != null, both = false)
            close()
        }
    }

    private fun foreground(text: CharSequence): Boolean {
        val note = notification(text)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, note)
            }
        }.onFailure { close() }.isSuccess
    }

    private fun updateNote(text: CharSequence) {
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.notify(NOTIFICATION_ID, notification(text)) }
    }

    private fun notification(text: CharSequence): Notification {
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, CallRecorderService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 2, DotCallActivity.intent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.call_recordings))
            .setContentText(text)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.stop_recording), stop).build())
            .build()
    }

    /** (Re)starts the no-call check, giving a fresh recording a moment to get going. */
    private fun watch() {
        handler.removeCallbacks(watchdog)
        missing = 0
        handler.postDelayed(watchdog, WATCHDOG_MS)
    }

    /** A call telecom still knows about, held by the in-call service we own. */
    private fun liveCall(): Boolean {
        val call = DotInCallService.currentCall ?: return false
        if (DotInCallService.service == null) return false
        return call.state != Call.STATE_DISCONNECTED && call.state != Call.STATE_DISCONNECTING
    }

    private fun close() {
        handler.removeCallbacks(watchdog)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun broadcast(running: Boolean, saved: Boolean, both: Boolean) {
        sendBroadcast(
            Intent(ACTION_STATE).setPackage(packageName)
                .putExtra(EXTRA_RUNNING, running)
                .putExtra(EXTRA_SAVED, saved)
                .putExtra(EXTRA_TWO_SIDED, both)
        )
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchdog)
        if (CallRecorder.active) {
            CallRecorder.stop(this) { file -> broadcast(running = false, saved = file != null, both = false) }
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STATE = "com.dotmusic.app.RECORDING_STATE"
        const val EXTRA_RUNNING = "running"
        const val EXTRA_SAVED = "saved"
        const val EXTRA_TWO_SIDED = "two_sided"

        private const val ACTION_START = "com.dotmusic.app.START_RECORDING"
        private const val ACTION_STOP = "com.dotmusic.app.STOP_RECORDING"
        private const val CHANNEL_ID = "dot_recording"
        private const val NOTIFICATION_ID = 411

        /** How often a running recording asks whether its call is still there. */
        private const val WATCHDOG_MS = 2000L

        /** Consecutive checks without a live call before the microphone is let go. */
        private const val MISSES_BEFORE_STOP = 2

        /** Starts the recording service. The call screen checks the microphone permission first. */
        fun start(c: Context) {
            runCatching {
                c.startForegroundService(Intent(c, CallRecorderService::class.java).setAction(ACTION_START))
            }
        }

        /** Asks the running service to close and save the file. */
        fun stop(c: Context) {
            runCatching {
                c.startService(Intent(c, CallRecorderService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}
