package com.vitasense.biosensemothers.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Test de parité MEOWS firmware <-> app : lit les mêmes vecteurs de test
 * que test_meows.cpp (biosense_mothers_firmware) depuis le fichier
 * canonique unique /meows_test_vectors.csv à la racine du repo (chemin
 * injecté par app/build.gradle via systemProperty "meowsTestVectorsPath").
 *
 * Si ce test et son équivalent C++ (`pio test -e native`) passent tous les
 * deux, le boîtier et l'app ne peuvent pas afficher un score ou une
 * couleur de risque différents pour les mêmes constantes.
 */
class MeowsCalculatorParityTest {

    private data class TestVector(
        val bpm: Int,
        val spo2: Int,
        val temp: Float,
        val fr: Int,
        val expectedScore: Int,
        val expectedRisk: String
    )

    private fun loadVectors(): List<TestVector> {
        val path = System.getProperty("meowsTestVectorsPath")
            ?: error("Propriété système meowsTestVectorsPath non définie (voir app/build.gradle)")
        val file = File(path)
        assertTrue("meows_test_vectors.csv introuvable : ${file.absolutePath}", file.exists())

        return file.readLines()
            .drop(1) // en-tête
            .filter { it.isNotBlank() }
            .map { line ->
                val parts = line.split(",")
                TestVector(
                    bpm = parts[0].trim().toInt(),
                    spo2 = parts[1].trim().toInt(),
                    temp = parts[2].trim().toFloat(),
                    fr = parts[3].trim().toInt(),
                    expectedScore = parts[4].trim().toInt(),
                    expectedRisk = parts[5].trim()
                )
            }
    }

    @Test
    fun `MeowsCalculator matches shared test vectors`() {
        val vectors = loadVectors()
        assertTrue("Aucun vecteur de test chargé", vectors.isNotEmpty())

        vectors.forEachIndexed { index, v ->
            val result = MeowsCalculator.compute(v.bpm, v.spo2, v.temp, v.fr)
            val context = "ligne ${index + 2} (bpm=${v.bpm} spo2=${v.spo2} temp=${v.temp} fr=${v.fr})"

            assertEquals("Score incorrect pour $context", v.expectedScore, result.score)
            assertEquals("Risque incorrect pour $context", v.expectedRisk, result.risk.label)
        }
    }
}
