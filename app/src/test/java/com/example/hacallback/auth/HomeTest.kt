package com.example.hacallback.auth

import com.example.hacallback.call.CallDisplay
import com.example.hacallback.call.CallInfo
import com.example.hacallback.call.fromJson
import com.example.hacallback.call.toJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Several homes: what's saved about each, and how calls from them are named. */
class HomeTest {
    private val session = HaSession("https://home.example.com", "https://home.example.com/", "a", "r", 1L)

    @Test
    fun homeIsSavedAndRead() {
        val home = Home(
            id = "local", session = session, homeId = "instance", name = "Sunny Villa",
            deviceName = "Pixel", entityId = "assist_satellite.pixel", userName = "Alex",
        )
        assertEquals(home, Home.fromJson(JSONObject(home.toJson().toString())))
    }

    @Test
    fun aNewHomeHasOnlyWhatSigningInGives() {
        val home = Home.fromJson(JSONObject(Home("local", session, deviceName = "Pixel").toJson().toString()))
        assertNull(home.homeId)
        assertNull(home.entityId)
        // Named after its address until Home Assistant says its name.
        assertEquals("home.example.com", home.title)
    }

    @Test
    fun callNames() {
        assertEquals("Sunny Villa · Question", CallDisplay.name("Sunny Villa", "Question"))
        assertEquals("Sunny Villa", CallDisplay.name("Sunny Villa", null))
        assertEquals("Sunny Villa", CallDisplay.name("Sunny Villa", ""))
    }

    @Test
    fun callInfoKeepsHomeAndSubject() {
        val message = JSONObject().put("type", "call_info").put("trigger", "callback.announce")
            .put("home", "Sunny Villa").put("subject", "Laundry")
        val info = CallInfo.fromJson(message)!!
        assertEquals("Sunny Villa", info.home)
        assertEquals("Laundry", info.subject)
        assertEquals(info, CallInfo.fromJson(info.toJson()))
    }
}
