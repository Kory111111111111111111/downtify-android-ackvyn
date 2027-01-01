package com.henriquesebastiao.downtify.core.data.mixes

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.db.MixSaveEntity
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import retrofit2.HttpException

@HiltWorker
class MixSaveWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val db: DowntifyDatabase,
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val library: LibraryRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        sessions.ensureLoaded()
        val id = inputData.getString("id") ?: return Result.failure()
        val entity = db.mixSaves().get(id) ?: return Result.success()
        val session = sessions.current ?: return Result.success()
        if (session.cacheOwner != entity.owner) return Result.success()
        return try {
            runPasses(entity, session)
        } catch (error: CancellationException) {
            throw error
        } catch (error: HttpException) {
            if (error.code() == 401) sessions.onRevoked(session.token)
            httpFailure(entity, error.code())
        } catch (_: IOException) {
            retryOrFail(entity, MixSaveError.Unavailable)
        } catch (_: SerializationException) {
            fail(entity, MixSaveError.Unsupported)
        } catch (_: IllegalStateException) {
            fail(entity, MixSaveError.Unsupported)
        }
    }

    private suspend fun runPasses(entity: MixSaveEntity, session: Session): Result {
        var state = decode(entity)
        if (inputData.getBoolean("retry", false)) {
            state = state.forRetry(id.toString())
            checkpoint(entity.id, state)
        }
        if (state.complete || state.error != null) return Result.success()
        val engine = MixSaveEngine(MixSaveServer(session, sessions, apis, library, db))
        repeat(PASSES) {
            if (!stillOwned(entity)) return Result.success()
            state = engine.step(state) { checkpoint(entity.id, it) }
            if (state.complete || state.error != null) return Result.success()
            delay(POLL_MS)
        }
        return retryOrFail(entity, MixSaveError.Download)
    }

    private suspend fun httpFailure(entity: MixSaveEntity, status: Int): Result {
        if (status >= 500 || status == 429) return retryOrFail(entity, MixSaveError.Unavailable)
        val created = db.mixSaves().get(entity.id)?.let(::decode)?.playlist != null
        return fail(
            entity,
            when (status) {
                401, 403 -> MixSaveError.Permission
                409 -> if (!created) MixSaveError.NameTaken else MixSaveError.Unavailable
                404 -> if (!created) MixSaveError.Unsupported else MixSaveError.MissingPlaylist
                else -> MixSaveError.Unavailable
            },
        )
    }

    private suspend fun retryOrFail(entity: MixSaveEntity, error: MixSaveError): Result =
        if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else fail(entity, error)

    private suspend fun fail(entity: MixSaveEntity, error: MixSaveError): Result {
        if (stillOwned(entity)) {
            val current = db.mixSaves().get(entity.id) ?: return Result.success()
            checkpoint(entity.id, decode(current).copy(error = error))
        }
        return Result.success()
    }

    private suspend fun stillOwned(entity: MixSaveEntity): Boolean =
        sessions.current?.cacheOwner == entity.owner && db.mixSaves().get(entity.id) != null

    private suspend fun checkpoint(id: String, state: MixSaveState) {
        db.mixSaves().checkpoint(id, NetworkJson.encodeToString(state))
    }

    private fun decode(entity: MixSaveEntity) = NetworkJson.decodeFromString<MixSaveState>(entity.payload)

    private companion object {
        const val PASSES = 6
        const val POLL_MS = 5_000L
        const val MAX_ATTEMPTS = 12
    }
}
