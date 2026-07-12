package com.vitasense.biosensemothers.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import android.widget.Toast
import com.vitasense.biosensemothers.ble.BleConnectionState
import com.vitasense.biosensemothers.ble.BleService
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.databinding.ActivityMainBinding
import com.vitasense.biosensemothers.demo.DemoScenarioDialog
import com.vitasense.biosensemothers.demo.DemoScenarioRunner
import com.vitasense.biosensemothers.model.RiskLevel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: PatientAdapter
    private lateinit var repository: PatientRepository

    private val viewModel by lazy {
        androidx.lifecycle.ViewModelProvider(this)[PatientListViewModel::class.java]
    }

    private var bleService: BleService? = null
    private var activeMeasurePatient: PatientCardUiState? = null

    // Patientes pour lesquelles une alerte rouge est déjà affichée : évite de
    // relancer le son + l'écran d'alerte à chaque lecture BLE (1/seconde)
    // tant que le risque reste rouge. Une nouvelle alerte n'est déclenchée
    // que sur la transition non-rouge → rouge (nouvel épisode).
    private val patientsCurrentlyAlerting = mutableSetOf<Int>()

    private val bleConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            bleService = (service as BleService.LocalBinder).getService()
            observeBleReadings()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            bleService = null
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            startMeasurement()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = PatientRepository(this)

        adapter = PatientAdapter(
            onMeasureClick = { state ->
                activeMeasurePatient = state
                ensureBlePermissionsThenMeasure()
            },
            onDetailClick = { state ->
                startActivity(
                    Intent(this, PatientDetailActivity::class.java)
                        .putExtra(PatientDetailActivity.EXTRA_PATIENT_ID, state.patient.id)
                )
            }
        )
        binding.recyclerPatients.layoutManager = LinearLayoutManager(this)
        binding.recyclerPatients.adapter = adapter

        binding.fabAddPatient.setOnClickListener {
            startActivity(Intent(this, AddPatientActivity::class.java))
        }

        binding.btnDemoMode.setOnClickListener {
            DemoScenarioDialog.show(this) { scenario ->
                lifecycleScope.launch {
                    val risk = DemoScenarioRunner.applyToFirstPatient(repository, scenario)
                    if (risk == RiskLevel.RED) {
                        playAlertSound()
                        val patientId = repository.observePatients().first().first().id
                        startActivity(
                            Intent(this@MainActivity, AlertActivity::class.java)
                                .putExtra(AlertActivity.EXTRA_PATIENT_ID, patientId)
                        )
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.dashboard.collect { states ->
                    adapter.submitList(states)
                }
            }
        }

        bindService(
            Intent(this, BleService::class.java), bleConnection, Context.BIND_AUTO_CREATE
        )
    }

    private fun ensureBlePermissionsThenMeasure() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions += Manifest.permission.BLUETOOTH_SCAN
            permissions += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            permissions += Manifest.permission.ACCESS_FINE_LOCATION
        }
        val missing = permissions.filter {
            checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            startMeasurement()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun startMeasurement() {
        val patient = activeMeasurePatient ?: return
        bleService?.activePatientId = patient.patient.id
        bleService?.startScanAndConnect()
    }

    private fun observeBleReadings() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleService?.connectionState?.collect { state ->
                    if (state is BleConnectionState.Error) {
                        Toast.makeText(this@MainActivity, state.message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bleService?.lastReading?.collect { nullableReading ->
                    val reading = nullableReading ?: return@collect
                    val patientId = bleService?.activePatientId ?: return@collect
                    if (!reading.finger) return@collect

                    val measurement = Measurement(
                        patientId = patientId,
                        bpm = reading.bpm,
                        spo2 = reading.spo2,
                        temperature = reading.temp,
                        respiratoryRate = reading.fr,
                        hrv = reading.hrv,
                        meowsScore = reading.meows,
                        riskLevel = reading.risk
                    )
                    repository.addMeasurement(measurement)

                    if (reading.risk == RiskLevel.RED.label) {
                        if (patientsCurrentlyAlerting.add(patientId)) {
                            playAlertSound()
                            startActivity(
                                Intent(this@MainActivity, AlertActivity::class.java)
                                    .putExtra(AlertActivity.EXTRA_PATIENT_ID, patientId)
                            )
                        }
                    } else {
                        patientsCurrentlyAlerting.remove(patientId)
                    }
                }
            }
        }
    }

    private fun playAlertSound() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            MediaPlayer.create(this, uri)?.apply {
                setOnCompletionListener { release() }
                start()
            }
        } catch (_: Exception) {
            // Silencieux si aucune sonnerie système n'est disponible
        }
    }

    override fun onDestroy() {
        bleService?.disconnect()
        unbindService(bleConnection)
        super.onDestroy()
    }
}
