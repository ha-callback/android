package com.example.hacallback.auth

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class FindServerTest {
    private val candidates = listOf("https://ha.local", "http://ha.local")

    /** A check that throws the given error for an address, or succeeds when there's none. */
    private fun check(vararg errors: Pair<String, Exception>): suspend (String) -> Unit {
        val map = errors.toMap()
        return { url -> map[url]?.let { throw it } }
    }

    @Test
    fun returnsTheFirstThatAnswers() = runBlocking {
        assertEquals("https://ha.local", ServerAddress.find(candidates, check()))
    }

    @Test
    fun movesOnWhenUnreachable() = runBlocking {
        val found = ServerAddress.find(candidates, check("https://ha.local" to IOException("refused")))
        assertEquals("http://ha.local", found)
    }

    @Test
    fun stopsAtAnHttpError() = runBlocking {
        val notInstalled = HttpException(404, "not installed")
        try {
            ServerAddress.find(candidates, check("https://ha.local" to notInstalled))
            fail("expected an error")
        } catch (e: HttpException) {
            assertSame(notInstalled, e)
        }
    }

    @Test
    fun throwsTheLastErrorWhenNothingAnswers() = runBlocking {
        val last = IOException("timeout")
        try {
            ServerAddress.find(
                candidates,
                check("https://ha.local" to IOException("refused"), "http://ha.local" to last),
            )
            fail("expected an error")
        } catch (e: IOException) {
            assertSame(last, e)
        }
    }
}
