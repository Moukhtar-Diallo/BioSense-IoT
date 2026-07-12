package com.vitasense.biosensemothers.ble

import com.vitasense.biosensemothers.model.RiskLevel

// Décision pure "que faire d'une lecture BLE" : filtrer les lectures non
// exploitables, persister les autres, et déclencher une alerte une seule
// fois par épisode de risque rouge (pas à chaque lecture tant qu'il reste
// rouge). Extrait de MainActivity pour être testable en JVM pur sans Room
// ni Android : cf. BlePipelineEndToEndTest.kt, qui prouve tout le trajet
// JSON -> décision -> callback de stockage -> callback d'alerte, sans
// connexion BLE réelle ni base de données réelle (fakes injectés).
class BleReadingIngestor(
    private val onMeasurement: suspend (patientId: Int, reading: BioSenseReading) -> Unit,
    private val onAlertTriggered: (patientId: Int) -> Unit
) {
    private val patientsCurrentlyAlerting = mutableSetOf<Int>()

    suspend fun ingest(reading: BioSenseReading, patientId: Int) {
        if (!reading.isUsable()) return

        onMeasurement(patientId, reading)

        if (reading.risk == RiskLevel.RED.label) {
            if (patientsCurrentlyAlerting.add(patientId)) {
                onAlertTriggered(patientId)
            }
        } else {
            patientsCurrentlyAlerting.remove(patientId)
        }
    }
}
