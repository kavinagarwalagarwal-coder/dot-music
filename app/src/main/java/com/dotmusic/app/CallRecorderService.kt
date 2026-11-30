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
import android.os.IBinder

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
            return
        }
        CallRecorder.start(this) { file ->
            if (file == null) {
                broadcast(running = false, saved = false, both = false)
                close()
            } else {
                updateNote(if (CallRecorder.twoSided) getString(R.string.recording_both_sides) else getString(R.string.recording_mic_only))
                broadcast(running = true, saved = false, both = CallRecorder.twoSided)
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

    private fun close() {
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
