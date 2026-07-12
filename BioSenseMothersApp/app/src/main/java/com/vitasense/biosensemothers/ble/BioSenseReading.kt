package com.vitasense.biosensemothers.ble

import com.google.gson.annotations.SerializedName

// Miroir du JSON publié par BLEManagerMothers.h côté firmware :
// { "bpm":0, "spo2":0, "temp":0.0, "fr":0, "hrv":0, "meows":0, "risk":"green", "battery":0, "finger":false, "sqi":false, "spo2_cal":false }
data class BioSenseReading(
    @SerializedName("bpm") val bpm: Int = 0,
    @SerializedName("spo2") val spo2: Int = 0,
    @SerializedName("temp") val temp: Float = 0f,
    @SerializedName("fr") val fr: Int = 0,
    @SerializedName("hrv") val hrv: Int = 0,
    @SerializedName("meows") val meows: Int = 0,
    @SerializedName("risk") val risk: String = "green",
    @SerializedName("battery") val battery: Int = 0,
    @SerializedName("finger") val finger: Boolean = false,
    // Signal Quality Index : false si le doigt est présent mais le signal
    // est jugé trop bruité (mouvement) pour que bpm/spo2/fr/hrv soient
    // fiables. Absent sur d'anciennes versions du firmware -> défaut true
    // pour ne pas casser la compatibilité (mais alors non garanti).
    @SerializedName("sqi") val signalReliable: Boolean = true,
    // Miroir de SPO2_CALIBRATED côté firmware : false tant que la formule
    // SpO2 = SPO2_CAL_A - SPO2_CAL_B*R n'a pas été calibrée contre un
    // oxymètre de référence. Piloté dynamiquement l'affichage du disclaimer
    // (cf. PatientDetailActivity) plutôt qu'un texte toujours affiché.
    @SerializedName("spo2_cal") val spo2Calibrated: Boolean = false
)
