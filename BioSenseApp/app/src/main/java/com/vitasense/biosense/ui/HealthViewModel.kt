package com.vitasense.biosense.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import com.vitasense.biosense.data.AppDatabase
import com.vitasense.biosense.data.HealthReading
import com.vitasense.biosense.model.RiskPredictor
import kotlinx.coroutines.launch
import java.util.ArrayDeque

data class HealthUiState(
    val bpm: Float = 0f,
    val spo2: Float = 0f,
    val temperature: Float = 0f,
    val hrv: Float = 0f,
    val riskLevel: Int = 0,
    val riskLabel: String = "NORMAL",
    val riskColorRes: Int = android.R.color.holo_green_dark,
    val fingerDetected: Boolean = false,
    val bleConnected: Boolean = false
)

class HealthViewModel(application: Application) : AndroidViewModel(application) {

    private val dao       = AppDatabase.getDatabase(application).healthDao()
    private val predictor = RiskPredictor(application)

    private val _live = MutableLiveData(HealthUiState())
    val live: LiveData<HealthUiState> = _live

    val history: LiveData<List<HealthReading>> =
        dao.getRecentReadings(120).asLiveData()

    private val bpmWindow = ArrayDeque<Float>(10)

    fun onBleConnected() {
        _live.postValue(_live.value?.copy(bleConnected = true))
    }

    fun onBleDisconnected() {
        _live.postValue(_live.value?.copy(bleConnected = false, fingerDetected = false))
    }

    fun onNewMeasurement(
        bpm: Float, spo2: Float, temp: Float,
        hrv: Float, finger: Boolean
    ) {
        viewModelScope.launch {
            if (bpm > 0f) {
                bpmWindow.addLast(bpm)
                if (bpmWindow.size > 10) bpmWindow.removeFirst()
            }
            val bpmAvg = if (bpmWindow.isNotEmpty()) bpmWindow.average().toFloat() else bpm

            val result = predictor.predict(bpm, bpmAvg, hrv, temp, spo2)

            _live.postValue(
                HealthUiState(
                    bpm            = bpm,
                    spo2           = spo2,
                    temperature    = temp,
                    hrv            = hrv,
                    riskLevel      = result.level,
                    riskLabel      = result.label,
                    riskColorRes   = result.colorRes,
                    fingerDetected = finger,
                    bleConnected   = _live.value?.bleConnected ?: false
                )
            )

            if (finger && bpm > 0f) {
                dao.insert(
                    HealthReading(
                        bpm            = bpm,
                        spo2           = spo2,
                        temperature    = temp,
                        hrv            = hrv,
                        riskLevel      = result.level,
                        fingerDetected = true
                    )
                )
                val weekAgo = System.currentTimeMillis() - 7 * 24 * 3600 * 1000L
                dao.deleteOlderThan(weekAgo)
            }
        }
    }

    override fun onCleared() {
        predictor.close()
        super.onCleared()
    }
}
