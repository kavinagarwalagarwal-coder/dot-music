package com.dotmusic.app

import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Answers for the numbers you have blocked on their contact card: those calls are declined before
 * the phone rings, and nothing else is touched.
 */
class DotScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart.orEmpty()
        val key = Store.key(number)
        val blocked = key.isNotEmpty() && Store.blocked(this).contains(key)
        respondToCall(
            callDetails,
            CallResponse.Builder()
                .setDisallowCall(blocked)
                .setRejectCall(blocked)
                .setSilenceCall(blocked)
                .setSkipCallLog(false)
                .setSkipNotification(blocked)
                .build()
        )
    }
}
