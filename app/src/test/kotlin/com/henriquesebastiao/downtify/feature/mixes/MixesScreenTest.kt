package com.henriquesebastiao.downtify.feature.mixes

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.data.mixes.MixSaveState
import com.henriquesebastiao.downtify.core.data.mixes.SavedMix
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.model.CatalogSource
import com.henriquesebastiao.downtify.core.model.RemoteSong
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(sdk = [34], qualifiers = "w360dp-h640dp")
@RunWith(AndroidJUnit4::class)
class MixesScreenTest {
    @get:Rule val compose = createComposeRule()
    private val song = RemoteSong(
        "one", "Recommended song", listOf("Artist"), "", "", 200, "",
        CatalogSource.YouTube, "", "", "{}",
    )

    @Test
    fun `review never saves automatically and requires a playlist name`() {
        var saves = 0
        compose.setContent {
            DowntifyTheme {
                MixesScreen(
                    MixesUiState(supported = true, songs = listOf(song)),
                    "",
                    "",
                    "",
                    MixesActions(onSave = { saves++ }),
                )
            }
        }
        compose.onNodeWithText("Save and fetch").performScrollTo().assertIsNotEnabled()
        assertEquals(0, saves)
    }

    @Test
    fun `selected recommendations can be saved explicitly on a small phone`() {
        var saves = 0
        compose.setContent {
            DowntifyTheme {
                MixesScreen(
                    MixesUiState(supported = true, songs = listOf(song)),
                    "My mix",
                    "",
                    "",
                    MixesActions(onSave = { saves++ }),
                )
            }
        }
        compose.onNodeWithText("Save and fetch").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, saves)
    }

    @Test
    fun `deselecting every song disables saving`() {
        compose.setContent {
            DowntifyTheme {
                MixesScreen(
                    MixesUiState(supported = true, songs = listOf(song), excluded = setOf(0)),
                    "My mix",
                    "",
                    "",
                    MixesActions(),
                )
            }
        }
        compose.onNodeWithText("Save and fetch").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun unfinishedTrackingRequiresConfirmation() {
        var forgotten = 0
        compose.setContent {
            DowntifyTheme {
                MixesScreen(
                    MixesUiState(
                        supported = true,
                        saves = listOf(SavedMix("save", MixSaveState("Pending", listOf("a")))),
                    ),
                    "",
                    "",
                    "",
                    MixesActions(onForget = { forgotten++ }),
                )
            }
        }
        compose.onNodeWithText("Remove from this list").performScrollTo().performClick()
        assertEquals(0, forgotten)
        compose.onAllNodesWithText("Remove from this list").onLast().performClick()
        assertEquals(1, forgotten)
    }

    @Test
    fun olderServerDoesNotOfferGeneration() {
        compose.setContent {
            DowntifyTheme { MixesScreen(MixesUiState(), "", "", "", MixesActions()) }
        }
        compose.onNodeWithText(
            "Your server needs mobile playlist editing and detailed library lookup. " +
                "Update Downtify to use saved mixes.",
        ).assertIsDisplayed()
    }

    @Test
    fun quickMixPresetTriggersGeneration() {
        var pickedId: String? = null
        val preset = MixPreset(
            id = "heavy-rotation",
            title = "Heavy Rotation",
            subtitle = "From tracks you play most",
            seeds = listOf("Artist" to "Song"),
        )
        compose.setContent {
            DowntifyTheme {
                MixesScreen(
                    MixesUiState(supported = true, presets = listOf(preset)),
                    "",
                    "",
                    "",
                    MixesActions(onGeneratePreset = { pickedId = it.id }),
                )
            }
        }
        compose.onNodeWithText("Made for you").assertIsDisplayed()
        compose.onNodeWithText("Heavy Rotation").performClick()
        assertEquals("heavy-rotation", pickedId)
    }
}
