package com.henriquesebastiao.downtify.core.data.mixes

import androidx.room.Room
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.db.MixSaveEntity
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.MixApi
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MixSaveWorkerTest {
    @Test
    fun capturedToken401StillRevokesTheMatchingPairing() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, DowntifyDatabase::class.java).build()
        try {
            val original = Session("http://fixture", "server", "Fixture", "device", "fixture-token")
            var currentSession: Session? = original
            val sessions = mockk<SessionStore>(relaxed = true) {
                every { current } answers { currentSession }
                every { onRevoked(original.token) } answers { currentSession = null }
            }
            val api = mockk<MixApi> {
                coEvery { lookup(any(), any()) } throws HttpException(
                    Response.error<Unit>(401, "revoked".toResponseBody()),
                )
            }
            val apis = mockk<ApiFactory> { every { createMix(any()) } returns api }
            val params = mockk<WorkerParameters>(relaxed = true) {
                every { inputData } returns workDataOf("id" to "save")
            }
            db.mixSaves().put(
                MixSaveEntity(
                    "save",
                    original.cacheOwner,
                    NetworkJson.encodeToString(
                        MixSaveState(
                            "Mix",
                            listOf(
                                """{"song_id":"one","name":"Song","artists":["Artist"]}""",
                            ),
                        ),
                    ),
                    0,
                ),
            )
            MixSaveWorker(context, params, db, sessions, apis, mockk()).doWork()
            verify(exactly = 1) { sessions.onRevoked(original.token) }
            assertNull(currentSession)
        } finally {
            db.close()
        }
    }
}
