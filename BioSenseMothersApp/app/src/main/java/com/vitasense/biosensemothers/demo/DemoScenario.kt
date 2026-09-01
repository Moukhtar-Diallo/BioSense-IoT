package com.vitasense.biosensemothers.demo

// Les 3 scénarios de démonstration pour AFYAFEST 2026. Seules les constantes
// cliniques d'entrée sont scriptées (cf. brief VitaSense Technologies) ; le
// score MEOWS et le niveau de risque affichés sont TOUJOURS recalculés via
// MeowsCalculator (cf. DemoScenarioRunner) pour rester cohérents avec la
// formule, même si les exemples chiffrés du brief (1/4/7) divergent du
// recalcul strict (0/4/8).
enum class DemoScenario(
    val title: String,
    val bpm: Int,
    val spo2: Int,
    val temperature: Float,
    val respiratoryRate: Int,
    val hrv: Int,
    val systolic: Int? = null,
    val diastolic: Int? = null,
    val recommendation: String
) {
    NORMAL(
        title = "Scénario 1 — Patiente normale",
        bpm = 82, spo2 = 97, temperature = 36.8f, respiratoryRate = 18, hrv = 35,
        recommendation = "Surveillance normale."
    ),
    PRE_ECLAMPSIA(
        title = "Scénario 2 — Pré-éclampsie débutante",
        bpm = 105, spo2 = 94, temperature = 37.8f, respiratoryRate = 22, hrv = 18,
        systolic = 145, diastolic = 95,
        recommendation = "Surveiller de près, référer si aggravation."
    ),
    OBSTETRIC_EMERGENCY(
        title = "Scénario 3 — Urgence obstétricale",
        bpm = 128, spo2 = 90, temperature = 39.2f, respiratoryRate = 28, hrv = 12,
        recommendation = "RÉFÉRER IMMÉDIATEMENT à l'hôpital."
    )
}
