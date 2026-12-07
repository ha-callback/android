package com.example.hacallback

import android.app.Application
import com.example.hacallback.auth.TokenStore
import com.example.hacallback.call.CallManager
import com.example.hacallback.call.Notifications

class CallbackApp : Application() {
    override fun onCreate() {
        super.onCreate()
        TokenStore.init(this)
        Notifications.createChannels(this)
        CallManager.init(this)
    }
}
