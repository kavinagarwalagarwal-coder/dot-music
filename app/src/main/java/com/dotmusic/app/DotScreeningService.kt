package com.dotmusic.app

import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Answers for the numbers you have blocked on their contact card: those calls are declined before
 * the phone rings, and nothing else is touched.
 */
class DotScreeningService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        // Screening must never take the phone's own call handling down: if the answer cannot be
        // sent, the call is simply allowed through untouched.
        runCatching {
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
}
