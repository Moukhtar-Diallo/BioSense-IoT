#include <Arduino.h>
#include <Wire.h>
#include <esp_sleep.h>

#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <Adafruit_MLX90614.h>
#include "MAX30105.h"

#include "config.h"
#include "HeartRateProcessor.h"
#include "BLEManager.h"

// ── Périphériques ─────────────────────────────────────────────────────────────
#define OLED_W 128
#define OLED_H  64
Adafruit_SSD1306  display(OLED_W, OLED_H, &Wire, -1);
MAX30105          particleSensor;
Adafruit_MLX90614 mlx;

// ── Modules logiciels ─────────────────────────────────────────────────────────
HeartRateProcessor hrProc;
BLEManager         bleManager;

// ── État applicatif ───────────────────────────────────────────────────────────
float    gBPM   = 0.0f;
float    gSpO2  = 0.0f;
float    gTemp  = 0.0f;
float    gHRV   = 0.0f;
bool     gFinger = false;
uint32_t lastFingerMs   = 0;
uint32_t lastDisplayMs  = 0;
uint32_t lastBLEMs      = 0;
uint32_t lastTempMs     = 0;
uint32_t lastIR         = 0;

// ── Prototypes ────────────────────────────────────────────────────────────────
int  assessRisk(float bpm, float temp, float spo2);
void updateOLED();
String buildJSON(int risk);
void enterLightSleep();

// ─────────────────────────────────────────────────────────────────────────────
void setup() {
    Serial.begin(115200);
    Serial.println("\n====== BioSense IoT ======");

    Wire.begin(SDA_PIN, SCL_PIN);
    Wire.setClock(400000);  // I2C 400 kHz

    // ── OLED ─────────────────────────────────────────────────────────────────
    if (!display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) {
        Serial.println("[OLED] ERREUR : vérifier câblage I2C (0x3C)");
    } else {
        display.clearDisplay();
        display.setTextColor(SSD1306_WHITE);
        display.setTextSize(1);
        display.setCursor(20, 20);
        display.println("BioSense IoT");
        display.setCursor(25, 32);
        display.println("VitaSense");
        display.setCursor(10, 46);
        display.println("Initialisation...");
        display.display();
        delay(1500);
    }

    // ── MLX90614 ─────────────────────────────────────────────────────────────
    if (!mlx.begin()) {
        Serial.println("[MLX90614] ERREUR : capteur température absent (0x5A)");
    } else {
        Serial.printf("[MLX90614] OK – ambiant=%.1f°C\n", mlx.readAmbientTempC());
    }

    // ── MAX30102 ─────────────────────────────────────────────────────────────
    if (!particleSensor.begin(Wire, I2C_SPEED_FAST)) {
        Serial.println("[MAX30102] ERREUR : capteur PPG absent (0x57)");
    } else {
        //                         brightness  sampleAvg  ledMode  sampleRate  pulseWidth  adcRange
        particleSensor.setup(         60,          4,        2,       100,        411,       4096);
        particleSensor.setPulseAmplitudeRed(0x1F);
        particleSensor.setPulseAmplitudeIR(0x1F);
        particleSensor.setPulseAmplitudeGreen(0);
        Serial.println("[MAX30102] OK");
    }

    // ── BLE ──────────────────────────────────────────────────────────────────
    bleManager.begin();

    Serial.println("[BioSense] Prêt.");
}

// ─────────────────────────────────────────────────────────────────────────────
void loop() {
    uint32_t now = millis();

    // ── Lecture FIFO MAX30102 ─────────────────────────────────────────────────
    particleSensor.check();
    while (particleSensor.available()) {
        uint32_t ir  = particleSensor.getFIFOIR();
        uint32_t red = particleSensor.getFIFORed();
        lastIR = ir;
        hrProc.addSample(ir, red, millis());

        gFinger = hrProc.isFingerDetected(ir);
        if (gFinger) lastFingerMs = millis();

        particleSensor.nextSample();
    }

    // Extraire les valeurs calculées
    if (hrProc.isBPMValid()) gBPM  = hrProc.getBPM();
    gSpO2 = hrProc.getSpO2();
    gHRV  = hrProc.getHRV();

    // ── Lecture température toutes les 2 s ────────────────────────────────────
    if (now - lastTempMs >= 2000) {
        float t = mlx.readObjectTempC();
        if (t > 25.0f && t < 45.0f) gTemp = t;   // filtre lectures aberrantes
        lastTempMs = now;
    }

    // ── Mise à jour OLED toutes les 500 ms ────────────────────────────────────
    if (now - lastDisplayMs >= 500) {
        updateOLED();
        lastDisplayMs = now;
    }

    // ── Envoi BLE toutes les 1 s ──────────────────────────────────────────────
    if (bleManager.isConnected() && (now - lastBLEMs >= 1000)) {
        int risk = assessRisk(gBPM, gTemp, gSpO2);

        if (gBPM  > 0) bleManager.updateHR((uint8_t)constrain(gBPM, 0, 255));
        if (gTemp > 0) bleManager.updateTemperature(gTemp);
        if (gSpO2 > 0) bleManager.updateSpO2((uint8_t)constrain(gSpO2, 0, 100));
        bleManager.updateStatus(buildJSON(risk));

        lastBLEMs = now;
    }

    // ── Veille légère si pas de doigt depuis SLEEP_TIMEOUT_MS ─────────────────
    bool timeoutReached = (lastFingerMs > 0) &&
                          ((now - lastFingerMs) > SLEEP_TIMEOUT_MS);
    if (!gFinger && timeoutReached) {
        enterLightSleep();
    }
}

// ─────────────────────────────────────────────────────────────────────────────
int assessRisk(float bpm, float temp, float spo2) {
    int risk = 0;
    if (bpm  > 0 && (bpm  < HR_MIN   || bpm  > HR_MAX))   risk = max(risk, 2);
    if (temp > 0 && (temp < TEMP_MIN  || temp > TEMP_MAX)) risk = max(risk, 2);
    if (spo2 > 0 &&  spo2 < SPO2_MIN)                      risk = max(risk, 2);
    // Seuils intermédiaires (niveau "attention")
    if (risk < 2) {
        if (bpm  > 0 && (bpm  < 55.0f  || bpm  > 110.0f)) risk = max(risk, 1);
        if (temp > 0 && (temp < 36.0f  || temp >  37.8f))  risk = max(risk, 1);
        if (spo2 > 0 &&  spo2 < 96.0f)                     risk = max(risk, 1);
    }
    return risk;
}

// ─────────────────────────────────────────────────────────────────────────────
String buildJSON(int risk) {
    char buf[160];
    snprintf(buf, sizeof(buf),
        "{\"hr\":%.0f,\"spo2\":%.0f,\"temp\":%.1f,\"hrv\":%.0f,\"risk\":%d,\"finger\":%s}",
        gBPM, gSpO2, gTemp, gHRV, risk, gFinger ? "true" : "false");
    return String(buf);
}

// ─────────────────────────────────────────────────────────────────────────────
void updateOLED() {
    display.clearDisplay();
    display.setTextColor(SSD1306_WHITE);

    // ── Barre de titre ────────────────────────────────────────────────────────
    display.setTextSize(1);
    display.setCursor(0, 0);
    display.print("BioSense");
    display.setCursor(82, 0);
    display.print(bleManager.isConnected() ? "[BLE OK]" : "[BLE --]");
    display.drawLine(0, 9, 127, 9, SSD1306_WHITE);

    if (!gFinger) {
        display.setCursor(18, 24);
        display.print("Posez le doigt");
        display.setCursor(28, 36);
        display.print("sur le capteur");
        display.display();
        return;
    }

    // ── FC (grande police) ────────────────────────────────────────────────────
    display.setTextSize(2);
    display.setCursor(0, 12);
    if (gBPM > 0) display.print((int)gBPM);
    else           display.print("--");

    display.setTextSize(1);
    display.setCursor(30, 18);
    display.print("bpm");

    // ── SpO2 ─────────────────────────────────────────────────────────────────
    display.setCursor(72, 12);
    display.print("SpO2");
    display.setCursor(72, 22);
    if (gSpO2 > 0) { display.print((int)gSpO2); display.print("%"); }
    else             display.print("--%");

    display.drawLine(0, 31, 127, 31, SSD1306_WHITE);

    // ── Température ───────────────────────────────────────────────────────────
    display.setCursor(0, 34);
    display.print("Temp: ");
    if (gTemp > 0) { display.print(gTemp, 1); display.print("\xF8""C"); }
    else             display.print("--.-C");

    // ── HRV ───────────────────────────────────────────────────────────────────
    display.setCursor(72, 34);
    display.print("HRV:");
    display.setCursor(72, 44);
    display.print((int)gHRV);
    display.print("ms");

    display.drawLine(0, 53, 127, 53, SSD1306_WHITE);

    // ── Niveau de risque ──────────────────────────────────────────────────────
    display.setCursor(0, 56);
    int r = assessRisk(gBPM, gTemp, gSpO2);
    const char* labels[] = {"NORMAL", "ATTENTION", "ALERTE !"};
    display.print(labels[r]);

    display.display();
}

// ─────────────────────────────────────────────────────────────────────────────
void enterLightSleep() {
    Serial.println("[Power] Pas de doigt – veille légère 5 s");
    hrProc.reset();

    display.clearDisplay();
    display.setTextSize(1);
    display.setCursor(22, 28);
    display.print("En veille...");
    display.display();
    delay(100);

    esp_sleep_enable_timer_wakeup(SLEEP_DURATION_US);
    esp_light_sleep_start();

    // Réveil après 5 s
    lastFingerMs = millis();
    Serial.println("[Power] Réveil");
}
