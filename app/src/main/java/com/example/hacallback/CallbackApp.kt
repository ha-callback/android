package com.example.hacallback

import android.app.Application
import com.example.hacallback.auth.HaClient
import com.example.hacallback.auth.HomeStore
import com.example.hacallback.call.CallManager
import com.example.hacallback.call.Notifications
import com.example.hacallback.debug.DebugLog
import com.example.hacallback.status.RemoteFlags

class CallbackApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DebugLog.init(this)
        HomeStore.init(this) { HaClient.defaultDeviceName(this) }
        Notifications.createChannels(this)
        CallManager.init(this)
        // relay_outage from Firebase Remote Config.
        RemoteFlags.start()
    }
}
