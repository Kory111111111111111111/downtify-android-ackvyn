package com.henriquesebastiao.downtify.core.data.monitor

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callDowntifyApi
import com.henriquesebastiao.downtify.core.model.MonitorWatch
import com.henriquesebastiao.downtify.core.model.MonitorWatchItem
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.dto.MonitorCreateRequest
import com.henriquesebastiao.downtify.core.network.dto.MonitorPatchRequest
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton

/** Playlist, artist, and podcast watches (`/api/monitor/...`). */
@Singleton
class MonitorRepository @Inject constructor(private val sessions: SessionStore, private val apis: ApiFactory) {
    suspend fun watches(): ServerResult<List<MonitorWatchItem>> = callDowntifyApi(sessions, apis) { api ->
        val watches = api.monitorWatches().map { it.toModel() }
        val progressById = runCatching {
            api.monitorProgress().watches.associate { it.id to it.toModel() }
        }.getOrDefault(emptyMap())
        watches.map { MonitorWatchItem(it, progressById[it.id]) }
    }

    suspend fun create(url: String, intervalMinutes: Int = 60): ServerResult<MonitorWatch> =
        callDowntifyApi(sessions, apis) { api ->
            api.createMonitorWatch(
                MonitorCreateRequest(url = url.trim(), intervalMinutes = intervalMinutes.coerceAtLeast(1)),
            ).toModel()
        }

    suspend fun setEnabled(id: Int, enabled: Boolean): ServerResult<MonitorWatch> =
        callDowntifyApi(sessions, apis) { api ->
            api.updateMonitorWatch(id, MonitorPatchRequest(enabled = enabled)).toModel()
        }

    suspend fun setInterval(id: Int, intervalMinutes: Int): ServerResult<MonitorWatch> =
        callDowntifyApi(sessions, apis) { api ->
            api.updateMonitorWatch(
                id,
                MonitorPatchRequest(intervalMinutes = intervalMinutes.coerceAtLeast(1)),
            ).toModel()
        }

    suspend fun checkNow(id: Int): ServerResult<Int> = callDowntifyApi(sessions, apis) { api ->
        api.checkMonitorWatch(id).downloaded
    }

    suspend fun delete(id: Int): ServerResult<Boolean> = callDowntifyApi(sessions, apis) { api ->
        api.deleteMonitorWatch(id).deleted
    }
}
