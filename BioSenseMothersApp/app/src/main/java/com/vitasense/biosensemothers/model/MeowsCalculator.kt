package com.vitasense.biosensemothers.model

// Reproduit MeowsCalculator.h côté firmware, avec en plus la tension
// artérielle systolique (brassard BT ou saisie manuelle) lorsqu'elle est
// disponible. Référence : Modified Early Obstetric Warning Score (MEOWS),
// Singh S. et al., Anaesthesia 2012 ; seuils alignés OMS / NICE / ACOG.

enum class RiskLevel(val label: String) {
    GREEN("green"),
    ORANGE("orange"),
    RED("red")
}

data class MeowsResult(val score: Int, val risk: RiskLevel)

object MeowsCalculator {

    fun scoreHeartRate(bpm: Int): Int = when {
        bpm > 120 || bpm < 50 -> 2
        bpm > 100 -> 1
        bpm < 70 -> 1
        else -> 0
    }

    fun scoreSpo2(spo2: Int): Int = when {
        spo2 < 92 -> 2
        spo2 <= 94 -> 1
        else -> 0
    }

    fun scoreTemperature(tempC: Float): Int = when {
        tempC >= 38.1f || tempC < 36.5f -> 2
        tempC > 37.5f -> 1
        else -> 0
    }

    fun scoreRespiratoryRate(fr: Int): Int = when {
        fr > 25 || fr < 12 -> 2
        fr > 22 -> 1
        else -> 0
    }

    // Systolique < 90 ou >= 160 -> +2 | 90-100 ou 140-159 -> +1
    fun scoreSystolicBloodPressure(systolic: Int?): Int {
        if (systolic == null) return 0
        return when {
            systolic < 90 || systolic >= 160 -> 2
            systolic in 90..100 || systolic in 140..159 -> 1
            else -> 0
        }
    }

    fun riskFromScore(score: Int): RiskLevel = when {
        score >= 5 -> RiskLevel.RED
        score >= 3 -> RiskLevel.ORANGE
        else -> RiskLevel.GREEN
    }

    // MEOWS complet : BPM + SpO2 + Temp + FR (auto ou manuelle) + TA systolique (optionnelle)
    fun compute(
        bpm: Int,
        spo2: Int,
        tempC: Float,
        respiratoryRate: Int,
        systolicBp: Int? = null
    ): MeowsResult {
        val score = scoreHeartRate(bpm) +
            scoreSpo2(spo2) +
            scoreTemperature(tempC) +
            scoreRespiratoryRate(respiratoryRate) +
            scoreSystolicBloodPressure(systolicBp)
        return MeowsResult(score, riskFromScore(score))
    }
}
