package com.vitasense.biosense.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reading: HealthReading): Long

    @Query("SELECT * FROM health_readings ORDER BY timestamp DESC LIMIT :limit")
    fun getRecentReadings(limit: Int = 120): Flow<List<HealthReading>>

    @Query("SELECT * FROM health_readings WHERE timestamp > :since ORDER BY timestamp ASC")
    suspend fun getReadingsSince(since: Long): List<HealthReading>

    @Query("DELETE FROM health_readings WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("SELECT COUNT(*) FROM health_readings")
    suspend fun count(): Int
}

@Database(entities = [HealthReading::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {

    abstract fun healthDao(): HealthDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "biosense_db"
                ).build().also { INSTANCE = it }
            }
    }
}
