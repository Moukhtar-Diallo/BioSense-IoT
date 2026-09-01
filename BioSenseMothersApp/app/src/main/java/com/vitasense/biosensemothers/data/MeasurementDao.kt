package com.vitasense.biosensemothers.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MeasurementDao {
    @Query("SELECT * FROM measurements WHERE patientId = :patientId ORDER BY timestamp DESC")
    fun observeForPatient(patientId: Int): Flow<List<Measurement>>

    @Query("SELECT * FROM measurements WHERE patientId = :patientId ORDER BY timestamp DESC LIMIT 1")
    fun observeLatestForPatient(patientId: Int): Flow<Measurement?>

    @Query("SELECT * FROM measurements WHERE patientId = :patientId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecentForPatient(patientId: Int, limit: Int): List<Measurement>

    @Query("SELECT * FROM measurements WHERE patientId = :patientId AND timestamp >= :sinceMillis ORDER BY timestamp ASC")
    suspend fun getSince(patientId: Int, sinceMillis: Long): List<Measurement>

    @Insert
    suspend fun insert(measurement: Measurement): Long
}
