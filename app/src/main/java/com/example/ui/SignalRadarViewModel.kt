package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.RadarSoundEffect
import com.example.audio.RadarSoundEngine
import com.example.data.RadarPreferences
import com.example.data.RadarPreferencesRepository
import com.example.model.BearingConfidence
import com.example.model.ChannelCongestionInfo
import com.example.model.MainTab
import com.example.model.OptimizationRecommendation
import com.example.model.PermissionStatus
import com.example.model.RadarOrientationMode
import com.example.model.RadioFilter
import com.example.model.RadioType
import com.example.model.SignalSample
import com.example.model.SignalSource
import com.example.model.SpotCheckpoint
import com.example.model.WifiBand
import com.example.rf.BearingSolver
import com.example.rf.RawTelemetrySnapshot
import com.example.rf.SignalOptimizationEngine
import com.example.rf.SignalTelemetryDataSource
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class SourceSortMode(val label: String) {
    SIGNAL_STRENGTH("Strength"),
    DISTANCE("Distance"),
    NAME("Name"),
}

data class SignalRadarUiState(
    val isInitializing: Boolean = true,
    val selectedTab: MainTab = MainTab.RADAR,
    val deviceAzimuthDeg: Float = 0f,
    val hasCompassSensor: Boolean = false,
    val isWifiEnabled: Boolean = true,
    val isBluetoothSupported: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val permissionStatus: PermissionStatus = PermissionStatus(false, false, false),
    val orientationMode: RadarOrientationMode = RadarOrientationMode.HEADING_UP,
    val radioFilter: RadioFilter = RadioFilter.ALL,
    val sweepAnimationEnabled: Boolean = true,
    val analyzerBand: WifiBand = WifiBand.BAND_2_4_GHZ,
    val darkTheme: Boolean = true,
    val soundEffectsEnabled: Boolean = true,
    val allSources: List<SignalSource> = emptyList(),
    val filteredSources: List<SignalSource> = emptyList(),
    val lockedSource: SignalSource? = null,
    val bestDirectionAzimuthDeg: Float? = null,
    val signalHistory: List<SignalSample> = emptyList(),
    val congestion24Ghz: ChannelCongestionInfo = ChannelCongestionInfo(
        band = WifiBand.BAND_2_4_GHZ,
        channelScores = emptyList(),
        recommendedChannel = 1,
        summary = "Scanning 2.4 GHz channels…",
    ),
    val congestion5Ghz: ChannelCongestionInfo = ChannelCongestionInfo(
        band = WifiBand.BAND_5_GHZ,
        channelScores = emptyList(),
        recommendedChannel = 36,
        summary = "Scanning 5 GHz channels…",
    ),
    val recommendations: List<OptimizationRecommendation> = emptyList(),
    val spotCheckpoints: List<SpotCheckpoint> = emptyList(),
    val searchQuery: String = "",
    val sortMode: SourceSortMode = SourceSortMode.SIGNAL_STRENGTH,
    val lastUpdatedMs: Long = 0L,
)

class SignalRadarViewModel(application: Application) : AndroidViewModel(application) {

    private val preferencesRepository = RadarPreferencesRepository(application)
    private val telemetryDataSource = SignalTelemetryDataSource(application, viewModelScope)
    private val bearingSolver = BearingSolver()
    private val soundEngine = RadarSoundEngine()

    private val selectedTabFlow = MutableStateFlow(MainTab.RADAR)
    private val lockedSourceIdFlow = MutableStateFlow<String?>(null)
    private val searchQueryFlow = MutableStateFlow("")
    private val sortModeFlow = MutableStateFlow(SourceSortMode.SIGNAL_STRENGTH)
    private val checkpointsFlow = MutableStateFlow<List<SpotCheckpoint>>(emptyList())

    private val signalHistoryBuffer = ArrayDeque<SignalSample>(60)
    private var lastSampleTimestampMs = 0L
    private var isForegroundActive = true
    private var previousLockedSourceId: String? = null
    private var previousLockedConfidence: BearingConfidence? = null
    private var wasAlignedWithLockedTarget = false

    private val _uiState = MutableStateFlow(SignalRadarUiState())
    val uiState: StateFlow<SignalRadarUiState> = _uiState.asStateFlow()

    init {
        telemetryDataSource.start()
        observeTelemetry()
    }

    private fun observeTelemetry() {
        viewModelScope.launch {
            combine(
                telemetryDataSource.snapshot,
                preferencesRepository.preferencesFlow,
                selectedTabFlow,
                lockedSourceIdFlow,
                combine(searchQueryFlow, sortModeFlow, checkpointsFlow) { q, sort, spots ->
                    Triple(q, sort, spots)
                },
            ) { raw, prefs, tab, lockedId, extra ->
                val (query, sortMode, checkpoints) = extra
                buildUiState(raw, prefs, tab, lockedId, query, sortMode, checkpoints)
            }.collect { nextState ->
                handleAudioStateTransitions(nextState)
                _uiState.value = nextState
            }
        }
    }

    private fun handleAudioStateTransitions(nextState: SignalRadarUiState) {
        if (!isForegroundActive || !nextState.soundEffectsEnabled) {
            previousLockedSourceId = nextState.lockedSource?.id
            previousLockedConfidence = nextState.lockedSource?.bearingConfidence
            return
        }
        val locked = nextState.lockedSource
        if (locked == null) {
            previousLockedSourceId = null
            previousLockedConfidence = null
            wasAlignedWithLockedTarget = false
            return
        }

        if (locked.id == previousLockedSourceId &&
            previousLockedConfidence != BearingConfidence.LOCKED &&
            locked.bearingConfidence == BearingConfidence.LOCKED
        ) {
            soundEngine.play(RadarSoundEffect.BEARING_LOCKED, enabled = true)
        }

        if (nextState.hasCompassSensor && locked.bearingConfidence != BearingConfidence.INITIAL) {
            val delta = abs(BearingSolver.signedAngleDelta(nextState.deviceAzimuthDeg, locked.azimuthDegrees))
            if (delta <= 14f && !wasAlignedWithLockedTarget && nextState.selectedTab == MainTab.RADAR) {
                wasAlignedWithLockedTarget = true
                soundEngine.play(RadarSoundEffect.ALIGNED_CHIME, enabled = true)
            } else if (delta >= 24f) {
                wasAlignedWithLockedTarget = false
            }
        } else {
            wasAlignedWithLockedTarget = false
        }

        previousLockedSourceId = locked.id
        previousLockedConfidence = locked.bearingConfidence
    }

    private fun buildUiState(
        raw: RawTelemetrySnapshot,
        prefs: RadarPreferences,
        tab: MainTab,
        lockedId: String?,
        query: String,
        sortMode: SourceSortMode,
        checkpoints: List<SpotCheckpoint>,
    ): SignalRadarUiState {
        val now = System.currentTimeMillis()
        val mappedWifi = raw.wifiReadings.map { reading ->
            val estimate = bearingSolver.observe(
                sourceId = reading.id,
                rssiDbm = reading.rssiDbm,
                deviceAzimuthDeg = raw.deviceAzimuthDeg,
                hasCompass = raw.hasCompassSensor,
            )
            SignalSource(
                id = reading.id,
                displayName = reading.details.ssid,
                radioType = RadioType.WIFI,
                rssiDbm = reading.rssiDbm,
                peakRssiDbm = estimate.peakRssiDbm,
                avgRssiDbm = estimate.avgRssiDbm,
                qualityScore = BearingSolver.rssiToQualityScore(RadioType.WIFI, reading.rssiDbm),
                quality = BearingSolver.rssiToQuality(RadioType.WIFI, reading.rssiDbm),
                normalizedRadius = BearingSolver.rssiToNormalizedRadius(RadioType.WIFI, reading.rssiDbm),
                estimatedDistanceMeters = BearingSolver.estimateWifiDistanceMeters(
                    reading.details.frequencyMhz,
                    reading.rssiDbm,
                ),
                azimuthDegrees = estimate.azimuthDegrees,
                bearingConfidence = estimate.confidence,
                sweepCoveragePercent = estimate.sweepCoveragePercent,
                isPrimary = reading.details.isConnected,
                lastUpdatedMs = raw.lastUpdatedMs.takeIf { it > 0L } ?: now,
                wifiDetails = reading.details,
                cellDetails = null,
            )
        }

        val mappedCell = raw.cellReadings.map { reading ->
            val estimate = bearingSolver.observe(
                sourceId = reading.id,
                rssiDbm = reading.rssiDbm,
                deviceAzimuthDeg = raw.deviceAzimuthDeg,
                hasCompass = raw.hasCompassSensor,
            )
            val title = buildString {
                append(reading.details.operatorName)
                append(" ")
                append(reading.details.networkGen)
                reading.details.pci?.let { append(" • PCI $it") }
            }
            SignalSource(
                id = reading.id,
                displayName = title,
                radioType = RadioType.CELLULAR,
                rssiDbm = reading.rssiDbm,
                peakRssiDbm = estimate.peakRssiDbm,
                avgRssiDbm = estimate.avgRssiDbm,
                qualityScore = BearingSolver.rssiToQualityScore(RadioType.CELLULAR, reading.rssiDbm),
                quality = BearingSolver.rssiToQuality(RadioType.CELLULAR, reading.rssiDbm),
                normalizedRadius = BearingSolver.rssiToNormalizedRadius(RadioType.CELLULAR, reading.rssiDbm),
                estimatedDistanceMeters = null,
                azimuthDegrees = estimate.azimuthDegrees,
                bearingConfidence = estimate.confidence,
                sweepCoveragePercent = estimate.sweepCoveragePercent,
                isPrimary = reading.details.isServing,
                lastUpdatedMs = raw.lastUpdatedMs.takeIf { it > 0L } ?: now,
                wifiDetails = null,
                cellDetails = reading.details,
            )
        }

        val mappedBluetooth = raw.bluetoothReadings.map { reading ->
            val estimate = bearingSolver.observe(
                sourceId = reading.id,
                rssiDbm = reading.rssiDbm,
                deviceAzimuthDeg = raw.deviceAzimuthDeg,
                hasCompass = raw.hasCompassSensor,
            )
            SignalSource(
                id = reading.id,
                displayName = reading.details.deviceName,
                radioType = RadioType.BLUETOOTH,
                rssiDbm = reading.rssiDbm,
                peakRssiDbm = estimate.peakRssiDbm,
                avgRssiDbm = estimate.avgRssiDbm,
                qualityScore = BearingSolver.rssiToQualityScore(RadioType.BLUETOOTH, reading.rssiDbm),
                quality = BearingSolver.rssiToQuality(RadioType.BLUETOOTH, reading.rssiDbm),
                normalizedRadius = BearingSolver.rssiToNormalizedRadius(RadioType.BLUETOOTH, reading.rssiDbm),
                estimatedDistanceMeters = BearingSolver.estimateBluetoothDistanceMeters(
                    reading.rssiDbm,
                    reading.details.txPowerDbm,
                ),
                azimuthDegrees = estimate.azimuthDegrees,
                bearingConfidence = estimate.confidence,
                sweepCoveragePercent = estimate.sweepCoveragePercent,
                isPrimary = reading.details.isBonded,
                lastUpdatedMs = reading.lastSeenMs,
                wifiDetails = null,
                cellDetails = null,
                bluetoothDetails = reading.details,
            )
        }

        val allSources = (mappedWifi + mappedCell + mappedBluetooth)
        val filteredSources = allSources
            .filter { source ->
                when (prefs.radioFilter) {
                    RadioFilter.ALL -> true
                    RadioFilter.WIFI -> source.radioType == RadioType.WIFI
                    RadioFilter.CELLULAR -> source.radioType == RadioType.CELLULAR
                    RadioFilter.BLUETOOTH -> source.radioType == RadioType.BLUETOOTH
                }
            }
            .filter { source ->
                if (query.isBlank()) true
                else source.displayName.contains(query, ignoreCase = true) ||
                    source.wifiDetails?.bssid?.contains(query, ignoreCase = true) == true ||
                    source.cellDetails?.bandLabel?.contains(query, ignoreCase = true) == true ||
                    source.bluetoothDetails?.address?.contains(query, ignoreCase = true) == true
            }
            .let { list ->
                when (sortMode) {
                    SourceSortMode.SIGNAL_STRENGTH -> list.sortedWith(
                        compareByDescending<SignalSource> { it.isPrimary }
                            .thenByDescending { it.qualityScore }
                    )
                    SourceSortMode.DISTANCE -> list.sortedWith(
                        compareBy<SignalSource> { it.estimatedDistanceMeters ?: Float.MAX_VALUE }
                            .thenByDescending { it.qualityScore }
                    )
                    SourceSortMode.NAME -> list.sortedBy { it.displayName.lowercase() }
                }
            }

        val lockedSource = lockedId?.let { id -> allSources.firstOrNull { it.id == id } }
            ?: filteredSources.firstOrNull { it.isPrimary }
            ?: filteredSources.firstOrNull()

        // Append rolling signal timeline sample once per ~1s
        if (now - lastSampleTimestampMs >= 950L &&
            (mappedWifi.isNotEmpty() || mappedCell.isNotEmpty() || mappedBluetooth.isNotEmpty())
        ) {
            lastSampleTimestampMs = now
            val primaryWifiDbm = mappedWifi.firstOrNull { it.isPrimary }?.rssiDbm
                ?: mappedWifi.maxByOrNull { it.rssiDbm }?.rssiDbm
            val primaryCellDbm = mappedCell.firstOrNull { it.isPrimary }?.rssiDbm
                ?: mappedCell.maxByOrNull { it.rssiDbm }?.rssiDbm
            val primaryBtDbm = mappedBluetooth.firstOrNull { it.isPrimary }?.rssiDbm
                ?: mappedBluetooth.maxByOrNull { it.rssiDbm }?.rssiDbm
            if (signalHistoryBuffer.size >= 60) {
                signalHistoryBuffer.removeFirst()
            }
            signalHistoryBuffer.addLast(
                SignalSample(
                    timestampMs = now,
                    wifiRssiDbm = primaryWifiDbm,
                    cellRssiDbm = primaryCellDbm,
                    bluetoothRssiDbm = primaryBtDbm,
                )
            )
        }

        val congestion24 = SignalOptimizationEngine.analyzeChannelCongestion(
            wifiSources = mappedWifi,
            band = WifiBand.BAND_2_4_GHZ,
        )
        val congestion5 = SignalOptimizationEngine.analyzeChannelCongestion(
            wifiSources = mappedWifi,
            band = WifiBand.BAND_5_GHZ,
        )
        val recommendations = SignalOptimizationEngine.generateRecommendations(
            sources = allSources,
            lockedSource = lockedSource,
            deviceAzimuthDeg = raw.deviceAzimuthDeg,
            congestion24 = congestion24,
            congestion5 = congestion5,
        )

        val bestDirection = lockedSource
            ?.takeIf { it.bearingConfidence != BearingConfidence.INITIAL }
            ?.azimuthDegrees
            ?: allSources.firstOrNull { it.isPrimary && it.bearingConfidence != BearingConfidence.INITIAL }?.azimuthDegrees

        return SignalRadarUiState(
            isInitializing = false,
            selectedTab = tab,
            deviceAzimuthDeg = raw.deviceAzimuthDeg,
            hasCompassSensor = raw.hasCompassSensor,
            isWifiEnabled = raw.isWifiEnabled,
            isBluetoothSupported = raw.isBluetoothSupported,
            isBluetoothEnabled = raw.isBluetoothEnabled,
            permissionStatus = raw.permissionStatus,
            orientationMode = prefs.orientationMode,
            radioFilter = prefs.radioFilter,
            sweepAnimationEnabled = prefs.sweepAnimationEnabled,
            analyzerBand = prefs.analyzerBand,
            darkTheme = prefs.darkTheme,
            soundEffectsEnabled = prefs.soundEffectsEnabled,
            allSources = allSources,
            filteredSources = filteredSources,
            lockedSource = lockedSource,
            bestDirectionAzimuthDeg = bestDirection,
            signalHistory = signalHistoryBuffer.toList(),
            congestion24Ghz = congestion24,
            congestion5Ghz = congestion5,
            recommendations = recommendations,
            spotCheckpoints = checkpoints,
            searchQuery = query,
            sortMode = sortMode,
            lastUpdatedMs = raw.lastUpdatedMs,
        )
    }

    fun onPermissionsResult() {
        telemetryDataSource.checkPermissions()
        telemetryDataSource.triggerManualScan()
    }

    fun setForegroundActive(active: Boolean) {
        isForegroundActive = active
    }

    fun onRadarSweepPulse() {
        val state = _uiState.value
        if (isForegroundActive && state.selectedTab == MainTab.RADAR && state.sweepAnimationEnabled) {
            soundEngine.play(RadarSoundEffect.SONAR_PING, enabled = state.soundEffectsEnabled)
        }
    }

    fun onZoomInteraction() {
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
    }

    fun toggleSoundEffects() {
        val next = !_uiState.value.soundEffectsEnabled
        viewModelScope.launch { preferencesRepository.setSoundEffectsEnabled(next) }
        if (next) {
            soundEngine.play(RadarSoundEffect.SONAR_PING, enabled = true)
        }
    }

    fun selectTab(tab: MainTab) {
        if (selectedTabFlow.value != tab) {
            soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        }
        selectedTabFlow.value = tab
    }

    fun lockSource(sourceId: String) {
        lockedSourceIdFlow.value = sourceId
        wasAlignedWithLockedTarget = false
        soundEngine.play(RadarSoundEffect.TARGET_LOCK, enabled = _uiState.value.soundEffectsEnabled)
    }

    fun locateSourceOnRadar(sourceId: String) {
        lockedSourceIdFlow.value = sourceId
        wasAlignedWithLockedTarget = false
        selectedTabFlow.value = MainTab.RADAR
        soundEngine.play(RadarSoundEffect.TARGET_LOCK, enabled = _uiState.value.soundEffectsEnabled)
    }

    fun toggleOrientationMode() {
        val next = if (_uiState.value.orientationMode == RadarOrientationMode.HEADING_UP) {
            RadarOrientationMode.NORTH_UP
        } else {
            RadarOrientationMode.HEADING_UP
        }
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        viewModelScope.launch { preferencesRepository.setOrientationMode(next) }
    }

    fun setRadioFilter(filter: RadioFilter) {
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        viewModelScope.launch { preferencesRepository.setRadioFilter(filter) }
    }

    fun toggleSweepAnimation() {
        val next = !_uiState.value.sweepAnimationEnabled
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        viewModelScope.launch { preferencesRepository.setSweepAnimationEnabled(next) }
    }

    fun setAnalyzerBand(band: WifiBand) {
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        viewModelScope.launch { preferencesRepository.setAnalyzerBand(band) }
    }

    fun toggleTheme() {
        val next = !_uiState.value.darkTheme
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        viewModelScope.launch { preferencesRepository.setDarkTheme(next) }
    }

    fun resetSweepCalibration() {
        bearingSolver.reset()
        wasAlignedWithLockedTarget = false
        soundEngine.play(RadarSoundEffect.SCAN_PULSE, enabled = _uiState.value.soundEffectsEnabled)
        telemetryDataSource.triggerManualScan()
    }

    fun triggerManualScan() {
        soundEngine.play(RadarSoundEffect.SCAN_PULSE, enabled = _uiState.value.soundEffectsEnabled)
        telemetryDataSource.triggerManualScan()
    }

    fun setSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun setSortMode(mode: SourceSortMode) {
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        sortModeFlow.value = mode
    }

    fun pinSpotCheckpoint(label: String) {
        val state = _uiState.value
        val primaryWifi = state.allSources.firstOrNull { it.radioType == RadioType.WIFI && it.isPrimary }
            ?: state.allSources.filter { it.radioType == RadioType.WIFI }.maxByOrNull { it.qualityScore }
        val primaryCell = state.allSources.firstOrNull { it.radioType == RadioType.CELLULAR && it.isPrimary }
            ?: state.allSources.filter { it.radioType == RadioType.CELLULAR }.maxByOrNull { it.qualityScore }
        val primaryBt = state.allSources.firstOrNull { it.radioType == RadioType.BLUETOOTH && it.isPrimary }
            ?: state.allSources.filter { it.radioType == RadioType.BLUETOOTH }.maxByOrNull { it.qualityScore }

        val scores = listOfNotNull(primaryWifi?.qualityScore, primaryCell?.qualityScore)
            .ifEmpty { listOfNotNull(primaryBt?.qualityScore) }
        val combined = if (scores.isNotEmpty()) scores.average().roundToInt() else 0
        val cleanLabel = label.trim().ifBlank { "Spot #${state.spotCheckpoints.size + 1}" }

        val hint = if (primaryWifi?.wifiDetails?.band == WifiBand.BAND_5_GHZ) {
            "Best 5 GHz: Ch ${state.congestion5Ghz.recommendedChannel}"
        } else {
            "Best 2.4 GHz: Ch ${state.congestion24Ghz.recommendedChannel}"
        }

        val spot = SpotCheckpoint(
            id = "spot_${System.currentTimeMillis()}",
            label = cleanLabel,
            timestampMs = System.currentTimeMillis(),
            wifiSsid = primaryWifi?.displayName,
            wifiDbm = primaryWifi?.rssiDbm,
            cellLabel = primaryCell?.cellDetails?.let { "${it.operatorName} ${it.networkGen}" },
            cellDbm = primaryCell?.rssiDbm,
            bluetoothLabel = primaryBt?.displayName,
            bluetoothDbm = primaryBt?.rssiDbm,
            combinedScore = combined,
            bestChannelHint = hint,
        )
        checkpointsFlow.update { listOf(spot) + it }
        soundEngine.play(RadarSoundEffect.CHECKPOINT_PIN, enabled = state.soundEffectsEnabled)
    }

    fun deleteSpotCheckpoint(id: String) {
        soundEngine.play(RadarSoundEffect.UI_TICK, enabled = _uiState.value.soundEffectsEnabled)
        checkpointsFlow.update { list -> list.filterNot { it.id == id } }
    }

    override fun onCleared() {
        super.onCleared()
        telemetryDataSource.stop()
        soundEngine.release()
    }
}
