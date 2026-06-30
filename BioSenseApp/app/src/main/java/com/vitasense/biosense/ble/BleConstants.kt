package com.vitasense.biosense.ble

import java.util.UUID

object BleConstants {
    const val DEVICE_NAME = "BioSense_IoT"

    val SERVICE_HR    = UUID.fromString("0000180D-0000-1000-8000-00805f9b34fb")
    val CHAR_HR       = UUID.fromString("00002A37-0000-1000-8000-00805f9b34fb")
    val CHAR_TEMP     = UUID.fromString("00002A1C-0000-1000-8000-00805f9b34fb")
    val CHAR_SPO2     = UUID.fromString("00002A5E-0000-1000-8000-00805f9b34fb")
    val CHAR_STATUS   = UUID.fromString("12345678-1234-1234-1234-123456789ABC")

    // Client Characteristic Configuration Descriptor
    val CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Broadcast actions (LocalBroadcastManager)
    const val ACTION_GATT_CONNECTED    = "biosense.GATT_CONNECTED"
    const val ACTION_GATT_DISCONNECTED = "biosense.GATT_DISCONNECTED"
    const val ACTION_DATA_AVAILABLE    = "biosense.DATA_AVAILABLE"

    // Extras
    const val EXTRA_BPM   = "bpm"
    const val EXTRA_SPO2  = "spo2"
    const val EXTRA_TEMP  = "temp"
    const val EXTRA_HRV   = "hrv"
    const val EXTRA_RISK  = "risk"
    const val EXTRA_FINGER = "finger"
}
