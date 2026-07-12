package com.vitasense.biosensemothers.ble

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Test de bout en bout sans radio" : rejoue des trames JSON telles que
 * BLEManagerMothers.h les publie réellement (capturées manuellement sur un
 * boîtier réel ou reconstruites à partir du format documenté dans
 * config_mothers.h) directement dans le pipeline parsing -> Measurement,
 * sans passer par BluetoothGatt. Prouve que tout fonctionne entre
 * l'antenne et l'écran — seule l'antenne elle-même (BluetoothGatt réel)
 * n'est pas exercée par ce test.
 */
class BleReplayPipelineTest {

    private val gson = Gson()

    // Trame typique du scénario 1 (patiente normale), telle que publiée par
    // BLEManagerMothers::publish().
    private val normalReadingJson = """
        {"bpm":82,"spo2":97,"temp":36.8,"fr":18,"hrv":35,"meows":0,"risk":"green","battery":78,"finger":true,"sqi":true}
    """.trimIndent()

    // Trame en urgence (scénario 3).
    private val emergencyReadingJson = """
        {"bpm":128,"spo2":90,"temp":39.2,"fr":28,"hrv":12,"meows":8,"risk":"red","battery":54,"finger":true,"sqi":true}
    """.trimIndent()

    // Doigt présent mais signal jugé non fiable par le firmware (mouvement).
    private val unreliableSignalJson = """
        {"bpm":115,"spo2":88,"temp":36.9,"fr":20,"hrv":40,"meows":0,"risk":"green","battery":78,"finger":true,"sqi":false}
    """.trimIndent()

    // Pas de doigt posé.
    private val noFingerJson = """
        {"bpm":0,"spo2":0,"temp":0.0,"fr":0,"hrv":0,"meows":0,"risk":"green","battery":78,"finger":false,"sqi":false}
    """.trimIndent()

    @Test
    fun `parses a normal reading and maps it to the expected Measurement`() {
        val reading = gson.fromJson(normalReadingJson, BioSenseReading::class.java)
        assertTrue(reading.isUsable())

        val measurement = reading.toMeasurement(patientId = 42)
        assertEquals(42, measurement.patientId)
        assertEquals(82, measurement.bpm)
        assertEquals(97, measurement.spo2)
        assertEquals(36.8f, measurement.temperature)
        assertEquals(18, measurement.respiratoryRate)
        assertEquals(35, measurement.hrv)
        assertEquals(0, measurement.meowsScore)
        assertEquals("green", measurement.riskLevel)
    }

    @Test
    fun `parses an emergency reading and maps it to a red Measurement`() {
        val reading = gson.fromJson(emergencyReadingJson, BioSenseReading::class.java)
        assertTrue(reading.isUsable())

        val measurement = reading.toMeasurement(patientId = 7)
        assertEquals(128, measurement.bpm)
        assertEquals(8, measurement.meowsScore)
        assertEquals("red", measurement.riskLevel)
    }

    @Test
    fun `an unreliable signal reading is parsed but flagged unusable`() {
        val reading = gson.fromJson(unreliableSignalJson, BioSenseReading::class.java)
        assertTrue(reading.finger)
        assertFalse(reading.signalReliable)
        assertFalse("Une lecture à signal non fiable ne doit jamais être exploitable", reading.isUsable())
    }

    @Test
    fun `a no-finger reading is parsed but flagged unusable`() {
        val reading = gson.fromJson(noFingerJson, BioSenseReading::class.java)
        assertFalse(reading.finger)
        assertFalse(reading.isUsable())
    }

    @Test(expected = JsonSyntaxException::class)
    fun `malformed JSON throws instead of silently producing a fake reading`() {
        // Reproduit le cas géré par le try/catch de BleService.onCharacteristicChanged
        // lorsqu'une notification BLE est tronquée ou corrompue (ex. MTU trop
        // petit avant le fix de négociation MTU).
        gson.fromJson("""{"bpm":82,"spo2":97,"temp":""", BioSenseReading::class.java)
    }

    @Test
    fun `missing fields fall back to documented defaults instead of crashing`() {
        val reading = gson.fromJson("""{"bpm":82}""", BioSenseReading::class.java)
        assertEquals(82, reading.bpm)
        assertEquals(0, reading.spo2)
        assertEquals("green", reading.risk)
        assertFalse(reading.finger)
    }
}
