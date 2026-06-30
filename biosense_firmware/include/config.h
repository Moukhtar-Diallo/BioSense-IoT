#pragma once

// ── I2C ──────────────────────────────────────────────────────────────────────
#define SDA_PIN        21
#define SCL_PIN        22
#define INT_MAX30102    4

// ── BLE ──────────────────────────────────────────────────────────────────────
#define BLE_DEVICE_NAME       "BioSense_IoT"

// Standard Heart Rate Service (0x180D)
#define HEART_RATE_SERVICE_UUID "0000180D-0000-1000-8000-00805f9b34fb"
// Heart Rate Measurement (0x2A37) – flags(1) + bpm(1)
#define HR_CHAR_UUID            "00002A37-0000-1000-8000-00805f9b34fb"
// Temperature Measurement (0x2A1C) – int16 = temp * 10
#define TEMP_CHAR_UUID          "00002A1C-0000-1000-8000-00805f9b34fb"
// Pulse Oximetry (0x2A5E) – uint8 percentage
#define SPO2_CHAR_UUID          "00002A5E-0000-1000-8000-00805f9b34fb"
// Custom status – JSON string {"hr":xx,"spo2":xx,"temp":xx.x,"hrv":xx,"risk":x,"finger":bool}
#define STATUS_CHAR_UUID        "12345678-1234-1234-1234-123456789ABC"

// ── Sampling ─────────────────────────────────────────────────────────────────
#define SAMPLE_RATE  100       // Hz (MAX30102 config)
#define BUFFER_SIZE  150       // samples in PPG ring buffer

// ── Alert thresholds ─────────────────────────────────────────────────────────
#define HR_MIN    50.0f        // bpm – below = bradycardie
#define HR_MAX   120.0f        // bpm – above = tachycardie
#define TEMP_MIN  35.0f        // °C
#define TEMP_MAX  38.5f        // °C
#define SPO2_MIN  94.0f        // % – below = hypoxie

// ── Power management ─────────────────────────────────────────────────────────
#define SLEEP_TIMEOUT_MS  10000UL   // 10 s sans doigt → veille légère
#define SLEEP_DURATION_US 5000000ULL // 5 s de veille
