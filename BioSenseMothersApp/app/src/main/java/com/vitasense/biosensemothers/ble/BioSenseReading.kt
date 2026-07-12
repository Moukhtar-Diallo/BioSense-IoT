package com.vitasense.biosensemothers.ble

import com.google.gson.annotations.SerializedName

// Miroir du JSON publié par BLEManagerMothers.h côté firmware :
// { "bpm":0, "spo2":0, "temp":0.0, "fr":0, "hrv":0, "meows":0, "risk":"green", "battery":0, "finger":false }
data class BioSenseReading(
    @SerializedName("bpm") val bpm: Int = 0,
    @SerializedName("spo2") val spo2: Int = 0,
    @SerializedName("temp") val temp: Float = 0f,
    @SerializedName("fr") val fr: Int = 0,
    @SerializedName("hrv") val hrv: Int = 0,
    @SerializedName("meows") val meows: Int = 0,
    @SerializedName("risk") val risk: String = "green",
    @SerializedName("battery") val battery: Int = 0,
    @SerializedName("finger") val finger: Boolean = false
)
