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
 *
 * Every alarm keeps its own request code, so several can wait at once, and the waiting ones are
 * remembered on the phone so settings can show and cancel them instead of leaving them hidden.
 */
object FakeAlarm {
    const val ACTION_RING = "com.dotmusic.app.PRACTICE_RING"
    const val EXTRA_CALLER = "caller"
    const val EXTRA_REMINDER = "reminder"

    private const val CHANNEL = "dot_practice"
    private const val NOTIF_ID = 913
    private const val REQ_SCREEN = 22
    private const val PLANS = "plans"
    private const val SEP = '\u0001'

    /** One practice call waiting to ring. */
    data class Plan(val caller: String, val reminder: String, val at: Long)

    private fun prefs(context: Context) =
        context.getSharedPreferences("dot_practice_times", Context.MODE_PRIVATE)

    /** One request code per minute, so two practice calls never replace each other. */
    private fun code(at: Long) = ((at / 60_000L) % Int.MAX_VALUE).toInt()

    private fun pendingIntent(context: Context, caller: String, reminder: String, at: Long): PendingIntent {
        val ring = Intent(context, FakeCallAlarmReceiver::class.java).apply {
            action = ACTION_RING
            putExtra(EXTRA_CALLER, caller)
            putExtra(EXTRA_REMINDER, reminder)
        }
        return PendingIntent.getBroadcast(
            context, code(at), ring,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun schedule(context: Context, caller: String, reminder: String, at: Long) {
        val pending = pendingIntent(context, caller, reminder, at)
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        // Exact if the phone allows it, which alarm apps usually do; otherwise a little late is fine.
        runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }
            .onFailure { alarms.set(AlarmManager.RTC_WAKEUP, at, pending) }
        remember(context, Plan(caller, reminder, at))
    }

    /** The practice calls still ahead, soonest first. */
    fun pending(context: Context): List<Plan> {
        val now = System.currentTimeMillis()
        return plans(context).filter { it.at > now }.sortedBy { it.at }
    }

    /**
     * Cancels one waiting practice call by the minute it was set for. Only a call still ahead can
     * be cancelled, so no notification is showing and none needs to be taken down.
     */
    fun cancel(context: Context, at: Long) {
        val plan = plans(context).firstOrNull { it.at == at } ?: return
        context.getSystemService(AlarmManager::class.java)
            ?.cancel(pendingIntent(context, plan.caller, plan.reminder, at))
        write(context, plans(context).filter { it.at != at })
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
        runCatching { context.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification) }
        // When Dot is already in front the alarm can reach the screen directly; the shared intent
        // and single-top keep both paths on one call screen.
        runCatching { context.startActivity(screen) }
    }

    fun dismiss(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
    }

    /** Adds a waiting call to the list the phone remembers, replacing one set for the same minute. */
    private fun remember(context: Context, plan: Plan) {
        write(context, plans(context).filter { it.at != plan.at } + plan)
    }

    private fun plans(context: Context): List<Plan> {
        val raw = prefs(context).getString(PLANS, "").orEmpty()
        return raw.split('\n').filter { it.isNotBlank() }.mapNotNull { line ->
            val parts = line.split(SEP)
            if (parts.size != 3) return@mapNotNull null
            val at = parts[2].toLongOrNull() ?: return@mapNotNull null
            Plan(parts[0], parts[1], at)
        }
    }

    /** Drops the calls that have already rung, so the list never grows without bound. */
    private fun write(context: Context, plans: List<Plan>) {
        val now = System.currentTimeMillis()
        val kept = plans.filter { it.at > now - 60_000L }.sortedBy { it.at }
        val text = kept.joinToString("\n") {
            val caller = it.caller.replace('\n', ' ')
            val reminder = it.reminder.replace('\n', ' ')
            "$caller$SEP$reminder$SEP${it.at}"
        }
        prefs(context).edit().putString(PLANS, text).apply()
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
        // A refused channel is a quiet notification, not a practice call that never rings.
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }
}
