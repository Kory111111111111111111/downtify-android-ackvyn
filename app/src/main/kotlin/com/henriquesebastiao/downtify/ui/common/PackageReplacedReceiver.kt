package com.henriquesebastiao.downtify.ui.common

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.henriquesebastiao.downtify.core.data.settings.SettingsRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Re-applies the saved launcher icon alias immediately after an app update finishes installing. */
class PackageReplacedReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun settings(): SettingsRepository
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val appContext = context.applicationContext
        val settings = EntryPointAccessors
            .fromApplication(appContext, ReceiverEntryPoint::class.java)
            .settings()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching {
                    val icon = settings.settings.first().appIcon
                    AppIconSwitcher.apply(appContext, icon)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
