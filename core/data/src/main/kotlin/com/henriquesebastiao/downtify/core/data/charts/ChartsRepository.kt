package com.henriquesebastiao.downtify.core.data.charts

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callServer
import com.henriquesebastiao.downtify.core.model.DiscoverChart
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.CatalogJson
import com.henriquesebastiao.downtify.core.network.WebApi
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** Deezer's global chart (`GET /api/discover/chart`) with simple in-memory caching. */
@Singleton
class ChartsRepository @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
) {
    private val cached = MutableStateFlow<DiscoverChart?>(null)
    val chart: StateFlow<DiscoverChart?> = cached.asStateFlow()

    /** Waits until a paired session is loaded, then warms the chart cache once. */
    suspend fun preload() {
        sessions.session.filterNotNull().first()
        load(forceRefresh = false)
    }

    suspend fun load(forceRefresh: Boolean = false): ServerResult<DiscoverChart> {
        if (!forceRefresh) {
            cached.value?.let { return ServerResult.Ok(it) }
        }
        val result = callServer(sessions, apis, patient = true) { api: WebApi ->
            CatalogJson.chart(api.discoverChart())
        }
        if (result is ServerResult.Ok) {
            cached.value = result.value
        }
        return result
    }
}
