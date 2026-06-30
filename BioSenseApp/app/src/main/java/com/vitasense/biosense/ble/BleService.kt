package com.vitasense.biosense.ble

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.vitasense.biosense.R
import com.vitasense.biosense.ui.MainActivity
import java.util.LinkedList

/**
 * Service foreground BLE.
 * Scanne "BioSense_IoT", se connecte en GATT, souscrit aux notifications des
 * 4 caractéristiques, et diffuse les données via LocalBroadcastManager.
 */
@SuppressLint("MissingPermission")
class BleService : Service() {

    companion object {
        private const val TAG = "BleService"
        private const val NOTIF_CHANNEL_ID = "biosense_ble"
        private const val NOTIF_ID = 1
        private const val SCAN_TIMEOUT_MS = 20_000L
    }

    // ── Binder ────────────────────────────────────────────────────────────────
    inner class LocalBinder : Binder() {
        fun getService(): BleService = this@BleService
    }
    private val binder = LocalBinder()
    override fun onBind(intent: Intent?): IBinder = binder

    // ── BLE ───────────────────────────────────────────────────────────────────
    private var bluetoothGatt: BluetoothGatt? = null
    private var scanner: BluetoothLeScanner? = null
    private var scanning = false
    private val handler = Handler(Looper.getMainLooper())

    // File d'attente pour souscrire aux notifications une par une
    private val subscribeQueue = LinkedList<BluetoothGattCharacteristic>()

    // ── Broadcast ─────────────────────────────────────────────────────────────
    private lateinit var broadcaster: LocalBroadcastManager

    // ─────────────────────────────────────────────────────────────────────────
    override fun onCreate() {
        super.onCreate()
        broadcaster = LocalBroadcastManager.getInstance(this)
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification("Recherche du bracelet…"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startScan()
        return START_STICKY
    }

    override fun onDestroy() {
        stopScan()
        bluetoothGatt?.close()
        bluetoothGatt = null
        super.onDestroy()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Scan BLE
    // ─────────────────────────────────────────────────────────────────────────

    private fun startScan() {
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        scanner = adapter.bluetoothLeScanner ?: return

        val filter = ScanFilter.Builder()
            .setDeviceName(BleConstants.DEVICE_NAME)
            .build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        scanning = true
        scanner?.startScan(listOf(filter), settings, scanCallback)
        Log.d(TAG, "Scan démarré")
        updateNotification("Scan BLE en cours…")

        // Arrêter le scan après timeout si pas de connexion
        handler.postDelayed({
            if (scanning) {
                stopScan()
                Log.w(TAG, "Scan timeout – aucun appareil trouvé")
                updateNotification("Aucun bracelet trouvé. Réessai…")
                handler.postDelayed({ startScan() }, 5_000)
            }
        }, SCAN_TIMEOUT_MS)
    }

    private fun stopScan() {
        if (scanning) {
            scanner?.stopScan(scanCallback)
            scanning = false
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            stopScan()
            Log.d(TAG, "Appareil trouvé : ${result.device.address}")
            connect(result.device)
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "Scan failed: $errorCode")
            updateNotification("Erreur scan BLE ($errorCode)")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Connexion GATT
    // ─────────────────────────────────────────────────────────────────────────

    private fun connect(device: BluetoothDevice) {
        updateNotification("Connexion à ${device.address}…")
        bluetoothGatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    Log.d(TAG, "GATT connecté")
                    updateNotification("Connecté – découverte des services…")
                    broadcast(BleConstants.ACTION_GATT_CONNECTED)
                    gatt.discoverServices()
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    Log.d(TAG, "GATT déconnecté (status=$status)")
                    updateNotification("Déconnecté – nouvel essai dans 5 s")
                    broadcast(BleConstants.ACTION_GATT_DISCONNECTED)
                    bluetoothGatt?.close()
                    bluetoothGatt = null
                    handler.postDelayed({ startScan() }, 5_000)
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.e(TAG, "onServicesDiscovered erreur $status")
                return
            }
            Log.d(TAG, "Services découverts")
            subscribeToAllCharacteristics(gatt)
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            val value = characteristic.value ?: return
            handleCharacteristicValue(characteristic.uuid, value)
        }

        // Android 13+ override (API 33)
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleCharacteristicValue(characteristic.uuid, value)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            // Souscrire à la caractéristique suivante dans la file
            subscribeNext(gatt)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Souscription aux notifications (une par une via file d'attente)
    // ─────────────────────────────────────────────────────────────────────────

    private fun subscribeToAllCharacteristics(gatt: BluetoothGatt) {
        val svc = gatt.getService(BleConstants.SERVICE_HR) ?: run {
            Log.e(TAG, "Service HR introuvable")
            return
        }
        subscribeQueue.clear()
        listOf(BleConstants.CHAR_HR, BleConstants.CHAR_TEMP,
               BleConstants.CHAR_SPO2, BleConstants.CHAR_STATUS).forEach { uuid ->
            svc.getCharacteristic(uuid)?.let { subscribeQueue.add(it) }
        }
        subscribeNext(gatt)
    }

    @Suppress("DEPRECATION")
    private fun subscribeNext(gatt: BluetoothGatt) {
        val char = subscribeQueue.poll() ?: run {
            Log.d(TAG, "Toutes les souscriptions activées")
            updateNotification("BioSense connecté ✓")
            return
        }
        gatt.setCharacteristicNotification(char, true)
        char.getDescriptor(BleConstants.CCCD)?.let { desc ->
            desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            gatt.writeDescriptor(desc)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Parsing des valeurs reçues
    // ─────────────────────────────────────────────────────────────────────────

    private fun handleCharacteristicValue(uuid: java.util.UUID, value: ByteArray) {
        when (uuid) {
            BleConstants.CHAR_STATUS -> parseStatusJson(value)
            BleConstants.CHAR_HR     -> parseHR(value)
            BleConstants.CHAR_TEMP   -> parseTemp(value)
            BleConstants.CHAR_SPO2   -> parseSpO2(value)
        }
    }

    private fun parseStatusJson(value: ByteArray) {
        // JSON : {"hr":75,"spo2":98,"temp":36.7,"hrv":12,"risk":0,"finger":true}
        try {
            val json = String(value, Charsets.UTF_8)
            val obj = org.json.JSONObject(json)
            broadcastData(
                bpm    = obj.optDouble("hr",   0.0).toFloat(),
                spo2   = obj.optDouble("spo2", 0.0).toFloat(),
                temp   = obj.optDouble("temp", 0.0).toFloat(),
                hrv    = obj.optDouble("hrv",  0.0).toFloat(),
                risk   = obj.optInt("risk", 0),
                finger = obj.optBoolean("finger", false)
            )
        } catch (e: Exception) {
            Log.w(TAG, "JSON parse error: ${e.message}")
        }
    }

    private fun parseHR(value: ByteArray) {
        if (value.size < 2) return
        val bpm = (value[1].toInt() and 0xFF).toFloat()
        broadcastData(bpm = bpm)
    }

    private fun parseTemp(value: ByteArray) {
        if (value.size < 2) return
        val raw = (value[0].toInt() and 0xFF) or ((value[1].toInt() and 0xFF) shl 8)
        val temp = raw.toShort().toFloat() / 10.0f
        broadcastData(temp = temp)
    }

    private fun parseSpO2(value: ByteArray) {
        if (value.isEmpty()) return
        val spo2 = (value[0].toInt() and 0xFF).toFloat()
        broadcastData(spo2 = spo2)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Broadcast vers l'UI
    // ─────────────────────────────────────────────────────────────────────────

    private fun broadcastData(
        bpm: Float = Float.NaN, spo2: Float = Float.NaN,
        temp: Float = Float.NaN, hrv: Float = Float.NaN,
        risk: Int = -1, finger: Boolean = false
    ) {
        val intent = Intent(BleConstants.ACTION_DATA_AVAILABLE).apply {
            if (!bpm.isNaN())  putExtra(BleConstants.EXTRA_BPM,  bpm)
            if (!spo2.isNaN()) putExtra(BleConstants.EXTRA_SPO2, spo2)
            if (!temp.isNaN()) putExtra(BleConstants.EXTRA_TEMP, temp)
            if (!hrv.isNaN())  putExtra(BleConstants.EXTRA_HRV,  hrv)
            if (risk >= 0)     putExtra(BleConstants.EXTRA_RISK, risk)
            putExtra(BleConstants.EXTRA_FINGER, finger)
        }
        broadcaster.sendBroadcast(intent)
    }

    private fun broadcast(action: String) {
        broadcaster.sendBroadcast(Intent(action))
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Notification foreground
    // ─────────────────────────────────────────────────────────────────────────

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            NOTIF_CHANNEL_ID, "BioSense BLE",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    private fun buildNotification(text: String) =
        NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("BioSense IoT")
            .setContentText(text)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }
}
