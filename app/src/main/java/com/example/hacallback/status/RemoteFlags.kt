package com.example.hacallback.status

import com.example.hacallback.BuildConfig
import com.example.hacallback.debug.DebugLog
import com.google.firebase.remoteconfig.ConfigUpdate
import com.google.firebase.remoteconfig.ConfigUpdateListener
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigException
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings

/**
 * Flags set in Firebase Remote Config, applied to [ServiceStatus]:
 *
 * - `relay_outage` (Boolean): Callback's push relay is having an outage.
 *
 * Fetched on launch and kept up to date while the app runs (real-time
 * updates), so flipping a flag in the Firebase console reaches open apps
 * within seconds. Off without a real Firebase config.
 */
object RemoteFlags {
    const val RELAY_OUTAGE = "relay_outage"

    private var started = false

    fun start(status: ServiceStatus = ServiceStatus.shared) {
        if (!BuildConfig.FIREBASE || started) return
        started = true
        val config = runCatching { FirebaseRemoteConfig.getInstance() }.getOrElse {
            DebugLog.log("config", "remote config unavailable: ${it.message}")
            return
        }
        config.setDefaultsAsync(mapOf(RELAY_OUTAGE to false))
        config.setConfigSettingsAsync(
            FirebaseRemoteConfigSettings.Builder().setMinimumFetchIntervalInSeconds(5 * 60).build(),
        )
        // What was fetched last time, straight away.
        apply(config, status)
        config.fetchAndActivate().addOnCompleteListener { task ->
            task.exception?.let { DebugLog.log("config", "remote config fetch failed: ${it.message}") }
            apply(config, status)
        }
        config.addOnConfigUpdateListener(object : ConfigUpdateListener {
            override fun onUpdate(update: ConfigUpdate) {
                if (RELAY_OUTAGE in update.updatedKeys) {
                    config.activate().addOnCompleteListener { apply(config, status) }
                }
            }

            override fun onError(error: FirebaseRemoteConfigException) {
                DebugLog.log("config", "remote config updates: ${error.message}")
            }
        })
    }

    private fun apply(config: FirebaseRemoteConfig, status: ServiceStatus) {
        val outage = config.getBoolean(RELAY_OUTAGE)
        if (outage != status.relayOutage.value) DebugLog.log("config", "relay outage: ${if (outage) "yes" else "no"}")
        status.setRelayOutage(outage)
    }
}
