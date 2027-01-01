package com.henriquesebastiao.downtify.core.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "mix_saves")
data class MixSaveEntity(@PrimaryKey val id: String, val owner: String, val payload: String, val createdAt: Long)

@Dao
interface MixSaveDao {
    @Query("SELECT * FROM mix_saves WHERE owner = :owner ORDER BY createdAt DESC")
    fun observe(owner: String): Flow<List<MixSaveEntity>>

    @Query("SELECT * FROM mix_saves WHERE id = :id")
    suspend fun get(id: String): MixSaveEntity?

    @Upsert
    suspend fun put(save: MixSaveEntity)

    @Query("UPDATE mix_saves SET payload = :payload WHERE id = :id")
    suspend fun checkpoint(id: String, payload: String)

    @Query("DELETE FROM mix_saves WHERE id = :id")
    suspend fun delete(id: String)
}
