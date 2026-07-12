package com.vitasense.biosensemothers.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.databinding.ActivityAlertBinding
import kotlinx.coroutines.launch

// Écran d'alerte critique affiché plein écran lorsqu'une patiente passe
// au niveau de risque "red" (MEOWS >= 5). Reste visible même sur écran
// verrouillé (cf. AndroidManifest, showWhenLocked/turnScreenOn).
class AlertActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATIENT_ID = "extra_patient_id"
    }

    private lateinit var binding: ActivityAlertBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAlertBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val patientId = intent.getIntExtra(EXTRA_PATIENT_ID, -1)
        val repository = PatientRepository(this)

        lifecycleScope.launch {
            val patient = repository.getPatient(patientId)
            val latest = repository.getRecentMeasurements(patientId, 1).firstOrNull()

            binding.textAlertPatientName.text = patient?.name ?: "Patiente"
            if (latest != null) {
                binding.textAlertVitals.text =
                    "BPM ${latest.bpm} · SpO2 ${latest.spo2}% · ${latest.temperature}°C · MEOWS ${latest.meowsScore}"
            }
        }

        binding.btnDismissAlert.setOnClickListener { finish() }
    }
}
