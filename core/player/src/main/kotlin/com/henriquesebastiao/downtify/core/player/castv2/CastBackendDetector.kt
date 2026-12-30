package com.henriquesebastiao.downtify.core.player.castv2

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.henriquesebastiao.downtify.core.data.settings.CastEngine

enum class ActiveCastBackend { Gms, Native }

/**
 * Safely determines whether Google Play Services Cast is usable on this device without crashing
 * on strictly de-Googled ROMs (e.g., GrapheneOS without Sandboxed Google Play).
 */
object CastBackendDetector {
    fun isGmsAvailable(context: Context): Boolean = runCatching {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

    fun resolve(context: Context, engine: CastEngine): ActiveCastBackend = when (engine) {
        CastEngine.Native -> ActiveCastBackend.Native
        CastEngine.Auto -> if (isGmsAvailable(context)) ActiveCastBackend.Gms else ActiveCastBackend.Native
    }
}
