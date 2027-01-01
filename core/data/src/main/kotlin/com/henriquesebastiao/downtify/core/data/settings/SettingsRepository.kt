package com.henriquesebastiao.downtify.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.core.model.NormalizationLevel
import com.henriquesebastiao.downtify.core.model.ReadAheadPolicy
import com.henriquesebastiao.downtify.core.model.StreamQuality
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// One cohesive preferences API; each setting has a deliberately explicit setter.
@Suppress("TooManyFunctions")
@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) {
    val settings: Flow<UserSettings> = store.data.map { prefs ->
        val defaults = UserSettings()
        val sort = enumOr(prefs[LIBRARY_SORT], defaults.librarySort)
        UserSettings(
            theme = enumOr(prefs[THEME], defaults.theme),
            dynamicColor = prefs[DYNAMIC_COLOR] ?: defaults.dynamicColor,
            amoled = prefs[AMOLED] ?: defaults.amoled,
            font = AppFont.of(prefs[FONT]),
            floatingNavBar = prefs[FLOATING_NAV_BAR] ?: defaults.floatingNavBar,
            wifiQuality = StreamQuality.decode(prefs[WIFI_QUALITY]) ?: defaults.wifiQuality,
            mobileQuality = StreamQuality.decode(prefs[MOBILE_QUALITY]) ?: defaults.mobileQuality,
            normalizeVolume = prefs[NORMALIZE_VOLUME] ?: defaults.normalizeVolume,
            normalizationLevel = enumOr(prefs[NORMALIZATION_LEVEL], defaults.normalizationLevel),
            libraryLayout = enumOr(prefs[LIBRARY_LAYOUT], defaults.libraryLayout),
            librarySort = sort,
            // Saved only once the user flips it; until then each sort keeps its own order.
            librarySortDescending = prefs[LIBRARY_SORT_DESCENDING] ?: sort.descendingByDefault,
            downloadWifiOnly = prefs[DOWNLOAD_WIFI_ONLY] ?: defaults.downloadWifiOnly,
            offlineLimitBytes = prefs[OFFLINE_LIMIT] ?: defaults.offlineLimitBytes,
            offlineDirectoryUri = prefs[OFFLINE_DIRECTORY_URI],
            readAhead = ReadAheadPolicy(
                prefs[READ_AHEAD] ?: defaults.readAhead.tracks,
                prefs[STREAM_CACHE_MB] ?: defaults.readAhead.cacheMb,
                prefs[READ_AHEAD_MOBILE] ?: defaults.readAhead.mobile,
            ).normalized(),
            autoCheckUpdates = prefs[AUTO_CHECK_UPDATES] ?: defaults.autoCheckUpdates,
            castEngine = enumOr(prefs[CAST_ENGINE], defaults.castEngine),
            libraryTabOrder = normalizeTabOrder(prefs[LIBRARY_TAB_ORDER]),
            appIcon = enumOr(prefs[APP_ICON], defaults.appIcon),
            swipeGesturesEnabled = prefs[SWIPE_GESTURES_ENABLED] ?: defaults.swipeGesturesEnabled,
            swipeRightAction = enumOr(prefs[SWIPE_RIGHT_ACTION], defaults.swipeRightAction),
            swipeLeftAction = enumOr(prefs[SWIPE_LEFT_ACTION], defaults.swipeLeftAction),
            playerArtworkStyle = enumOr(prefs[PLAYER_ARTWORK_STYLE], defaults.playerArtworkStyle),
            vinylWearEnabled = prefs[VINYL_WEAR_ENABLED] ?: defaults.vinylWearEnabled,
            showPlaybackDetails = prefs[SHOW_PLAYBACK_DETAILS] ?: defaults.showPlaybackDetails,
            showLyricsControls = prefs[SHOW_LYRICS_CONTROLS] ?: defaults.showLyricsControls,
        )
    }

    suspend fun setTheme(value: ThemeMode) {
        store.edit { it[THEME] = value.name }
    }

    suspend fun setDynamicColor(value: Boolean) {
        store.edit { it[DYNAMIC_COLOR] = value }
    }

    suspend fun setAmoled(value: Boolean) {
        store.edit { it[AMOLED] = value }
    }

    suspend fun setFont(value: AppFont) {
        store.edit { it[FONT] = value.name }
    }

    suspend fun setFloatingNavBar(value: Boolean) {
        store.edit { it[FLOATING_NAV_BAR] = value }
    }

    suspend fun setWifiQuality(value: StreamQuality) {
        store.edit { it[WIFI_QUALITY] = value.encode() }
    }

    suspend fun setMobileQuality(value: StreamQuality) {
        store.edit { it[MOBILE_QUALITY] = value.encode() }
    }

    suspend fun setNormalizeVolume(value: Boolean) {
        store.edit { it[NORMALIZE_VOLUME] = value }
    }

    suspend fun setNormalizationLevel(value: NormalizationLevel) {
        store.edit { it[NORMALIZATION_LEVEL] = value.name }
    }

    suspend fun setLibraryLayout(value: LibraryLayout) {
        store.edit { it[LIBRARY_LAYOUT] = value.name }
    }

    /** Picking another sort starts it in its own order (see [LibrarySort.descendingByDefault]). */
    suspend fun setLibrarySort(value: LibrarySort) {
        store.edit { prefs ->
            if (enumOr(prefs[LIBRARY_SORT], UserSettings().librarySort) != value) prefs.remove(LIBRARY_SORT_DESCENDING)
            prefs[LIBRARY_SORT] = value.name
        }
    }

    suspend fun setLibrarySortDescending(value: Boolean) {
        store.edit { it[LIBRARY_SORT_DESCENDING] = value }
    }

    suspend fun setDownloadWifiOnly(value: Boolean) {
        store.edit { it[DOWNLOAD_WIFI_ONLY] = value }
    }

    suspend fun setOfflineLimit(bytes: Long) {
        store.edit { it[OFFLINE_LIMIT] = bytes }
    }

    suspend fun setOfflineDirectory(uri: String?) {
        store.edit { prefs ->
            if (uri == null) prefs.remove(OFFLINE_DIRECTORY_URI) else prefs[OFFLINE_DIRECTORY_URI] = uri
        }
    }

    suspend fun setReadAhead(tracks: Int) {
        store.edit { it[READ_AHEAD] = tracks.coerceIn(0, ReadAheadPolicy.MAX_TRACKS) }
    }

    suspend fun setStreamCacheMb(mb: Int) {
        store.edit { it[STREAM_CACHE_MB] = ReadAheadPolicy(cacheMb = mb).normalized().cacheMb }
    }

    suspend fun setReadAheadMobile(enabled: Boolean) {
        store.edit { it[READ_AHEAD_MOBILE] = enabled }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        store.edit { it[AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setCastEngine(value: CastEngine) {
        store.edit { it[CAST_ENGINE] = value.name }
    }

    suspend fun setAppIcon(value: AppIcon) {
        store.edit { it[APP_ICON] = value.name }
    }

    suspend fun setSwipeGesturesEnabled(enabled: Boolean) {
        store.edit { it[SWIPE_GESTURES_ENABLED] = enabled }
    }

    suspend fun setSwipeRightAction(value: TrackSwipeAction) {
        store.edit { it[SWIPE_RIGHT_ACTION] = value.name }
    }

    suspend fun setSwipeLeftAction(value: TrackSwipeAction) {
        store.edit { it[SWIPE_LEFT_ACTION] = value.name }
    }

    suspend fun setPlayerArtworkStyle(value: PlayerArtworkStyle) {
        store.edit { it[PLAYER_ARTWORK_STYLE] = value.name }
    }

    suspend fun setVinylWearEnabled(enabled: Boolean) {
        store.edit { it[VINYL_WEAR_ENABLED] = enabled }
    }

    suspend fun setShowPlaybackDetails(enabled: Boolean) {
        store.edit { it[SHOW_PLAYBACK_DETAILS] = enabled }
    }

    suspend fun setShowLyricsControls(enabled: Boolean) {
        store.edit { it[SHOW_LYRICS_CONTROLS] = enabled }
    }

    suspend fun setLibraryTabOrder(order: List<String>) {
        val normalized = normalizeTabOrder(order.joinToString(","))
        store.edit { it[LIBRARY_TAB_ORDER] = normalized.joinToString(",") }
    }

    private fun normalizeTabOrder(raw: String?): List<String> {
        val defaults = UserSettings.DEFAULT_LIBRARY_TAB_ORDER
        if (raw.isNullOrBlank()) return defaults
        val parsed = raw.split(',').map { it.trim() }.filter { it in defaults }.distinct()
        return parsed + defaults.filterNot { it in parsed }
    }

    /** A stable id for this install, sent as the WebSocket's `client_id`. */
    suspend fun clientId(): String {
        store.data.first()[CLIENT_ID]?.let { return it }
        val id = UUID.randomUUID().toString()
        store.edit { if (it[CLIENT_ID] == null) it[CLIENT_ID] = id }
        return store.data.first()[CLIENT_ID] ?: id
    }

    private inline fun <reified E : Enum<E>> enumOr(value: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == value } ?: default

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val AMOLED = booleanPreferencesKey("amoled")
        val FONT = stringPreferencesKey("font")
        val FLOATING_NAV_BAR = booleanPreferencesKey("floating_nav_bar")
        val WIFI_QUALITY = stringPreferencesKey("wifi_quality")
        val MOBILE_QUALITY = stringPreferencesKey("mobile_quality")
        val NORMALIZE_VOLUME = booleanPreferencesKey("normalize_volume")
        val NORMALIZATION_LEVEL = stringPreferencesKey("normalization_level")
        val LIBRARY_LAYOUT = stringPreferencesKey("library_layout")
        val LIBRARY_SORT = stringPreferencesKey("library_sort")
        val LIBRARY_SORT_DESCENDING = booleanPreferencesKey("library_sort_descending")
        val CLIENT_ID = stringPreferencesKey("client_id")
        val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        val OFFLINE_LIMIT = longPreferencesKey("offline_limit_bytes")
        val OFFLINE_DIRECTORY_URI = stringPreferencesKey("offline_directory_uri")
        val READ_AHEAD = intPreferencesKey("read_ahead_tracks")
        val STREAM_CACHE_MB = intPreferencesKey("stream_cache_mb")
        val READ_AHEAD_MOBILE = booleanPreferencesKey("read_ahead_mobile")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val CAST_ENGINE = stringPreferencesKey("cast_engine")
        val LIBRARY_TAB_ORDER = stringPreferencesKey("library_tab_order")
        val APP_ICON = stringPreferencesKey("app_icon")
        val SWIPE_GESTURES_ENABLED = booleanPreferencesKey("swipe_gestures_enabled")
        val SWIPE_RIGHT_ACTION = stringPreferencesKey("swipe_right_action")
        val SWIPE_LEFT_ACTION = stringPreferencesKey("swipe_left_action")
        val PLAYER_ARTWORK_STYLE = stringPreferencesKey("player_artwork_style")
        val VINYL_WEAR_ENABLED = booleanPreferencesKey("vinyl_wear_enabled")
        val SHOW_PLAYBACK_DETAILS = booleanPreferencesKey("show_playback_details")
        val SHOW_LYRICS_CONTROLS = booleanPreferencesKey("show_lyrics_controls")
    }
}
