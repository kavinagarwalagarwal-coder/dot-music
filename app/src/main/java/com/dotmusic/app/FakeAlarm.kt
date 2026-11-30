package com.dotmusic.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * The scheduled practice call: one exact alarm, then a call notification with a full-screen intent,
 * which is the way a dialer is allowed to raise a call screen from the background.
 */
object FakeAlarm {
    const val ACTION_RING = "com.dotmusic.app.PRACTICE_RING"
    const val EXTRA_CALLER = "caller"
    const val EXTRA_REMINDER = "reminder"

    private const val CHANNEL = "dot_practice"
    private const val NOTIF_ID = 913
    private const val REQ_ALARM = 21
    private const val REQ_SCREEN = 22

    fun schedule(context: Context, caller: String, reminder: String, at: Long) {
        val ring = Intent(context, FakeCallAlarmReceiver::class.java).apply {
            action = ACTION_RING
            putExtra(EXTRA_CALLER, caller)
            putExtra(EXTRA_REMINDER, reminder)
        }
        val pending = PendingIntent.getBroadcast(
            context, REQ_ALARM, ring,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        // Exact if the phone allows it, which alarm apps usually do; otherwise a little late is fine.
        runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }
            .onFailure { alarms.set(AlarmManager.RTC_WAKEUP, at, pending) }
    }

    /** Brings the call screen up now, with the reminder attached. */
    fun ring(context: Context, caller: String, reminder: String) {
        ensureChannel(context)
        val screen = FakeCallActivity.intent(context, caller, 0L, reminder)
        val pending = PendingIntent.getActivity(
            context, REQ_SCREEN, screen,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // A saved number rings under the contact's name, the way a real call would.
        val displayName = runCatching { Contacts.nameFor(context, caller) }.getOrNull()?.takeIf { it.isNotBlank() } ?: caller
        val notification = Notification.Builder(context, CHANNEL).apply {
            setSmallIcon(R.drawable.ic_launcher_foreground)
            setContentTitle(context.getString(R.string.fake_incoming, displayName))
            setContentText(
                if (reminder.isBlank()) context.getString(R.string.simulated_call) else reminder
            )
            setCategory(Notification.CATEGORY_CALL)
            setPriority(Notification.PRIORITY_MAX)
            setOngoing(true)
            setAutoCancel(true)
            setContentIntent(pending)
            setFullScreenIntent(pending, true)
        }.build()
        context.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification)
        // When Dot is already in front the alarm can reach the screen directly; the shared intent
        // and single-top keep both paths on one call screen.
        runCatching { context.startActivity(screen) }
    }

    fun dismiss(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.practice_channel),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.practice_channel_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            // The call screen rings with the phone's own ringtone, so the notification stays quiet.
            setSound(null, null)
            enableVibration(false)
        }
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }
}
