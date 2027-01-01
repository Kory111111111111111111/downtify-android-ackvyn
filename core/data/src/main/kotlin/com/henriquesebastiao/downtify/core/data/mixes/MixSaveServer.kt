package com.henriquesebastiao.downtify.core.data.mixes

import com.henriquesebastiao.downtify.core.data.db.DowntifyDatabase
import com.henriquesebastiao.downtify.core.data.library.LibraryRepository
import com.henriquesebastiao.downtify.core.model.ServerJobStatus
import com.henriquesebastiao.downtify.core.network.ApiFactory
import com.henriquesebastiao.downtify.core.network.CatalogJson
import com.henriquesebastiao.downtify.core.network.MixWire
import com.henriquesebastiao.downtify.core.network.NetworkJson
import com.henriquesebastiao.downtify.core.network.dto.CreatePlaylistRequest
import com.henriquesebastiao.downtify.core.network.dto.PlaylistTracksRequest
import com.henriquesebastiao.downtify.core.network.session.Session
import com.henriquesebastiao.downtify.core.network.session.SessionStore
import com.henriquesebastiao.downtify.core.network.session.cacheOwner
import java.io.IOException
import kotlinx.serialization.json.jsonObject
import retrofit2.HttpException

internal class MixSaveServer(
    private val session: Session,
    private val sessions: SessionStore,
    private val apis: ApiFactory,
    private val library: LibraryRepository,
    private val db: DowntifyDatabase,
) : MixSaveGateway {
    private val api = apis.createMix(session.baseUrl)
    private val authorization = "Bearer ${session.token}"
    private fun checkOwner() {
        check(sessions.current?.cacheOwner == session.cacheOwner) { "Pairing changed" }
    }

    override suspend fun create(name: String): String {
        checkOwner()
        return api.create(CreatePlaylistRequest(name), authorization).name.also {
            checkOwner()
            check(it.isNotBlank()) { "Missing playlist name" }
        }
    }

    override suspend fun lookup(songs: List<String>): Map<Int, String> {
        checkOwner()
        val files = MixWire.matches(
            api.lookup(MixWire.lookup(songs), authorization),
            songs.size,
        )
        checkOwner()
        if (!library.sync()) throw IOException("Library sync pending")
        checkOwner()
        val ids = db.tracks().idsForFiles(files.values.toList()).associate { it.file to it.id }
        return files.mapNotNull { (index, file) -> ids[file]?.let { index to it } }.toMap()
    }

    override suspend fun fetch(songs: List<String>) {
        checkOwner()
        val active = CatalogJson.jobs(api.queue(authorization))
            .filter { it.status.isActive }.mapTo(mutableSetOf()) { it.songId }
        checkOwner()
        // A lost batch response must not submit an already-running job again.
        val missing = songs.filter { raw ->
            CatalogJson.song(NetworkJson.parseToJsonElement(raw).jsonObject)?.id !in active
        }
        if (missing.isNotEmpty()) {
            val response = api.fetch(MixWire.fetch(missing), authorization)
            if (!response.isSuccessful) throw HttpException(response)
        }
        checkOwner()
    }

    override suspend fun append(name: String, ids: List<String>) {
        checkOwner()
        val result = api.append(PlaylistTracksRequest(name = name, add = ids), authorization)
        check(result.trackIds.containsAll(ids)) { "Playlist write did not acknowledge the requested tracks" }
        checkOwner()
        // Playlist writes don't necessarily produce library_changed on older servers.
        if (!library.sync()) throw IOException("Playlist refresh pending")
    }

    override suspend fun downloadsFailed(songs: List<String>): Boolean {
        checkOwner()
        val jobs = CatalogJson.jobs(api.queue(authorization)).associateBy { it.songId }
        checkOwner()
        val ids = songs.mapNotNull { CatalogJson.song(NetworkJson.parseToJsonElement(it).jsonObject)?.id }
        return ids.isNotEmpty() && ids.all { jobs[it]?.status == ServerJobStatus.Error }
    }
}
