package com.example.tc2007b.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "cached_data", primaryKeys = ["owner", "kind"])
data class CachedData(val owner: String, val kind: String, val contents: String)

@Entity(tableName = "pending_changes")
data class PendingChange(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val owner: String,
    val kind: String,
    val contents: String,
    val error: String = "",
)

@Dao
interface LocalDataDao {
    @Query("SELECT contents FROM cached_data WHERE owner = :owner AND kind = :kind")
    suspend fun cached(owner: String, kind: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCache(value: CachedData)

    @Query("DELETE FROM cached_data WHERE owner = :owner AND kind = :kind")
    suspend fun clearCache(owner: String, kind: String)

    @Insert
    suspend fun add(change: PendingChange): Long

    @Insert
    suspend fun addAll(changes: List<PendingChange>)

    @Query("SELECT * FROM pending_changes WHERE owner = :owner ORDER BY id")
    suspend fun pending(owner: String): List<PendingChange>

    @Query("DELETE FROM pending_changes WHERE owner = :owner AND id = :id")
    suspend fun remove(owner: String, id: Int)

    @Query("UPDATE pending_changes SET error = :error WHERE owner = :owner AND id = :id")
    suspend fun mark(owner: String, id: Int, error: String)
}

@Database(entities = [CachedData::class, PendingChange::class], version = 1, exportSchema = false)
abstract class LocalData : RoomDatabase() {
    abstract fun dao(): LocalDataDao

    companion object {
        @Volatile private var database: LocalData? = null

        fun open(context: Context): LocalData = database ?: synchronized(this) {
            database ?: Room.databaseBuilder(context.applicationContext, LocalData::class.java, "sonrisas")
                .build().also { database = it }
        }
    }
}
