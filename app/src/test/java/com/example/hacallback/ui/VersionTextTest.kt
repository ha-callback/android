package com.example.hacallback.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The version line at the bottom of the Settings tab. */
class VersionTextTest {
    @Test
    fun showsVersionAndBuild() {
        assertEquals("Version 1.1.1 (build 104)", versionText("1.1.1", 104))
    }
}
