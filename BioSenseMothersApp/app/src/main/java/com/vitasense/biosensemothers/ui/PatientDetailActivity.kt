package com.vitasense.biosensemothers.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.vitasense.biosensemothers.data.Measurement
import com.vitasense.biosensemothers.data.PatientRepository
import com.vitasense.biosensemothers.databinding.ActivityPatientDetailBinding
import com.vitasense.biosensemothers.export.ReportExporter
import com.vitasense.biosensemothers.model.RiskPredictor
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class PatientDetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATIENT_ID = "extra_patient_id"
    }

    private lateinit var binding: ActivityPatientDetailBinding
    private lateinit var repository: PatientRepository
    private var patientId: Int = -1

    private val historyAdapter = MeasurementHistoryAdapter()
    private val manualAdapter = ManualMeasurementAdapter()
    private var riskPredictor: RiskPredictor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPatientDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        patientId = intent.getIntExtra(EXTRA_PATIENT_ID, -1)
        if (patientId == -1) {
            finish()
            return
        }
        repository = PatientRepository(this)
        riskPredictor = try { RiskPredictor(this) } catch (e: Exception) { null }

        binding.toolbar.setNavigationOnClickListener { finish() }
        setupChart()
        setupLists()
        setupTabs()
        observePatient()
        observeMeasurements()

        binding.btnAddManualMeasurement.setOnClickListener {
            startActivity(
                Intent(this, ManualInputActivity::class.java)
                    .putExtra(ManualInputActivity.EXTRA_PATIENT_ID, patientId)
            )
        }

        binding.btnExportPdf.setOnClickListener { exportReport() }
    }

    private fun setupLists() {
        binding.recyclerHistory.layoutManager = LinearLayoutManager(this)
        binding.recyclerHistory.adapter = historyAdapter

        binding.recyclerManual.layoutManager = LinearLayoutManager(this)
        binding.recyclerManual.adapter = manualAdapter
    }

    private fun setupTabs() {
        binding.tabLayout.addOnTabSelectedListener(
            object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab) {
                    binding.containerRealtime.visibility = if (tab.position == 0) android.view.View.VISIBLE else android.view.View.GONE
                    binding.recyclerHistory.visibility = if (tab.position == 1) android.view.View.VISIBLE else android.view.View.GONE
                    binding.containerManual.visibility = if (tab.position == 2) android.view.View.VISIBLE else android.view.View.GONE
                }
                override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
                override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
            }
        )
    }

    private fun setupChart() {
        val chart = binding.chartVitals
        chart.description.isEnabled = false
        chart.xAxis.position = XAxis.XAxisPosition.BOTTOM
        chart.axisRight.isEnabled = true
        chart.axisLeft.setDrawGridLines(false)
        chart.legend.isEnabled = true
    }

    private fun observePatient() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observePatient(patientId).collect { patient ->
                    patient ?: return@collect
                    binding.toolbar.title = patient.name
                    binding.textHeaderName.text = patient.name
                    binding.textHeaderInfo.text =
                        "${patient.gestationalWeekAge} SA · DPA ${patient.dueDate} · " +
                            "G${patient.gravidity}P${patient.parity} · ${patient.bloodType}"
                }
            }
        }
    }

    private fun observeMeasurements() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeMeasurements(patientId).collect { measurements ->
                    historyAdapter.submitList(measurements)
                    manualAdapter.submitList(measurements.filter { it.hasManualData() })
                    updateRealtimeSection(measurements)
                }
            }
        }
    }

    private fun Measurement.hasManualData(): Boolean =
        bloodPressureSystolic != null || bloodGlucose != null || weight != null ||
            hasEdema != null || fetalMovements != null || hemoglobin != null ||
            !notes.isNullOrBlank()

    private fun updateRealtimeSection(measurements: List<Measurement>) {
        val latest = measurements.firstOrNull()
        binding.textRealtimeValues.text = if (latest != null) {
            val spo2Marker = if (latest.spo2Calibrated) "" else "**"
            val spo2Note = if (latest.spo2Calibrated) {
                ""
            } else {
                "\n** SpO2 non calibrée contre un oxymètre médical de référence " +
                    "(SPO2_CALIBRATED=false côté firmware) — à traiter comme une " +
                    "estimation, pas une mesure certifiée."
            }
            "BPM: ${latest.bpm}   SpO2: ${latest.spo2}%$spo2Marker   Temp: ${latest.temperature}°C\n" +
                "FR: ${latest.respiratoryRate}/min*   HRV: ${latest.hrv} ms\n" +
                "MEOWS: ${latest.meowsScore}   Risque: ${latest.riskLevel.uppercase()}\n" +
                "* FR estimée par PPG : précision non validée sur données réelles " +
                "(corrélation ~0,05 vs vérité terrain, cf. VALIDATION_RESULTS.md). " +
                "Préférer une saisie manuelle via l'onglet Saisies manuelles." +
                spo2Note
        } else {
            "Aucune mesure disponible"
        }

        if (latest != null) {
            val last5Avg = measurements.take(5).map { it.bpm }.average().toFloat()
            val result = riskPredictor?.predict(
                latest.bpm, last5Avg, latest.spo2, latest.temperature,
                latest.respiratoryRate, latest.hrv, latest.meowsScore
            )
            binding.textAiPrediction.text = if (result != null) {
                "Prédiction IA : ${result.prediction.label.uppercase()} " +
                    "(confiance ${(result.confidence * 100).toInt()}%)"
            } else {
                ""
            }
        } else {
            binding.textAiPrediction.text = ""
        }

        val cutoff = System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(30)
        val windowed = measurements.filter { it.timestamp >= cutoff }.sortedBy { it.timestamp }
        renderChart(windowed)
    }

    private fun renderChart(measurements: List<Measurement>) {
        if (measurements.isEmpty()) {
            binding.chartVitals.clear()
            return
        }
        val bpmEntries = measurements.mapIndexed { i, m -> Entry(i.toFloat(), m.bpm.toFloat()) }
        val spo2Entries = measurements.mapIndexed { i, m -> Entry(i.toFloat(), m.spo2.toFloat()) }
        val tempEntries = measurements.mapIndexed { i, m -> Entry(i.toFloat(), m.temperature * 10f) } // échelle x10 pour partager l'axe

        val bpmSet = LineDataSet(bpmEntries, "BPM").apply { color = android.graphics.Color.RED; setDrawCircles(false) }
        val spo2Set = LineDataSet(spo2Entries, "SpO2 (%)").apply { color = android.graphics.Color.BLUE; setDrawCircles(false) }
        val tempSet = LineDataSet(tempEntries, "Temp x10 (°C)").apply { color = android.graphics.Color.rgb(230, 126, 34); setDrawCircles(false) }

        binding.chartVitals.data = LineData(bpmSet, spo2Set, tempSet)
        binding.chartVitals.invalidate()
    }

    private fun exportReport() {
        lifecycleScope.launch {
            val currentPatient = repository.getPatient(patientId) ?: return@launch
            val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24)
            val measurements = repository.getMeasurementsSince(patientId, cutoff)
            val chartBitmap = binding.chartVitals.chartBitmap

            val file = ReportExporter.exportPatientReport(
                this@PatientDetailActivity, currentPatient, measurements, chartBitmap
            )

            if (file != null) {
                val uri = FileProvider.getUriForFile(
                    this@PatientDetailActivity,
                    "$packageName.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/pdf")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(shareIntent)
            } else {
                Toast.makeText(this@PatientDetailActivity, "Échec de l'export PDF", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() {
        riskPredictor?.close()
        super.onDestroy()
    }
}
