package com.vitasense.biosensemothers.ble

import com.vitasense.biosensemothers.data.Measurement

// Transformations pures JSON-BLE -> domaine, sans dépendance Room/Android.
// Extraites de MainActivity pour être testables en JVM pur (cf.
// BleReplayPipelineTest.kt : "test de bout en bout sans radio" qui rejoue
// un JSON enregistré et vérifie tout le pipeline parsing -> Measurement).

// Une lecture n'est exploitable que si un doigt est détecté ET que le
// signal est jugé fiable (cf. isSignalReliable() côté firmware).
fun BioSenseReading.isUsable(): Boolean = finger && signalReliable

fun BioSenseReading.toMeasurement(patientId: Int): Measurement = Measurement(
    patientId = patientId,
    bpm = bpm,
    spo2 = spo2,
    temperature = temp,
    respiratoryRate = fr,
    hrv = hrv,
    meowsScore = meows,
    riskLevel = risk,
    spo2Calibrated = spo2Calibrated
)
