package com.example.hacallback.call

import android.os.Build

/**
 * Whether the Phone app will list calls with Home Assistant. Android can't
 * tell us, so this goes by what's known: self-managed call logging needs
 * Android 11, and Samsung's Phone app only lists other apps' calls from
 * One UI 9 (Android 17); before that it marks them "not okay to log".
 */
object CallLogSupport {
    private const val ANDROID_17 = 37

    fun supported(
        sdk: Int = Build.VERSION.SDK_INT,
        manufacturer: String = Build.MANUFACTURER,
    ): Boolean = when {
        sdk < Build.VERSION_CODES.R -> false
        manufacturer.equals("samsung", ignoreCase = true) -> sdk >= ANDROID_17
        else -> true
    }
}
