package com.zekasio.purepulse.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import com.zekasio.purepulse.dsp.ProcessorSnapshot
import com.zekasio.purepulse.dsp.PulseSignalProcessor
import com.zekasio.purepulse.model.DetectedSensorInfo
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Interfaces with dedicated heart rate hardware (Samsung Galaxy S10+ rear HRM,
 * MAX86915 multi-wavelength optical sensors IR/Red/Green/Blue, and standard
 * Android TYPE_HEART_RATE / TYPE_HEART_BEAT).
 */
class HardwareHeartRateEngine(
    private val context: Context,
    private val processor: PulseSignalProcessor
) : SensorEventListener {

    private data class ChannelSample(val timestampMs: Long, val value: Double)

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var onUpdate: ((ProcessorSnapshot, String) -> Unit)? = null
    private var activeSensors: List<Sensor> = emptyList()
    private var primaryOpticalSensorType: Int? = null
    private var lastAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE

    // Per-channel DC baseline buffers so IR, Red, Green, and Blue can run together without mixing DC offsets
    private val channelHistory = mutableMapOf<Int, ArrayDeque<ChannelSample>>()
    private val latestChannelAc = mutableMapOf<Int, Double>()

    fun hasBodySensorsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BODY_SENSORS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun scanHeartSensors(): List<Sensor> {
        val allSensors = sensorManager.getSensorList(Sensor.TYPE_ALL)
        return allSensors.filter { sensor ->
            val nameLower = sensor.name.lowercase()
            val typeLower = sensor.stringType.lowercase()
            val isHeartType = sensor.type == Sensor.TYPE_HEART_RATE ||
                sensor.type == Sensor.TYPE_HEART_BEAT ||
                sensor.type in SAMSUNG_HRM_OPTICAL_PRIORITY ||
                sensor.type in SAMSUNG_HRM_RAW_TYPES
            val isHrmName = (nameLower.contains("hrm") ||
                nameLower.contains("heart") ||
                typeLower.contains("heart") ||
                typeLower.contains("hrm")) &&
                !nameLower.contains("step") &&
                !nameLower.contains("gesture") &&
                !nameLower.contains("svc led") &&
                !nameLower.contains("prox") &&
                !nameLower.contains("als")
            isHeartType || isHrmName
        }.distinctBy { "${it.type}_${it.name}" }
    }

    fun getDetectedSensorInfo(): List<DetectedSensorInfo> {
        return scanHeartSensors().map {
            DetectedSensorInfo(
                name = it.name,
                type = it.type,
                stringType = it.stringType,
                vendor = it.vendor
            )
        }
    }

    fun hasHardwareHeartSensor(): Boolean = scanHeartSensors().isNotEmpty()

    fun start(onUpdate: (ProcessorSnapshot, String) -> Unit): Boolean {
        stop()
        val sensors = scanHeartSensors()
        if (sensors.isEmpty()) return false

        this.onUpdate = onUpdate
        this.lastAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE
        channelHistory.clear()
        latestChannelAc.clear()

        val toRegister = mutableListOf<Sensor>()
        sensors.firstOrNull { it.type == Sensor.TYPE_HEART_RATE }?.let { toRegister.add(it) }
        sensors.firstOrNull { it.type == Sensor.TYPE_HEART_BEAT }?.let { toRegister.add(it) }

        // Register all available optical HRM wavelengths (IR, Red, Green, Blue)
        val opticalCandidates = sensors.filter {
            it.type != Sensor.TYPE_HEART_RATE && it.type != Sensor.TYPE_HEART_BEAT
        }
        toRegister.addAll(opticalCandidates)

        val chosenPrimary = SAMSUNG_HRM_OPTICAL_PRIORITY
            .firstNotNullOfOrNull { prioType -> opticalCandidates.firstOrNull { it.type == prioType } }
            ?: opticalCandidates.firstOrNull()
        primaryOpticalSensorType = chosenPrimary?.type

        val registered = mutableListOf<Sensor>()
        for (sensor in toRegister) {
            val delay = if (sensor.type == Sensor.TYPE_HEART_RATE || sensor.type == Sensor.TYPE_HEART_BEAT) {
                SensorManager.SENSOR_DELAY_NORMAL
            } else {
                SensorManager.SENSOR_DELAY_FASTEST
            }
            val ok = runCatching {
                sensorManager.registerListener(this, sensor, delay)
            }.getOrDefault(false)
            if (ok) {
                registered.add(sensor)
            }
        }
        activeSensors = registered

        // Fallback if chosen primary failed to register while another optical sensor succeeded
        if (primaryOpticalSensorType != null && registered.none { it.type == primaryOpticalSensorType }) {
            primaryOpticalSensorType = registered
                .firstOrNull { it.type != Sensor.TYPE_HEART_RATE && it.type != Sensor.TYPE_HEART_BEAT }
                ?.type
        }
        return registered.isNotEmpty()
    }

    fun stop() {
        if (activeSensors.isNotEmpty()) {
            sensorManager.unregisterListener(this)
            activeSensors = emptyList()
        }
        channelHistory.clear()
        latestChannelAc.clear()
        primaryOpticalSensorType = null
        onUpdate = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val nowMs = System.currentTimeMillis()
        val sensor = event.sensor

        when {
            sensor.type == Sensor.TYPE_HEART_BEAT -> {
                val confidence = event.values.firstOrNull() ?: 1f
                if (confidence > 0f) {
                    val snap = processor.addBeatTimestamp(nowMs)
                    onUpdate?.invoke(snap, "Nabız sensörü ritim algıladı")
                }
            }

            sensor.type == Sensor.TYPE_HEART_RATE -> {
                val bpm = event.values.firstOrNull()?.roundToInt() ?: 0
                val contact = lastAccuracy != SensorManager.SENSOR_STATUS_NO_CONTACT && bpm > 0
                val snap = processor.addDirectBpm(nowMs, bpm, contact)
                val msg = if (!contact) {
                    "Parmağınızı arka nabız sensörüne hafifçe koyun"
                } else {
                    "Arka nabız sensöründen ölçülüyor..."
                }
                onUpdate?.invoke(snap, msg)
            }

            else -> {
                val rawVal = event.values.firstOrNull()?.toDouble() ?: return
                val contact = rawVal > 0.0 && lastAccuracy != SensorManager.SENSOR_STATUS_NO_CONTACT

                if (contact) {
                    val acNorm = updateChannelAc(sensor.type, nowMs, rawVal)
                    latestChannelAc[sensor.type] = acNorm
                } else {
                    latestChannelAc.remove(sensor.type)
                }

                // Drive the processor at the primary optical channel's cadence, fusing all active wavelengths
                if (sensor.type == primaryOpticalSensorType) {
                    val fusedAc = if (latestChannelAc.isNotEmpty()) {
                        latestChannelAc.values.average() * 100.0
                    } else {
                        0.0
                    }
                    val snap = processor.addDetrendedSample(
                        timestampMs = nowMs,
                        acValue = fusedAc,
                        fingerPresent = contact
                    )
                    val channelCount = latestChannelAc.size.coerceAtLeast(1)
                    val msg = if (!contact) {
                        "Parmağınızı arka nabız sensörüne hafifçe koyun"
                    } else {
                        "$channelCount kanallı optik sensörle ölçülüyor..."
                    }
                    onUpdate?.invoke(snap, msg)
                }
            }
        }
    }

    private fun updateChannelAc(sensorType: Int, nowMs: Long, rawVal: Double): Double {
        val queue = channelHistory.getOrPut(sensorType) { ArrayDeque() }
        queue.addLast(ChannelSample(nowMs, rawVal))
        while (queue.isNotEmpty() && nowMs - queue.first().timestampMs > DETREND_WINDOW_MS) {
            queue.removeFirst()
        }
        var sum = 0.0
        for (item in queue) {
            sum += item.value
        }
        val localMean = (sum / queue.size.coerceAtLeast(1)).coerceAtLeast(1e-3)
        return -(rawVal - localMean) / localMean
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
        if (sensor.type == Sensor.TYPE_HEART_RATE) {
            lastAccuracy = accuracy
            if (accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT) {
                val snap = processor.addDirectBpm(System.currentTimeMillis(), 0, contactDetected = false)
                onUpdate?.invoke(snap, "Parmağınızı arka nabız sensörüne koyun")
            }
        }
    }

    companion object {
        private const val DETREND_WINDOW_MS = 750L

        private val SAMSUNG_HRM_OPTICAL_PRIORITY = listOf(
            65572, // com.samsung.sensor.hrm_led_red
            65571, // com.samsung.sensor.hrm_led_ir
            65573, // com.samsung.sensor.hrm_led_green
            65574, // com.samsung.sensor.hrm_led_blue
            65562,
            65561,
            65563
        )
        private val SAMSUNG_HRM_RAW_TYPES = setOf(65561, 65562, 65563)

        fun grantPermissionsViaRoot(packageName: String): Pair<Boolean, String> {
            val permissions = listOf(
                Manifest.permission.BODY_SENSORS,
                Manifest.permission.CAMERA
            )
            val cmds = permissions.joinToString(" && ") { perm ->
                "pm grant $packageName $perm"
            }
            return try {
                val process = ProcessBuilder("su", "-c", cmds)
                    .redirectErrorStream(true)
                    .start()
                val finished = process.waitFor(8, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroyForcibly()
                    return false to "Root komutu zaman aşımına uğradı"
                }
                val output = process.inputStream.bufferedReader().readText().trim()
                val code = process.exitValue()
                if (code == 0) {
                    true to "Root ile BODY_SENSORS ve CAMERA izinleri verildi"
                } else {
                    false to "Root izni başarısız (kod $code): ${output.ifEmpty { "Yetki reddedildi" }}"
                }
            } catch (e: Exception) {
                false to "su çalıştırılamadı: ${e.message ?: "Root erişimi yok"}"
            }
        }
    }
}
