package com.vitasense.biosensemothers.model

import android.content.Context
import android.content.res.AssetFileDescriptor
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

enum class RiskPrediction(val label: String) {
    NORMAL("normal"),
    A_SURVEILLER("à_surveiller"),
    ALERTE("alerte")
}

data class RiskPredictionResult(
    val prediction: RiskPrediction,
    val confidence: Float,
    val disclaimer: String = "Score éducatif — ne remplace pas un avis médical professionnel"
)

// Modèle de classification de risque entraîné sur un dataset synthétique
// généré à partir des seuils cliniques MEOWS/OMS (voir train_model/train_risk_model.py).
// 7 entrées normalisées 0-1 : bpm, bpm_avg5, spo2, temp, fr, hrv, meows.
class RiskPredictor(context: Context) {

    private val interpreter: Interpreter = Interpreter(loadModelFile(context))

    private fun loadModelFile(context: Context): MappedByteBuffer {
        val afd: AssetFileDescriptor = context.assets.openFd(MODEL_FILE)
        val inputStream = FileInputStream(afd.fileDescriptor)
        val channel = inputStream.channel
        return channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
    }

    fun predict(
        bpm: Int,
        bpmAvg5: Float,
        spo2: Int,
        tempC: Float,
        respiratoryRate: Int,
        hrv: Int,
        meowsScore: Int
    ): RiskPredictionResult {
        val input = arrayOf(
            floatArrayOf(
                normalize(bpm.toFloat(), 40f, 170f),
                normalize(bpmAvg5, 40f, 170f),
                normalize(spo2.toFloat(), 70f, 100f),
                normalize(tempC, 34f, 41f),
                normalize(respiratoryRate.toFloat(), 5f, 40f),
                (hrv.toFloat() / 120f).coerceIn(0f, 1f),
                (meowsScore.toFloat() / 8f).coerceIn(0f, 1f)
            )
        )
        val output = Array(1) { FloatArray(3) }
        interpreter.run(input, output)

        val probabilities = output[0]
        val maxIndex = probabilities.indices.maxByOrNull { probabilities[it] } ?: 0
        val prediction = when (maxIndex) {
            0 -> RiskPrediction.NORMAL
            1 -> RiskPrediction.A_SURVEILLER
            else -> RiskPrediction.ALERTE
        }
        return RiskPredictionResult(prediction, probabilities[maxIndex])
    }

    private fun normalize(value: Float, min: Float, max: Float): Float =
        ((value - min) / (max - min)).coerceIn(0f, 1f)

    fun close() {
        interpreter.close()
    }

    companion object {
        private const val MODEL_FILE = "risk_model_mothers.tflite"
    }
}
