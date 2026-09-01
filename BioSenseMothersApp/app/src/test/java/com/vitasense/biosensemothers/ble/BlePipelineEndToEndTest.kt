package com.vitasense.biosensemothers.ble

import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Test de bout en bout du pipeline "réception JSON -> décision -> stockage
 * -> alerte", sans BluetoothGatt réel ET sans base Room réelle : les deux
 * callbacks de BleReadingIngestor sont remplacés par des fakes qui
 * enregistrent simplement ce qu'ils reçoivent. Ça prouve la même logique
 * métier que produirait MainActivity avec un vrai Room (le mapping JSON ->
 * Measurement est vérifié séparément dans BleReplayPipelineTest), sans
 * dépendre d'un émulateur/appareil Android pour exécuter le test.
 */
class BlePipelineEndToEndTest {

    private val gson = Gson()

    private fun reading(json: String) = gson.fromJson(json, BioSenseReading::class.java)

    private val normalJson = """
        {"bpm":82,"spo2":97,"temp":36.8,"fr":18,"hrv":35,"meows":0,"risk":"green","finger":true,"sqi":true}
    """.trimIndent()

    private val redJson = """
        {"bpm":128,"spo2":90,"temp":39.2,"fr":28,"hrv":12,"meows":8,"risk":"red","finger":true,"sqi":true}
    """.trimIndent()

    private val unreliableJson = """
        {"bpm":115,"spo2":88,"temp":36.9,"fr":20,"hrv":40,"meows":0,"risk":"green","finger":true,"sqi":false}
    """.trimIndent()

    @Test
    fun `a red reading is stored and triggers exactly one alert`() = runBlocking {
        val stored = mutableListOf<Pair<Int, BioSenseReading>>()
        val alerted = mutableListOf<Int>()
        val ingestor = BleReadingIngestor(
            onMeasurement = { patientId, r -> stored.add(patientId to r) },
            onAlertTriggered = { patientId -> alerted.add(patientId) }
        )

        ingestor.ingest(reading(redJson), patientId = 7)

        assertEquals("La mesure doit être stockée", 1, stored.size)
        assertEquals(7, stored[0].first)
        assertEquals(8, stored[0].second.meows)
        assertEquals("L'alerte doit se déclencher une fois", listOf(7), alerted)
    }

    @Test
    fun `a red reading repeated does not re-trigger the alert (debounce)`() = runBlocking {
        val alerted = mutableListOf<Int>()
        val ingestor = BleReadingIngestor(
            onMeasurement = { _, _ -> },
            onAlertTriggered = { patientId -> alerted.add(patientId) }
        )

        repeat(5) { ingestor.ingest(reading(redJson), patientId = 7) }

        assertEquals("Une seule alerte malgré 5 lectures rouges", listOf(7), alerted)
    }

    @Test
    fun `risk returning to green re-arms the alert for the next red episode`() = runBlocking {
        val alerted = mutableListOf<Int>()
        val ingestor = BleReadingIngestor(
            onMeasurement = { _, _ -> },
            onAlertTriggered = { patientId -> alerted.add(patientId) }
        )

        ingestor.ingest(reading(redJson), patientId = 7)
        ingestor.ingest(reading(normalJson), patientId = 7) // retour au vert
        ingestor.ingest(reading(redJson), patientId = 7)    // nouvel épisode rouge

        assertEquals("Deux épisodes rouges distincts = deux alertes", listOf(7, 7), alerted)
    }

    @Test
    fun `an unreliable signal is neither stored nor alerted`() = runBlocking {
        val stored = mutableListOf<Pair<Int, BioSenseReading>>()
        val alerted = mutableListOf<Int>()
        val ingestor = BleReadingIngestor(
            onMeasurement = { patientId, r -> stored.add(patientId to r) },
            onAlertTriggered = { patientId -> alerted.add(patientId) }
        )

        ingestor.ingest(reading(unreliableJson), patientId = 7)

        assertEquals(emptyList<Pair<Int, BioSenseReading>>(), stored)
        assertEquals(emptyList<Int>(), alerted)
    }

    @Test
    fun `two different patients get independent alert debounce state`() = runBlocking {
        val alerted = mutableListOf<Int>()
        val ingestor = BleReadingIngestor(
            onMeasurement = { _, _ -> },
            onAlertTriggered = { patientId -> alerted.add(patientId) }
        )

        ingestor.ingest(reading(redJson), patientId = 1)
        ingestor.ingest(reading(redJson), patientId = 2)
        ingestor.ingest(reading(redJson), patientId = 1) // toujours rouge pour 1, pas de re-alerte

        assertEquals(listOf(1, 2), alerted)
    }
}
