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
 * MAX86915 optical sensors, standard Android TYPE_HEART_RATE / TYPE_HEART_BEAT).
 */
class HardwareHeartRateEngine(
    private val context: Context,
    private val processor: PulseSignalProcessor
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var onUpdate: ((ProcessorSnapshot, String) -> Unit)? = null
    private var activeSensors: List<Sensor> = emptyList()
    private var primaryOpticalSensorType: Int? = null
    private var lastAccuracy = SensorManager.SENSOR_STATUS_UNRELIABLE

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

        val toRegister = mutableListOf<Sensor>()

        // Standard Android heart sensors
        sensors.firstOrNull { it.type == Sensor.TYPE_HEART_RATE }?.let { toRegister.add(it) }
        sensors.firstOrNull { it.type == Sensor.TYPE_HEART_BEAT }?.let { toRegister.add(it) }

        // Pick ONE primary optical PPG channel so multiple LEDs don't mix baselines
        val opticalCandidates = sensors.filter {
            it.type != Sensor.TYPE_HEART_RATE && it.type != Sensor.TYPE_HEART_BEAT
        }
        val chosenOptical = SAMSUNG_HRM_OPTICAL_PRIORITY
            .firstNotNullOfOrNull { prioType -> opticalCandidates.firstOrNull { it.type == prioType } }
            ?: opticalCandidates.firstOrNull()

        if (chosenOptical != null) {
            primaryOpticalSensorType = chosenOptical.type
            toRegister.add(chosenOptical)
        } else {
            primaryOpticalSensorType = null
        }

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
        return registered.isNotEmpty()
    }

    fun stop() {
        if (activeSensors.isNotEmpty()) {
            sensorManager.unregisterListener(this)
            activeSensors = emptyList()
        }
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

            sensor.type == primaryOpticalSensorType -> {
                val rawVal = event.values.firstOrNull()?.toDouble() ?: return
                val contact = rawVal > 0.0 && lastAccuracy != SensorManager.SENSOR_STATUS_NO_CONTACT
                val snap = processor.addOpticalSample(
                    timestampMs = nowMs,
                    intensity = rawVal,
                    fingerPresent = contact,
                    invertForAbsorption = true
                )
                val msg = if (!contact) {
                    "Parmağınızı arka nabız sensörüne hafifçe koyun"
                } else {
                    "${sensor.name} ile ölçülüyor..."
                }
                onUpdate?.invoke(snap, msg)
            }
        }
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
        // Priority order for Samsung/MAX86915 optical HRM channels:
        // RED (65572) lights the visible red LED; IR (65571) & GREEN (65573) are great fallbacks.
        private val SAMSUNG_HRM_OPTICAL_PRIORITY = listOf(
            65572, // com.samsung.sensor.hrm_led_red
            65571, // com.samsung.sensor.hrm_led_ir
            65573, // com.samsung.sensor.hrm_led_green
            65574, // com.samsung.sensor.hrm_led_blue
            65562, // Samsung HRM raw
            65561, // com.samsung.sensor.bio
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
