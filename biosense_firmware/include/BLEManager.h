#pragma once
#include <Arduino.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>
#include "config.h"

/**
 * Serveur GATT BLE pour BioSense IoT.
 *
 * Caractéristiques exposées (sous Heart Rate Service 0x180D) :
 *   – HR    (0x2A37)  : notify, 2 octets [flags=0x00, bpm_uint8]
 *   – Temp  (0x2A1C)  : notify, 2 octets int16 little-endian = temp * 10
 *   – SpO2  (0x2A5E)  : notify, 1 octet uint8 (%)
 *   – Status (custom) : notify, JSON UTF-8
 */
class BLEManager : public BLEServerCallbacks {
private:
    BLEServer*         _server    = nullptr;
    BLECharacteristic* _hrChar    = nullptr;
    BLECharacteristic* _tempChar  = nullptr;
    BLECharacteristic* _spo2Char  = nullptr;
    BLECharacteristic* _statusChar = nullptr;
    bool _connected = false;

    BLECharacteristic* _makeNotifyChar(BLEService* svc, const char* uuid) {
        BLECharacteristic* c = svc->createCharacteristic(
            uuid,
            BLECharacteristic::PROPERTY_NOTIFY | BLECharacteristic::PROPERTY_READ
        );
        c->addDescriptor(new BLE2902());
        return c;
    }

public:
    void begin() {
        BLEDevice::init(BLE_DEVICE_NAME);
        _server = BLEDevice::createServer();
        _server->setCallbacks(this);

        BLEService* svc = _server->createService(BLEUUID(HEART_RATE_SERVICE_UUID), 32);

        _hrChar     = _makeNotifyChar(svc, HR_CHAR_UUID);
        _tempChar   = _makeNotifyChar(svc, TEMP_CHAR_UUID);
        _spo2Char   = _makeNotifyChar(svc, SPO2_CHAR_UUID);
        _statusChar = _makeNotifyChar(svc, STATUS_CHAR_UUID);

        svc->start();

        BLEAdvertising* adv = BLEDevice::getAdvertising();
        adv->addServiceUUID(HEART_RATE_SERVICE_UUID);
        adv->setScanResponse(true);
        adv->setMinPreferred(0x06);
        adv->setMinPreferred(0x12);
        BLEDevice::startAdvertising();

        Serial.printf("[BLE] Advertising as \"%s\"\n", BLE_DEVICE_NAME);
    }

    // ── Mises à jour des caractéristiques ─────────────────────────────────────

    void updateHR(uint8_t bpm) {
        if (!_connected) return;
        uint8_t data[2] = {0x00, bpm};   // flags=0x00 → HR sur 8 bits
        _hrChar->setValue(data, 2);
        _hrChar->notify();
    }

    void updateTemperature(float tempC) {
        if (!_connected) return;
        int16_t t = static_cast<int16_t>(tempC * 10.0f);
        uint8_t data[2] = {
            static_cast<uint8_t>(t & 0xFF),
            static_cast<uint8_t>((t >> 8) & 0xFF)
        };
        _tempChar->setValue(data, 2);
        _tempChar->notify();
    }

    void updateSpO2(uint8_t spo2Pct) {
        if (!_connected) return;
        _spo2Char->setValue(&spo2Pct, 1);
        _spo2Char->notify();
    }

    void updateStatus(const String& json) {
        if (!_connected) return;
        _statusChar->setValue(json.c_str());
        _statusChar->notify();
    }

    bool isConnected() const { return _connected; }

    // ── Callbacks serveur ─────────────────────────────────────────────────────

    void onConnect(BLEServer* /*server*/) override {
        _connected = true;
        Serial.println("[BLE] Client connecté");
    }

    void onDisconnect(BLEServer* /*server*/) override {
        _connected = false;
        Serial.println("[BLE] Client déconnecté – reprise de l'advertising");
        delay(300);
        BLEDevice::startAdvertising();
    }
};
