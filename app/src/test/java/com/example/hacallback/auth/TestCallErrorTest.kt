package com.example.hacallback.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What "Ring me in 30 seconds" says when Home Assistant refuses. */
class TestCallErrorTest {
    @Test
    fun unknownPhoneSaysToReopenTheApp() {
        val error = HaClient.testCallError(HttpException(404, "Unknown device"))
        assertTrue(error.message, error.message!!.startsWith("this phone isn't registered"))
    }

    @Test
    fun missingEndpointSaysToUpdateTheIntegration() {
        val error = HaClient.testCallError(HttpException(404, "Not Found"))
        assertTrue(error.message, error.message!!.contains("1.1.0 or newer"))
    }

    @Test
    fun methodNotAllowedAlsoSaysToUpdate() {
        val error = HaClient.testCallError(HttpException(405, "Method Not Allowed"))
        assertEquals(405, error.status)
        assertTrue(error.message, error.message!!.contains("1.1.0 or newer"))
    }

    @Test
    fun otherErrorsPassThrough() {
        val refusal = HttpException(403, "Not your device")
        assertSame(refusal, HaClient.testCallError(refusal))
    }
}
