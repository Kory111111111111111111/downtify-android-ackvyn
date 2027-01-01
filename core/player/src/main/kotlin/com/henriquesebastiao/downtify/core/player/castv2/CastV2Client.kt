package com.henriquesebastiao.downtify.core.player.castv2

import android.annotation.SuppressLint
import android.util.Log
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal enum class CastV2ConnectionPhase { Disconnected, Connecting, Connected }

internal data class CastV2SessionState(
    val phase: CastV2ConnectionPhase = CastV2ConnectionPhase.Disconnected,
    val device: CastV2Device? = null,
    val transportId: String? = null,
    val appSessionId: String? = null,
    val mediaSessionId: Long? = null,
    val playerState: String = "IDLE",
    val idleReason: String? = null,
    val currentTimeSec: Double = 0.0,
    val durationSec: Double? = null,
    val currentItemId: Int? = null,
    val itemIds: List<Int> = emptyList(),
    val volume: Float = 0.5f,
    val muted: Boolean = false,
    val statusTimestampMs: Long = 0L,
    val error: String? = null,
)

/**
 * Pure-Kotlin CastV2 TLS client speaking directly to a Chromecast / Nest receiver on port 8009
 * (or speaker group port) with zero Google Play Services dependency.
 */
internal class CastV2Client(private val scope: CoroutineScope, private val onDisconnected: () -> Unit) {
    private val senderId = "sender-${UUID.randomUUID().toString().take(8)}"
    private val requestIds = AtomicInteger(1)
    private val writeMutex = Mutex()

    @Volatile private var socket: SSLSocket? = null
    private var readerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var launchDeferred: CompletableDeferred<String>? = null

    @Volatile private var lastPongMs: Long = 0L

    private val mutableState = MutableStateFlow(CastV2SessionState())
    val state: StateFlow<CastV2SessionState> = mutableState.asStateFlow()

    suspend fun connect(device: CastV2Device): Boolean {
        disconnect(notify = false)
        mutableState.value = CastV2SessionState(phase = CastV2ConnectionPhase.Connecting, device = device)
        return try {
            val sslSocket = withContext(Dispatchers.IO) { openTlsSocket(device.host, device.port) }
            socket = sslSocket
            lastPongMs = System.currentTimeMillis()
            startReaderLoop(sslSocket)
            startHeartbeatLoop()

            // 1. Virtual connection to receiver-0
            send(CastV2Protocol.RECEIVER_ID, CastV2Protocol.NS_CONNECTION, CastV2Protocol.connect())

            // 2. Launch Default Media Receiver (CC1AD845) and await its transportId
            val awaiting = CompletableDeferred<String>()
            launchDeferred = awaiting
            send(
                CastV2Protocol.RECEIVER_ID,
                CastV2Protocol.NS_RECEIVER,
                CastV2Protocol.launch(nextRequestId()),
            )
            val transportId = withTimeout(LAUNCH_TIMEOUT_MS) { awaiting.await() }

            // 3. Connect to the launched media app transport
            send(transportId, CastV2Protocol.NS_CONNECTION, CastV2Protocol.connect())
            mutableState.update {
                it.copy(phase = CastV2ConnectionPhase.Connected, transportId = transportId, error = null)
            }
            true
        } catch (cancelled: CancellationException) {
            disconnect(notify = false)
            throw cancelled
        } catch (error: IOException) {
            connectionFailed(device, error)
        } catch (error: GeneralSecurityException) {
            connectionFailed(device, error)
        } catch (error: SecurityException) {
            connectionFailed(device, error)
        } catch (error: IllegalArgumentException) {
            connectionFailed(device, error)
        } catch (error: IllegalStateException) {
            connectionFailed(device, error)
        }
    }

    private fun connectionFailed(device: CastV2Device, error: Exception): Boolean {
        Log.w(TAG, "CastV2 connect failed to ${device.name}: ${error.javaClass.simpleName}")
        disconnect(notify = false)
        mutableState.value = CastV2SessionState(
            phase = CastV2ConnectionPhase.Disconnected,
            error = error.message ?: "Could not connect to ${device.name}",
        )
        return false
    }

    fun disconnect(stopReceiverApp: Boolean = true, notify: Boolean = true) {
        val current = mutableState.value
        val activeSocket = socket
        socket = null
        launchDeferred?.cancel()
        launchDeferred = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        readerJob?.cancel()
        readerJob = null

        if (activeSocket != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (stopReceiverApp && current.appSessionId != null) {
                        val stopMsg = CastV2Message(
                            sourceId = senderId,
                            destinationId = CastV2Protocol.RECEIVER_ID,
                            namespace = CastV2Protocol.NS_RECEIVER,
                            payloadUtf8 = CastV2Protocol.stopApp(nextRequestId(), current.appSessionId),
                        )
                        CastV2Framing.writeFrame(activeSocket.outputStream, stopMsg)
                    }
                    activeSocket.close()
                }
            }
        }
        val wasActive = current.phase != CastV2ConnectionPhase.Disconnected
        mutableState.value = CastV2SessionState(phase = CastV2ConnectionPhase.Disconnected)
        if (notify && wasActive) onDisconnected()
    }

    suspend fun queueLoad(
        items: List<CastV2QueueItem>,
        startIndex: Int,
        startPositionSec: Double,
        repeatMode: String = "REPEAT_OFF",
        queueTitle: String? = null,
    ) {
        val transport = mutableState.value.transportId ?: return
        send(
            transport,
            CastV2Protocol.NS_MEDIA,
            CastV2Protocol.queueLoad(nextRequestId(), items, startIndex, startPositionSec, repeatMode, queueTitle),
        )
    }

    suspend fun queueInsert(items: List<CastV2QueueItem>, insertBeforeItemId: Int? = null) {
        val s = mutableState.value
        val transport = s.transportId ?: return
        val sessionId = s.mediaSessionId ?: return
        send(
            transport,
            CastV2Protocol.NS_MEDIA,
            CastV2Protocol.queueInsert(nextRequestId(), sessionId, items, insertBeforeItemId),
        )
    }

    suspend fun play() {
        val s = mutableState.value
        val transport = s.transportId ?: return
        val sessionId = s.mediaSessionId ?: return
        send(transport, CastV2Protocol.NS_MEDIA, CastV2Protocol.play(nextRequestId(), sessionId))
    }

    suspend fun pause() {
        val s = mutableState.value
        val transport = s.transportId ?: return
        val sessionId = s.mediaSessionId ?: return
        send(transport, CastV2Protocol.NS_MEDIA, CastV2Protocol.pause(nextRequestId(), sessionId))
    }

    suspend fun seek(positionSec: Double) {
        val s = mutableState.value
        val transport = s.transportId ?: return
        val sessionId = s.mediaSessionId ?: return
        send(transport, CastV2Protocol.NS_MEDIA, CastV2Protocol.seek(nextRequestId(), sessionId, positionSec))
    }

    suspend fun jumpToItem(itemId: Int) {
        val s = mutableState.value
        val transport = s.transportId ?: return
        val sessionId = s.mediaSessionId ?: return
        send(
            transport,
            CastV2Protocol.NS_MEDIA,
            CastV2Protocol.queueUpdate(nextRequestId(), sessionId, currentItemId = itemId),
        )
    }

    suspend fun setRepeatMode(repeatMode: String) {
        val s = mutableState.value
        val transport = s.transportId ?: return
        val sessionId = s.mediaSessionId ?: return
        send(
            transport,
            CastV2Protocol.NS_MEDIA,
            CastV2Protocol.queueUpdate(nextRequestId(), sessionId, repeatMode = repeatMode),
        )
    }

    suspend fun setVolume(level: Float) {
        if (mutableState.value.phase != CastV2ConnectionPhase.Connected) return
        send(
            CastV2Protocol.RECEIVER_ID,
            CastV2Protocol.NS_RECEIVER,
            CastV2Protocol.setVolume(nextRequestId(), level),
        )
    }

    private suspend fun send(destinationId: String, namespace: String, payloadUtf8: String) {
        val activeSocket = socket ?: return
        val message = CastV2Message(
            sourceId = senderId,
            destinationId = destinationId,
            namespace = namespace,
            payloadUtf8 = payloadUtf8,
        )
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                CastV2Framing.writeFrame(activeSocket.outputStream, message)
            }
        }
    }

    private fun startReaderLoop(activeSocket: SSLSocket) {
        readerJob = scope.launch(Dispatchers.IO) {
            try {
                val input = activeSocket.inputStream
                while (isActive && socket === activeSocket) {
                    val message = CastV2Framing.readFrame(input)
                    if (socket === activeSocket) handleIncoming(message)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                if (socket === activeSocket) {
                    Log.w(TAG, "CastV2 reader closed: ${error.message}")
                    disconnect(stopReceiverApp = false, notify = true)
                }
            }
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob = scope.launch(Dispatchers.IO) {
            while (isActive && socket != null) {
                delay(HEARTBEAT_INTERVAL_MS)
                val now = System.currentTimeMillis()
                if (now - lastPongMs > HEARTBEAT_TIMEOUT_MS) {
                    Log.w(TAG, "CastV2 heartbeat timed out")
                    disconnect(stopReceiverApp = false, notify = true)
                    return@launch
                }
                runCatching {
                    send(CastV2Protocol.RECEIVER_ID, CastV2Protocol.NS_HEARTBEAT, CastV2Protocol.ping())
                }.onFailure {
                    disconnect(stopReceiverApp = false, notify = true)
                    return@launch
                }
            }
        }
    }

    private fun handleIncoming(message: CastV2Message) {
        if (!CastV2Peer.accepts(message, senderId, mutableState.value.transportId)) return
        val payload = message.payloadUtf8 ?: return
        when (message.namespace) {
            CastV2Protocol.NS_HEARTBEAT -> {
                val type = CastV2Protocol.parseMessageType(payload)
                if (type == "PONG") {
                    lastPongMs = System.currentTimeMillis()
                } else if (type == "PING") {
                    scope.launch {
                        runCatching {
                            send(CastV2Protocol.RECEIVER_ID, CastV2Protocol.NS_HEARTBEAT, CastV2Protocol.pong())
                        }
                    }
                }
            }

            CastV2Protocol.NS_RECEIVER -> handleReceiverStatus(payload)

            CastV2Protocol.NS_MEDIA -> handleMediaStatus(payload)

            CastV2Protocol.NS_CONNECTION -> {
                if (CastV2Protocol.parseMessageType(payload) == "CLOSE" &&
                    message.sourceId == mutableState.value.transportId
                ) {
                    disconnect(stopReceiverApp = false, notify = true)
                }
            }
        }
    }

    private fun handleReceiverStatus(payload: String) {
        CastV2Protocol.parseReceiverStatus(payload)?.let { status ->
            mutableState.update {
                it.copy(
                    transportId = status.transportId ?: it.transportId,
                    appSessionId = status.sessionId ?: it.appSessionId,
                    volume = status.volumeLevel,
                    muted = status.muted,
                )
            }
            if (status.appId == CastV2Protocol.DEFAULT_MEDIA_RECEIVER_APP_ID && status.transportId != null) {
                launchDeferred?.complete(status.transportId)
            }
        }
    }

    private fun handleMediaStatus(payload: String) {
        CastV2Protocol.parseMediaStatus(payload)?.let { media ->
            mutableState.update { current ->
                current.copy(
                    mediaSessionId = media.mediaSessionId,
                    playerState = media.playerState,
                    idleReason = media.idleReason,
                    currentTimeSec = media.currentTimeSec,
                    durationSec = media.durationSec ?: current.durationSec,
                    currentItemId = media.currentItemId ?: current.currentItemId,
                    itemIds = if (media.itemIds.isNotEmpty()) media.itemIds else current.itemIds,
                    statusTimestampMs = System.currentTimeMillis(),
                )
            }
        }
    }

    private fun openTlsSocket(host: String, port: Int): SSLSocket {
        val address = InetAddress.getAllByName(host).firstOrNull(CastV2Peer::isLanAddress)
            ?: throw IOException("Cast receiver must be on the local network")
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(LanCastTrustManager), SecureRandom())
        val sslSocket = sslContext.socketFactory.createSocket() as SSLSocket
        try {
            sslSocket.connect(InetSocketAddress(address, port), CONNECT_TIMEOUT_MS)
            sslSocket.soTimeout = SOCKET_READ_TIMEOUT_MS
            sslSocket.startHandshake()
            return sslSocket
        } catch (error: IOException) {
            runCatching { sslSocket.close() }
            throw error
        }
    }

    private fun nextRequestId(): Int = requestIds.getAndIncrement()

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object LanCastTrustManager : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private companion object {
        const val TAG = "CastV2Client"
        const val CONNECT_TIMEOUT_MS = 6_000
        const val SOCKET_READ_TIMEOUT_MS = 20_000
        const val LAUNCH_TIMEOUT_MS = 10_000L
        const val HEARTBEAT_INTERVAL_MS = 5_000L
        const val HEARTBEAT_TIMEOUT_MS = 16_000L
    }
}
