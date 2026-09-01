package com.vitasense.biosensemothers.demo

import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.Patient
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.model.MeowsCalculator
import com.vitasense.biosensemothers.model.RiskLevel

// Injecte les valeurs scriptées d'un scénario de démo comme s'il s'agissait
// d'une mesure reçue par BLE. Cible TOUJOURS une patiente de démonstration
// dédiée (jamais une vraie patiente du dashboard) : sans ça, du Mode Démo
// répété pourrait polluer l'historique/l'export PDF d'une vraie patiente
// avec des mesures fictives. La mesure est en plus marquée isDemo = true
// pour être identifiable sans ambiguïté partout où elle est affichée.
object DemoScenarioRunner {

    const val DEMO_PATIENT_NAME = "Patiente Démo"

    data class DemoResult(val patientId: Int, val risk: RiskLevel)

    suspend fun applyToFirstPatient(
        repository: PatientRepository,
        scenario: DemoScenario
    ): DemoResult {
        val patient = repository.getPatientByName(DEMO_PATIENT_NAME) ?: run {
            val newId = repository.addPatient(
                Patient(
                    name = DEMO_PATIENT_NAME,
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
                notes = "Mode Démo : ${scenario.title}",
                isDemo = true
            )
        )

        return DemoResult(patient.id, meows.risk)
    }
}
