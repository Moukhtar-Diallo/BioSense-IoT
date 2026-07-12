package com.vitasense.biosensemothers.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "patients")
data class Patient(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val gestationalWeekAge: Int,      // semaines d'aménorrhée
    val dueDate: String,              // date prévue accouchement (ISO 8601)
    val gravidity: Int,               // nombre de grossesses
    val parity: Int,                  // nombre d'accouchements
    val bloodType: String,
    val createdAt: Long = System.currentTimeMillis()
)
