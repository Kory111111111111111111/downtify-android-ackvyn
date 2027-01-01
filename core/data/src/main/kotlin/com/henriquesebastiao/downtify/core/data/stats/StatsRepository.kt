package com.henriquesebastiao.downtify.core.data.stats

import com.henriquesebastiao.downtify.core.data.ServerResult
import com.henriquesebastiao.downtify.core.data.callDowntifyApi
import com.henriquesebastiao.downtify.core.model.ListeningStats
import com.henriquesebastiao.downtify.core.model.StatsPeriod
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.StatsJson
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/** Listening and library statistics (`GET /api/stats`). */
@Singleton
class StatsRepository @Inject constructor(
    private val sessions: SessionStore,
    private val apis: ApiFactory,
) {
    suspend fun load(period: StatsPeriod = StatsPeriod.Month): ServerResult<ListeningStats> =
        callDowntifyApi(sessions, apis, patient = true) { api ->
            val tzMinutes = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
            StatsJson.parse(period, api.stats(days = period.days, tzMinutes = tzMinutes))
        }
}
