package com.dotmusic.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri

class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            MissedCalls.ACTION_CLEAR -> MissedCalls.clear(context)
            // Put the reminder off: the notification goes, and fifteen minutes later it comes back.
            MissedCalls.ACTION_SNOOZE -> {
                MissedCalls.opened(context)
                val remind = Intent(context, MissedCallReceiver::class.java)
                    .setAction(MissedCalls.ACTION_REMIND)
                val pending = PendingIntent.getBroadcast(
                    context, 6, remind,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val alarms = context.getSystemService(AlarmManager::class.java)
                runCatching {
                    alarms?.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + 15 * 60_000L,
                        pending
                    )
                }.onFailure {
                    alarms?.set(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + 15 * 60_000L,
                        pending
                    )
                }
            }
            MissedCalls.ACTION_REMIND -> MissedCalls.start(context)
            MissedCalls.ACTION_CALL_BACK -> {
                val number = intent.getStringExtra(MissedCalls.EXTRA_NUMBER) ?: return
                try {
                    val callIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
                    callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(callIntent)
                } catch (_: Exception) {}
                MissedCalls.clear(context)
            }
            MissedCalls.ACTION_MESSAGE -> {
                val number = intent.getStringExtra(MissedCalls.EXTRA_NUMBER) ?: return
                try {
                    val messageIntent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
                    messageIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(messageIntent)
                } catch (_: Exception) {}
                // Texting does not return the call, so only the notification goes, not the count.
                MissedCalls.opened(context)
            }
        }
    }
}
