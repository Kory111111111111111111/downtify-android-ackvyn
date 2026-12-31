package com.henriquesebastiao.downtify.ui.common

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.henriquesebastiao.downtify.core.data.settings.AppIcon

/** Switches the enabled launcher `<activity-alias>` without restarting the app or breaking deep links. */
object AppIconSwitcher {
    private val aliases = mapOf(
        AppIcon.Classic to "com.henriquesebastiao.downtify.MainActivityClassic",
        AppIcon.Pulse to "com.henriquesebastiao.downtify.MainActivityPulse",
        AppIcon.Vinyl to "com.henriquesebastiao.downtify.MainActivityVinyl",
        AppIcon.Ackvyn to "com.henriquesebastiao.downtify.MainActivityAckvyn",
        AppIcon.Wavfin to "com.henriquesebastiao.downtify.MainActivityWavfin",
    )

    fun apply(context: Context, selected: AppIcon) {
        val pm = context.packageManager
        val pkg = context.packageName
        aliases.forEach { (icon, className) ->
            val component = ComponentName(pkg, className)
            val desired = if (icon == selected) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            if (pm.getComponentEnabledSetting(component) != desired) {
                pm.setComponentEnabledSetting(component, desired, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
