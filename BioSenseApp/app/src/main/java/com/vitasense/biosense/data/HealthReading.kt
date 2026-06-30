package com.vitasense.biosense.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "health_readings")
data class HealthReading(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val bpm: Float = 0f,
    val spo2: Float = 0f,
    val temperature: Float = 0f,
    val hrv: Float = 0f,
    val riskLevel: Int = 0,
    val fingerDetected: Boolean = false
)
