package com.henriquesebastiao.downtify.core.data.mixes

import androidx.room.Room
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.db.TrackEntity
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.session.AuthInterceptor
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MixSaveServerTest {
    private val raw = """{"song_id":"remote-id","name":"Song","artists":["Artist"],"source":"youtube"}"""

    @Test
    fun savesUsingLibraryIds() = runBlocking {
        val http = MockWebServer()
        http.start()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java).build()
        try {
            val paired = Session(http.url("/").toString(), "server", "Fixture", "device", "fixture")
            val sessions = mockk<SessionStore> { every { current } returns paired }
            val library = mockk<LibraryRepository> { coEvery { sync(any()) } returns true }
            db.tracks().upsert(listOf(track()))
            val server = MixSaveServer(paired, sessions, ApiFactory(OkHttpClient()), library, db)
            http.enqueue(response("""{"matches":[]}"""))
            http.enqueue(response("""{"name":"Saved mix","manual":true,"track_ids":[],"count":0}"""))
            http.enqueue(response("[]"))
            http.enqueue(response("""{"count":1,"job_ids":["remote-id"]}"""))
            var persisted = MixSaveState("Saved mix", listOf(raw))
            persisted = MixSaveEngine(server).step(persisted) { persisted = it }
            assertTrue(persisted.queued)
            assertEquals("/api/library/lookup", http.takeRequest().url.encodedPath)
            assertEquals("/api/v1/playlists", http.takeRequest().url.encodedPath)
            assertEquals("/api/queue", http.takeRequest().url.encodedPath)
            val fetch = http.takeRequest()
            assertEquals("/api/download/batch", fetch.url.encodedPath)
            val body = NetworkJson.parseToJsonElement(fetch.body!!.utf8()).jsonObject
            assertFalse(body.getValue("generate_m3u").jsonPrimitive.content.toBoolean())
            assertEquals(NetworkJson.parseToJsonElement(raw), body.getValue("songs").jsonArray.single())

            http.enqueue(response("""{"matches":[{"input_index":0,"row":{"file":"Artist/Song.opus"}}]}"""))
            http.enqueue(response("""{"name":"Saved mix","manual":true,"track_ids":["mobile-stable-id"],"count":1}"""))
            persisted = MixSaveEngine(server).step(persisted) { persisted = it }
            http.takeRequest()
            val append = http.takeRequest()
            assertEquals("/api/v1/playlists/tracks", append.url.encodedPath)
            val edit = NetworkJson.parseToJsonElement(append.body!!.utf8()).jsonObject
            assertEquals("mobile-stable-id", edit.getValue("add").jsonArray.single().jsonPrimitive.content)
            assertEquals("Saved mix", edit.getValue("name").jsonPrimitive.content)
            assertTrue(persisted.complete)
        } finally {
            db.close()
            http.close()
        }
    }

    @Test
    fun otherPairingNeverGetsTheRequest() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java).build()
        try {
            val original = Session("http://127.0.0.1:1", "one", "Fixture", "device", "fixture")
            val sessions = mockk<SessionStore> { every { current } returns original.copy(deviceId = "other") }
            val server = MixSaveServer(original, sessions, ApiFactory(OkHttpClient()), mockk(), db)
            try {
                server.create("Mix")
                error("Should reject before connecting")
            } catch (error: IllegalStateException) {
                // If the guard were absent this would throw a connection error instead.
                assertEquals("Pairing changed", error.message)
                assertEquals(0, db.tracks().count())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun runningDownloadIsNotResubmitted() = runBlocking {
        val http = MockWebServer()
        http.start()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java).build()
        try {
            val paired = Session(http.url("/").toString(), "server", "Fixture", "device", "fixture")
            val sessions = mockk<SessionStore> { every { current } returns paired }
            val server = MixSaveServer(paired, sessions, ApiFactory(OkHttpClient()), mockk(), db)
            http.enqueue(response("""[{"song":$raw,"status":"queued","progress":0}]"""))
            server.fetch(listOf(raw))
            assertEquals("/api/queue", http.takeRequest().url.encodedPath)
            assertEquals(1, http.requestCount)
        } finally {
            db.close()
            http.close()
        }
    }

    @Test
    fun refreshFailureDoesNotClaimThePlaylistIsReady() = runBlocking {
        val http = MockWebServer()
        http.start()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java).build()
        try {
            val paired = Session(http.url("/").toString(), "server", "Fixture", "device", "fixture")
            val sessions = mockk<SessionStore> { every { current } returns paired }
            val library = mockk<LibraryRepository> { coEvery { sync(any()) } returns false }
            val server = MixSaveServer(paired, sessions, ApiFactory(OkHttpClient()), library, db)
            http.enqueue(response("""{"name":"Mix","track_ids":["stable"]}"""))
            try {
                server.append("Mix", listOf("stable"))
                error("Refresh failure must propagate")
            } catch (error: IOException) {
                assertEquals("Playlist refresh pending", error.message)
                assertEquals("/api/v1/playlists/tracks", http.takeRequest().url.encodedPath)
            }
        } finally {
            db.close()
            http.close()
        }
    }

    @Test
    fun inFlightSaveCannotUseTheNextAccountsToken() = runBlocking {
        val http = MockWebServer()
        http.start()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), DowntifyDatabase::class.java).build()
        try {
            val original = Session(http.url("/").toString(), "server", "Fixture", "device", "original-fixture")
            var currentSession = original
            val sessions = mockk<SessionStore> { every { current } answers { currentSession } }
            val client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    currentSession = original.copy(deviceId = "other", token = "other-fixture")
                    chain.proceed(chain.request())
                }
                .addInterceptor(AuthInterceptor(sessions))
                .build()
            val server = MixSaveServer(original, sessions, ApiFactory(client), mockk(), db)
            http.enqueue(response("""{"name":"Mix"}"""))
            try {
                server.create("Mix")
                error("Account change must stop this save")
            } catch (error: IllegalStateException) {
                assertEquals("Pairing changed", error.message)
            }
            assertEquals("Bearer original-fixture", http.takeRequest().headers["Authorization"])
            assertEquals(1, http.requestCount)
        } finally {
            db.close()
            http.close()
        }
    }

    private fun response(body: String) = MockResponse.Builder().code(200).body(body).build()

    private fun track() = TrackEntity(
        "mobile-stable-id", "Artist/Song.opus", "Song", "Artist",
        listOf(
            "Artist",
        ),
        "Album", "Artist", "album", "artist",
        1, "2026", 200.0, "opus", 128_000, 48_000, 2, 100L, 0L, false, emptyList(),
    )
}
