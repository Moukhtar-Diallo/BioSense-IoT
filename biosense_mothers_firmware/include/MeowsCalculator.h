#pragma once

#include "config_mothers.h"

// Modified Early Obstetric Warning Score (MEOWS)
// Référence : Singh S. et al., "A validation study of the CEMACH recommended
// modified early obstetric warning system (MEOWS)", Anaesthesia 2012;
// seuils alignés OMS / NICE / ACOG.
//
// Volontairement sans dépendance Arduino (pas de String) : cette classe est
// la logique clinique la plus sensible du projet et doit pouvoir être
// testée nativement (pio test -e native), sans matériel ni framework
// embarqué, contre les mêmes vecteurs de test que MeowsCalculator.kt côté
// app (cf. /meows_test_vectors.csv à la racine du repo). C'est ce qui
// garantit que le boîtier et l'app ne peuvent pas afficher deux scores
// différents pour les mêmes constantes.

enum class MeowsRisk { GREEN, ORANGE, RED };

inline const char* meowsRiskToString(MeowsRisk risk) {
  switch (risk) {
    case MeowsRisk::RED: return "red";
    case MeowsRisk::ORANGE: return "orange";
    default: return "green";
  }
}

struct MeowsResult {
  int score;
  MeowsRisk risk;
};

class MeowsCalculator {
public:
  // Score partiel BPM : 70-100 -> 0 | 101-120 -> 1 | >120 ou <50 -> 2
  static int scoreHeartRate(int bpm) {
    if (bpm > HR_CRITICAL_HIGH || bpm < HR_ALERT_LOW) return 2;
    if (bpm > HR_NORMAL_MAX) return 1;
    if (bpm < HR_NORMAL_MIN) return 1; // sous 70 sans être sous le seuil critique
    return 0;
  }

  // Score partiel SpO2 : >=95 -> 0 | 92-94 -> 1 | <92 -> 2
  static int scoreSpo2(int spo2) {
    if (spo2 < 92) return 2;
    if (spo2 <= 94) return 1;
    return 0;
  }

  // Score partiel température : 36.5-37.5 -> 0 | 37.6-38.0 -> 1 | >=38.1 ou <36.5 -> 2
  static int scoreTemperature(float tempC) {
    if (tempC >= 38.1f || tempC < TEMP_LOW_CRITICAL) return 2;
    if (tempC > TEMP_NORMAL_MAX) return 1; // 37.6 - 38.0
    return 0;
  }

  // Score partiel fréquence respiratoire : 16-22 -> 0 | 23-25 -> 1 | >25 ou <12 -> 2
  static int scoreRespiratoryRate(int fr) {
    if (fr > FR_ALERT || fr < 12) return 2;
    if (fr > FR_NORMAL_MAX) return 1; // 23-25
    return 0;
  }

  static MeowsRisk riskFromScore(int score) {
    if (score >= 5) return MeowsRisk::RED;
    if (score >= 3) return MeowsRisk::ORANGE;
    return MeowsRisk::GREEN;
  }

  // Calcul embarqué : BPM + SpO2 + Temp + FR (les 4 paramètres disponibles
  // sur le dispositif). La tension artérielle n'est prise en compte que
  // côté application (saisie manuelle / brassard BT).
  static MeowsResult compute(int bpm, int spo2, float tempC, int fr) {
    MeowsResult result;
    result.score = scoreHeartRate(bpm)
                  + scoreSpo2(spo2)
                  + scoreTemperature(tempC)
                  + scoreRespiratoryRate(fr);
    result.risk = riskFromScore(result.score);
    return result;
  }
};
