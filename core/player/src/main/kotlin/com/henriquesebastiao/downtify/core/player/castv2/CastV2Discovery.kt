package com.henriquesebastiao.downtify.core.player.castv2

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** A Google Cast speaker, display, TV, or speaker group discovered on the LAN via mDNS. */
data class CastV2Device(
    val id: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
    val isDisplay: Boolean,
)

/**
 * Discovers `_googlecast._tcp` receivers on the local network using Android's built-in
 * [NsdManager] — zero Google Play Services required. Acquires a [WifiManager.MulticastLock] only
 * while [devices] is being collected.
 */
@Singleton
class CastV2Discovery @Inject constructor(@ApplicationContext private val context: Context) {
    private val nsd: NsdManager? get() = context.getSystemService(NsdManager::class.java)
    private val wifi: WifiManager? get() = context.applicationContext.getSystemService(WifiManager::class.java)

    fun devices(): Flow<List<CastV2Device>> = callbackFlow {
        val manager = nsd ?: run {
            trySend(emptyList())
            awaitClose()
            return@callbackFlow
        }
        val lock = runCatching {
            wifi?.createMulticastLock(LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()

        val found = ConcurrentHashMap<String, CastV2Device>()
        val toResolve = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        fun publish() = trySend(found.values.sortedBy { it.name.lowercase() })

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "Cast NSD discovery failed to start: $errorCode")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) {
                toResolve.trySend(info)
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                if (found.remove(info.serviceName) != null) publish()
            }
        }

        launch {
            for (info in toResolve) {
                resolve(manager, info)?.let(::toDevice)?.let { device ->
                    found[info.serviceName] = device
                    publish()
                }
            }
        }

        publish()
        runCatching { manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { Log.w(TAG, "Cast NSD discoverServices failed", it) }

        awaitClose {
            toResolve.close()
            runCatching { manager.stopServiceDiscovery(listener) }
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }.conflate()

    private suspend fun resolve(manager: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            resolveWithCallback(manager, info)
        } else {
            resolveLegacy(manager, info)
        }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun resolveWithCallback(manager: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        suspendCancellableCoroutine { cont ->
            val executor = Executors.newSingleThreadExecutor()
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    if (cont.isActive) cont.resume(null)
                    executor.shutdown()
                }
                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    if (cont.isActive) cont.resume(serviceInfo)
                    runCatching { manager.unregisterServiceInfoCallback(this) }
                }
                override fun onServiceLost() = Unit
                override fun onServiceInfoCallbackUnregistered() {
                    executor.shutdown()
                }
            }
            manager.registerServiceInfoCallback(info, executor, callback)
            cont.invokeOnCancellation { runCatching { manager.unregisterServiceInfoCallback(callback) } }
        }

    @Suppress("DEPRECATION")
    private suspend fun resolveLegacy(manager: NsdManager, info: NsdServiceInfo): NsdServiceInfo? =
        suspendCancellableCoroutine { cont ->
            manager.resolveService(
                info,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (cont.isActive) cont.resume(serviceInfo)
                    }
                },
            )
        }

    private fun toDevice(info: NsdServiceInfo): CastV2Device? {
        val address = pickAddress(info) ?: return null
        val host = address.hostAddress?.takeIf { it.isNotBlank() } ?: return null
        val port = info.port.takeIf { it > 0 } ?: DEFAULT_PORT
        val attrs = info.attributes
        fun txt(key: String): String? = attrs[key]?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() }
        val id = txt("id") ?: info.serviceName
        val name = txt("fn") ?: info.serviceName
        val model = txt("md").orEmpty()
        val capabilities = txt("ca")?.toIntOrNull() ?: 0
        // Bit 0 (0x01) indicates video output capability (TVs, Chromecasts, Nest Hub displays).
        val isDisplay = (capabilities and CAPABILITY_VIDEO_OUT) != 0
        return CastV2Device(id = id, name = name, model = model, host = host, port = port, isDisplay = isDisplay)
    }

    @Suppress("DEPRECATION")
    private fun pickAddress(info: NsdServiceInfo): InetAddress? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val localAddresses = info.hostAddresses.filter(CastV2Peer::isLanAddress)
            localAddresses.firstOrNull { it is Inet4Address } ?: localAddresses.firstOrNull()
        } else {
            info.host?.takeIf(CastV2Peer::isLanAddress)
        }

    private companion object {
        const val TAG = "CastV2Discovery"
        const val LOCK_TAG = "downtify:castv2_mdns"
        const val SERVICE_TYPE = "_googlecast._tcp."
        const val DEFAULT_PORT = 8009
        const val CAPABILITY_VIDEO_OUT = 0x01
    }
}
