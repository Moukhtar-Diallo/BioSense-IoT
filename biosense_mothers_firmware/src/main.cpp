#include <Arduino.h>
#include <Wire.h>
#include <MAX30105.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <Adafruit_MLX90614.h>

#include "config_mothers.h"
#include "HeartRateProcessor.h"
#include "MeowsCalculator.h"
#include "BLEManagerMothers.h"

// ─── Batterie ───────────────────────────────────────────────────────────
// Pont diviseur de tension LiPo -> GPIO34 (ADC1_CH6), non spécifié dans le
// câblage d'origine : à calibrer selon le pont diviseur réel utilisé.
#define BATTERY_ADC_PIN 34
#define BATTERY_V_MIN 3.3f
#define BATTERY_V_MAX 4.2f

MAX30105 particleSensor;
Adafruit_SSD1306 display(OLED_WIDTH, OLED_HEIGHT, &Wire, -1);
Adafruit_MLX90614 mlx = Adafruit_MLX90614();

HeartRateProcessor hrProcessor;
MeowsCalculator meowsCalc;
BLEManagerMothers bleManager;

// État partagé entre les deux tasks FreeRTOS, protégé par mutex.
SemaphoreHandle_t stateMutex;

struct SharedState {
  int bpm = 0;
  int spo2 = 0;
  float tempC = 0.0f;
  int fr = 0;
  int hrv = 0;
  int meowsScore = 0;
  String risk = "green";
  int batteryPct = 0;
  bool fingerPresent = false;
  bool signalReliable = false;
  uint32_t fingerAbsentSinceMs = 0;
};
SharedState g_state;

TaskHandle_t acquisitionTaskHandle = nullptr;
TaskHandle_t processingTaskHandle = nullptr;

int readBatteryPercent() {
  int raw = analogRead(BATTERY_ADC_PIN);
  float voltage = (raw / 4095.0f) * 3.3f * 2.0f; // pont diviseur 1:1 supposé
  float pct = (voltage - BATTERY_V_MIN) / (BATTERY_V_MAX - BATTERY_V_MIN) * 100.0f;
  return (int)constrain(pct, 0.0f, 100.0f);
}

void triggerAlert() {
  digitalWrite(LED_ALERT_PIN, HIGH);
  uint32_t start = millis();
  while (millis() - start < ALERT_DURATION_MS) {
    digitalWrite(BUZZER_PIN, HIGH);
    delay(150);
    digitalWrite(BUZZER_PIN, LOW);
    delay(150);
  }
  digitalWrite(LED_ALERT_PIN, LOW);
}

void updateOled(const SharedState& s) {
  display.clearDisplay();
  display.setTextSize(1);
  display.setTextColor(SSD1306_WHITE);
  display.setCursor(0, 0);

  if (!s.fingerPresent) {
    display.setTextSize(2);
    display.setCursor(0, 20);
    display.println("Posez le");
    display.println("doigt");
    display.display();
    return;
  }

  if (!s.signalReliable) {
    display.setTextSize(2);
    display.setCursor(0, 15);
    display.println("Signal");
    display.println("instable");
    display.setTextSize(1);
    display.setCursor(0, 50);
    display.println("Ne pas bouger");
    display.display();
    return;
  }

  display.setCursor(0, 0);
  display.printf("BPM:%3d  SpO2:%3d%%\n", s.bpm, s.spo2);
  display.printf("Temp:%.1fC FR:%2d/min\n", s.tempC, s.fr);
  display.printf("HRV:%3dms\n", s.hrv);
  display.printf("MEOWS:%d  [%s]\n", s.meowsScore, s.risk.c_str());
  display.printf("Batterie: %d%%\n", s.batteryPct);
  display.display();
}

// ─── Task core 0 : acquisition PPG en continu ───────────────────────────
void acquisitionTask(void* pvParameters) {
  const TickType_t period = pdMS_TO_TICKS(1000 / SAMPLE_RATE);
  TickType_t lastWake = xTaskGetTickCount();

  for (;;) {
    if (particleSensor.available()) {
      uint32_t irValue = particleSensor.getIR();
      uint32_t redValue = particleSensor.getRed();
      particleSensor.nextSample();

      uint32_t nowMs = millis();
      bool fingerPresent = hrProcessor.isFingerPresent(irValue);

      if (fingerPresent) {
        hrProcessor.addSample(irValue, redValue, nowMs);
      }

      if (xSemaphoreTake(stateMutex, pdMS_TO_TICKS(10)) == pdTRUE) {
        g_state.fingerPresent = fingerPresent;
        if (!fingerPresent && g_state.fingerAbsentSinceMs == 0) {
          g_state.fingerAbsentSinceMs = nowMs;
        } else if (fingerPresent) {
          g_state.fingerAbsentSinceMs = 0;
        }
        xSemaphoreGive(stateMutex);
      }
    }
    vTaskDelayUntil(&lastWake, period);
  }
}

// ─── Task core 1 : calcul + publication toutes les secondes ─────────────
void processingTask(void* pvParameters) {
  const TickType_t period = pdMS_TO_TICKS(1000);
  TickType_t lastWake = xTaskGetTickCount();

  for (;;) {
    bool fingerPresent;
    uint32_t fingerAbsentSinceMs;
    if (xSemaphoreTake(stateMutex, pdMS_TO_TICKS(50)) == pdTRUE) {
      fingerPresent = g_state.fingerPresent;
      fingerAbsentSinceMs = g_state.fingerAbsentSinceMs;
      xSemaphoreGive(stateMutex);
    } else {
      fingerPresent = false;
      fingerAbsentSinceMs = 0;
    }

    SharedState local;
    local.fingerPresent = fingerPresent;
    local.batteryPct = readBatteryPercent();

    if (fingerPresent) {
      local.signalReliable = hrProcessor.isSignalReliable();
      local.bpm = hrProcessor.computeBpm();
      local.spo2 = hrProcessor.computeSpo2();
      local.tempC = mlx.readObjectTempC();
      local.fr = hrProcessor.computeRespiratoryRate();
      local.hrv = hrProcessor.computeHrv();

      // Un score MEOWS calculé sur un signal non fiable (mouvement, contact
      // partiel) serait trompeur : tant que le SQI est mauvais, on ne publie
      // pas de risque au-delà de "green" pour éviter une fausse alerte, mais
      // les valeurs brutes restent visibles avec le flag signalReliable=false
      // pour que l'app puisse les griser plutôt que les masquer.
      if (local.signalReliable) {
        MeowsResult meows = MeowsCalculator::compute(local.bpm, local.spo2,
                                                       local.tempC, local.fr);
        local.meowsScore = meows.score;
        local.risk = meowsRiskToString(meows.risk);
      } else {
        local.meowsScore = 0;
        local.risk = "green";
      }
    } else {
      local.bpm = 0;
      local.spo2 = 0;
      local.tempC = 0;
      local.fr = 0;
      local.hrv = 0;
      local.meowsScore = 0;
      local.risk = "green";
      local.signalReliable = false;
    }

    if (xSemaphoreTake(stateMutex, pdMS_TO_TICKS(50)) == pdTRUE) {
      g_state.bpm = local.bpm;
      g_state.spo2 = local.spo2;
      g_state.tempC = local.tempC;
      g_state.fr = local.fr;
      g_state.hrv = local.hrv;
      g_state.meowsScore = local.meowsScore;
      g_state.risk = local.risk;
      g_state.batteryPct = local.batteryPct;
      g_state.signalReliable = local.signalReliable;
      xSemaphoreGive(stateMutex);
    }

    updateOled(local);

    if (bleManager.isConnected()) {
      bleManager.publish(local.bpm, local.spo2, local.tempC, local.fr,
                          local.hrv, local.meowsScore, local.risk,
                          local.batteryPct, local.fingerPresent,
                          local.signalReliable);
    }

    if (local.risk == "red") {
      triggerAlert();
    }

    // Doigt absent depuis plus de FINGER_ABSENT_SLEEP_MS -> deep sleep
    if (!fingerPresent && fingerAbsentSinceMs != 0 &&
        (millis() - fingerAbsentSinceMs) > FINGER_ABSENT_SLEEP_MS) {
      display.clearDisplay();
      display.setCursor(0, 20);
      display.println("Mise en veille...");
      display.display();
      delay(500);
      esp_sleep_enable_ext0_wakeup((gpio_num_t)INT_MAX30102, 0);
      esp_deep_sleep_start();
    }

    vTaskDelayUntil(&lastWake, period);
  }
}

void setup() {
  Serial.begin(115200);

  pinMode(BUZZER_PIN, OUTPUT);
  pinMode(LED_ALERT_PIN, OUTPUT);
  pinMode(BATTERY_ADC_PIN, INPUT);

  Wire.begin(SDA_PIN, SCL_PIN);

  if (!display.begin(SSD1306_SWITCHCAPVCC, OLED_ADDR)) {
    Serial.println("Erreur : OLED SSD1306 non détecté");
  }
  display.clearDisplay();
  display.setTextColor(SSD1306_WHITE);
  display.setCursor(0, 20);
  display.println("BioSense Mothers");
  display.println("Initialisation...");
  display.display();

  if (!particleSensor.begin(Wire, I2C_SPEED_FAST)) {
    Serial.println("Erreur : MAX30102 non détecté");
  } else {
    particleSensor.setup(60, 4, 2, SAMPLE_RATE, 411, 4096);
  }

  mlx.begin();

  bleManager.begin();

  stateMutex = xSemaphoreCreateMutex();

  xTaskCreatePinnedToCore(acquisitionTask, "AcquisitionTask", 4096, nullptr,
                          2, &acquisitionTaskHandle, 0);
  xTaskCreatePinnedToCore(processingTask, "ProcessingTask", 8192, nullptr,
                          1, &processingTaskHandle, 1);
}

void loop() {
  // Toute la logique est gérée par les tasks FreeRTOS dédiées.
  vTaskDelay(pdMS_TO_TICKS(1000));
}
