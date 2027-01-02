package com.henriquesebastiao.downtify.feature.collection

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.henriquesebastiao.downtify.core.designsystem.theme.DowntifyTheme
import com.henriquesebastiao.downtify.core.model.CatalogSource
import com.henriquesebastiao.downtify.core.model.Playlist
import com.henriquesebastiao.downtify.core.model.RemoteSong
import com.henriquesebastiao.downtify.ui.common.PreviewData
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(qualifiers = "w360dp-h800dp")
@RunWith(AndroidJUnit4::class)
class CollectionScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val album = PreviewData.albums.first()
    private val state = CollectionUiState(
        loading = false,
        title = album.title,
        artist = album.artist,
        artistId = album.artistId,
        year = "2023",
        tracks = album.tracks,
    )

    private fun show(
        state: CollectionUiState,
        onPlay: (Int) -> Unit = {},
        onPlayOrPause: () -> Unit = {},
        onShuffle: () -> Unit = {},
        onToggleOffline: () -> Unit = {},
        onToggleFavorite: () -> Unit = {},
        onMakeEditable: () -> Unit = {},
        onAddSuggestion: (RemoteSong) -> Unit = {},
    ) {
        compose.setContent {
            DowntifyTheme {
                CollectionScreen(
                    state = state,
                    onArtist = {},
                    onPlay = onPlay,
                    onPlayOrPause = onPlayOrPause,
                    onShuffle = onShuffle,
                    onToggleOffline = onToggleOffline,
                    onToggleFavorite = onToggleFavorite,
                    onMakeEditable = onMakeEditable,
                    onAddSuggestion = onAddSuggestion,
                )
            }
        }
    }

    @Test
    fun theHeaderPlaysShufflesAndKeepsTheAlbumOffline() {
        var played = 0
        var shuffled = 0
        var offline = 0
        show(state, onPlayOrPause = { played++ }, onShuffle = { shuffled++ }, onToggleOffline = { offline++ })
        compose.onNodeWithContentDescription("Play ${album.title}").performClick()
        compose.onNodeWithContentDescription("Shuffle").performClick()
        compose.onNodeWithText("Download").performClick()
        assertEquals(listOf(1, 1, 1), listOf(played, shuffled, offline))
    }

    @Test
    fun whileItPlaysThePlayButtonPauses() {
        show(state.copy(isCurrentContext = true, isPlaying = true, currentTrackId = album.tracks.first().id))
        compose.onNodeWithContentDescription("Pause ${album.title}").assertExists()
    }

    @Test
    fun theDetailsAreTagsAndASongTapPlaysIt() {
        var played = -1
        show(state, onPlay = { played = it })
        compose.onNodeWithText("2023").assertExists()
        compose.onNodeWithText("${album.tracks.size} songs").assertExists()
        compose.onNodeWithText(album.tracks[1].displayTitle).performClick()
        assertEquals(1, played)
    }

    @Test
    fun aPlaylistTheServerCanPinOffersTheFavorite() {
        var toggled = 0
        val playlist =
            Playlist("mix", false, "", album.tracks.map { it.id }, favorite = false, favoriteSupported = true)
        show(state.copy(kind = CollectionKind.Playlist, playlist = playlist), onToggleFavorite = { toggled++ })
        compose.onNodeWithContentDescription("Add playlist to favorites").performClick()
        assertEquals(1, toggled)
    }

    @Test
    fun trackedPlaylistOffersMakeEditableCopy() {
        var converted = 0
        val playlist = Playlist("mix", false, "", album.tracks.map { it.id })
        show(
            state.copy(
                kind = CollectionKind.Playlist,
                title = "mix",
                playlist = playlist,
                isTracked = true,
                canDuplicateEditable = true,
            ),
            onMakeEditable = { converted += 1 },
        )
        compose.onNodeWithText("Edit").performClick()
        assertEquals(1, converted)
    }

    @Test
    fun editablePlaylistShowsBottomSuggestionsAndAddsTrack() {
        var addedId: String? = null
        val singleTrack = listOf(album.tracks.first())
        val playlist = Playlist("custom", false, "", singleTrack.map { it.id })
        val suggestion = RemoteSong(
            id = "yt-99",
            title = "Suggested Track",
            artists = listOf("Suggested Artist"),
            album = "Single",
            coverUrl = "",
            durationSeconds = 195,
            url = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            source = CatalogSource.YouTube,
            previewUrl = "",
            year = "2026",
            raw = "{}",
        )
        show(
            state.copy(
                kind = CollectionKind.Playlist,
                title = "custom",
                tracks = singleTrack,
                playlist = playlist,
                isEditable = true,
                suggestions = listOf(suggestion),
            ),
            onAddSuggestion = { addedId = it.id },
        )
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Suggested songs"))
        compose.onNodeWithText("Suggested songs").assertExists()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Suggested Track"))
        compose.onNodeWithText("Suggested Track").assertExists()
        compose.onNodeWithContentDescription("Add to playlist").performClick()
        assertEquals("yt-99", addedId)
    }

    @Test
    fun longPressOnTrackOpensContextMenu() {
        compose.setContent {
            DowntifyTheme {
                CollectionScreen(
                    state = state,
                    onArtist = {},
                    onPlay = {},
                    onPlayOrPause = {},
                    onShuffle = {},
                    trackActions = com.henriquesebastiao.downtify.ui.common.TrackActions(
                        onAddToQueue = {},
                    ),
                )
            }
        }
        compose.onNodeWithText(album.tracks.first().displayTitle).performTouchInput { longClick() }
        compose.onNodeWithText("Add to queue").assertExists()
    }
}
