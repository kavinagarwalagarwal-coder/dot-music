package com.dotmusic.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The alarm the planner set has gone off, so the practice call is due. */
class FakeCallAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FakeAlarm.ACTION_RING) return
        val caller = intent.getStringExtra(FakeAlarm.EXTRA_CALLER).orEmpty()
        val reminder = intent.getStringExtra(FakeAlarm.EXTRA_REMINDER).orEmpty()
        FakeAlarm.ring(
            context,
            caller.ifBlank { context.getString(R.string.fake_default_caller) },
            reminder
        )
    }
}
