package com.henriquesebastiao.downtify.core.data.mixes

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MixSaveEngineTest {
    private class Server : MixSaveGateway {
        var creates = 0
        var fetches = emptyList<String>()
        var matches = mapOf<Int, String>()
        val playlist = mutableSetOf<String>()
        var loseAppendResponse = false
        var createConflict = false
        var failedDownloads = false

        override suspend fun create(name: String): String {
            creates++
            if (createConflict) throw IOException("Name collision")
            return "$name canonical"
        }
        override suspend fun lookup(songs: List<String>) = matches
        override suspend fun fetch(songs: List<String>) {
            fetches = songs
        }
        override suspend fun append(name: String, ids: List<String>) {
            playlist += ids
            if (loseAppendResponse) throw IOException("Response lost")
        }
        override suspend fun downloadsFailed(songs: List<String>) = failedDownloads
    }

    @Test
    fun `reuses existing tracks and fetches only unresolved recommendations`() = runTest {
        val server = Server().apply { matches = mapOf(0 to "library-a") }
        var saved = MixSaveState("Mix", listOf("a", "b"))
        saved = MixSaveEngine(server).step(saved) { saved = it }
        assertEquals("Mix canonical", saved.playlist)
        assertEquals(setOf(0), saved.added)
        assertEquals(listOf("b"), server.fetches)
        assertEquals(setOf("library-a"), server.playlist)
        assertFalse(saved.complete)
        assertTrue(saved.queued)

        // A reconstructed engine represents process death after the download request.
        server.matches = mapOf(0 to "library-a", 1 to "library-b")
        saved = MixSaveEngine(server).step(saved) { saved = it }
        assertEquals(1, server.creates)
        assertEquals(setOf("library-a", "library-b"), server.playlist)
        assertTrue(saved.complete)
    }

    @Test
    fun `lost append response is safely repeated without duplicate songs`() = runTest {
        val server = Server().apply {
            matches = mapOf(0 to "library-a")
            loseAppendResponse = true
        }
        var durable = MixSaveState("Mix", listOf("a"))
        try {
            MixSaveEngine(server).step(durable) { durable = it }
            error("Expected lost response")
        } catch (_: IOException) {
            assertTrue(durable.added.isEmpty())
        }
        server.loseAppendResponse = false
        durable = MixSaveEngine(server).step(durable) { durable = it }
        assertEquals(1, server.creates)
        assertEquals(setOf("library-a"), server.playlist)
        assertTrue(durable.complete)
        assertTrue(server.fetches.isEmpty())
    }

    @Test
    fun `duplicate source results pointing to one file add it only once`() = runTest {
        val server = Server().apply { matches = mapOf(0 to "same", 1 to "same", 999 to "bad") }
        val state = MixSaveEngine(server).step(MixSaveState("Mix", listOf("a", "b"))) {}
        assertTrue(state.complete)
        assertEquals(setOf("same"), server.playlist)
        assertEquals(setOf(0, 1), state.added)
    }

    @Test
    fun `name collision never appends to or downloads for another playlist`() = runTest {
        val server = Server().apply { createConflict = true }
        try {
            MixSaveEngine(server).step(MixSaveState("Existing", listOf("a"))) {}
            error("Expected conflict")
        } catch (_: IOException) {
            assertTrue(server.playlist.isEmpty())
            assertTrue(server.fetches.isEmpty())
        }
    }

    @Test
    fun `waiting pass does not repeatedly submit the download batch`() = runTest {
        val server = Server()
        val engine = MixSaveEngine(server)
        val state = engine.step(MixSaveState("Mix", listOf("a"))) {}
        server.fetches = emptyList()
        val waiting = engine.step(state) {}
        assertTrue(waiting.queued)
        assertTrue(server.fetches.isEmpty())
        assertEquals(1, server.creates)
    }

    @Test
    fun `explicit retry is consumed once across workmanager backoff and restarts`() = runTest {
        val server = Server()
        val engine = MixSaveEngine(server)
        var state = engine.step(MixSaveState("Mix", listOf("a"))) {}
        state = state.copy(error = MixSaveError.Download).forRetry("work-id")
        assertFalse(state.queued)
        assertEquals(null, state.error)
        state = engine.step(state) {}
        server.fetches = emptyList()
        state = engine.step(state.forRetry("work-id")) {}
        assertTrue(state.queued)
        assertTrue(server.fetches.isEmpty())
        assertFalse(state.forRetry("next-explicit-retry").queued)
    }

    @Test
    fun `failed remaining downloads surface promptly without losing songs already added`() = runTest {
        val server = Server().apply { matches = mapOf(0 to "library-a") }
        val engine = MixSaveEngine(server)
        val pending = engine.step(MixSaveState("Mix", listOf("a", "b"))) {}
        server.failedDownloads = true
        val failed = engine.step(pending) {}
        assertEquals(MixSaveError.Download, failed.error)
        assertEquals(setOf(0), failed.added)
        assertEquals(setOf("library-a"), server.playlist)
    }

    @Test
    fun `cancellation preserves the latest checkpoint and does not submit downloads`() = runTest {
        val server = Server()
        var durable = MixSaveState("Mix", listOf("a"))
        try {
            MixSaveEngine(server).step(durable) {
                durable = it
                throw CancellationException("Worker stopped")
            }
            error("Cancellation must propagate")
        } catch (error: CancellationException) {
            assertEquals("Worker stopped", error.message)
            assertEquals("Mix canonical", durable.playlist)
            assertTrue(server.fetches.isEmpty())
        }
    }
}
