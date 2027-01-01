package com.henriquesebastiao.downtify.core.data.db

import androidx.room.Room
import com.henriquesebastiao.downtify.core.data.mixes.MixSaveState
import com.henriquesebastiao.downtify.core.network.NetworkJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MixSaveMigrationTest {
    @Test
    fun `schema five migrates without dropping user preferences and pending save survives reopen`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "mix-save-migration.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        createFromSchema(file, schema = 5) { old ->
            old.execSQL("INSERT INTO lyrics_offsets VALUES ('track', 250)")
            old.execSQL("INSERT INTO offline_collections VALUES ('key', 'Playlist', 'Saved', 12)")
        }
        val state = MixSaveState("Mix", listOf("opaque payload"), playlist = "Mix", queued = true, added = setOf(0))
        fun open() = Room.databaseBuilder(context, DowntifyDatabase::class.java, name).build()
        val first = open()
        try {
            assertEquals(250L, first.lyricsOffsets().get("track"))
            first.mixSaves().put(MixSaveEntity("id", "owner", NetworkJson.encodeToString(state), 123))
        } finally {
            first.close()
        }
        val reopened = open()
        try {
            assertEquals(state, NetworkJson.decodeFromString<MixSaveState>(reopened.mixSaves().get("id")!!.payload))
            assertEquals(250L, reopened.lyricsOffsets().get("track"))
        } finally {
            reopened.close()
            context.deleteDatabase(name)
        }
    }
}
