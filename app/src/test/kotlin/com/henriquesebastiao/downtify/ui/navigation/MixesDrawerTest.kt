package com.henriquesebastiao.downtify.ui.navigation

import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = "w360dp-h640dp")
@RunWith(AndroidJUnit4::class)
class MixesDrawerTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun everyDestinationAndSettingsRemainReachable() {
        compose.setContent {
            DowntifyTheme {
                AppDrawer(
                    drawerState = rememberDrawerState(DrawerValue.Open),
                    selected = null,
                    onSelect = {},
                ) {}
            }
        }
        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithText("Mixes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Trash").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Settings").assertIsDisplayed()
    }
}
