package com.zekasio.purepulse.model

enum class MeasurementSource(val label: String) {
    HARDWARE_SENSOR("Nabız Sensörü"),
    CAMERA_PPG("Kamera + Flaş")
}

enum class SourceMode(val label: String) {
    AUTO("Otomatik"),
    SENSOR_ONLY("Sensör"),
    CAMERA_ONLY("Kamera + Flaş")
}

enum class SignalQuality(val label: String) {
    NO_FINGER("Parmak Bekleniyor"),
    WEAK("Sinyal Zayıf"),
    GOOD("İyi Sinyal"),
    EXCELLENT("Mükemmel Sinyal")
}

data class HrvMetrics(
    val rmssdMs: Double = 0.0,
    val sdnnMs: Double = 0.0,
    val pnn50: Double = 0.0,
    val stressScore: Int = 0,
    val stressLabel: String = "--",
    val rrCount: Int = 0,
    val isEstimated: Boolean = false
)

data class MeasurementRecord(
    val id: Long,
    val timestampMs: Long,
    val bpm: Int,
    val minBpm: Int,
    val maxBpm: Int,
    val rmssdMs: Double,
    val sdnnMs: Double,
    val pnn50: Double,
    val stressScore: Int,
    val stressLabel: String,
    val source: MeasurementSource,
    val durationSec: Int,
    val rrCount: Int,
    val isHrvEstimated: Boolean
)

data class DetectedSensorInfo(
    val name: String,
    val type: Int,
    val stringType: String,
    val vendor: String
)

data class PulseUiState(
    val sourceMode: SourceMode = SourceMode.AUTO,
    val activeSource: MeasurementSource = MeasurementSource.CAMERA_PPG,
    val hasHardwareSensor: Boolean = false,
    val detectedSensors: List<DetectedSensorInfo> = emptyList(),
    val hasBodySensorsPermission: Boolean = false,
    val hasCameraPermission: Boolean = false,
    val isMeasuring: Boolean = false,
    val elapsedSec: Int = 0,
    val targetDurationSec: Int = 30,
    val currentBpm: Int = 0,
    val avgBpm: Int = 0,
    val minBpm: Int = 0,
    val maxBpm: Int = 0,
    val signalQuality: SignalQuality = SignalQuality.NO_FINGER,
    val statusMessage: String = "Ölçümü başlatmak için dokunun",
    val waveform: List<Float> = emptyList(),
    val hrv: HrvMetrics = HrvMetrics(),
    val lastCompletedRecord: MeasurementRecord? = null,
    val history: List<MeasurementRecord> = emptyList(),
    val rootCommandMessage: String? = null,
    val isRootBusy: Boolean = false,
    val beatTick: Long = 0L
)
