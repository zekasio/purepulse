package com.zekasio.purepulse.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.zekasio.purepulse.data.MeasurementRepository
import com.zekasio.purepulse.dsp.ProcessorSnapshot
import com.zekasio.purepulse.dsp.PulseSignalProcessor
import com.zekasio.purepulse.model.MeasurementRecord
import com.zekasio.purepulse.model.MeasurementSource
import com.zekasio.purepulse.model.PulseUiState
import com.zekasio.purepulse.model.SignalQuality
import com.zekasio.purepulse.model.SourceMode
import com.zekasio.purepulse.sensor.CameraPpgEngine
import com.zekasio.purepulse.sensor.HardwareHeartRateEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PurePulseViewModel(application: Application) : AndroidViewModel(application) {

    private val processor = PulseSignalProcessor()
    private val hardwareEngine = HardwareHeartRateEngine(application, processor)
    private val cameraEngine = CameraPpgEngine(application, processor)
    private val repository = MeasurementRepository(application)

    private val _uiState = MutableStateFlow(PulseUiState())
    val uiState: StateFlow<PulseUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null

    init {
        viewModelScope.launch {
            repository.history.collect { list ->
                _uiState.update { it.copy(history = list) }
            }
        }
        refreshCapabilities()
    }

    fun refreshCapabilities() {
        val sensors = hardwareEngine.getDetectedSensorInfo()
        val hasSensor = sensors.isNotEmpty()
        val hasBodyPerm = hardwareEngine.hasBodySensorsPermission()
        val hasCamPerm = cameraEngine.hasCameraPermission()

        _uiState.update { state ->
            val resolvedSource = resolveActiveSource(state.sourceMode, hasSensor)
            state.copy(
                hasHardwareSensor = hasSensor,
                detectedSensors = sensors,
                hasBodySensorsPermission = hasBodyPerm,
                hasCameraPermission = hasCamPerm,
                activeSource = resolvedSource
            )
        }
    }

    fun setSourceMode(mode: SourceMode) {
        if (_uiState.value.isMeasuring) return
        _uiState.update { state ->
            val resolved = resolveActiveSource(mode, state.hasHardwareSensor)
            state.copy(
                sourceMode = mode,
                activeSource = resolved,
                statusMessage = when (resolved) {
                    MeasurementSource.HARDWARE_SENSOR -> "Arka nabız sensörü hazır"
                    MeasurementSource.CAMERA_PPG -> "Kamera + Flaş PPG hazır"
                }
            )
        }
    }

    fun requiredPermissionForActiveSource(): String? {
        val state = _uiState.value
        return when (state.activeSource) {
            MeasurementSource.HARDWARE_SENSOR -> {
                if (!hardwareEngine.hasBodySensorsPermission()) {
                    android.Manifest.permission.BODY_SENSORS
                } else {
                    null
                }
            }
            MeasurementSource.CAMERA_PPG -> {
                if (!cameraEngine.hasCameraPermission()) {
                    android.Manifest.permission.CAMERA
                } else {
                    null
                }
            }
        }
    }

    fun startMeasurement(lifecycleOwner: LifecycleOwner) {
        refreshCapabilities()
        val state = _uiState.value
        val targetSource = resolveActiveSource(state.sourceMode, state.hasHardwareSensor)

        if (targetSource == MeasurementSource.HARDWARE_SENSOR && !state.hasHardwareSensor) {
            _uiState.update {
                it.copy(statusMessage = "Bu cihazda dahili nabız sensörü bulunamadı; Kamera moduna geçin")
            }
            return
        }

        processor.reset()
        _uiState.update {
            it.copy(
                isMeasuring = true,
                activeSource = targetSource,
                elapsedSec = 0,
                currentBpm = 0,
                avgBpm = 0,
                minBpm = 0,
                maxBpm = 0,
                signalQuality = SignalQuality.NO_FINGER,
                waveform = emptyList(),
                lastCompletedRecord = null,
                statusMessage = if (targetSource == MeasurementSource.HARDWARE_SENSOR) {
                    "Parmağınızı arka nabız sensörüne koyun"
                } else {
                    "Parmağınızı arka kamera ve flaşa kapatın"
                }
            )
        }

        val startedOk = when (targetSource) {
            MeasurementSource.HARDWARE_SENSOR -> {
                hardwareEngine.start { snap, msg ->
                    applyProcessorUpdate(snap, msg)
                }
            }
            MeasurementSource.CAMERA_PPG -> {
                cameraEngine.start(
                    lifecycleOwner = lifecycleOwner,
                    onUpdate = { snap, msg -> applyProcessorUpdate(snap, msg) },
                    onError = { err ->
                        stopMeasurement(saveIfValid = false)
                        _uiState.update { it.copy(statusMessage = err) }
                    }
                )
                true
            }
        }

        if (!startedOk) {
            _uiState.update {
                it.copy(
                    isMeasuring = false,
                    statusMessage = "Sensör dinleyicisi başlatılamadı (BODY_SENSORS iznini kontrol edin)"
                )
            }
            return
        }

        startTimer()
    }

    fun stopMeasurement(saveIfValid: Boolean = true) {
        timerJob?.cancel()
        timerJob = null
        hardwareEngine.stop()
        cameraEngine.stop()

        val state = _uiState.value
        if (!state.isMeasuring) return

        val snap = processor.snapshot()
        val elapsed = state.elapsedSec
        val bpmToSave = if (snap.avgBpm > 0) snap.avgBpm else snap.currentBpm

        var savedRecord: MeasurementRecord? = null
        if (saveIfValid && bpmToSave in 35..220 && elapsed >= 6) {
            savedRecord = repository.insert(
                MeasurementRecord(
                    id = 0L,
                    timestampMs = System.currentTimeMillis(),
                    bpm = bpmToSave,
                    minBpm = if (snap.minBpm > 0) snap.minBpm else bpmToSave,
                    maxBpm = if (snap.maxBpm > 0) snap.maxBpm else bpmToSave,
                    rmssdMs = snap.hrv.rmssdMs,
                    sdnnMs = snap.hrv.sdnnMs,
                    pnn50 = snap.hrv.pnn50,
                    stressScore = snap.hrv.stressScore,
                    stressLabel = snap.hrv.stressLabel,
                    source = state.activeSource,
                    durationSec = elapsed,
                    rrCount = snap.hrv.rrCount,
                    isHrvEstimated = snap.hrv.isEstimated
                )
            )
        }

        _uiState.update {
            it.copy(
                isMeasuring = false,
                lastCompletedRecord = savedRecord,
                statusMessage = when {
                    savedRecord != null -> "Ölçüm kaydedildi (${savedRecord.bpm} BPM)"
                    saveIfValid && elapsed < 6 -> "Ölçüm çok kısa sürdü, kaydedilmedi"
                    else -> "Ölçüm durduruldu"
                }
            )
        }
    }

    fun grantPermissionsViaRoot() {
        if (_uiState.value.isRootBusy) return
        _uiState.update { it.copy(isRootBusy = true, rootCommandMessage = null) }
        val pkg = getApplication<Application>().packageName
        viewModelScope.launch {
            val (_, message) = withContext(Dispatchers.IO) {
                HardwareHeartRateEngine.grantPermissionsViaRoot(pkg)
            }
            refreshCapabilities()
            _uiState.update {
                it.copy(
                    isRootBusy = false,
                    rootCommandMessage = message
                )
            }
        }
    }

    fun clearRootMessage() {
        _uiState.update { it.copy(rootCommandMessage = null) }
    }

    fun deleteRecord(id: Long) {
        repository.deleteById(id)
    }

    fun clearHistory() {
        repository.clearAll()
    }

    fun createShareCsvIntent(): Intent {
        val csv = repository.exportCsv()
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "PurePulse Ölçüm Geçmişi")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val current = _uiState.value
                if (!current.isMeasuring) break
                val nextSec = current.elapsedSec + 1
                _uiState.update { it.copy(elapsedSec = nextSec) }
                if (nextSec >= current.targetDurationSec) {
                    stopMeasurement(saveIfValid = true)
                    break
                }
            }
        }
    }

    private fun applyProcessorUpdate(snap: ProcessorSnapshot, message: String) {
        _uiState.update { state ->
            if (!state.isMeasuring) return@update state
            state.copy(
                currentBpm = snap.currentBpm,
                avgBpm = snap.avgBpm,
                minBpm = snap.minBpm,
                maxBpm = snap.maxBpm,
                signalQuality = snap.signalQuality,
                waveform = snap.waveform,
                hrv = snap.hrv,
                beatTick = snap.beatTick,
                statusMessage = message
            )
        }
    }

    private fun resolveActiveSource(mode: SourceMode, hasHardwareSensor: Boolean): MeasurementSource {
        return when (mode) {
            SourceMode.AUTO -> if (hasHardwareSensor) {
                MeasurementSource.HARDWARE_SENSOR
            } else {
                MeasurementSource.CAMERA_PPG
            }
            SourceMode.SENSOR_ONLY -> MeasurementSource.HARDWARE_SENSOR
            SourceMode.CAMERA_ONLY -> MeasurementSource.CAMERA_PPG
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        hardwareEngine.stop()
        cameraEngine.stop()
    }
}
