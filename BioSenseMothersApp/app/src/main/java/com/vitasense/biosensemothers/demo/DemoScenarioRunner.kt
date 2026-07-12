package com.vitasense.biosensemothers.demo

import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.Patient
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.model.MeowsCalculator
import com.vitasense.biosensemothers.model.RiskLevel
import kotlinx.coroutines.flow.first

// Injecte les valeurs scriptées d'un scénario de démo comme s'il s'agissait
// d'une mesure reçue par BLE, sur la première patiente du dashboard (ou une
// patiente de démonstration créée à la volée s'il n'en existe aucune).
object DemoScenarioRunner {

    suspend fun applyToFirstPatient(
        repository: PatientRepository,
        scenario: DemoScenario
    ): RiskLevel {
        val patients = repository.observePatients().first()
        val patient = patients.firstOrNull() ?: run {
            val newId = repository.addPatient(
                Patient(
                    name = "Patiente Démo",
                    gestationalWeekAge = 28,
                    dueDate = "2026-11-01",
                    gravidity = 1,
                    parity = 0,
                    bloodType = "O+"
                )
            )
            repository.getPatient(newId.toInt())!!
        }

        // Le score et le niveau de risque affichés sont toujours calculés par
        // MeowsCalculator à partir des constantes du scénario, jamais codés
        // en dur : ce qui est montré à l'écran est le résultat de la formule.
        val meows = MeowsCalculator.compute(
            bpm = scenario.bpm,
            spo2 = scenario.spo2,
            tempC = scenario.temperature,
            respiratoryRate = scenario.respiratoryRate,
            systolicBp = scenario.systolic
        )

        repository.addMeasurement(
            Measurement(
                patientId = patient.id,
                bpm = scenario.bpm,
                spo2 = scenario.spo2,
                temperature = scenario.temperature,
                respiratoryRate = scenario.respiratoryRate,
                hrv = scenario.hrv,
                meowsScore = meows.score,
                riskLevel = meows.risk.label,
                bloodPressureSystolic = scenario.systolic,
                bloodPressureDiastolic = scenario.diastolic,
                notes = "Mode Démo : ${scenario.title}"
            )
        )

        return meows.risk
    }
}
