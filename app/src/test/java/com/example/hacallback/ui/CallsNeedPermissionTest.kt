package com.example.hacallback.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the Settings tab shows its "!" badge for permissions. */
class CallsNeedPermissionTest {
    private fun allBut(vararg off: CallPermission) = CallPermission.entries.toSet() - off.toSet()

    @Test
    fun noBadgeWhenEverythingIsAllowed() {
        assertFalse(callsNeedPermission(allBut()))
    }

    @Test
    fun badgeWhenNotificationsAreOff() {
        assertTrue(callsNeedPermission(allBut(CallPermission.NOTIFICATIONS)))
    }

    @Test
    fun badgeWhenFullScreenCallsAreOff() {
        assertTrue(callsNeedPermission(allBut(CallPermission.FULL_SCREEN)))
    }

    @Test
    fun badgeWhenTheMicrophoneIsOff() {
        assertTrue(callsNeedPermission(allBut(CallPermission.MICROPHONE)))
    }

    @Test
    fun noBadgeWhenOnlyBatteryIsRestricted() {
        assertFalse(callsNeedPermission(allBut(CallPermission.BATTERY)))
    }

    @Test
    fun badgeWhenNothingIsAllowed() {
        assertTrue(callsNeedPermission(emptySet()))
    }
}
