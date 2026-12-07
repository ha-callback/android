package com.example.hacallback.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Decline / hang-up buttons in the call notifications. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DECLINE -> CallManager.decline()
            ACTION_HANG_UP -> CallManager.hangUp()
        }
    }

    companion object {
        const val ACTION_DECLINE = "com.example.hacallback.DECLINE"
        const val ACTION_HANG_UP = "com.example.hacallback.HANG_UP"
    }
}
