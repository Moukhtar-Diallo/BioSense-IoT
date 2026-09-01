package com.vitasense.biosensemothers.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.vitasense.biosensemothers.data.Patient
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.databinding.ActivityAddPatientBinding
import kotlinx.coroutines.launch

// Ajout ou édition d'un profil patiente. Pour l'édition, passer
// EXTRA_PATIENT_ID ; les champs sont alors pré-remplis.
class AddPatientActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATIENT_ID = "extra_patient_id"
    }

    private lateinit var binding: ActivityAddPatientBinding
    private lateinit var repository: PatientRepository
    private var editingPatientId: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAddPatientBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = PatientRepository(this)

        editingPatientId = intent.getIntExtra(EXTRA_PATIENT_ID, -1).takeIf { it != -1 }
        editingPatientId?.let { id -> prefillFromExistingPatient(id) }

        binding.btnSavePatient.setOnClickListener { savePatient() }
    }

    private fun prefillFromExistingPatient(patientId: Int) {
        lifecycleScope.launch {
            val p = repository.getPatient(patientId) ?: return@launch
            binding.inputName.setText(p.name)
            binding.inputGestationalAge.setText(p.gestationalWeekAge.toString())
            binding.inputDueDate.setText(p.dueDate)
            binding.inputGravidity.setText(p.gravidity.toString())
            binding.inputParity.setText(p.parity.toString())
            binding.inputBloodType.setText(p.bloodType)
        }
    }

    private fun savePatient() {
        val name = binding.inputName.text?.toString()?.trim().orEmpty()
        val gestationalAge = binding.inputGestationalAge.text?.toString()?.toIntOrNull()
        val dueDate = binding.inputDueDate.text?.toString()?.trim().orEmpty()
        val gravidity = binding.inputGravidity.text?.toString()?.toIntOrNull() ?: 0
        val parity = binding.inputParity.text?.toString()?.toIntOrNull() ?: 0
        val bloodType = binding.inputBloodType.text?.toString()?.trim().orEmpty()

        if (name.isEmpty() || gestationalAge == null || dueDate.isEmpty()) {
            Toast.makeText(this, "Nom, âge gestationnel et DPA sont obligatoires", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            val patient = Patient(
                id = editingPatientId ?: 0,
                name = name,
                gestationalWeekAge = gestationalAge,
                dueDate = dueDate,
                gravidity = gravidity,
                parity = parity,
                bloodType = bloodType
            )
            if (editingPatientId != null) {
                repository.updatePatient(patient)
            } else {
                repository.addPatient(patient)
            }
            finish()
        }
    }
}
