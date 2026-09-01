package com.vitasense.biosensemothers.ui

enum class Trend(val arrow: String) {
    UP("↑"),
    DOWN("↓"),
    STABLE("→");

    companion object {
        // Comparaison de la mesure la plus récente à la plus ancienne des 3
        // dernières mesures, avec un seuil pour ignorer le bruit de mesure.
        fun fromValues(newest: Float, oldest: Float, threshold: Float): Trend = when {
            newest - oldest > threshold -> UP
            oldest - newest > threshold -> DOWN
            else -> STABLE
        }
    }
}
