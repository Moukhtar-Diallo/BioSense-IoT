package com.vitasense.biosensemothers.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PatientDao {
    @Query("SELECT * FROM patients ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Patient>>

    @Query("SELECT * FROM patients WHERE id = :patientId")
    fun observeById(patientId: Int): Flow<Patient?>

    @Query("SELECT * FROM patients WHERE id = :patientId")
    suspend fun getById(patientId: Int): Patient?

    @Query("SELECT * FROM patients WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): Patient?

    @Insert
    suspend fun insert(patient: Patient): Long

    @Update
    suspend fun update(patient: Patient)

    @Delete
    suspend fun delete(patient: Patient)
}
