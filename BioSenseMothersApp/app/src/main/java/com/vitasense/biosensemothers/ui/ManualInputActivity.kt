package com.vitasense.biosensemothers.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.databinding.ActivityManualInputBinding
import com.vitasense.biosensemothers.model.MeowsCalculator
import kotlinx.coroutines.launch

// Saisies complémentaires non mesurées par les capteurs (TA, glycémie, poids,
// œdèmes, mouvements fœtaux, hémoglobine, notes). Les valeurs automatiques
// (BPM/SpO2/Temp/FR) de la dernière mesure connue sont reportées pour
// recalculer un score MEOWS complet incluant la tension artérielle.
class ManualInputActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATIENT_ID = "extra_patient_id"
    }

    private lateinit var binding: ActivityManualInputBinding
    private lateinit var repository: PatientRepository
    private var patientId: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityManualInputBinding.inflate(layoutInflater)
        setContentView(binding.root)

        patientId = intent.getIntExtra(EXTRA_PATIENT_ID, -1)
        if (patientId == -1) {
            finish()
            return
        }
        repository = PatientRepository(this)

        binding.btnSaveManualInput.setOnClickListener { saveManualInput() }
    }

    private fun saveManualInput() {
        val systolic = binding.inputSystolic.text?.toString()?.toIntOrNull()
        val diastolic = binding.inputDiastolic.text?.toString()?.toIntOrNull()
        val glucose = binding.inputGlucose.text?.toString()?.toFloatOrNull()
        val weight = binding.inputWeight.text?.toString()?.toFloatOrNull()
        val hasEdema = binding.switchEdema.isChecked
        val fetalMovements = binding.inputFetalMovements.text?.toString()?.toIntOrNull()
        val hemoglobin = binding.inputHemoglobin.text?.toString()?.toFloatOrNull()
        val notes = binding.inputNotes.text?.toString()?.trim()

        val error = validate(systolic, diastolic, glucose, weight, fetalMovements, hemoglobin)
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            val lastAuto = repository.getRecentMeasurements(patientId, 1).firstOrNull()
            val bpm = lastAuto?.bpm ?: 0
            val spo2 = lastAuto?.spo2 ?: 0
            val temp = lastAuto?.temperature ?: 0f
            val fr = lastAuto?.respiratoryRate ?: 0
            val hrv = lastAuto?.hrv ?: 0

            val meows = MeowsCalculator.compute(bpm, spo2, temp, fr, systolic)

            val measurement = Measurement(
                patientId = patientId,
                bpm = bpm,
                spo2 = spo2,
                temperature = temp,
                respiratoryRate = fr,
                hrv = hrv,
                meowsScore = meows.score,
                riskLevel = meows.risk.label,
                bloodPressureSystolic = systolic,
                bloodPressureDiastolic = diastolic,
                bloodGlucose = glucose,
                weight = weight,
                hasEdema = hasEdema,
                fetalMovements = fetalMovements,
                hemoglobin = hemoglobin,
                notes = notes
            )
            repository.addMeasurement(measurement)
            finish()
        }
    }

    private fun validate(
        systolic: Int?, diastolic: Int?, glucose: Float?, weight: Float?,
        fetalMovements: Int?, hemoglobin: Float?
    ): String? {
        if (systolic != null && systolic !in 60..220) return "Tension systolique hors plage (60–220 mmHg)"
        if (diastolic != null && diastolic !in 40..130) return "Tension diastolique hors plage (40–130 mmHg)"
        if (glucose != null && (glucose < 1.0f || glucose > 30.0f)) return "Glycémie hors plage (1,0–30,0 mmol/L)"
        if (weight != null && (weight < 30f || weight > 150f)) return "Poids hors plage (30–150 kg)"
        if (fetalMovements != null && fetalMovements !in 0..50) return "Mouvements fœtaux hors plage (0–50)"
        if (hemoglobin != null && (hemoglobin < 3.0f || hemoglobin > 20.0f)) return "Hémoglobine hors plage (3,0–20,0 g/dL)"
        return null
    }
}
