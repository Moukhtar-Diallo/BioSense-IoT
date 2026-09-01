#pragma once

#include <NimBLEDevice.h>
#include <ArduinoJson.h>
#include "config_mothers.h"

// Service BLE GATT "maternité" : expose BPM, température et un JSON complet
// de statut (tous les paramètres + score MEOWS + niveau de risque).

class BLEManagerMothers {
public:
  void begin() {
    NimBLEDevice::init(BLE_DEVICE_NAME);
    NimBLEDevice::setPower(ESP_PWR_LVL_P9);
    // Le JSON de statut (~150 octets) dépasse largement le MTU ATT par
    // défaut (23 octets, ~20 utiles) : sans négociation, les notifications
    // sont tronquées. Ceci déclare le MTU max accepté côté serveur ; le
    // client (app Android) doit demander l'échange via requestMtu().
    NimBLEDevice::setMTU(BLE_PREFERRED_MTU);

#if BLE_REQUIRE_ENCRYPTION
    // Bonding sans MITM : le capteur n'a ni écran ni clavier pour saisir un
    // code ("Just Works"). Le lien est chiffré mais sans forte garantie
    // d'identité — suffisant contre une écoute passive occasionnelle, pas
    // contre un attaquant actif déterminé. Voir le disclaimer dans
    // config_mothers.h avant d'activer ce chemin de code.
    NimBLEDevice::setSecurityAuth(/*bonding=*/true, /*mitm=*/false, /*sc=*/true);
    uint32_t charProps = NIMBLE_PROPERTY::READ_ENC | NIMBLE_PROPERTY::NOTIFY;
#else
    uint32_t charProps = NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY;
#endif

    _server = NimBLEDevice::createServer();
    NimBLEService* service = _server->createService(SERVICE_UUID);

    _hrChar = service->createCharacteristic(CHAR_HR_UUID, charProps);
    _tempChar = service->createCharacteristic(CHAR_TEMP_UUID, charProps);
    _statusChar = service->createCharacteristic(CHAR_STATUS_UUID, charProps);

    service->start();

    NimBLEAdvertising* advertising = NimBLEDevice::getAdvertising();
    advertising->addServiceUUID(SERVICE_UUID);
    advertising->setName(BLE_DEVICE_NAME);
    advertising->start();
  }

  bool isConnected() const {
    return _server != nullptr && _server->getConnectedCount() > 0;
  }

  // Envoie les 3 caractéristiques : HR (uint8), Temp (float), Status (JSON).
  void publish(int bpm, int spo2, float tempC, int fr, int hrv,
               int meowsScore, const String& risk, int batteryPct,
               bool fingerPresent, bool signalReliable) {
    uint8_t bpmValue = (uint8_t)constrain(bpm, 0, 255);
    _hrChar->setValue(&bpmValue, 1);
    _hrChar->notify();

    _tempChar->setValue(tempC);
    _tempChar->notify();

    StaticJsonDocument<256> doc;
    doc["bpm"] = bpm;
    doc["spo2"] = spo2;
    doc["temp"] = tempC;
    doc["fr"] = fr;
    doc["hrv"] = hrv;
    doc["meows"] = meowsScore;
    doc["risk"] = risk;
    doc["battery"] = batteryPct;
    doc["finger"] = fingerPresent;
    doc["sqi"] = signalReliable;
    doc["spo2_cal"] = SPO2_CALIBRATED;

    char buffer[256];
    size_t len = serializeJson(doc, buffer, sizeof(buffer));
    _statusChar->setValue((uint8_t*)buffer, len);
    _statusChar->notify();
  }

private:
  NimBLEServer* _server = nullptr;
  NimBLECharacteristic* _hrChar = nullptr;
  NimBLECharacteristic* _tempChar = nullptr;
  NimBLECharacteristic* _statusChar = nullptr;
};
