package com.vitasense.biosensemothers.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "measurements")
data class Measurement(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val patientId: Int,
    val timestamp: Long = System.currentTimeMillis(),
    // Capteurs automatiques
    val bpm: Int,
    val spo2: Int,
    val temperature: Float,
    val respiratoryRate: Int,
    val hrv: Int,
    val meowsScore: Int,
    val riskLevel: String,            // "green", "orange", "red"
    // Saisies manuelles
    val bloodPressureSystolic: Int? = null,   // mmHg (brassard BT ou saisie manuelle)
    val bloodPressureDiastolic: Int? = null,
    val bloodGlucose: Float? = null,          // mmol/L
    val weight: Float? = null,                // kg
    val hasEdema: Boolean? = null,
    val fetalMovements: Int? = null,          // nombre en 2h
    val hemoglobin: Float? = null,            // g/dL
    val notes: String? = null,
    // true si injectée par le Mode Démo (jamais une vraie mesure capteur/saisie) :
    // permet de la distinguer visuellement et de ne jamais la confondre avec
    // le suivi réel d'une patiente.
    val isDemo: Boolean = false
)
