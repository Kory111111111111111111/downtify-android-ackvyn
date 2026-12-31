package com.henriquesebastiao.downtify.core.data.settings

import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.core.model.NormalizationLevel
import com.henriquesebastiao.downtify.core.model.OfflinePlanner
import com.henriquesebastiao.downtify.core.model.ReadAheadPolicy
import com.henriquesebastiao.downtify.core.model.StreamQuality

enum class ThemeMode { System, Dark, Light }

/** Which Cast engine to use: Auto uses GMS Cast when available and falls back to Native CastV2. */
enum class CastEngine { Auto, Native }

/** Selectable adaptive/themed launcher icon style (all support Android 13+ Material You monochrome). */
enum class AppIcon { Classic, Pulse, Vinyl, Ackvyn, Wavfin }

/** Action performed when swiping a track row left or right. */
enum class TrackSwipeAction { None, AddToQueue, ToggleLike, FindSimilar, GoToArtist, GoToAlbum }

/** Artwork style shown on the Now Playing screen. */
enum class PlayerArtworkStyle { Cover, Vinyl }

enum class LibraryLayout { Grid, List }

enum class LibrarySort {
    RecentlyAdded,
    Alphabetical,
    Artist,
    ;

    /** The order a sort starts in when picked: newest first for the date added, A to Z for names. */
    val descendingByDefault: Boolean get() = this == RecentlyAdded
}

data class UserSettings(
    val theme: ThemeMode = ThemeMode.System,
    /** Material You wallpaper colors instead of Downtify green. Off by default. */
    val dynamicColor: Boolean = false,
    /** True black instead of the dark gray in the dark theme, for OLED screens. Off by default. */
    val amoled: Boolean = false,
    val font: AppFont = AppFont.Default,
    /** The navigation bar floats as a pill over the content; off (default), it spans the screen's width. */
    val floatingNavBar: Boolean = false,
    val wifiQuality: StreamQuality = StreamQuality.Original,
    val mobileQuality: StreamQuality = StreamQuality.MobileDefault,
    val normalizeVolume: Boolean = false,
    val normalizationLevel: NormalizationLevel = NormalizationLevel.Normal,
    val libraryLayout: LibraryLayout = LibraryLayout.Grid,
    val librarySort: LibrarySort = LibrarySort.RecentlyAdded,
    /** Z to A, oldest first: the reverse of the sort's own order is up to the user. */
    val librarySortDescending: Boolean = librarySort.descendingByDefault,
    /** Offline copies wait for an unmetered network. */
    val downloadWifiOnly: Boolean = true,
    /** Most bytes offline copies may take; [OfflinePlanner.UNLIMITED] for no limit. */
    val offlineLimitBytes: Long = DEFAULT_OFFLINE_LIMIT,
    /** Persisted SAF tree for offline media, or null for Android/media/<package>. */
    val offlineDirectoryUri: String? = null,
    val readAhead: ReadAheadPolicy = ReadAheadPolicy(),
    /** Periodically check GitHub releases and notify when a newer APK is available. */
    val autoCheckUpdates: Boolean = true,
    /** Cast backend preference: Auto (GMS with Native CastV2 fallback) or forced Native CastV2. */
    val castEngine: CastEngine = CastEngine.Auto,
    /** Custom order of Library tabs (names of LibraryTab entries). */
    val libraryTabOrder: List<String> = DEFAULT_LIBRARY_TAB_ORDER,
    /** Selected M3E launcher icon style. */
    val appIcon: AppIcon = AppIcon.Classic,
    /** Master switch for horizontal swipe gestures on track rows and the queue. */
    val swipeGesturesEnabled: Boolean = true,
    /** Action triggered when swiping a track row right (start-to-end). */
    val swipeRightAction: TrackSwipeAction = TrackSwipeAction.AddToQueue,
    /** Action triggered when swiping a track row left (end-to-start). */
    val swipeLeftAction: TrackSwipeAction = TrackSwipeAction.ToggleLike,
    /** Now Playing artwork style: classic square album cover or spinning jukebox vinyl record. */
    val playerArtworkStyle: PlayerArtworkStyle = PlayerArtworkStyle.Cover,
    /** Whether vinyl records subtly accumulate wear marks with repeated listens. */
    val vinylWearEnabled: Boolean = true,
    /** Whether Now Playing shows verbose streaming source and read-ahead buffer lines under controls. */
    val showPlaybackDetails: Boolean = false,
    /** Whether the floating play/pause and seek-bar pill shows over the bottom of the Lyrics screen. */
    val showLyricsControls: Boolean = false,
) {
    companion object {
        const val DEFAULT_OFFLINE_LIMIT = 8_000_000_000L
        val DEFAULT_LIBRARY_TAB_ORDER = listOf("Playlists", "Songs", "Albums", "Artists")

        /** The choices Settings offers, in bytes (decimal GB, like the system's storage screen). */
        val OFFLINE_LIMITS = listOf(1L, 2L, 4L, 8L, 16L, 32L, 64L).map { it * 1_000_000_000L } +
            OfflinePlanner.UNLIMITED
    }
}
