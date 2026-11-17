package com.example.rf

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult as BleScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult as WifiScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthWcdma
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.example.model.BluetoothSourceDetails
import com.example.model.CellularSourceDetails
import com.example.model.PermissionStatus
import com.example.model.WifiSourceDetails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class RawWifiReading(
    val id: String,
    val rssiDbm: Int,
    val details: WifiSourceDetails,
)

data class RawCellularReading(
    val id: String,
    val rssiDbm: Int,
    val details: CellularSourceDetails,
)

data class RawBluetoothReading(
    val id: String,
    val rssiDbm: Int,
    val details: BluetoothSourceDetails,
    val lastSeenMs: Long,
)

data class RawTelemetrySnapshot(
    val deviceAzimuthDeg: Float = 0f,
    val hasCompassSensor: Boolean = false,
    val isWifiEnabled: Boolean = true,
    val isBluetoothSupported: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val wifiReadings: List<RawWifiReading> = emptyList(),
    val cellReadings: List<RawCellularReading> = emptyList(),
    val bluetoothReadings: List<RawBluetoothReading> = emptyList(),
    val permissionStatus: PermissionStatus = PermissionStatus(
        fineLocationGranted = false,
        phoneStateGranted = false,
        bluetoothGranted = false,
    ),
    val lastUpdatedMs: Long = 0L,
)

class SignalTelemetryDataSource(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val connectivityManager =
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val telephonyManager =
        context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val bluetoothManager =
        context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter
    private val hasBleFeature: Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)

    private val _snapshot = MutableStateFlow(RawTelemetrySnapshot())
    val snapshot: StateFlow<RawTelemetrySnapshot> = _snapshot.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor = ContextCompat.getMainExecutor(context)

    private var pollingJob: Job? = null
    private var isStarted = false

    // Compass smoothing state
    private var smoothSin = 0.0
    private var smoothCos = 1.0
    private var compassInitialized = false
    private val accelValues = FloatArray(3)
    private val magValues = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false

    // Latest cached callback values
    private var activeConnectedWifi: WifiInfo? = null
    private var lastDisplayNetworkGen: String? = null
    private var lastWifiScanTriggerMs = 0L
    private var lastBleScanTriggerMs = 0L
    private var isBleScanning = false
    private val bleCache = ConcurrentHashMap<String, RawBluetoothReading>()

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> {
                    val rotationMatrix = FloatArray(9)
                    val orientation = FloatArray(3)
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    SensorManager.getOrientation(rotationMatrix, orientation)
                    val rawDeg = Math.toDegrees(orientation[0].toDouble()).toFloat()
                    updateCompassAzimuth(rawDeg)
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, accelValues, 0, 3)
                    hasAccel = true
                    updateFallbackCompass()
                }
                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, magValues, 0, 3)
                    hasMag = true
                    updateFallbackCompass()
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val wifiScanCallback: Any? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        object : WifiManager.ScanResultsCallback() {
            override fun onScanResultsAvailable() {
                refreshTelemetry()
            }
        }
    } else null

    private val wifiScanReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                refreshTelemetry()
            }
        }
    }

    private val networkCallback: ConnectivityManager.NetworkCallback? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                val info = networkCapabilities.transportInfo as? WifiInfo
                if (info != null) {
                    activeConnectedWifi = info
                    refreshTelemetry()
                }
            }

            override fun onLost(network: Network) {
                activeConnectedWifi = null
                refreshTelemetry()
            }
        }
    } else null

    private var telephonyCallback: Any? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null

    private val stopBleScanRunnable = Runnable {
        stopBleScan()
    }

    private val bleStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_OFF) {
                    stopBleScan()
                    bleCache.clear()
                } else if (state == BluetoothAdapter.STATE_ON && isStarted) {
                    startBleScanBurst()
                }
                refreshTelemetry()
            }
        }
    }

    private val bleScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: BleScanResult) {
            recordBleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<BleScanResult>) {
            results.forEach { recordBleScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            isBleScanning = false
        }
    }

    fun checkPermissions(): PermissionStatus {
        val fineGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val phoneGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE,
        ) == PackageManager.PERMISSION_GRANTED
        val bluetoothGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN,
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT,
                ) == PackageManager.PERMISSION_GRANTED
        } else {
            fineGranted
        }
        val status = PermissionStatus(
            fineLocationGranted = fineGranted,
            phoneStateGranted = phoneGranted,
            bluetoothGranted = bluetoothGranted,
        )
        _snapshot.update { it.copy(permissionStatus = status) }
        return status
    }

    fun start() {
        if (isStarted) {
            refreshTelemetry()
            return
        }
        isStarted = true
        checkPermissions()
        registerSensors()
        registerWifiCallbacks()
        registerTelephonyCallbacks()
        registerBluetoothReceiver()
        startBleScanBurst()

        pollingJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                refreshTelemetry()
                val now = System.currentTimeMillis()
                if (now - lastWifiScanTriggerMs >= 12_000L) {
                    lastWifiScanTriggerMs = now
                    triggerWifiScan()
                    requestCellRefresh()
                }
                if (now - lastBleScanTriggerMs >= 22_000L) {
                    lastBleScanTriggerMs = now
                    mainHandler.post { startBleScanBurst() }
                }
                delay(1_200L)
            }
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        pollingJob?.cancel()
        pollingJob = null
        mainHandler.removeCallbacks(stopBleScanRunnable)
        stopBleScan()
        sensorManager?.unregisterListener(sensorListener)
        unregisterWifiCallbacks()
        unregisterTelephonyCallbacks()
        unregisterBluetoothReceiver()
    }

    fun triggerManualScan() {
        val now = System.currentTimeMillis()
        lastWifiScanTriggerMs = now
        lastBleScanTriggerMs = now
        triggerWifiScan()
        requestCellRefresh()
        startBleScanBurst()
        refreshTelemetry()
    }

    private fun updateFallbackCompass() {
        if (!hasAccel || !hasMag) return
        val r = FloatArray(9)
        val i = FloatArray(9)
        if (SensorManager.getRotationMatrix(r, i, accelValues, magValues)) {
            val orientation = FloatArray(3)
            SensorManager.getOrientation(r, orientation)
            val rawDeg = Math.toDegrees(orientation[0].toDouble()).toFloat()
            updateCompassAzimuth(rawDeg)
        }
    }

    private fun updateCompassAzimuth(rawDeg: Float) {
        val rad = Math.toRadians(BearingSolver.normalizeAngle(rawDeg).toDouble())
        val s = sin(rad)
        val c = cos(rad)
        if (!compassInitialized) {
            smoothSin = s
            smoothCos = c
            compassInitialized = true
        } else {
            // Exponential low-pass filter on unit circle
            val alpha = 0.22
            smoothSin = smoothSin * (1.0 - alpha) + s * alpha
            smoothCos = smoothCos * (1.0 - alpha) + c * alpha
        }
        val smoothedDeg = BearingSolver.normalizeAngle(
            Math.toDegrees(atan2(smoothSin, smoothCos)).toFloat()
        )
        _snapshot.update {
            it.copy(
                deviceAzimuthDeg = smoothedDeg,
                hasCompassSensor = true,
            )
        }
    }

    private fun registerSensors() {
        val sm = sensorManager ?: return
        val rotationVector = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (rotationVector != null) {
            sm.registerListener(sensorListener, rotationVector, SensorManager.SENSOR_DELAY_UI)
            _snapshot.update { it.copy(hasCompassSensor = true) }
        } else {
            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
            if (accel != null && mag != null) {
                sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_UI)
                sm.registerListener(sensorListener, mag, SensorManager.SENSOR_DELAY_UI)
                _snapshot.update { it.copy(hasCompassSensor = true) }
            }
        }
    }

    private fun registerWifiCallbacks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cb = wifiScanCallback as? WifiManager.ScanResultsCallback
            if (cb != null) {
                runCatching {
                    wifiManager?.registerScanResultsCallback(mainExecutor, cb)
                }
            }
        } else {
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(wifiScanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    context.registerReceiver(wifiScanReceiver, filter)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = networkCallback
            if (cb != null) {
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build()
                runCatching {
                    connectivityManager?.registerNetworkCallback(request, cb, mainHandler)
                }
            }
        }
    }

    private fun unregisterWifiCallbacks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cb = wifiScanCallback as? WifiManager.ScanResultsCallback
            if (cb != null) {
                runCatching { wifiManager?.unregisterScanResultsCallback(cb) }
            }
        } else {
            runCatching { context.unregisterReceiver(wifiScanReceiver) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = networkCallback
            if (cb != null) {
                runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerTelephonyCallbacks() {
        val tm = telephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(),
                TelephonyCallback.SignalStrengthsListener,
                TelephonyCallback.CellInfoListener,
                TelephonyCallback.DisplayInfoListener {
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                    refreshTelemetry()
                }

                override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) {
                    refreshTelemetry()
                }

                override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                    lastDisplayNetworkGen = mapOverrideNetworkType(telephonyDisplayInfo.overrideNetworkType)
                    refreshTelemetry()
                }
            }
            telephonyCallback = cb
            runCatching {
                tm.registerTelephonyCallback(mainExecutor, cb)
            }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                    refreshTelemetry()
                }

                @Deprecated("Deprecated in Java")
                override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>?) {
                    refreshTelemetry()
                }
            }
            legacyPhoneStateListener = listener
            @Suppress("DEPRECATION")
            runCatching {
                tm.listen(
                    listener,
                    PhoneStateListener.LISTEN_SIGNAL_STRENGTHS or PhoneStateListener.LISTEN_CELL_INFO,
                )
            }
        }
    }

    private fun unregisterTelephonyCallbacks() {
        val tm = telephonyManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = telephonyCallback as? TelephonyCallback
            if (cb != null) {
                runCatching { tm.unregisterTelephonyCallback(cb) }
            }
            telephonyCallback = null
        } else {
            @Suppress("DEPRECATION")
            legacyPhoneStateListener?.let { listener ->
                runCatching { tm.listen(listener, PhoneStateListener.LISTEN_NONE) }
            }
            legacyPhoneStateListener = null
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerWifiScan() {
        val wm = wifiManager ?: return
        if (!wm.isWifiEnabled) return
        runCatching { wm.startScan() }
    }

    @SuppressLint("MissingPermission")
    private fun requestCellRefresh() {
        val perms = checkPermissions()
        if (!perms.fineLocationGranted) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                telephonyManager?.requestCellInfoUpdate(
                    mainExecutor,
                    object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                            refreshTelemetry()
                        }
                    },
                )
            }
        }
    }

    private fun registerBluetoothReceiver() {
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(bleStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(bleStateReceiver, filter)
            }
        }
    }

    private fun unregisterBluetoothReceiver() {
        runCatching { context.unregisterReceiver(bleStateReceiver) }
    }

    @SuppressLint("MissingPermission")
    private fun startBleScanBurst() {
        if (!hasBleFeature) return
        val perms = checkPermissions()
        if (!perms.bluetoothGranted) return
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) return
        val scanner: BluetoothLeScanner = adapter.bluetoothLeScanner ?: return
        if (isBleScanning) return

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching {
            scanner.startScan(null, settings, bleScanCallback)
            isBleScanning = true
            lastBleScanTriggerMs = System.currentTimeMillis()
            mainHandler.removeCallbacks(stopBleScanRunnable)
            mainHandler.postDelayed(stopBleScanRunnable, 9_500L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScan() {
        if (!isBleScanning) return
        isBleScanning = false
        val perms = checkPermissions()
        if (!perms.bluetoothGranted) return
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return
        runCatching { scanner.stopScan(bleScanCallback) }
    }

    @SuppressLint("MissingPermission")
    private fun recordBleScanResult(result: BleScanResult) {
        val device = result.device ?: return
        val address = device.address?.takeIf { it.isNotBlank() } ?: return
        val rssi = result.rssi
        if (rssi !in -115..-5) return

        val canConnectInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else true

        val advertisedName = result.scanRecord?.deviceName?.takeIf { it.isNotBlank() }
        val systemName = if (canConnectInfo) {
            runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
        } else null
        val displayName = advertisedName ?: systemName ?: "BLE ${address.takeLast(5)}"

        val isBonded = if (canConnectInfo) {
            runCatching { device.bondState == BluetoothDevice.BOND_BONDED }.getOrDefault(false)
        } else false

        val txPower = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            result.txPower.takeIf { it != BleScanResult.TX_POWER_NOT_PRESENT && it in -100..20 }
        } else null)
            ?: result.scanRecord?.txPowerLevel?.takeIf { it != Int.MIN_VALUE && it in -100..20 }

        val isConnectable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            result.isConnectable
        } else true

        val advLabel = when {
            isBonded -> "Paired BLE"
            isConnectable -> "BLE Connectable"
            else -> "BLE Beacon"
        }

        val reading = RawBluetoothReading(
            id = "bt:$address",
            rssiDbm = rssi,
            details = BluetoothSourceDetails(
                deviceName = displayName,
                address = address,
                txPowerDbm = txPower,
                isConnectable = isConnectable,
                advertisingLabel = advLabel,
                isBonded = isBonded,
            ),
            lastSeenMs = System.currentTimeMillis(),
        )
        bleCache[address.lowercase()] = reading
    }

    private fun readBluetoothReadings(bluetoothGranted: Boolean): List<RawBluetoothReading> {
        val adapter = bluetoothAdapter ?: return emptyList()
        if (!hasBleFeature || !bluetoothGranted || !adapter.isEnabled) {
            return emptyList()
        }
        val now = System.currentTimeMillis()
        val staleThresholdMs = 45_000L
        val iterator = bleCache.entries.iterator()
        while (iterator.hasNext()) {
            if (now - iterator.next().value.lastSeenMs > staleThresholdMs) {
                iterator.remove()
            }
        }
        return bleCache.values
            .sortedWith(
                compareByDescending<RawBluetoothReading> { it.details.isBonded }
                    .thenByDescending { it.rssiDbm }
            )
            .take(35)
    }

    fun refreshTelemetry() {
        val perms = checkPermissions()
        val wifiEnabled = runCatching { wifiManager?.isWifiEnabled ?: false }.getOrDefault(false)
        val btSupported = hasBleFeature && bluetoothAdapter != null
        val btEnabled = runCatching { bluetoothAdapter?.isEnabled ?: false }.getOrDefault(false)
        val wifiList = readWifiReadings(perms.fineLocationGranted)
        val cellList = readCellularReadings(perms)
        val btList = readBluetoothReadings(perms.bluetoothGranted)

        _snapshot.update { prev ->
            prev.copy(
                isWifiEnabled = wifiEnabled,
                isBluetoothSupported = btSupported,
                isBluetoothEnabled = btEnabled,
                wifiReadings = wifiList,
                cellReadings = cellList,
                bluetoothReadings = btList,
                permissionStatus = perms,
                lastUpdatedMs = System.currentTimeMillis(),
            )
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun readWifiReadings(fineLocationGranted: Boolean): List<RawWifiReading> {
        val wm = wifiManager ?: return emptyList()
        if (!wm.isWifiEnabled) return emptyList()

        val connectedInfo: WifiInfo? = activeConnectedWifi ?: runCatching { wm.connectionInfo }.getOrNull()
        val connectedBssid = connectedInfo?.bssid?.takeIf {
            it.isNotBlank() && it != "02:00:00:00:00:00"
        }
        val connectedSsid = connectedInfo?.ssid?.trim('"')?.takeIf {
            it.isNotBlank() && it != "<unknown ssid>"
        }

        val scanResults: List<WifiScanResult> = if (fineLocationGranted) {
            runCatching { wm.scanResults }.getOrNull().orEmpty()
        } else {
            emptyList()
        }

        val resultsByBssid = linkedMapOf<String, RawWifiReading>()

        for (sr in scanResults) {
            val bssid = sr.BSSID?.takeIf { it.isNotBlank() } ?: continue
            val ssid = extractScanSsid(sr)
            val isConnected = (connectedBssid != null && bssid.equals(connectedBssid, ignoreCase = true)) ||
                (connectedBssid == null && connectedSsid != null && ssid == connectedSsid &&
                    sr.frequency == connectedInfo?.frequency)

            val freq = if (isConnected && connectedInfo != null && connectedInfo.frequency > 0) {
                connectedInfo.frequency
            } else {
                sr.frequency
            }
            val rssi = if (isConnected && connectedInfo != null && connectedInfo.rssi in -110..-10) {
                connectedInfo.rssi
            } else {
                sr.level
            }
            if (rssi !in -120..-5) continue

            val band = SignalOptimizationEngine.wifiFrequencyToBand(freq)
            val channel = SignalOptimizationEngine.wifiFrequencyToChannel(freq)
            val widthMhz = mapChannelWidth(sr.channelWidth)
            val standardLabel = if (isConnected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && connectedInfo != null) {
                mapWifiStandard(connectedInfo.wifiStandard)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                mapWifiStandard(sr.wifiStandard)
            } else {
                "802.11"
            }

            val linkSpeed = if (isConnected && connectedInfo != null && connectedInfo.linkSpeed > 0) {
                connectedInfo.linkSpeed
            } else null

            resultsByBssid[bssid.lowercase()] = RawWifiReading(
                id = "wifi:$bssid",
                rssiDbm = rssi,
                details = WifiSourceDetails(
                    ssid = ssid.ifBlank { "Hidden Network" },
                    bssid = bssid,
                    frequencyMhz = freq,
                    channel = channel,
                    band = band,
                    channelWidthMhz = widthMhz,
                    standardLabel = standardLabel,
                    linkSpeedMbps = linkSpeed,
                    security = parseSecurity(sr.capabilities),
                    isConnected = isConnected,
                ),
            )
        }

        // Ensure active connected Wi-Fi appears even if scanResults hasn't refreshed or location isn't granted
        if (connectedInfo != null && connectedInfo.rssi in -115..-5 && connectedInfo.frequency > 0) {
            val key = (connectedBssid ?: "connected_${connectedInfo.frequency}").lowercase()
            if (!resultsByBssid.containsKey(key)) {
                val freq = connectedInfo.frequency
                val ssidLabel = connectedSsid ?: "Connected Wi-Fi"
                val bssidLabel = connectedBssid ?: "Active Link"
                val standardLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    mapWifiStandard(connectedInfo.wifiStandard)
                } else {
                    "802.11"
                }
                resultsByBssid[key] = RawWifiReading(
                    id = "wifi:$bssidLabel",
                    rssiDbm = connectedInfo.rssi,
                    details = WifiSourceDetails(
                        ssid = ssidLabel,
                        bssid = bssidLabel,
                        frequencyMhz = freq,
                        channel = SignalOptimizationEngine.wifiFrequencyToChannel(freq),
                        band = SignalOptimizationEngine.wifiFrequencyToBand(freq),
                        channelWidthMhz = 20,
                        standardLabel = standardLabel,
                        linkSpeedMbps = connectedInfo.linkSpeed.takeIf { it > 0 },
                        security = "Secured",
                        isConnected = true,
                    ),
                )
            }
        }

        return resultsByBssid.values.sortedWith(
            compareByDescending<RawWifiReading> { it.details.isConnected }
                .thenByDescending { it.rssiDbm }
        )
    }

    @Suppress("DEPRECATION")
    private fun extractScanSsid(sr: WifiScanResult): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sr.wifiSsid?.toString()?.trim('"')?.takeIf { it.isNotBlank() }
                ?: sr.SSID.orEmpty().trim('"')
        } else {
            sr.SSID.orEmpty().trim('"')
        }
    }

    @SuppressLint("MissingPermission")
    private fun readCellularReadings(perms: PermissionStatus): List<RawCellularReading> {
        val tm = telephonyManager ?: return emptyList()
        val operatorFallback = runCatching { tm.networkOperatorName }.getOrNull().orEmpty().ifBlank { "Cellular" }
        val dataGenFallback = lastDisplayNetworkGen ?: if (perms.phoneStateGranted) {
            runCatching { mapDataNetworkType(tm.dataNetworkType) }.getOrNull() ?: "LTE"
        } else {
            "Cellular"
        }

        val parsedCells = mutableListOf<RawCellularReading>()

        if (perms.fineLocationGranted) {
            val allCells = runCatching { tm.allCellInfo }.getOrNull().orEmpty()
            for ((index, cell) in allCells.withIndex()) {
                parseCellInfo(cell, index, operatorFallback, dataGenFallback)?.let { parsedCells += it }
            }
        }

        // Fallback via SignalStrength if allCellInfo wasn't populated (e.g., permission or modem quirk)
        if (parsedCells.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val strengths = runCatching { tm.signalStrength?.cellSignalStrengths }.getOrNull().orEmpty()
            for ((idx, css) in strengths.withIndex()) {
                val dbm = css.dbm.takeIf { it in -145..-30 } ?: continue
                val (gen, rsrp, rsrq, sinr, cqi, ta) = when (css) {
                    is CellSignalStrengthNr -> CellSignalMetrics(
                        gen = "5G NR",
                        rsrp = css.ssRsrp.takeIf { it in -145..-30 },
                        rsrq = css.ssRsrq.takeIf { it in -45..0 },
                        sinr = css.ssSinr.takeIf { it in -30..50 },
                        cqi = null,
                        ta = null,
                    )
                    is CellSignalStrengthLte -> CellSignalMetrics(
                        gen = dataGenFallback,
                        rsrp = css.rsrp.takeIf { it in -145..-30 },
                        rsrq = css.rsrq.takeIf { it in -45..0 },
                        sinr = css.rssnr.takeIf { it in -30..50 },
                        cqi = css.cqi.takeIf { it in 0..15 },
                        ta = css.timingAdvance.takeIf { it in 0..1282 },
                    )
                    is CellSignalStrengthWcdma -> CellSignalMetrics("3G WCDMA", null, null, null, null, null)
                    is CellSignalStrengthGsm -> CellSignalMetrics("2G GSM", null, null, null, null, null)
                    is CellSignalStrengthCdma -> CellSignalMetrics("CDMA", null, null, null, null, null)
                    else -> CellSignalMetrics(dataGenFallback, null, null, null, null, null)
                }
                parsedCells += RawCellularReading(
                    id = "cell:serving:$idx",
                    rssiDbm = rsrp ?: dbm,
                    details = CellularSourceDetails(
                        operatorName = operatorFallback,
                        networkGen = gen,
                        pci = null,
                        cellId = null,
                        arfcn = null,
                        bandLabel = gen,
                        rsrpDbm = rsrp ?: dbm,
                        rsrqDb = rsrq,
                        sinrDb = sinr,
                        cqi = cqi,
                        timingAdvance = ta,
                        isServing = idx == 0,
                    ),
                )
            }
        }

        return parsedCells.sortedWith(
            compareByDescending<RawCellularReading> { it.details.isServing }
                .thenByDescending { it.rssiDbm }
        )
    }

    private data class CellSignalMetrics(
        val gen: String,
        val rsrp: Int?,
        val rsrq: Int?,
        val sinr: Int?,
        val cqi: Int?,
        val ta: Int?,
    )

    private fun parseCellInfo(
        cellInfo: CellInfo,
        fallbackIndex: Int,
        operatorFallback: String,
        dataGenFallback: String,
    ): RawCellularReading? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && cellInfo is CellInfoNr) {
            val id = cellInfo.cellIdentity as? CellIdentityNr
            val ss = cellInfo.cellSignalStrength as? CellSignalStrengthNr ?: return null
            val rsrp = ss.ssRsrp.takeIf { it in -145..-30 } ?: ss.dbm.takeIf { it in -145..-30 } ?: return null
            val pci = id?.pci?.takeIf { it in 0..1007 }
            val nci = id?.nci?.takeIf { it > 0 && it != Long.MAX_VALUE }
            val nrarfcn = id?.nrarfcn?.takeIf { it in 0..3279165 }
            val bandLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                id?.bands?.firstOrNull()?.let { "n$it" } ?: "5G NR"
            } else {
                "5G NR"
            }
            val op = id?.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: operatorFallback
            val stableId = "cell:nr:${pci ?: nci ?: fallbackIndex}"
            return RawCellularReading(
                id = stableId,
                rssiDbm = rsrp,
                details = CellularSourceDetails(
                    operatorName = op,
                    networkGen = "5G NR",
                    pci = pci,
                    cellId = nci,
                    arfcn = nrarfcn,
                    bandLabel = bandLabel,
                    rsrpDbm = rsrp,
                    rsrqDb = ss.ssRsrq.takeIf { it in -45..0 },
                    sinrDb = ss.ssSinr.takeIf { it in -30..50 },
                    cqi = null,
                    timingAdvance = null,
                    isServing = cellInfo.isRegistered,
                ),
            )
        }

        if (cellInfo is CellInfoLte) {
            val id: CellIdentityLte = cellInfo.cellIdentity
            val ss: CellSignalStrengthLte = cellInfo.cellSignalStrength
            val rsrp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ss.rsrp.takeIf { it in -145..-30 }
            } else null
            val dbm = rsrp ?: ss.dbm.takeIf { it in -145..-30 } ?: return null
            val pci = id.pci.takeIf { it in 0..503 }
            val ci = id.ci.takeIf { it > 0 && it != Int.MAX_VALUE }?.toLong()
            val earfcn = id.earfcn.takeIf { it in 0..262143 }
            val bandLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                id.bands.firstOrNull()?.let { "B$it" } ?: "LTE"
            } else {
                "LTE"
            }
            val op = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: operatorFallback
            val gen = if (cellInfo.isRegistered && dataGenFallback.startsWith("5G")) dataGenFallback else "4G LTE"
            val stableId = "cell:lte:${pci ?: ci ?: fallbackIndex}"
            return RawCellularReading(
                id = stableId,
                rssiDbm = dbm,
                details = CellularSourceDetails(
                    operatorName = op,
                    networkGen = gen,
                    pci = pci,
                    cellId = ci,
                    arfcn = earfcn,
                    bandLabel = bandLabel,
                    rsrpDbm = rsrp ?: dbm,
                    rsrqDb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ss.rsrq.takeIf { it in -45..0 } else null,
                    sinrDb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ss.rssnr.takeIf { it in -30..50 } else null,
                    cqi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ss.cqi.takeIf { it in 0..15 } else null,
                    timingAdvance = ss.timingAdvance.takeIf { it in 0..1282 },
                    isServing = cellInfo.isRegistered,
                ),
            )
        }

        if (cellInfo is CellInfoWcdma) {
            val id: CellIdentityWcdma = cellInfo.cellIdentity
            val ss: CellSignalStrengthWcdma = cellInfo.cellSignalStrength
            val dbm = ss.dbm.takeIf { it in -130..-30 } ?: return null
            val psc = id.psc.takeIf { it in 0..511 }
            val cid = id.cid.takeIf { it > 0 && it != Int.MAX_VALUE }?.toLong()
            val op = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: operatorFallback
            return RawCellularReading(
                id = "cell:wcdma:${psc ?: cid ?: fallbackIndex}",
                rssiDbm = dbm,
                details = CellularSourceDetails(
                    operatorName = op,
                    networkGen = "3G WCDMA",
                    pci = psc,
                    cellId = cid,
                    arfcn = id.uarfcn.takeIf { it in 0..16383 },
                    bandLabel = "UMTS",
                    rsrpDbm = dbm,
                    rsrqDb = null,
                    sinrDb = null,
                    cqi = null,
                    timingAdvance = null,
                    isServing = cellInfo.isRegistered,
                ),
            )
        }

        if (cellInfo is CellInfoGsm) {
            val id: CellIdentityGsm = cellInfo.cellIdentity
            val ss: CellSignalStrengthGsm = cellInfo.cellSignalStrength
            val dbm = ss.dbm.takeIf { it in -130..-30 } ?: return null
            val cid = id.cid.takeIf { it > 0 && it != Int.MAX_VALUE }?.toLong()
            val op = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: operatorFallback
            return RawCellularReading(
                id = "cell:gsm:${cid ?: fallbackIndex}",
                rssiDbm = dbm,
                details = CellularSourceDetails(
                    operatorName = op,
                    networkGen = "2G GSM",
                    pci = id.bsic.takeIf { it in 0..63 },
                    cellId = cid,
                    arfcn = id.arfcn.takeIf { it in 0..1023 },
                    bandLabel = "GSM",
                    rsrpDbm = dbm,
                    rsrqDb = null,
                    sinrDb = null,
                    cqi = null,
                    timingAdvance = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ss.timingAdvance.takeIf { it in 0..219 } else null,
                    isServing = cellInfo.isRegistered,
                ),
            )
        }

        if (cellInfo is CellInfoCdma) {
            val ss = cellInfo.cellSignalStrength
            val dbm = ss.dbm.takeIf { it in -130..-30 } ?: return null
            val bid = cellInfo.cellIdentity.basestationId.takeIf { it > 0 && it != Int.MAX_VALUE }?.toLong()
            return RawCellularReading(
                id = "cell:cdma:${bid ?: fallbackIndex}",
                rssiDbm = dbm,
                details = CellularSourceDetails(
                    operatorName = operatorFallback,
                    networkGen = "CDMA",
                    pci = null,
                    cellId = bid,
                    arfcn = null,
                    bandLabel = "CDMA",
                    rsrpDbm = dbm,
                    rsrqDb = null,
                    sinrDb = null,
                    cqi = null,
                    timingAdvance = null,
                    isServing = cellInfo.isRegistered,
                ),
            )
        }

        return null
    }

    private fun mapChannelWidth(width: Int): Int {
        return when (width) {
            WifiScanResult.CHANNEL_WIDTH_20MHZ -> 20
            WifiScanResult.CHANNEL_WIDTH_40MHZ -> 40
            WifiScanResult.CHANNEL_WIDTH_80MHZ -> 80
            WifiScanResult.CHANNEL_WIDTH_160MHZ -> 160
            WifiScanResult.CHANNEL_WIDTH_80MHZ_PLUS_MHZ -> 160
            else -> 20
        }
    }

    private fun mapWifiStandard(standard: Int): String {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && standard == WifiScanResult.WIFI_STANDARD_11BE -> "Wi-Fi 7"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && standard == WifiScanResult.WIFI_STANDARD_11AX -> "Wi-Fi 6"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && standard == WifiScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && standard == WifiScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && standard == WifiScanResult.WIFI_STANDARD_LEGACY -> "Legacy"
            else -> "802.11"
        }
    }

    private fun parseSecurity(capabilities: String?): String {
        val caps = capabilities.orEmpty()
        return when {
            caps.contains("SAE", ignoreCase = true) -> "WPA3"
            caps.contains("WPA2", ignoreCase = true) -> "WPA2"
            caps.contains("WPA", ignoreCase = true) -> "WPA"
            caps.contains("WEP", ignoreCase = true) -> "WEP"
            else -> "Open"
        }
    }

    private fun mapDataNetworkType(type: Int): String {
        return when (type) {
            TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
            TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
            TelephonyManager.NETWORK_TYPE_HSPAP,
            TelephonyManager.NETWORK_TYPE_HSPA,
            TelephonyManager.NETWORK_TYPE_HSDPA,
            TelephonyManager.NETWORK_TYPE_HSUPA,
            TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
            TelephonyManager.NETWORK_TYPE_EDGE,
            TelephonyManager.NETWORK_TYPE_GPRS,
            TelephonyManager.NETWORK_TYPE_GSM -> "2G"
            else -> "Cellular"
        }
    }

    private fun mapOverrideNetworkType(overrideType: Int): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return when (overrideType) {
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> "5G NSA"
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "5G+ UW"
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO,
            TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA -> "LTE+"
            else -> null
        }
    }
}
