#pragma once

// ─── Broches ────────────────────────────────────────────────────────────
#define SDA_PIN       21
#define SCL_PIN       22
#define INT_MAX30102  4

// ─── BLE ────────────────────────────────────────────────────────────────
#define BLE_DEVICE_NAME        "BioSense_Mothers"
#define SERVICE_UUID           "0000180D-0000-1000-8000-00805F9B34FB"
#define CHAR_HR_UUID           "00002A37-0000-1000-8000-00805F9B34FB"
#define CHAR_TEMP_UUID         "00002A1C-0000-1000-8000-00805F9B34FB"
#define CHAR_STATUS_UUID       "AAAA0001-1234-1234-1234-123456789ABC"
// JSON : { "bpm":0, "spo2":0, "temp":0.0, "fr":0, "hrv":0, "meows":0, "risk":"green", "battery":0, "finger":false }
#define BLE_PREFERRED_MTU      247   // >= taille du JSON de statut + marge

// ─── Acquisition PPG ────────────────────────────────────────────────────
#define SAMPLE_RATE   100      // Hz
#define BUFFER_SIZE   150      // échantillons (1.5 s à 100 Hz)
#define FR_WINDOW_SEC 30       // fenêtre d'analyse respiratoire

// ─── Détection présence doigt ───────────────────────────────────────────
#define FINGER_IR_THRESHOLD    50000
#define FINGER_ABSENT_SLEEP_MS 10000   // deep sleep après 10 s sans doigt

// ─── SEUILS OBSTÉTRICAUX (normes OMS + NICE + ACOG) ─────────────────────

// Fréquence cardiaque maternelle
#define HR_NORMAL_MIN    70    // bpm
#define HR_NORMAL_MAX    100   // bpm
#define HR_ALERT_LOW     50    // bradycardie sévère
#define HR_ALERT_HIGH    100   // tachycardie obstétricale
#define HR_CRITICAL_HIGH 120   // tachycardie sévère

// SpO2
#define SPO2_NORMAL_MIN  95    // % (standard grossesse > population générale)
#define SPO2_ALERT       94    // % → surveiller
#define SPO2_CRITICAL    90    // % → urgence

// Température corporelle
#define TEMP_LOW_CRITICAL  36.5f  // °C hypothermie → possible choc hémorragique
#define TEMP_NORMAL_MAX    37.5f  // °C
#define TEMP_ALERT         38.0f  // °C fièvre
#define TEMP_CRITICAL      39.0f  // °C fièvre haute

// Fréquence respiratoire (extraite du PPG)
#define FR_NORMAL_MIN 16       // /min
#define FR_NORMAL_MAX 22       // /min
#define FR_ALERT      25       // /min tachypnée → embolie / sepsis

// HRV
#define HRV_LOW_THRESHOLD 20   // RMSSD ms — valeur basse = stress autonome

// Score MEOWS (Modified Early Obstetric Warning Score)
// 0-2 = normal (vert), 3-4 = à surveiller (orange), >=5 = urgence (rouge)
#define MEOWS_GREEN  2
#define MEOWS_ORANGE 4

// ─── Alerte locale ──────────────────────────────────────────────────────
#define BUZZER_PIN     5
#define LED_ALERT_PIN  2
#define ALERT_DURATION_MS 3000

// ─── OLED ───────────────────────────────────────────────────────────────
#define OLED_WIDTH  128
#define OLED_HEIGHT 64
#define OLED_ADDR   0x3C
#define MLX90614_ADDR 0x5A
