package com.henriquesebastiao.downtify.core.player.castv2

import org.json.JSONArray
import org.json.JSONObject

internal data class CastV2QueueItem(
    val streamUrl: String,
    val contentType: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String?,
)

internal data class CastV2ReceiverStatus(
    val transportId: String?,
    val appId: String?,
    val sessionId: String?,
    val volumeLevel: Float,
    val muted: Boolean,
)

internal data class CastV2MediaStatus(
    val mediaSessionId: Long,
    val playerState: String,
    val idleReason: String?,
    val currentTimeSec: Double,
    val durationSec: Double?,
    val currentItemId: Int?,
    val itemIds: List<Int>,
    val repeatMode: String?,
)

/**
 * Pure `org.json` builders and parsers for the CastV2 JSON namespaces (zero reflection / R8 risk).
 */
internal object CastV2Protocol {
    const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
    const val NS_MEDIA = "urn:x-cast:com.google.cast.media"

    const val RECEIVER_ID = "receiver-0"
    const val DEFAULT_MEDIA_RECEIVER_APP_ID = "CC1AD845"

    fun connect(): String = JSONObject().put("type", "CONNECT").toString()
    fun close(): String = JSONObject().put("type", "CLOSE").toString()
    fun ping(): String = JSONObject().put("type", "PING").toString()
    fun pong(): String = JSONObject().put("type", "PONG").toString()

    fun getStatus(requestId: Int): String = JSONObject()
        .put("type", "GET_STATUS")
        .put("requestId", requestId)
        .toString()

    fun launch(requestId: Int, appId: String = DEFAULT_MEDIA_RECEIVER_APP_ID): String = JSONObject()
        .put("type", "LAUNCH")
        .put("requestId", requestId)
        .put("appId", appId)
        .toString()

    fun stopApp(requestId: Int, sessionId: String): String = JSONObject()
        .put("type", "STOP")
        .put("requestId", requestId)
        .put("sessionId", sessionId)
        .toString()

    fun setVolume(requestId: Int, level: Float): String = JSONObject()
        .put("type", "SET_VOLUME")
        .put("requestId", requestId)
        .put("volume", JSONObject().put("level", level.coerceIn(0f, 1f).toDouble()))
        .toString()

    @Suppress("LongParameterList")
    fun queueLoad(
        requestId: Int,
        items: List<CastV2QueueItem>,
        startIndex: Int,
        startPositionSec: Double,
        repeatMode: String = "REPEAT_OFF",
        queueTitle: String? = null,
    ): String {
        val json = JSONObject()
            .put("type", "QUEUE_LOAD")
            .put("requestId", requestId)
            .put("items", buildQueueItemsArray(items))
            .put("startIndex", startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
            .put("repeatMode", repeatMode)
        if (startPositionSec > 0.0) {
            json.put("currentTime", startPositionSec)
        }
        if (!queueTitle.isNullOrBlank()) {
            json.put("queueData", JSONObject().put("name", queueTitle))
        }
        return json.toString()
    }

    fun queueInsert(
        requestId: Int,
        mediaSessionId: Long,
        items: List<CastV2QueueItem>,
        insertBeforeItemId: Int? = null,
    ): String {
        val json = JSONObject()
            .put("type", "QUEUE_INSERT")
            .put("requestId", requestId)
            .put("mediaSessionId", mediaSessionId)
            .put("items", buildQueueItemsArray(items))
        if (insertBeforeItemId != null) {
            json.put("insertBefore", insertBeforeItemId)
        }
        return json.toString()
    }

    fun play(requestId: Int, mediaSessionId: Long): String = JSONObject()
        .put("type", "PLAY")
        .put("requestId", requestId)
        .put("mediaSessionId", mediaSessionId)
        .toString()

    fun pause(requestId: Int, mediaSessionId: Long): String = JSONObject()
        .put("type", "PAUSE")
        .put("requestId", requestId)
        .put("mediaSessionId", mediaSessionId)
        .toString()

    fun stopMedia(requestId: Int, mediaSessionId: Long): String = JSONObject()
        .put("type", "STOP")
        .put("requestId", requestId)
        .put("mediaSessionId", mediaSessionId)
        .toString()

    fun seek(requestId: Int, mediaSessionId: Long, positionSec: Double): String = JSONObject()
        .put("type", "SEEK")
        .put("requestId", requestId)
        .put("mediaSessionId", mediaSessionId)
        .put("currentTime", positionSec.coerceAtLeast(0.0))
        .toString()

    fun queueUpdate(
        requestId: Int,
        mediaSessionId: Long,
        currentItemId: Int? = null,
        jump: Int? = null,
        repeatMode: String? = null,
    ): String {
        val json = JSONObject()
            .put("type", "QUEUE_UPDATE")
            .put("requestId", requestId)
            .put("mediaSessionId", mediaSessionId)
        if (currentItemId != null) json.put("currentItemId", currentItemId)
        if (jump != null) json.put("jump", jump)
        if (repeatMode != null) json.put("repeatMode", repeatMode)
        return json.toString()
    }

    fun parseMessageType(payload: String): String? = runCatching {
        JSONObject(payload).optString("type").takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun parseReceiverStatus(payload: String): CastV2ReceiverStatus? = runCatching {
        val root = JSONObject(payload)
        if (root.optString("type") != "RECEIVER_STATUS") return null
        val status = root.optJSONObject("status") ?: return null
        val volume = status.optJSONObject("volume")
        val level = volume?.optDouble("level", 0.5)?.toFloat()?.coerceIn(0f, 1f) ?: 0.5f
        val muted = volume?.optBoolean("muted", false) ?: false
        val apps = status.optJSONArray("applications")
        val app = apps?.takeIf { it.length() > 0 }?.optJSONObject(0)
        CastV2ReceiverStatus(
            transportId = app?.optString("transportId")?.takeIf { it.isNotEmpty() },
            appId = app?.optString("appId")?.takeIf { it.isNotEmpty() },
            sessionId = app?.optString("sessionId")?.takeIf { it.isNotEmpty() },
            volumeLevel = level,
            muted = muted,
        )
    }.getOrNull()

    fun parseMediaStatus(payload: String): CastV2MediaStatus? = runCatching {
        val root = JSONObject(payload)
        if (root.optString("type") != "MEDIA_STATUS") return null
        val list = root.optJSONArray("status") ?: return null
        if (list.length() == 0) return null
        val status = list.optJSONObject(0) ?: return null
        val mediaSessionId = status.optLong("mediaSessionId", -1L)
        if (mediaSessionId < 0L) return null
        val playerState = status.optString("playerState", "IDLE")
        val idleReason = status.optString("idleReason").takeIf { it.isNotEmpty() }
        val currentTime = status.optDouble("currentTime", 0.0).takeIf { !it.isNaN() } ?: 0.0
        val duration = status.optJSONObject("media")?.let { media ->
            if (media.has("duration") && !media.isNull("duration")) {
                media.optDouble("duration", -1.0).takeIf { it > 0.0 }
            } else {
                null
            }
        }
        val currentItemId = if (status.has("currentItemId") && !status.isNull("currentItemId")) {
            status.optInt("currentItemId", -1).takeIf { it >= 0 }
        } else {
            null
        }
        val itemIds = parseQueueItemIds(status.optJSONArray("items"))
        val repeatMode = status.optString("repeatMode").takeIf { it.isNotEmpty() }
        CastV2MediaStatus(
            mediaSessionId = mediaSessionId,
            playerState = playerState,
            idleReason = idleReason,
            currentTimeSec = currentTime,
            durationSec = duration,
            currentItemId = currentItemId,
            itemIds = itemIds,
            repeatMode = repeatMode,
        )
    }.getOrNull()

    private fun parseQueueItemIds(items: JSONArray?): List<Int> = buildList {
        if (items == null) return@buildList
        for (index in 0 until items.length()) {
            val id = items.optJSONObject(index)?.optInt("itemId", -1) ?: -1
            if (id >= 0) add(id)
        }
    }

    private fun buildQueueItemsArray(items: List<CastV2QueueItem>): JSONArray {
        val array = JSONArray()
        for (item in items) {
            val metadata = JSONObject()
                .put("metadataType", METADATA_TYPE_MUSIC_TRACK)
                .put("title", item.title)
                .put("artist", item.artist)
                .put("albumName", item.album)
            if (!item.coverUrl.isNullOrBlank()) {
                metadata.put("images", JSONArray().put(JSONObject().put("url", item.coverUrl)))
            }
            val media = JSONObject()
                .put("contentId", item.streamUrl)
                .put("streamType", "BUFFERED")
                .put("contentType", item.contentType)
                .put("metadata", metadata)
            val queueItem = JSONObject()
                .put("autoplay", true)
                .put("preloadTime", PRELOAD_TIME_SEC)
                .put("media", media)
            array.put(queueItem)
        }
        return array
    }

    private const val METADATA_TYPE_MUSIC_TRACK = 3
    private const val PRELOAD_TIME_SEC = 10.0
}
