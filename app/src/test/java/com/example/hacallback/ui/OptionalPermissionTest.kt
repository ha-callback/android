package com.example.hacallback.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Battery is the one permission marked Optional in Settings. */
class OptionalPermissionTest {
    @Test
    fun onlyBatteryIsOptional() {
        assertEquals(listOf(CallPermission.BATTERY), CallPermission.entries.filter { !it.neededForCalls })
    }
}
