#pragma once

#include <Arduino.h>
#include <math.h>
#include "config_mothers.h"

// Traitement du signal PPG (MAX30102) pour extraire :
//  - BPM (détection de pics sur IR filtré)
//  - SpO2 (ratio AC/DC rouge vs IR)
//  - Fréquence respiratoire (modulation basse fréquence de l'enveloppe IR)
//  - HRV / RMSSD (variabilité des intervalles RR)
//
// Buffer circulant rempli à SAMPLE_RATE Hz par la task d'acquisition (core 0).
// Toutes les fonctions de calcul lisent le buffer déjà rempli (core 1).

class HeartRateProcessor {
public:
  HeartRateProcessor() {
    reset();
  }

  void reset() {
    _irIndex = 0;
    _redIndex = 0;
    memset(_irBuffer, 0, sizeof(_irBuffer));
    memset(_redBuffer, 0, sizeof(_redBuffer));
    _lastFiltered = 0;
    _emaBaseline = 0;
    _peakCount = 0;
    _lastPeakMs = 0;
    _rrIndex = 0;
    memset(_rrIntervals, 0, sizeof(_rrIntervals));
    _envIndex = 0;
    memset(_envBuffer, 0, sizeof(_envBuffer));
    _envSampleAccum = 0;
    _envSampleCount = 0;
    _lastEnvMs = 0;
  }

  // Présence du doigt : IR brut < seuil -> pas de doigt
  bool isFingerPresent(uint32_t irRaw) const {
    return irRaw >= FINGER_IR_THRESHOLD;
  }

  // À appeler à SAMPLE_RATE Hz (100 Hz) depuis la task d'acquisition.
  // Alimente le buffer circulant, le filtre passe-bas, la détection de pics
  // (pour BPM + HRV) et l'accumulation de l'enveloppe basse fréquence
  // (pour la fréquence respiratoire).
  void addSample(uint32_t irRaw, uint32_t redRaw, uint32_t nowMs) {
    _irBuffer[_irIndex] = irRaw;
    _redBuffer[_irIndex] = redRaw;
    _irIndex = (_irIndex + 1) % BUFFER_SIZE;

    // Filtre passe-bas (moyenne mobile exponentielle) équivalent à un
    // Butterworth du 1er ordre à faible coût CPU, adapté à l'ESP32.
    const float alpha = 0.2f;
    float filtered = alpha * (float)irRaw + (1.0f - alpha) * _lastFiltered;
    float derivative = filtered - _lastFiltered;
    _lastFiltered = filtered;

    // Ligne de base lente (fenêtre ~2s) utilisée pour la détection de pic
    // adaptative et comme entrée de l'enveloppe respiratoire.
    const float betaBaseline = 0.02f;
    _emaBaseline = betaBaseline * filtered + (1.0f - betaBaseline) * _emaBaseline;

    detectPeak(filtered, derivative, nowMs);
    accumulateRespirationEnvelope(filtered, nowMs);
  }

  // BPM calculé sur les pics détectés dans la fenêtre glissante.
  int computeBpm() const {
    if (_peakCount < 2) return 0;
    // Moyenne des intervalles RR valides (150-2000 ms -> 30-400 bpm réalistes)
    float sumMs = 0;
    int n = 0;
    int count = min(_rrIndex, (int)(sizeof(_rrIntervals) / sizeof(_rrIntervals[0])));
    for (int i = 0; i < count; i++) {
      if (_rrIntervals[i] > 300 && _rrIntervals[i] < 2000) {
        sumMs += _rrIntervals[i];
        n++;
      }
    }
    if (n == 0) return 0;
    float avgRrMs = sumMs / n;
    return (int)round(60000.0f / avgRrMs);
  }

  // SpO2 = SPO2_CAL_A - SPO2_CAL_B*R, avec R = (AC_rouge/DC_rouge) / (AC_IR/DC_IR).
  // Coefficients non calibrés par défaut (cf. config_mothers.h et le
  // disclaimer affiché côté app tant que SPO2_CALIBRATED == false).
  int computeSpo2() const {
    PerfusionStats stats = computePerfusionStats();
    if (stats.redDc <= 0 || stats.irDc <= 0 || stats.irAc <= 0) return 0;

    float R = (stats.redAc / stats.redDc) / (stats.irAc / stats.irDc);
    float spo2 = SPO2_CAL_A - SPO2_CAL_B * R;
    if (spo2 > 100.0f) spo2 = 100.0f;
    if (spo2 < 0.0f) spo2 = 0.0f;
    return (int)round(spo2);
  }

  // Indice de qualité de signal : un doigt détecté ne garantit pas un
  // signal exploitable (mouvement, pression insuffisante). Combine
  // l'indice de perfusion (amplitude AC/DC de l'IR) et la régularité des
  // intervalles RR (un rythme trop erratique trahit un artefact de
  // mouvement plutôt qu'une vraie arythmie). Tant que renvoie false, les
  // valeurs calculées ne doivent pas être présentées comme fiables.
  bool isSignalReliable() const {
    PerfusionStats stats = computePerfusionStats();
    if (stats.irDc <= 0) return false;
    float perfusionIndex = stats.irAc / stats.irDc;
    if (perfusionIndex < SQI_MIN_PERFUSION_INDEX) return false;

    int count = min(_rrIndex, RR_BUFFER_LEN);
    if (count < 3) return false; // pas encore assez de battements pour juger

    float sum = 0;
    for (int k = 0; k < count; k++) sum += _rrIntervals[orderedIndex(k, _rrIndex, RR_BUFFER_LEN)];
    float mean = sum / count;
    if (mean <= 0) return false;

    float sumSq = 0;
    for (int k = 0; k < count; k++) {
      float d = _rrIntervals[orderedIndex(k, _rrIndex, RR_BUFFER_LEN)] - mean;
      sumSq += d * d;
    }
    float stddev = sqrt(sumSq / count);
    float cv = stddev / mean;
    return cv <= SQI_MAX_RR_CV;
  }

  // Fréquence respiratoire : la respiration module l'amplitude/ligne de base
  // du signal IR à 0.2-0.5 Hz (12-30 resp/min). On détecte les pics de
  // l'enveloppe basse fréquence accumulée sur une fenêtre de FR_WINDOW_SEC.
  int computeRespiratoryRate() const {
    int m = min(_envIndex, ENV_BUFFER_LEN);
    if (m < 10) return 0;

    // Lissage supplémentaire puis détection de pics simples (dérivée qui
    // change de signe avec hystérésis), équivalent à une FFT allégée pour
    // ce cas d'usage à très basse fréquence. Les échantillons sont relus
    // dans l'ordre chronologique réel (du plus ancien au plus récent),
    // sinon le rebouclage du buffer circulaire mélange les instants une
    // fois _envIndex > ENV_BUFFER_LEN.
    float smoothed[ENV_BUFFER_LEN];
    float k = 0.3f;
    smoothed[0] = _envBuffer[orderedIndex(0, _envIndex, ENV_BUFFER_LEN)];
    for (int i = 1; i < m; i++) {
      float sample = _envBuffer[orderedIndex(i, _envIndex, ENV_BUFFER_LEN)];
      smoothed[i] = k * sample + (1.0f - k) * smoothed[i - 1];
    }

    int peaks = 0;
    for (int i = 1; i < m - 1; i++) {
      if (smoothed[i] > smoothed[i - 1] && smoothed[i] >= smoothed[i + 1]) {
        peaks++;
      }
    }
    if (peaks == 0) return 0;

    float elapsedSec = (float)m; // 1 échantillon d'enveloppe par seconde
    float breathsPerMin = (peaks * 60.0f) / elapsedSec;
    return (int)round(breathsPerMin);
  }

  // HRV = RMSSD (ms) sur les intervalles RR consécutifs, relus dans l'ordre
  // chronologique réel (cf. orderedIndex : même correction que pour la FR,
  // sinon RMSSD devient faux dès que _rrIndex dépasse RR_BUFFER_LEN, ce qui
  // arrive en moins d'une minute à un rythme cardiaque normal).
  int computeHrv() const {
    int count = min(_rrIndex, RR_BUFFER_LEN);
    if (count < 3) return 0;

    float sumSqDiff = 0;
    int n = 0;
    float prevRr = _rrIntervals[orderedIndex(0, _rrIndex, RR_BUFFER_LEN)];
    for (int k = 1; k < count; k++) {
      float rr = _rrIntervals[orderedIndex(k, _rrIndex, RR_BUFFER_LEN)];
      if (prevRr > 300 && prevRr < 2000 && rr > 300 && rr < 2000) {
        float diff = rr - prevRr;
        sumSqDiff += diff * diff;
        n++;
      }
      prevRr = rr;
    }
    if (n == 0) return 0;
    float rmssd = sqrt(sumSqDiff / n);
    return (int)round(rmssd);
  }

private:
  struct PerfusionStats {
    float redDc, irDc, redAc, irAc;
  };

  // Statistiques AC/DC communes à computeSpo2() et isSignalReliable(),
  // pour ne calculer qu'une seule fois le parcours du buffer de 150
  // échantillons.
  PerfusionStats computePerfusionStats() const {
    float redDc = 0, irDc = 0;
    float redMin = 1e9, redMax = -1e9, irMin = 1e9, irMax = -1e9;
    for (int i = 0; i < BUFFER_SIZE; i++) {
      float r = (float)_redBuffer[i];
      float ir = (float)_irBuffer[i];
      redDc += r;
      irDc += ir;
      if (r < redMin) redMin = r;
      if (r > redMax) redMax = r;
      if (ir < irMin) irMin = ir;
      if (ir > irMax) irMax = ir;
    }
    redDc /= BUFFER_SIZE;
    irDc /= BUFFER_SIZE;
    return { redDc, irDc, redMax - redMin, irMax - irMin };
  }

  // Indice physique du k-ième élément le plus ancien conservé dans un
  // buffer circulaire de taille bufferLen, rempli via
  // buffer[writeIndex % bufferLen] puis writeIndex++. Nécessaire dès que
  // writeIndex a dépassé bufferLen : l'indice 0 du tableau n'est alors
  // plus l'échantillon le plus ancien.
  // k doit être dans [0, min(writeIndex, bufferLen)[ (garanti par les appelants).
  static int orderedIndex(int k, int writeIndex, int bufferLen) {
    int startIdx = (writeIndex > bufferLen) ? (writeIndex % bufferLen) : 0;
    return (startIdx + k) % bufferLen;
  }

  uint32_t _irBuffer[BUFFER_SIZE];
  uint32_t _redBuffer[BUFFER_SIZE];
  int _irIndex = 0;
  int _redIndex = 0;

  float _lastFiltered = 0;
  float _emaBaseline = 0;

  // Détection de pics pour BPM / HRV
  int _peakCount = 0;
  uint32_t _lastPeakMs = 0;
  static const int RR_BUFFER_LEN = 40;
  float _rrIntervals[RR_BUFFER_LEN];
  int _rrIndex = 0;

  // Enveloppe basse fréquence pour la fréquence respiratoire
  static const int ENV_BUFFER_LEN = 64; // ~64 s à 1 échantillon/s
  float _envBuffer[ENV_BUFFER_LEN];
  int _envIndex = 0;
  float _envSampleAccum = 0;
  int _envSampleCount = 0;
  uint32_t _lastEnvMs = 0;

  void detectPeak(float filtered, float derivative, uint32_t nowMs) {
    static float lastDerivative = 0;
    // Front descendant de la dérivée au-dessus de la ligne de base = pic systolique
    bool risingEdge = (lastDerivative > 0 && derivative <= 0);
    lastDerivative = derivative;

    if (risingEdge && filtered > _emaBaseline) {
      // Anti-rebond : au moins 300 ms entre deux pics (bpm max ~200)
      if (_lastPeakMs == 0 || (nowMs - _lastPeakMs) > 300) {
        if (_lastPeakMs != 0) {
          float rr = (float)(nowMs - _lastPeakMs);
          _rrIntervals[_rrIndex % RR_BUFFER_LEN] = rr;
          _rrIndex++;
        }
        _lastPeakMs = nowMs;
        _peakCount++;
      }
    }
  }

  void accumulateRespirationEnvelope(float filtered, uint32_t nowMs) {
    // On moyenne le signal filtré sur 1 seconde -> 1 échantillon d'enveloppe/s
    _envSampleAccum += filtered;
    _envSampleCount++;
    if (nowMs - _lastEnvMs >= 1000) {
      float avg = _envSampleAccum / max(1, _envSampleCount);
      _envBuffer[_envIndex % ENV_BUFFER_LEN] = avg;
      _envIndex++;
      _envSampleAccum = 0;
      _envSampleCount = 0;
      _lastEnvMs = nowMs;
    }
  }
};
