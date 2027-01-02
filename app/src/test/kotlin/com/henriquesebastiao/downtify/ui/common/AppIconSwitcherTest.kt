package com.henriquesebastiao.downtify.ui.common

import android.content.pm.PackageManager
import com.henriquesebastiao.downtify.core.data.settings.AppIcon
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIconSwitcherTest {
    @Test
    fun `selected alias is always enabled before any other alias is disabled`() {
        for (icon in AppIcon.entries) {
            val updates = AppIconSwitcher.aliasUpdates(icon)
            assertEquals(AppIcon.entries.size, updates.size)
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, updates.first().second)
            val rest = updates.drop(1)
            assertEquals(
                List(AppIcon.entries.size - 1) { PackageManager.COMPONENT_ENABLED_STATE_DISABLED },
                rest.map { it.second },
            )
        }
    }
}
