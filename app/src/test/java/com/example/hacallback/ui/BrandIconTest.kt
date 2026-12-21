package com.example.hacallback.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first screen's blue house, kept the same as the integration's icon. */
class BrandIconTest {
    private val xml = File("src/main/res/drawable/brand_icon.xml").readText()

    @Test
    fun isHomeAssistantBlue() {
        val colours = Regex("""android:(?:fill|stroke)Color="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("#FF03A9F4"), colours)
    }

    @Test
    fun cutsThePhoneOutOfTheHouse() {
        assertTrue(xml.contains("""android:fillType="evenOdd""""))
    }
}
