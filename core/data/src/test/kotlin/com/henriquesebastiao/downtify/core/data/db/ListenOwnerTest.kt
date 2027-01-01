package com.henriquesebastiao.downtify.core.data.db

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListenOwnerTest {
    @Test
    fun migrateV6() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val name = "listen.db"
        context.deleteDatabase(name)
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        createFromSchema(file, schema = 6) { old ->
            old.execSQL("INSERT INTO pending_listens VALUES ('legacy', 't', '2026-01-01T00:00:00Z', 1)")
            old.execSQL("INSERT INTO offline_collections VALUES ('keep', 'Liked', '', 1)")
        }
        val db = Room.databaseBuilder(context, DowntifyDatabase::class.java, name).build()
        try {
            val dao = db.pendingListens()
            assertEquals("", dao.oldest(10).single().owner)
            dao.insert(PendingListenEntity("a", "t", "time", 2, "owner-a"))
            dao.insert(PendingListenEntity("b", "t", "time", 3, "owner-b"))
            assertEquals(listOf("a"), dao.oldestForOwner("owner-a", 10).map { it.playId })
            assertEquals(listOf("b"), dao.oldestForOwner("owner-b", 10).map { it.playId })
            assertEquals(1, db.offline().observeCollections().first().size)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
