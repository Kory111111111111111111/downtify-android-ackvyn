package com.henriquesebastiao.downtify.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.henriquesebastiao.downtify.core.model.AppFont
import com.henriquesebastiao.downtify.core.model.NormalizationLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsPersistenceTest {
    private val store = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    @Test
    fun `all enum-backed customizations survive repository recreation`() = runTest {
        val writer = SettingsRepository(store)
        val reader = SettingsRepository(store)

        for (icon in AppIcon.entries) {
            writer.setAppIcon(icon)
            assertEquals(icon, reader.settings.first().appIcon)
        }
        for (theme in ThemeMode.entries) {
            writer.setTheme(theme)
            assertEquals(theme, reader.settings.first().theme)
        }
        for (engine in CastEngine.entries) {
            writer.setCastEngine(engine)
            assertEquals(engine, reader.settings.first().castEngine)
        }
        for (swipe in TrackSwipeAction.entries) {
            writer.setSwipeRightAction(swipe)
            writer.setSwipeLeftAction(swipe)
            val loaded = reader.settings.first()
            assertEquals(swipe, loaded.swipeRightAction)
            assertEquals(swipe, loaded.swipeLeftAction)
        }
        for (layout in LibraryLayout.entries) {
            writer.setLibraryLayout(layout)
            assertEquals(layout, reader.settings.first().libraryLayout)
        }
        for (sort in LibrarySort.entries) {
            writer.setLibrarySort(sort)
            assertEquals(sort, reader.settings.first().librarySort)
        }
        for (level in NormalizationLevel.entries) {
            writer.setNormalizationLevel(level)
            assertEquals(level, reader.settings.first().normalizationLevel)
        }
        for (font in AppFont.entries) {
            writer.setFont(font)
            assertEquals(font, reader.settings.first().font)
        }
    }
}
