package com.vitasense.biosensemothers.data

import android.content.Context
import kotlinx.coroutines.flow.Flow

class PatientRepository(context: Context) {
    private val db = AppDatabase.getInstance(context)
    private val patientDao = db.patientDao()
    private val measurementDao = db.measurementDao()

    fun observePatients(): Flow<List<Patient>> = patientDao.observeAll()

    fun observePatient(patientId: Int): Flow<Patient?> = patientDao.observeById(patientId)

    suspend fun getPatient(patientId: Int): Patient? = patientDao.getById(patientId)

    suspend fun getPatientByName(name: String): Patient? = patientDao.getByName(name)

    fun observeLatestMeasurement(patientId: Int): Flow<Measurement?> =
        measurementDao.observeLatestForPatient(patientId)

    fun observeMeasurements(patientId: Int): Flow<List<Measurement>> =
        measurementDao.observeForPatient(patientId)

    suspend fun getRecentMeasurements(patientId: Int, limit: Int = 5): List<Measurement> =
        measurementDao.getRecentForPatient(patientId, limit)

    suspend fun getMeasurementsSince(patientId: Int, sinceMillis: Long): List<Measurement> =
        measurementDao.getSince(patientId, sinceMillis)

    suspend fun addPatient(patient: Patient): Long = patientDao.insert(patient)

    suspend fun updatePatient(patient: Patient) = patientDao.update(patient)

    suspend fun deletePatient(patient: Patient) = patientDao.delete(patient)

    suspend fun addMeasurement(measurement: Measurement): Long =
        measurementDao.insert(measurement)
}
