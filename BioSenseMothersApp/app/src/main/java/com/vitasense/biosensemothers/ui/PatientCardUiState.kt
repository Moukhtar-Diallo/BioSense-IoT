package com.vitasense.biosensemothers.ui

import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.Patient

data class PatientCardUiState(
    val patient: Patient,
    val latest: Measurement?,
    val bpmTrend: Trend,
    val tempTrend: Trend
) {
    companion object {
        private const val BPM_TREND_THRESHOLD = 3f
        private const val TEMP_TREND_THRESHOLD = 0.2f

        fun from(patient: Patient, recentMeasurements: List<Measurement>): PatientCardUiState {
            // recentMeasurements attendu trié du plus récent au plus ancien
            val latest = recentMeasurements.firstOrNull()
            val lastThree = recentMeasurements.take(3)

            val bpmTrend = if (lastThree.size >= 2) {
                Trend.fromValues(
                    lastThree.first().bpm.toFloat(),
                    lastThree.last().bpm.toFloat(),
                    BPM_TREND_THRESHOLD
                )
            } else Trend.STABLE

            val tempTrend = if (lastThree.size >= 2) {
                Trend.fromValues(
                    lastThree.first().temperature,
                    lastThree.last().temperature,
                    TEMP_TREND_THRESHOLD
                )
            } else Trend.STABLE

            return PatientCardUiState(patient, latest, bpmTrend, tempTrend)
        }
    }
}
