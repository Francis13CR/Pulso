package cr.pulso.app.ble

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import cr.pulso.app.data.hasBluetoothPermissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class BandDevice(
    val name: String,
    val address: String,
    val rssi: Int,
)

data class HrSample(
    val timeMs: Long,
    val bpm: Int,
)

data class BandInfo(
    val batteryPercent: Int? = null,
    val manufacturer: String? = null,
    val model: String? = null,
    val firmware: String? = null,
    val hardware: String? = null,
    val software: String? = null,
)

/** Pure parsers for optional standard BLE band characteristics (battery + device info). */
object BandInfoParser {
    fun batteryPercent(value: ByteArray?): Int? {
        val raw = value?.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        return raw.takeIf { it in 0..100 }
    }

    fun text(value: ByteArray?): String? =
        value?.toString(Charsets.UTF_8)
            ?.trim { it.isWhitespace() || it == '\u0000' }
            ?.takeIf { it.isNotEmpty() }
}

sealed interface BandConnectionState {
    data object Disconnected : BandConnectionState
    data object Scanning : BandConnectionState
    data class Connecting(val address: String) : BandConnectionState
    data class Connected(val address: String, val name: String?) : BandConnectionState
    data class Error(val message: String) : BandConnectionState
}

sealed interface BandEvent {
    data object UnexpectedDisconnect : BandEvent
    data object Connected : BandEvent
    data class Failure(val message: String) : BandEvent
}

interface BandManager {
    val connection: StateFlow<BandConnectionState>
    val scannedDevices: StateFlow<List<BandDevice>>
    val hrSamples: SharedFlow<HrSample>
    val events: SharedFlow<BandEvent>
    val bandInfo: StateFlow<BandInfo?>
    fun startScan()
    fun stopScan()
    fun connect(address: String)
    fun disconnect()
    fun close()
}

class AndroidBandManager(
    context: Context,
    @Suppress("unused") private val scope: CoroutineScope,
) : BandManager {

    private val appContext = context.applicationContext
    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(BluetoothManager::class.java)

    private val bleThread = HandlerThread("PulsoBle").also { it.start() }
    private val bleHandler = Handler(bleThread.looper)

    private val _connection = MutableStateFlow<BandConnectionState>(BandConnectionState.Disconnected)
    override val connection: StateFlow<BandConnectionState> = _connection.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<BandDevice>>(emptyList())
    override val scannedDevices: StateFlow<List<BandDevice>> = _scannedDevices.asStateFlow()

    private val _bandInfo = MutableStateFlow<BandInfo?>(null)
    override val bandInfo: StateFlow<BandInfo?> = _bandInfo.asStateFlow()

    private val _hrSamples = MutableSharedFlow<HrSample>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val hrSamples: SharedFlow<HrSample> = _hrSamples.asSharedFlow()

    private val _events = MutableSharedFlow<BandEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val events: SharedFlow<BandEvent> = _events.asSharedFlow()

    @Volatile
    private var closed = false

    // All fields below are touched only on the bleThread's handler.
    private var activeGatt: BluetoothGatt? = null
    private var hrCharacteristic: BluetoothGattCharacteristic? = null
    private val infoReadQueue = ArrayDeque<BluetoothGattCharacteristic>()
    private var scanCallback: ScanCallback? = null
    private var scanner: BluetoothLeScanner? = null
    private var scanning = false
    private var connectingAddress: String? = null
    private var connectedAddress: String? = null
    private var connectedName: String? = null
    private var userDisconnecting = false

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== activeGatt) {
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    runCatching { gatt.close() }
                }
                return
            }
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                connectedAddress = connectingAddress ?: safeAddress(gatt.device)
                connectedName = resolveDeviceName(gatt.device)
                val discovering = try {
                    gatt.discoverServices()
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
                if (!discovering) {
                    failAndTeardown("No se pudieron descubrir los servicios de la banda")
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED ||
                newState == BluetoothProfile.STATE_DISCONNECTING
            ) {
                handleGattDisconnected(gatt, status)
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== activeGatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failAndTeardown("No se pudieron descubrir los servicios de la banda")
                return
            }
            try {
                Log.i(
                    TAG,
                    "GATT services: " + gatt.services.joinToString(" | ") { svc ->
                        svc.uuid.toString() + "[" + svc.characteristics.joinToString(",") { it.uuid.toString() } + "]"
                    },
                )
                val service = gatt.getService(HR_SERVICE_UUID)
                if (service == null) {
                    failAndTeardown("La banda no ofrece el servicio de frecuencia cardíaca")
                    return
                }
                val characteristic = service.getCharacteristic(HR_MEASUREMENT_UUID)
                if (characteristic == null) {
                    failAndTeardown("La banda no ofrece la característica de frecuencia cardíaca")
                    return
                }
                if (!gatt.setCharacteristicNotification(characteristic, true)) {
                    failAndTeardown("No se pudo activar la notificación de frecuencia cardíaca")
                    return
                }
                val cccd = characteristic.getDescriptor(CCCD_UUID)
                if (cccd == null) {
                    failAndTeardown("La banda no ofrece el descriptor de notificaciones")
                    return
                }
                val writeStarted = writeDescriptor(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                if (!writeStarted) {
                    failAndTeardown("No se pudieron activar las notificaciones de la banda")
                    return
                }
                hrCharacteristic = characteristic
            } catch (_: SecurityException) {
                failAndTeardown("Falta permiso de Bluetooth")
            } catch (_: Exception) {
                failAndTeardown("No se pudieron configurar los servicios de la banda")
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (gatt !== activeGatt) return
            if (descriptor.uuid != CCCD_UUID) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failAndTeardown("No se pudieron activar las notificaciones de la banda")
                return
            }
            val address = connectedAddress ?: connectingAddress
            if (address == null) {
                failAndTeardown("No se pudo identificar la banda conectada")
                return
            }
            val name = connectedName ?: resolveDeviceName(gatt.device)
            connectedAddress = address
            connectedName = name
            connectingAddress = null
            _connection.value = BandConnectionState.Connected(address, name)
            _events.tryEmit(BandEvent.Connected)
            startBandInfoReads(gatt)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            handleCharacteristicRead(gatt, characteristic, characteristic.value, status)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            handleCharacteristicRead(gatt, characteristic, value, status)
        }

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            handleHrNotification(gatt, characteristic, characteristic.value)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleHrNotification(gatt, characteristic, value)
        }
    }

    override fun startScan() {
        if (closed) return
        bleHandler.post {
            if (!closed) doStartScan()
        }
    }

    override fun stopScan() {
        if (closed) return
        bleHandler.post {
            if (!closed) doStopScan()
        }
    }

    override fun connect(address: String) {
        if (closed) return
        bleHandler.post {
            if (!closed) doConnect(address)
        }
    }

    override fun disconnect() {
        if (closed) return
        bleHandler.post {
            if (!closed) doDisconnect()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val posted = bleHandler.post {
            stopScanInternal()
            teardownActiveGatt(disableNotifications = true)
            clearConnectionFields()
            _connection.value = BandConnectionState.Disconnected
            Looper.myLooper()?.quitSafely()
        }
        if (!posted) {
            bleThread.quitSafely()
        }
    }

    private fun doStartScan() {
        if (scanning) return
        if (!hasBluetoothPermissions(appContext)) {
            failState("Falta permiso de Bluetooth")
            return
        }
        val adapter = currentAdapter()
        if (adapter == null) {
            failState("Bluetooth no disponible")
            return
        }
        val enabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            failState("Falta permiso de Bluetooth")
            return
        }
        if (!enabled) {
            failState("Activa Bluetooth")
            return
        }
        val leScanner = try {
            adapter.bluetoothLeScanner
        } catch (_: SecurityException) {
            failState("Falta permiso de Bluetooth")
            return
        } catch (_: Exception) {
            null
        }
        if (leScanner == null) {
            failState("Bluetooth no disponible")
            return
        }

        stopScanInternal()
        if (activeGatt != null) {
            userDisconnecting = true
            teardownActiveGatt(disableNotifications = true)
            clearConnectionFields()
            userDisconnecting = false
        }

        val filters = listOf(
            ScanFilter.Builder()
                .setServiceUuid(ParcelUuid(HR_SERVICE_UUID))
                .build(),
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                bleHandler.post {
                    if (closed || scanCallback !== this) return@post
                    handleScanResult(result)
                }
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                bleHandler.post {
                    if (closed || scanCallback !== this) return@post
                    results.forEach { handleScanResult(it) }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                bleHandler.post {
                    if (closed || scanCallback !== this) return@post
                    stopScanInternal()
                    failState("No se pudo escanear Bluetooth (código $errorCode)")
                }
            }
        }

        _scannedDevices.value = emptyList()
        scanCallback = callback
        scanner = leScanner
        scanning = true
        _connection.value = BandConnectionState.Scanning
        try {
            leScanner.startScan(filters, settings, callback)
        } catch (_: SecurityException) {
            stopScanInternal()
            failState("Falta permiso de Bluetooth")
        } catch (_: Exception) {
            stopScanInternal()
            failState("No se pudo iniciar el escaneo Bluetooth")
        }
    }

    private fun doStopScan() {
        stopScanInternal()
        val state = _connection.value
        if (state !is BandConnectionState.Connecting && state !is BandConnectionState.Connected) {
            _connection.value = BandConnectionState.Disconnected
        }
    }

    private fun doConnect(address: String) {
        val target = address.trim()
        if (target.isEmpty()) {
            failState("Dirección de banda inválida")
            return
        }
        val state = _connection.value
        if (state is BandConnectionState.Connected && state.address.equals(target, ignoreCase = true)) {
            return
        }
        if (state is BandConnectionState.Connecting && state.address.equals(target, ignoreCase = true)) {
            return
        }
        if (!hasBluetoothPermissions(appContext)) {
            failState("Falta permiso de Bluetooth")
            return
        }
        val adapter = currentAdapter()
        if (adapter == null) {
            failState("Bluetooth no disponible")
            return
        }
        val enabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            failState("Falta permiso de Bluetooth")
            return
        }
        if (!enabled) {
            failState("Activa Bluetooth")
            return
        }

        stopScanInternal()
        if (activeGatt != null) {
            userDisconnecting = true
            teardownActiveGatt(disableNotifications = true)
            clearConnectionFields()
            userDisconnecting = false
        }
        scanCallback = null
        scanner = null

        val device = try {
            adapter.getRemoteDevice(target)
        } catch (_: IllegalArgumentException) {
            failState("Dirección de banda inválida")
            return
        } catch (_: SecurityException) {
            failState("Falta permiso de Bluetooth")
            return
        }

        connectingAddress = target
        connectedAddress = null
        connectedName = null
        hrCharacteristic = null
        _connection.value = BandConnectionState.Connecting(target)

        val newGatt = try {
            device.connectGatt(
                appContext,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK,
                bleHandler,
            )
        } catch (_: SecurityException) {
            failState("Falta permiso de Bluetooth")
            clearConnectionFields()
            return
        } catch (_: Exception) {
            failState("No se pudo conectar con la banda")
            clearConnectionFields()
            return
        }
        if (newGatt == null) {
            failState("No se pudo conectar con la banda")
            clearConnectionFields()
            return
        }
        activeGatt = newGatt
    }

    private fun doDisconnect() {
        stopScanInternal()
        userDisconnecting = true
        teardownActiveGatt(disableNotifications = true)
        clearConnectionFields()
        _connection.value = BandConnectionState.Disconnected
        userDisconnecting = false
    }

    private fun handleScanResult(result: ScanResult) {
        if (!scanning) return
        val device = result.device ?: return
        val address = safeAddress(device) ?: return
        val name = try {
            device.name
        } catch (_: SecurityException) {
            null
        }?.takeIf { it.isNotBlank() } ?: address
        val observed = BandDevice(name = name, address = address, rssi = result.rssi)
        val current = _scannedDevices.value
        val updated = current.toMutableList()
        val index = updated.indexOfFirst { it.address.equals(observed.address, ignoreCase = true) }
        if (index >= 0) {
            val previous = updated[index]
            val resolvedName = if (observed.name == observed.address && previous.name != previous.address) {
                previous.name
            } else {
                observed.name
            }
            updated[index] = previous.copy(name = resolvedName, rssi = observed.rssi)
        } else {
            updated.add(observed)
        }
        _scannedDevices.value = updated.sortedWith(
            compareByDescending<BandDevice> { it.rssi }.thenBy { it.name.lowercase() },
        )
    }

    private fun handleGattDisconnected(gatt: BluetoothGatt, status: Int) {
        val currentState = _connection.value
        val wasConnected = currentState is BandConnectionState.Connected
        val wasConnecting = currentState is BandConnectionState.Connecting
        activeGatt = null
        hrCharacteristic = null
        val requested = userDisconnecting
        clearConnectionFields()
        runCatching { gatt.close() }
        when {
            requested -> _connection.value = BandConnectionState.Disconnected
            wasConnected -> {
                _connection.value = BandConnectionState.Disconnected
                _events.tryEmit(BandEvent.UnexpectedDisconnect)
            }
            wasConnecting -> {
                val message = if (status == BluetoothGatt.GATT_SUCCESS) {
                    "No se pudo conectar con la banda"
                } else {
                    "No se pudo conectar con la banda (código $status)"
                }
                _connection.value = BandConnectionState.Error(message)
                _events.tryEmit(BandEvent.Failure(message))
            }
            else -> _connection.value = BandConnectionState.Disconnected
        }
    }

    private fun handleHrNotification(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?,
    ) {
        if (gatt !== activeGatt) return
        if (characteristic.uuid != HR_MEASUREMENT_UUID) return
        if (value == null) return
        val bpm = HrParser.parse(value) ?: return
        _hrSamples.tryEmit(HrSample(System.currentTimeMillis(), bpm))
    }

    private fun stopScanInternal() {
        val callback = scanCallback
        val activeScanner = scanner
        scanCallback = null
        scanner = null
        scanning = false
        if (callback != null && activeScanner != null) {
            try {
                activeScanner.stopScan(callback)
            } catch (_: SecurityException) {
                // Best effort.
            } catch (_: Exception) {
                // Best effort.
            }
        }
    }

    private fun teardownActiveGatt(disableNotifications: Boolean) {
        val gatt = activeGatt
        val characteristic = hrCharacteristic
        activeGatt = null
        hrCharacteristic = null
        if (gatt == null) return
        if (disableNotifications && characteristic != null) {
            try {
                gatt.setCharacteristicNotification(characteristic, false)
                val cccd = characteristic.getDescriptor(CCCD_UUID)
                if (cccd != null) {
                    writeDescriptor(gatt, cccd, BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE)
                }
            } catch (_: Exception) {
                // Best effort; the connection is being closed anyway.
            }
        }
        try {
            gatt.disconnect()
        } catch (_: Exception) {
            // Best effort.
        }
        try {
            gatt.close()
        } catch (_: Exception) {
            // Best effort.
        }
    }

    private fun failState(message: String) {
        _connection.value = BandConnectionState.Error(message)
        _events.tryEmit(BandEvent.Failure(message))
    }

    private fun failAndTeardown(message: String) {
        teardownActiveGatt(disableNotifications = false)
        clearConnectionFields()
        _connection.value = BandConnectionState.Error(message)
        _events.tryEmit(BandEvent.Failure(message))
    }

    private fun clearConnectionFields() {
        connectingAddress = null
        connectedAddress = null
        connectedName = null
        hrCharacteristic = null
        infoReadQueue.clear()
        _bandInfo.value = null
    }

    private fun startBandInfoReads(gatt: BluetoothGatt) {
        infoReadQueue.clear()
        val battery = try {
            gatt.getService(BATTERY_SERVICE_UUID)?.getCharacteristic(BATTERY_LEVEL_UUID)
        } catch (_: SecurityException) {
            null
        }
        if (battery != null) infoReadQueue.addLast(battery)
        val deviceInfo = try {
            gatt.getService(DEVICE_INFO_SERVICE_UUID)
        } catch (_: SecurityException) {
            null
        }
        if (deviceInfo != null) {
            for (uuid in DEVICE_INFO_READ_UUIDS) {
                try {
                    deviceInfo.getCharacteristic(uuid)?.let { infoReadQueue.addLast(it) }
                } catch (_: SecurityException) {
                    // Optional info: skip on permission errors.
                }
            }
        }
        readNextBandInfo(gatt)
    }

    private fun readNextBandInfo(gatt: BluetoothGatt) {
        if (gatt !== activeGatt) {
            infoReadQueue.clear()
            return
        }
        val next = infoReadQueue.removeFirstOrNull() ?: return
        val started = try {
            @Suppress("DEPRECATION")
            gatt.readCharacteristic(next)
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
        if (!started) readNextBandInfo(gatt)
    }

    private fun handleCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?,
        status: Int,
    ) {
        if (gatt !== activeGatt) return
        if (status == BluetoothGatt.GATT_SUCCESS) {
            val current = _bandInfo.value ?: BandInfo()
            val updated = when (characteristic.uuid) {
                BATTERY_LEVEL_UUID -> current.copy(
                    batteryPercent = BandInfoParser.batteryPercent(value) ?: current.batteryPercent,
                )
                MANUFACTURER_UUID -> current.copy(
                    manufacturer = BandInfoParser.text(value) ?: current.manufacturer,
                )
                MODEL_UUID -> current.copy(
                    model = BandInfoParser.text(value) ?: current.model,
                )
                FIRMWARE_UUID -> current.copy(
                    firmware = BandInfoParser.text(value) ?: current.firmware,
                )
                HARDWARE_UUID -> current.copy(
                    hardware = BandInfoParser.text(value) ?: current.hardware,
                )
                SOFTWARE_UUID -> current.copy(
                    software = BandInfoParser.text(value) ?: current.software,
                )
                else -> current
            }
            _bandInfo.value = updated
        }
        readNextBandInfo(gatt)
    }

    private fun currentAdapter(): BluetoothAdapter? = try {
        bluetoothManager?.adapter
    } catch (_: SecurityException) {
        null
    }

    private fun safeAddress(device: BluetoothDevice?): String? = try {
        device?.address?.takeIf { it.isNotBlank() }
    } catch (_: SecurityException) {
        null
    }

    private fun resolveDeviceName(device: BluetoothDevice?): String? {
        val direct = try {
            device?.name
        } catch (_: SecurityException) {
            null
        }
        if (!direct.isNullOrBlank()) return direct
        val address = safeAddress(device) ?: return null
        return _scannedDevices.value
            .firstOrNull { it.address.equals(address, ignoreCase = true) }
            ?.name
            ?.takeIf { !it.equals(address, ignoreCase = true) }
    }

    private fun writeDescriptor(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                writeDescriptorLegacy(gatt, descriptor, value)
            }
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun writeDescriptorLegacy(
        gatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean {
        descriptor.value = value
        return gatt.writeDescriptor(descriptor)
    }

    private companion object {
        const val TAG = "PulsoBle"
        val HR_SERVICE_UUID: UUID = UUID.fromString("0000180D-0000-1000-8000-00805F9B34FB")
        val HR_MEASUREMENT_UUID: UUID = UUID.fromString("00002A37-0000-1000-8000-00805F9B34FB")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
        val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180F-0000-1000-8000-00805F9B34FB")
        val BATTERY_LEVEL_UUID: UUID = UUID.fromString("00002A19-0000-1000-8000-00805F9B34FB")
        val DEVICE_INFO_SERVICE_UUID: UUID = UUID.fromString("0000180A-0000-1000-8000-00805F9B34FB")
        val MANUFACTURER_UUID: UUID = UUID.fromString("00002A29-0000-1000-8000-00805F9B34FB")
        val MODEL_UUID: UUID = UUID.fromString("00002A24-0000-1000-8000-00805F9B34FB")
        val FIRMWARE_UUID: UUID = UUID.fromString("00002A26-0000-1000-8000-00805F9B34FB")
        val HARDWARE_UUID: UUID = UUID.fromString("00002A27-0000-1000-8000-00805F9B34FB")
        val SOFTWARE_UUID: UUID = UUID.fromString("00002A28-0000-1000-8000-00805F9B34FB")
        val DEVICE_INFO_READ_UUIDS: List<UUID> = listOf(
            MANUFACTURER_UUID,
            MODEL_UUID,
            FIRMWARE_UUID,
            HARDWARE_UUID,
            SOFTWARE_UUID,
        )
    }
}
