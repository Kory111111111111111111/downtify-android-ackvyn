package com.henriquesebastiao.downtify.core.data.mixes

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.db.MixSaveEntity
import com.henriquesebastiao.downtify.core.data.di.ApplicationScope
import com.henriquesebastiao.downtify.core.model.MixRecommendations
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class MixSaveRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val db: DowntifyDatabase,
    private val sessions: SessionStore,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val work = WorkManager.getInstance(context)
    private val dao = db.mixSaves()
    val saves: StateFlow<List<SavedMix>> = flow { emitAll(sessions.session) }
        .flowOn(Dispatchers.IO)
        .flatMapLatest { session ->
            if (session == null) {
                flowOf(emptyList())
            } else {
                dao.observe(session.cacheOwner).map { rows ->
                    rows.mapNotNull { row -> decodeMixSave(row.payload)?.let { SavedMix(row.id, it) } }
                }
            }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Reconcile the database/enqueue boundary if Android died between those two operations. */
    fun start() {
        scope.launch {
            saves.collect { list ->
                list.filter { !it.state.complete && it.state.error == null }.forEach { schedule(it.id) }
            }
        }
    }

    suspend fun save(owner: String, name: String, songs: List<RemoteSong>) {
        val session = requireNotNull(sessions.current)
        check(session.cacheOwner == owner) { "Pairing changed before saving" }
        require(name.trim().length in 1..100)
        require(songs.size in 1..MixRecommendations.MAX_TRACKS)
        val id = UUID.randomUUID().toString()
        dao.put(
            MixSaveEntity(
                id,
                session.cacheOwner,
                NetworkJson.encodeToString(MixSaveState(name.trim(), songs.map { it.raw })),
                System.currentTimeMillis(),
            ),
        )
        schedule(id)
    }

    suspend fun retry(id: String) {
        val entity = dao.get(id) ?: return
        if (entity.owner != sessions.current?.cacheOwner) return
        val state = decodeMixSave(entity.payload) ?: return
        if (state.complete) return
        // A retry must run after a worker that has just published its error, not be
        // dropped by KEEP while that worker is still returning its result.
        schedule(id, retry = true)
    }

    suspend fun forget(id: String) {
        val entity = dao.get(id) ?: return
        if (entity.owner != sessions.current?.cacheOwner) return
        work.cancelUniqueWork(workName(id))
        dao.delete(id)
    }

    private fun schedule(id: String, retry: Boolean = false) {
        work.enqueueUniqueWork(
            workName(id),
            if (retry) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<MixSaveWorker>()
                .setInputData(workDataOf("id" to id, "retry" to retry))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build(),
        )
    }

    private fun workName(id: String) = "mix-save:$id"
}

/** A corrupt checkpoint must not terminate observation of all other saves. */
internal fun decodeMixSave(payload: String): MixSaveState? = try {
    NetworkJson.decodeFromString<MixSaveState>(payload)
} catch (_: kotlinx.serialization.SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}
