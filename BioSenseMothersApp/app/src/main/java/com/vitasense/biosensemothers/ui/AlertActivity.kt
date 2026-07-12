package com.vitasense.biosensemothers.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.databinding.ActivityAlertBinding
import kotlinx.coroutines.launch

// Écran d'alerte critique affiché plein écran lorsqu'une patiente passe
// au niveau de risque "red" (MEOWS >= 5). Reste visible même sur écran
// verrouillé (cf. AndroidManifest, showWhenLocked/turnScreenOn).
//
// launchMode="singleTop" (cf. AndroidManifest) : si l'alerte est déjà au
// premier plan quand une nouvelle lecture rouge arrive, l'instance existante
// est réutilisée via onNewIntent() plutôt que d'empiler une nouvelle
// activité — sans ça, une lecture BLE rouge toutes les secondes empilerait
// une AlertActivity par seconde.
class AlertActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATIENT_ID = "extra_patient_id"
    }

    private lateinit var binding: ActivityAlertBinding
    private lateinit var repository: PatientRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAlertBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = PatientRepository(this)
        binding.btnDismissAlert.setOnClickListener { finish() }

        loadVitals(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        loadVitals(intent)
    }

    private fun loadVitals(intent: Intent) {
        val patientId = intent.getIntExtra(EXTRA_PATIENT_ID, -1)

        lifecycleScope.launch {
            val patient = repository.getPatient(patientId)
            val latest = repository.getRecentMeasurements(patientId, 1).firstOrNull()

            binding.textAlertPatientName.text = patient?.name ?: "Patiente"
            if (latest != null) {
                binding.textAlertVitals.text =
                    "BPM ${latest.bpm} · SpO2 ${latest.spo2}% · ${latest.temperature}°C · MEOWS ${latest.meowsScore}"
            }
        }
    }
}
