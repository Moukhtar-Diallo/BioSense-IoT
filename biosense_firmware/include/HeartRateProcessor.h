#pragma once
#include <Arduino.h>
#include <cmath>

/**
 * Traitement du signal PPG (MAX30102) :
 *   – Détection de pics par dérivée (zéro-crossing descendant)
 *   – BPM via moyenne des intervalles R-R sur les 8 derniers battements
 *   – HRV (RMSSD approximé) : |RR[n] – RR[n-1]|, lissé exponentiellement
 *   – SpO2 via ratio AC/DC rouge/IR (formule empirique Maxim)
 */
class HeartRateProcessor {
public:
    // Un signal IR > 50 000 ADU = doigt détecté
    static constexpr uint32_t FINGER_THRESHOLD = 50000UL;

private:
    // ── EMA lente (DC) et légère (lissage pour détection de pic) ─────────────
    static constexpr float DC_ALPHA    = 0.985f;  // τ ≈ 66 échantillons
    static constexpr float LIGHT_ALPHA = 0.75f;   // τ ≈ 3.5 échantillons

    float _dcIr   = 0.0f;
    float _dcRed  = 0.0f;
    float _irSmooth  = 0.0f;
    float _redSmooth = 0.0f;
    float _prevIrSmooth  = 0.0f;
    float _prevDerivative = 0.0f;

    // ── Intervalles R-R ───────────────────────────────────────────────────────
    static constexpr int  MAX_RR = 8;
    static constexpr uint32_t RR_MIN_MS  = 300UL;   // 200 bpm max
    static constexpr uint32_t RR_MAX_MS  = 2000UL;  // 30 bpm min

    float    _rrMs[MAX_RR] = {};
    int      _rrIdx   = 0;
    int      _rrCount = 0;
    uint32_t _lastPeakMs = 0;

    // ── Résultats ─────────────────────────────────────────────────────────────
    float _bpm  = 0.0f;
    float _hrv  = 0.0f;  // ms
    float _spo2 = 0.0f;  // %
    bool  _bpmValid = false;

    // ── SpO2 : RMS des composantes AC ─────────────────────────────────────────
    static constexpr float RMS_ALPHA = 0.04f;
    float _acIrRms  = 0.0f;
    float _acRedRms = 0.0f;
    uint32_t _sampleCount = 0;

public:
    /**
     * Ajouter un échantillon brut depuis le FIFO du MAX30102.
     * Appeler à chaque sample disponible (~100 Hz).
     */
    void addSample(uint32_t ir, uint32_t red, uint32_t timestampMs) {
        _sampleCount++;

        // ── Initialisation sur premier échantillon ──────────────────────────
        if (_dcIr == 0.0f) {
            _dcIr       = static_cast<float>(ir);
            _dcRed      = static_cast<float>(red);
            _irSmooth   = static_cast<float>(ir);
            _redSmooth  = static_cast<float>(red);
            _prevIrSmooth = static_cast<float>(ir);
            return;
        }

        // ── Composante DC (très lente) ──────────────────────────────────────
        _dcIr  = DC_ALPHA * _dcIr  + (1.0f - DC_ALPHA) * static_cast<float>(ir);
        _dcRed = DC_ALPHA * _dcRed + (1.0f - DC_ALPHA) * static_cast<float>(red);

        // ── Signal légèrement lissé pour la détection de pic ────────────────
        _prevIrSmooth = _irSmooth;
        _irSmooth     = LIGHT_ALPHA * _irSmooth  + (1.0f - LIGHT_ALPHA) * static_cast<float>(ir);
        _redSmooth    = LIGHT_ALPHA * _redSmooth + (1.0f - LIGHT_ALPHA) * static_cast<float>(red);

        // ── Composantes AC (pour SpO2) ───────────────────────────────────────
        float acIr  = _irSmooth  - _dcIr;
        float acRed = _redSmooth - _dcRed;
        _acIrRms  = (1.0f - RMS_ALPHA) * _acIrRms  + RMS_ALPHA * acIr  * acIr;
        _acRedRms = (1.0f - RMS_ALPHA) * _acRedRms + RMS_ALPHA * acRed * acRed;

        // ── Détection de pic (dérivée zéro-crossing + → -) ─────────────────
        float derivative = _irSmooth - _prevIrSmooth;
        float acAtPeak   = _irSmooth - _dcIr;
        // Seuil adaptatif : le pic doit représenter ≥ 0.3 % de la composante DC
        float minAC = _dcIr * 0.003f;

        if (_prevDerivative > 0.0f && derivative <= 0.0f && acAtPeak > minAC) {
            uint32_t elapsed = timestampMs - _lastPeakMs;
            if (_lastPeakMs == 0 || (elapsed >= RR_MIN_MS && elapsed <= RR_MAX_MS)) {
                if (_lastPeakMs > 0) {
                    _processRR(static_cast<float>(elapsed));
                }
                _lastPeakMs = timestampMs;
            }
        }
        _prevDerivative = derivative;

        // ── Mise à jour SpO2 toutes les 25 trames ────────────────────────────
        if (_sampleCount % 25 == 0) {
            _updateSpO2();
        }
    }

    float    getBPM()   const { return _bpm; }
    float    getSpO2()  const { return _spo2; }
    float    getHRV()   const { return _hrv; }
    bool     isBPMValid()    const { return _bpmValid; }
    bool     isFingerDetected(uint32_t lastIR) const { return lastIR > FINGER_THRESHOLD; }

    void reset() {
        _dcIr = _dcRed = 0.0f;
        _irSmooth = _redSmooth = _prevIrSmooth = _prevDerivative = 0.0f;
        _rrIdx = _rrCount = 0;
        _lastPeakMs = 0;
        _bpm = _hrv = _spo2 = 0.0f;
        _bpmValid = false;
        _acIrRms = _acRedRms = 0.0f;
        _sampleCount = 0;
    }

private:
    void _processRR(float rrMs) {
        // HRV : |ΔRR| lissé exponentiellement
        if (_rrCount > 0) {
            int prev = (_rrIdx - 1 + MAX_RR) % MAX_RR;
            float diff = fabsf(rrMs - _rrMs[prev]);
            _hrv = (_hrv == 0.0f) ? diff : (0.85f * _hrv + 0.15f * diff);
        }

        _rrMs[_rrIdx] = rrMs;
        _rrIdx = (_rrIdx + 1) % MAX_RR;
        if (_rrCount < MAX_RR) _rrCount++;

        // BPM : moyenne des intervalles R-R disponibles
        if (_rrCount >= 2) {
            float sum = 0.0f;
            int n = _rrCount;
            for (int i = 0; i < n; i++) sum += _rrMs[i];
            float avgRR = sum / static_cast<float>(n);
            float newBPM = 60000.0f / avgRR;
            if (newBPM >= 30.0f && newBPM <= 250.0f) {
                _bpm = (_bpm == 0.0f) ? newBPM : (0.6f * _bpm + 0.4f * newBPM);
                _bpmValid = true;
            }
        }
    }

    void _updateSpO2() {
        if (_dcIr < 1000.0f || _dcRed < 1000.0f) return;

        float rmsIr  = sqrtf(max(0.0f, _acIrRms));
        float rmsRed = sqrtf(max(0.0f, _acRedRms));

        if (rmsIr < 5.0f) return;  // signal trop faible = pas de doigt

        // R = (ACred/DCred) / (ACir/DCir)
        float R = (rmsRed / _dcRed) / (rmsIr / _dcIr);

        // Formule empirique Maxim Integrated
        float spo2 = -45.060f * R * R + 30.354f * R + 94.845f;
        spo2 = constrain(spo2, 85.0f, 100.0f);

        _spo2 = (_spo2 == 0.0f) ? spo2 : (0.90f * _spo2 + 0.10f * spo2);
    }
};
