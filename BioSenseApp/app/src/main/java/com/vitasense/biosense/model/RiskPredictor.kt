package com.vitasense.biosense.model

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Classifieur de risque de santé (usage éducatif – ne remplace pas un avis médical).
 *
 * Entrées du modèle (5 features normalisées) :
 *   bpm, bpm_avg, hrv, temperature, spo2
 *
 * Sorties : probabilités [normal, attention, alerte] → classe majoritaire.
 *
 * Si le fichier assets/risk_model.tflite est absent, un algorithme
 * règle-seuils est utilisé en remplacement.
 */
class RiskPredictor(context: Context) {

    companion object {
        private const val TAG = "RiskPredictor"
        private const val MODEL_FILE = "risk_model.tflite"
        private const val N_FEATURES = 5
        private const val N_CLASSES  = 3
    }

    private var interpreter: Interpreter? = null

    init {
        try {
            val model = loadModel(context)
            interpreter = Interpreter(model, Interpreter.Options().apply { setNumThreads(2) })
            Log.i(TAG, "Modèle TFLite chargé")
        } catch (e: Exception) {
            Log.w(TAG, "Modèle TFLite absent – fallback règles seuils (${ e.message})")
        }
    }

    data class RiskResult(val level: Int, val confidence: Float) {
        val label: String get() = when (level) {
            0    -> "NORMAL"
            1    -> "À SURVEILLER"
            else -> "ALERTE"
        }
        val colorRes: Int get() = when (level) {
            0    -> android.R.color.holo_green_dark
            1    -> android.R.color.holo_orange_dark
            else -> android.R.color.holo_red_dark
        }
    }

    /**
     * Prédit un niveau de risque à partir des dernières mesures.
     * @param bpmAvg Moyenne glissante du BPM (fenêtre ≈ 1 min).
     */
    fun predict(
        bpm:    Float,
        bpmAvg: Float,
        hrv:    Float,
        temp:   Float,
        spo2:   Float
    ): RiskResult {
        val interp = interpreter ?: return rulesBased(bpm, temp, spo2)

        // Normalisation – valeurs calculées sur MIMIC-IV Demo (140 séjours UCI réels)
        // [bpm=93.23±19.62, bpm_avg=93.25±15.20, hrv=3.44±4.40, temp=37.0±1.0, spo2=97.28±2.81]
        val input = ByteBuffer.allocateDirect(N_FEATURES * 4).apply {
            order(ByteOrder.nativeOrder())
            putFloat(normalize(bpm,    93.23f, 19.62f))
            putFloat(normalize(bpmAvg, 93.25f, 15.20f))
            putFloat(normalize(hrv,     3.44f,  4.40f))
            putFloat(normalize(temp,   37.00f,  1.00f))
            putFloat(normalize(spo2,   97.28f,  2.81f))
        }

        val outputBuffer = Array(1) { FloatArray(N_CLASSES) }
        interp.run(input, outputBuffer)

        val probs = outputBuffer[0]
        val bestIdx = probs.indices.maxByOrNull { probs[it] } ?: 0
        return RiskResult(bestIdx, probs[bestIdx])
    }

    fun close() {
        interpreter?.close()
        interpreter = null
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun normalize(value: Float, mean: Float, std: Float): Float =
        if (std == 0f) 0f else (value - mean) / std

    private fun loadModel(context: Context): MappedByteBuffer {
        val fd = context.assets.openFd(MODEL_FILE)
        return FileInputStream(fd.fileDescriptor).channel.map(
            FileChannel.MapMode.READ_ONLY,
            fd.startOffset,
            fd.declaredLength
        )
    }

    /**
     * Algorithme règle-seuils utilisé quand le modèle TFLite n'est pas disponible.
     * Reproduit la logique du firmware pour cohérence.
     */
    private fun rulesBased(bpm: Float, temp: Float, spo2: Float): RiskResult {
        val alertBpm  = bpm  > 0 && (bpm  < 50f || bpm  > 120f)
        val alertTemp = temp > 0 && (temp < 35f || temp >  38.5f)
        val alertSpo2 = spo2 > 0 && spo2 < 94f

        if (alertBpm || alertTemp || alertSpo2) return RiskResult(2, 0.95f)

        val watchBpm  = bpm  > 0 && (bpm  < 55f || bpm  > 110f)
        val watchTemp = temp > 0 && (temp < 36f || temp >  37.8f)
        val watchSpo2 = spo2 > 0 && spo2 < 96f

        if (watchBpm || watchTemp || watchSpo2) return RiskResult(1, 0.85f)

        return RiskResult(0, 0.90f)
    }
}
