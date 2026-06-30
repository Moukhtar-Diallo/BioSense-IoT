package com.vitasense.biosense.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.data.LineDataSet
import com.vitasense.biosense.R
import com.vitasense.biosense.ble.BleConstants
import com.vitasense.biosense.ble.BleService
import com.vitasense.biosense.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: HealthViewModel by viewModels()

    private var bleService: BleService? = null
    private var serviceBound = false

    // Chart : fenêtre de 60 points (≈ 60 secondes)
    private val chartEntries = ArrayList<Entry>()
    private var chartX = 0f
    private lateinit var hrDataSet: LineDataSet

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupChart()
        observeViewModel()
        requestPermissionsAndStart()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(BleConstants.ACTION_GATT_CONNECTED)
            addAction(BleConstants.ACTION_GATT_DISCONNECTED)
            addAction(BleConstants.ACTION_DATA_AVAILABLE)
        }
        LocalBroadcastManager.getInstance(this).registerReceiver(bleReceiver, filter)
    }

    override fun onStop() {
        LocalBroadcastManager.getInstance(this).unregisterReceiver(bleReceiver)
        super.onStop()
    }

    override fun onDestroy() {
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
        }
        super.onDestroy()
    }

    // ── Permissions ───────────────────────────────────────────────────────────

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val allGranted = results.values.all { it }
        if (allGranted) startBleService()
        else Toast.makeText(this, "Permissions BLE requises", Toast.LENGTH_LONG).show()
    }

    private fun requestPermissionsAndStart() {
        val needed = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.BLUETOOTH)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (needed.isEmpty()) startBleService()
        else permissionLauncher.launch(needed.toTypedArray())
    }

    // ── Service BLE ───────────────────────────────────────────────────────────

    private fun startBleService() {
        val intent = Intent(this, BleService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            bleService = (binder as BleService.LocalBinder).getService()
            serviceBound = true
        }
        override fun onServiceDisconnected(name: ComponentName) {
            bleService = null
            serviceBound = false
        }
    }

    // ── Réception données BLE ─────────────────────────────────────────────────

    private val bleReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BleConstants.ACTION_GATT_CONNECTED    -> viewModel.onBleConnected()
                BleConstants.ACTION_GATT_DISCONNECTED -> viewModel.onBleDisconnected()
                BleConstants.ACTION_DATA_AVAILABLE    -> {
                    val bpm    = intent.getFloatExtra(BleConstants.EXTRA_BPM,  0f)
                    val spo2   = intent.getFloatExtra(BleConstants.EXTRA_SPO2, 0f)
                    val temp   = intent.getFloatExtra(BleConstants.EXTRA_TEMP, 0f)
                    val hrv    = intent.getFloatExtra(BleConstants.EXTRA_HRV,  0f)
                    val finger = intent.getBooleanExtra(BleConstants.EXTRA_FINGER, false)
                    viewModel.onNewMeasurement(bpm, spo2, temp, hrv, finger)
                    if (bpm > 0f) addChartPoint(bpm)
                }
            }
        }
    }

    // ── Observation ViewModel ─────────────────────────────────────────────────

    private fun observeViewModel() {
        viewModel.live.observe(this) { data ->
            // Chip BLE
            if (data.bleConnected) {
                binding.tvBleStatus.text = "● Connecté"
                binding.tvBleStatus.setTextColor(ContextCompat.getColor(this, R.color.risk_normal))
            } else {
                binding.tvBleStatus.text = "● Déconnecté"
                binding.tvBleStatus.setTextColor(ContextCompat.getColor(this, R.color.risk_alert))
            }

            // Basculer entre état déconnecté et connecté
            if (data.bleConnected) {
                binding.cardConnect.visibility = View.GONE
                binding.layoutConnected.visibility = View.VISIBLE

                if (data.fingerDetected) {
                    binding.tvNoFinger.visibility = View.GONE
                    binding.cardMetrics.visibility = View.VISIBLE
                    binding.cardRisk.visibility = View.VISIBLE
                } else {
                    binding.tvNoFinger.visibility = View.VISIBLE
                    binding.cardMetrics.visibility = View.GONE
                    binding.cardRisk.visibility = View.GONE
                }
            } else {
                binding.cardConnect.visibility = View.VISIBLE
                binding.layoutConnected.visibility = View.GONE
            }

            // Métriques
            binding.tvBpm.text  = if (data.bpm  > 0) "${data.bpm.toInt()} bpm"  else "-- bpm"
            binding.tvSpo2.text = if (data.spo2 > 0) "${data.spo2.toInt()}%"    else "--%"
            binding.tvTemp.text = if (data.temperature > 0)
                "%.1f°C".format(data.temperature) else "--.-°C"
            binding.tvHrv.text  = if (data.hrv  > 0) "${data.hrv.toInt()} ms"  else "-- ms"

            // Badge de risque
            binding.tvRiskLabel.text = data.riskLabel
            binding.cardRisk.setCardBackgroundColor(
                ContextCompat.getColor(this, data.riskColorRes)
            )
        }
    }

    // ── Graphique MPAndroidChart ──────────────────────────────────────────────

    private fun setupChart() {
        hrDataSet = LineDataSet(chartEntries, "FC (bpm)").apply {
            color = ContextCompat.getColor(this@MainActivity, R.color.chart_line)
            setDrawCircles(false)
            lineWidth = 2f
            mode = LineDataSet.Mode.CUBIC_BEZIER
            setDrawValues(false)
        }

        binding.chart.apply {
            data = LineData(hrDataSet)
            description.isEnabled = false
            legend.isEnabled = false
            setTouchEnabled(false)
            xAxis.isEnabled = false
            axisLeft.apply {
                axisMinimum = 40f
                axisMaximum = 160f
                setDrawGridLines(true)
            }
            axisRight.isEnabled = false
        }
    }

    private fun addChartPoint(bpm: Float) {
        chartEntries.add(Entry(chartX++, bpm))
        if (chartEntries.size > 60) chartEntries.removeAt(0)

        hrDataSet.notifyDataSetChanged()
        binding.chart.data.notifyDataChanged()
        binding.chart.notifyDataSetChanged()
        binding.chart.invalidate()
    }
}
