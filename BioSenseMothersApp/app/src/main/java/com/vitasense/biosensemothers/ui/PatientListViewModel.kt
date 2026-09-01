package com.vitasense.biosensemothers.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.Patient
import com.vitasense.biosensemothers.data.PatientRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class PatientListViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PatientRepository(application)

    @OptIn(ExperimentalCoroutinesApi::class)
    val dashboard: StateFlow<List<PatientCardUiState>> = repository.observePatients()
        .flatMapLatest { patients ->
            if (patients.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(patients.map { patient -> measurementsFlow(patient) }) { states ->
                    states.toList()
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun measurementsFlow(patient: Patient): Flow<PatientCardUiState> =
        repository.observeMeasurements(patient.id).map { measurements: List<Measurement> ->
            PatientCardUiState.from(patient, measurements)
        }
}
