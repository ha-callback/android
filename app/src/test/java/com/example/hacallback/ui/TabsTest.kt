package com.example.hacallback.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TabsTest {
    @Test
    fun theThirdTabIsSettings() {
        assertEquals(listOf("Call", "Calls", "Settings"), Tab.entries.map { it.title })
    }
}
