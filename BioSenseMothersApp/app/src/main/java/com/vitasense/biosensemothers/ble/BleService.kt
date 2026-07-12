package com.vitasense.biosensemothers.ble

import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

// Connexion BLE au dispositif BioSense_Mothers et réception des trames JSON.
// Miroir des UUID définis dans biosense_mothers_firmware/include/config_mothers.h
class BleService : Service() {

    companion object {
        private const val TAG = "BleService"
        const val DEVICE_NAME = "BioSense_Mothers"

        val SERVICE_UUID: UUID = UUID.fromString("0000180D-0000-1000-8000-00805F9B34FB")
        val CHAR_HR_UUID: UUID = UUID.fromString("00002A37-0000-1000-8000-00805F9B34FB")
        val CHAR_TEMP_UUID: UUID = UUID.fromString("00002A1C-0000-1000-8000-00805F9B34FB")
        val CHAR_STATUS_UUID: UUID = UUID.fromString("AAAA0001-1234-1234-1234-123456789ABC")
        val CCC_DESCRIPTOR_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

        private const val SCAN_TIMEOUT_MS = 10_000L
        // Doit correspondre à BLE_PREFERRED_MTU côté firmware (config_mothers.h).
        private const val REQUESTED_MTU = 247
    }

    inner class LocalBinder : Binder() {
        fun getService(): BleService = this@BleService
    }

    private val binder = LocalBinder()
    private val gson = Gson()
    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    private var bluetoothGatt: BluetoothGatt? = null
    private var scanner: BluetoothLeScanner? = null
    private var isScanning = false
    private var replayJob: Job? = null

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _lastReading = MutableStateFlow<BioSenseReading?>(null)
    val lastReading: StateFlow<BioSenseReading?> = _lastReading.asStateFlow()

    // ID de la patiente actuellement en cours de mesure ("Mesurer" sur le dashboard)
    var activePatientId: Int? = null

    override fun onBind(intent: Intent?): IBinder = binder

    // Point d'entrée unique pour une trame de statut, qu'elle vienne d'une
    // vraie notification GATT (onCharacteristicChanged) ou d'un rejeu
    // (injectReadingForReplay / startReplayFromAssets). Garantit que le
    // parsing est identique dans les deux cas — pas de logique dupliquée
    // qui pourrait diverger entre le chemin réel et le chemin de test.
    private fun handleStatusJson(json: String) {
        try {
            val reading = gson.fromJson(json, BioSenseReading::class.java)
            _lastReading.value = reading
        } catch (e: Exception) {
            Log.e(TAG, "JSON de statut invalide: $json", e)
        }
    }

    // Rejoue une trame JSON isolée comme si elle venait de la caractéristique
    // Status BLE, sans connexion réelle. Utile pour tester ponctuellement le
    // pipeline (parsing -> Room -> UI -> alerte) sur un téléphone sans ESP32.
    fun injectReadingForReplay(json: String) = handleStatusJson(json)

    // Rejoue une séquence complète depuis un fichier JSONL des assets (un
    // JSON par ligne, cf. assets/replay_sample.jsonl), à ~1 lecture/seconde
    // comme le ferait le firmware réel. Permet de répéter une démo (montée
    // vers le rouge, etc.) sans dispositif ESP32 disponible.
    fun startReplayFromAssets(fileName: String = "replay_sample.jsonl", intervalMs: Long = 1000L) {
        replayJob?.cancel()
        replayJob = serviceScope.launch {
            assets.open(fileName).bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.isNotBlank()) {
                        handleStatusJson(line)
                        delay(intervalMs)
                    }
                }
            }
        }
    }

    fun stopReplay() {
        replayJob?.cancel()
        replayJob = null
    }

    fun startScanAndConnect() {
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        if (adapter == null || !adapter.isEnabled) {
            _connectionState.value = BleConnectionState.Error("Bluetooth désactivé")
            return
        }
        scanner = adapter.bluetoothLeScanner
        _connectionState.value = BleConnectionState.Scanning
        isScanning = true
        scanner?.startScan(scanCallback)

        android.os.Handler(mainLooper).postDelayed({
            if (isScanning) {
                stopScan()
                if (_connectionState.value == BleConnectionState.Scanning) {
                    _connectionState.value = BleConnectionState.Error("Dispositif BioSense_Mothers introuvable")
                }
            }
        }, SCAN_TIMEOUT_MS)
    }

    private fun stopScan() {
        if (isScanning) {
            scanner?.stopScan(scanCallback)
            isScanning = false
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device: BluetoothDevice = result.device
            if (device.name == DEVICE_NAME) {
                stopScan()
                connectToDevice(device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            isScanning = false
            _connectionState.value = BleConnectionState.Error("Scan BLE échoué (code $errorCode)")
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        _connectionState.value = BleConnectionState.Connecting
        bluetoothGatt = device.connectGatt(this, false, gattCallback)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Le JSON de statut (~150 octets) dépasse le MTU ATT par défaut
                    // (23 octets, ~20 utiles) : sans cet échange, les notifications
                    // sont tronquées et le parsing JSON échoue silencieusement.
                    // discoverServices() n'est lancé qu'après la réponse MTU.
                    if (!gatt.requestMtu(REQUESTED_MTU)) {
                        gatt.discoverServices()
                    }
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    _connectionState.value = BleConnectionState.Disconnected
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(SERVICE_UUID)
            val statusChar = service?.getCharacteristic(CHAR_STATUS_UUID)
            if (statusChar == null) {
                _connectionState.value = BleConnectionState.Error("Service GATT BioSense introuvable")
                return
            }
            enableNotification(gatt, statusChar)
            _connectionState.value = BleConnectionState.Connected
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (characteristic.uuid == CHAR_STATUS_UUID) {
                handleStatusJson(String(characteristic.value))
            }
        }
    }

    private fun enableNotification(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CCC_DESCRIPTOR_UUID)
        descriptor?.value = BluetoothGattDescriptorEnableValue
        descriptor?.let { gatt.writeDescriptor(it) }
    }

    fun disconnect() {
        stopScan()
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        _connectionState.value = BleConnectionState.Disconnected
    }

    override fun onDestroy() {
        disconnect()
        serviceJob.cancel()
        super.onDestroy()
    }
}

private val BluetoothGattDescriptorEnableValue =
    android.bluetooth.BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
