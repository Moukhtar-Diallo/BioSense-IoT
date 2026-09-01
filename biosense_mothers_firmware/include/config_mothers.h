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
// JSON : { "bpm":0, "spo2":0, "temp":0.0, "fr":0, "hrv":0, "meows":0, "risk":"green", "battery":0, "finger":false, "sqi":false, "spo2_cal":false }
// sqi (Signal Quality Index) : false si le doigt est présent mais le signal
// jugé trop bruité (mouvement) pour que bpm/spo2/fr/hrv soient fiables.
// spo2_cal : miroir de SPO2_CALIBRATED (cf. section SpO2 plus bas).
#define BLE_PREFERRED_MTU      247   // >= taille du JSON de statut + marge

// Chiffrement/bonding BLE : DÉSACTIVÉ par défaut. Les constantes vitales
// circulent aujourd'hui en clair sur le lien BLE (READ|NOTIFY sans
// chiffrement) — acceptable pour un prototype de hackathon mais pas pour un
// vrai déploiement clinique. Le code de bonding ci-dessous (BLEManagerMothers.h)
// est prêt mais n'a jamais pu être testé avec du vrai matériel dans cet
// environnement : le pairing BLE se comporte différemment selon le
// téléphone/l'OS et une régression y serait invisible jusqu'à la démo.
// Ne passer à 1 qu'après un test réel complet (scan + pairing + lecture),
// et jamais juste avant une présentation sans marge pour revenir en arrière.
#define BLE_REQUIRE_ENCRYPTION 0

// ─── Acquisition PPG ────────────────────────────────────────────────────
#define SAMPLE_RATE   100      // Hz
#define BUFFER_SIZE   150      // échantillons (1.5 s à 100 Hz)
#define FR_WINDOW_SEC 30       // fenêtre d'analyse respiratoire

// ─── Détection présence doigt ───────────────────────────────────────────
#define FINGER_IR_THRESHOLD    50000
#define FINGER_ABSENT_SLEEP_MS 10000   // deep sleep après 10 s sans doigt

// ─── Indice de qualité de signal (SQI) ──────────────────────────────────
// Un doigt présent ne garantit pas un signal exploitable (mouvement,
// pression insuffisante, mauvais contact). En dessous de ces seuils, les
// valeurs calculées (BPM/SpO2/FR/HRV) sont jugées non fiables et ne
// doivent pas être affichées comme des mesures valides.
#define SQI_MIN_PERFUSION_INDEX   0.002f  // AC_IR/DC_IR minimal (signal trop plat)
#define SQI_MAX_RR_CV             0.35f   // coefficient de variation max des RR (rythme trop irrégulier = artefact)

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
// SpO2 = SPO2_CAL_A - SPO2_CAL_B * R. Ces coefficients dépendent du
// capteur/de la peau et n'ont pas été validés contre un oxymètre de
// référence sur ce prototype (le dataset PhysioNet utilisé pour valider
// BPM/FR ne fournit qu'un seul canal PPG, pas les deux longueurs d'onde
// rouge/IR nécessaires). Ajuster A et B après une calibration réelle
// (méthode Bland-Altman contre un oxymètre médical certifié), puis passer
// SPO2_CALIBRATED à true — ce flag est republié dans le JSON BLE
// ("spo2_cal") pour que l'app affiche honnêtement l'état de calibration.
#define SPO2_CAL_A       110.0f
#define SPO2_CAL_B        25.0f
#define SPO2_CALIBRATED  false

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
