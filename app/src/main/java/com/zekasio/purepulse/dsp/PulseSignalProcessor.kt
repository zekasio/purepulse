package com.zekasio.purepulse.dsp

import com.zekasio.purepulse.model.HrvMetrics
import com.zekasio.purepulse.model.SignalQuality
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ProcessorSnapshot(
    val currentBpm: Int,
    val avgBpm: Int,
    val minBpm: Int,
    val maxBpm: Int,
    val signalQuality: SignalQuality,
    val waveform: List<Float>,
    val hrv: HrvMetrics,
    val beatTick: Long
)

/**
 * Real-time PPG / Heart-Beat signal processor for BPM and HRV (RMSSD, SDNN, pNN50).
 */
class PulseSignalProcessor {

    private data class RawSample(val timestampMs: Long, val value: Double)
    private data class FilteredSample(val timestampMs: Long, val value: Double)

    private val rawSamples = ArrayDeque<RawSample>()
    private val filteredSamples = ArrayDeque<FilteredSample>()
    private val validRrIntervals = mutableListOf<Double>()
    private val bpmHistory = mutableListOf<Int>()

    private var lastPeakTimeMs = 0L
    private var lastExternalBeatTimeMs = 0L
    private var hasTrueBeatSource = false
    private var beatTick = 0L
    private var lastSignalQuality = SignalQuality.NO_FINGER

    private val maxRawWindowMs = 12_000L
    private val detrendWindowMs = 750L
    private val minRrMs = 310.0 // ~193 BPM max
    private val maxRrMs = 1600.0 // ~37.5 BPM min
    private val waveformSize = 120

    @Synchronized
    fun reset() {
        rawSamples.clear()
        filteredSamples.clear()
        validRrIntervals.clear()
        bpmHistory.clear()
        lastPeakTimeMs = 0L
        lastExternalBeatTimeMs = 0L
        hasTrueBeatSource = false
        beatTick = 0L
        lastSignalQuality = SignalQuality.NO_FINGER
    }

    /**
     * Feed optical PPG sample (camera red channel or Samsung raw HRM optical stream).
     * When [invertForAbsorption] is true, higher absorption (systolic peak) becomes an upward wave.
     */
    @Synchronized
    fun addOpticalSample(
        timestampMs: Long,
        intensity: Double,
        fingerPresent: Boolean,
        invertForAbsorption: Boolean = true
    ): ProcessorSnapshot {
        if (!fingerPresent) {
            lastSignalQuality = SignalQuality.NO_FINGER
            return snapshot()
        }

        hasTrueBeatSource = true
        rawSamples.addLast(RawSample(timestampMs, intensity))
        while (rawSamples.isNotEmpty() && timestampMs - rawSamples.first().timestampMs > maxRawWindowMs) {
            rawSamples.removeFirst()
        }

        // Compute local moving average over ~750ms to remove DC baseline drift
        var sum = 0.0
        var count = 0
        for (sample in rawSamples) {
            if (timestampMs - sample.timestampMs <= detrendWindowMs) {
                sum += sample.value
                count++
            }
        }
        val localMean = if (count > 0) sum / count else intensity
        val ac = if (invertForAbsorption) -(intensity - localMean) else (intensity - localMean)

        // Smooth with 3-point weighted average to suppress high-frequency camera/ADC noise
        val prev1 = filteredSamples.lastOrNull()?.value ?: ac
        val prev2 = if (filteredSamples.size >= 2) {
            filteredSamples.elementAt(filteredSamples.size - 2).value
        } else {
            prev1
        }
        val smoothed = 0.25 * prev2 + 0.50 * prev1 + 0.25 * ac

        filteredSamples.addLast(FilteredSample(timestampMs, smoothed))
        while (filteredSamples.isNotEmpty() && timestampMs - filteredSamples.first().timestampMs > maxRawWindowMs) {
            filteredSamples.removeFirst()
        }

        updateSignalQualityAndDetectPeak()
        return snapshot()
    }

    /**
     * Feed an already-detrended AC sample (e.g., fused multi-wavelength PPG from IR/Red/Green/Blue).
     */
    @Synchronized
    fun addDetrendedSample(
        timestampMs: Long,
        acValue: Double,
        fingerPresent: Boolean
    ): ProcessorSnapshot {
        if (!fingerPresent) {
            lastSignalQuality = SignalQuality.NO_FINGER
            return snapshot()
        }

        hasTrueBeatSource = true
        val prev1 = filteredSamples.lastOrNull()?.value ?: acValue
        val prev2 = if (filteredSamples.size >= 2) {
            filteredSamples.elementAt(filteredSamples.size - 2).value
        } else {
            prev1
        }
        val smoothed = 0.25 * prev2 + 0.50 * prev1 + 0.25 * acValue

        filteredSamples.addLast(FilteredSample(timestampMs, smoothed))
        while (filteredSamples.isNotEmpty() && timestampMs - filteredSamples.first().timestampMs > maxRawWindowMs) {
            filteredSamples.removeFirst()
        }

        updateSignalQualityAndDetectPeak()
        return snapshot()
    }

    /**
     * Feed hardware beat event timestamp (e.g. Sensor.TYPE_HEART_BEAT).
     */
    @Synchronized
    fun addBeatTimestamp(timestampMs: Long): ProcessorSnapshot {
        hasTrueBeatSource = true
        lastSignalQuality = SignalQuality.EXCELLENT
        if (lastExternalBeatTimeMs > 0L) {
            val rr = (timestampMs - lastExternalBeatTimeMs).toDouble()
            recordRrInterval(rr)
        }
        lastExternalBeatTimeMs = timestampMs
        beatTick++

        // Push a synthetic pulse waveform spike so hardware beat sensor renders a live wave
        pushWaveformPulseSpike(timestampMs)
        return snapshot()
    }

    /**
     * Feed direct BPM value from Sensor.TYPE_HEART_RATE when raw optical / beat events are unavailable.
     */
    @Synchronized
    fun addDirectBpm(timestampMs: Long, bpm: Int, contactDetected: Boolean): ProcessorSnapshot {
        if (!contactDetected || bpm <= 0) {
            lastSignalQuality = SignalQuality.NO_FINGER
            return snapshot()
        }

        if (bpm in 35..220) {
            bpmHistory.add(bpm)
        }
        if (lastSignalQuality == SignalQuality.NO_FINGER) {
            lastSignalQuality = SignalQuality.GOOD
        }

        // Only synthesize RR / waveform if no raw PPG or TYPE_HEART_BEAT stream is driving peaks
        if (!hasTrueBeatSource && bpm in 35..220) {
            val expectedRr = 60_000.0 / bpm
            if (lastExternalBeatTimeMs == 0L || (timestampMs - lastExternalBeatTimeMs) >= expectedRr * 0.92) {
                if (lastExternalBeatTimeMs > 0L) {
                    val rr = (timestampMs - lastExternalBeatTimeMs).toDouble()
                    if (rr in minRrMs..maxRrMs) {
                        validRrIntervals.add(rr)
                    }
                }
                lastExternalBeatTimeMs = timestampMs
                beatTick++
                pushWaveformPulseSpike(timestampMs)
            }
        }
        return snapshot()
    }

    private fun pushWaveformPulseSpike(timestampMs: Long) {
        val shape = doubleArrayOf(0.0, 0.35, 1.0, 0.45, -0.2, 0.15, 0.0)
        var t = timestampMs - 90L
        for (v in shape) {
            filteredSamples.addLast(FilteredSample(t, v))
            t += 18L
        }
        while (filteredSamples.isNotEmpty() && timestampMs - filteredSamples.first().timestampMs > maxRawWindowMs) {
            filteredSamples.removeFirst()
        }
    }

    private fun updateSignalQualityAndDetectPeak() {
        if (filteredSamples.size < 15) {
            lastSignalQuality = SignalQuality.WEAK
            return
        }

        val recent = filteredSamples.toList().takeLast(60)
        val mean = recent.map { it.value }.average()
        val variance = recent.map { (it.value - mean) * (it.value - mean) }.average()
        val std = sqrt(variance)
        val minVal = recent.minOf { it.value }
        val maxVal = recent.maxOf { it.value }
        val range = maxVal - minVal

        // Assess signal quality from AC SNR / stability
        lastSignalQuality = when {
            range < 0.02 -> SignalQuality.WEAK
            validRrIntervals.size >= 4 && std > 0.05 -> SignalQuality.EXCELLENT
            else -> SignalQuality.GOOD
        }

        // Check local maximum at index (size - 2) against neighbors
        val n = filteredSamples.size
        if (n < 5) return
        val prev = filteredSamples.elementAt(n - 3)
        val curr = filteredSamples.elementAt(n - 2)
        val next = filteredSamples.elementAt(n - 1)

        val threshold = maxOf(std * 0.45, range * 0.15, 0.03)
        val isLocalPeak = curr.value > prev.value &&
            curr.value >= next.value &&
            curr.value > mean + threshold

        if (isLocalPeak) {
            val sinceLast = curr.timestampMs - lastPeakTimeMs
            if (lastPeakTimeMs == 0L || sinceLast >= minRrMs) {
                if (lastPeakTimeMs > 0L) {
                    recordRrInterval(sinceLast.toDouble())
                }
                lastPeakTimeMs = curr.timestampMs
                beatTick++
            }
        }
    }

    private fun recordRrInterval(rrMs: Double) {
        if (rrMs !in minRrMs..maxRrMs) return

        // Outlier rejection once we have a baseline median of at least 4 intervals
        if (validRrIntervals.size >= 4) {
            val baseline = median(validRrIntervals.takeLast(8))
            if (rrMs < baseline * 0.70 || rrMs > baseline * 1.35) {
                return
            }
        }

        validRrIntervals.add(rrMs)
        val instantBpm = (60_000.0 / rrMs).roundToInt().coerceIn(35, 220)
        bpmHistory.add(instantBpm)
    }

    fun snapshot(): ProcessorSnapshot {
        val currentBpm = computeCurrentBpm()
        val avgBpm = if (bpmHistory.isNotEmpty()) bpmHistory.average().roundToInt() else 0
        val minBpm = bpmHistory.minOrNull() ?: 0
        val maxBpm = bpmHistory.maxOrNull() ?: 0
        val waveform = buildNormalizedWaveform()
        val hrv = computeHrvMetrics()

        return ProcessorSnapshot(
            currentBpm = currentBpm,
            avgBpm = avgBpm,
            minBpm = minBpm,
            maxBpm = maxBpm,
            signalQuality = lastSignalQuality,
            waveform = waveform,
            hrv = hrv,
            beatTick = beatTick
        )
    }

    private fun computeCurrentBpm(): Int {
        if (validRrIntervals.size >= 2) {
            val recentRr = median(validRrIntervals.takeLast(6))
            return (60_000.0 / recentRr).roundToInt().coerceIn(35, 220)
        }
        return bpmHistory.lastOrNull() ?: 0
    }

    private fun computeHrvMetrics(): HrvMetrics {
        if (validRrIntervals.size < 4) {
            return HrvMetrics(
                rrCount = validRrIntervals.size,
                isEstimated = !hasTrueBeatSource
            )
        }

        val rrs = validRrIntervals
        val meanRr = rrs.average()
        val sdnn = sqrt(rrs.map { (it - meanRr) * (it - meanRr) }.average())

        var sqDiffSum = 0.0
        var nn50Count = 0
        val diffsCount = rrs.size - 1
        for (i in 0 until diffsCount) {
            val diff = kotlin.math.abs(rrs[i + 1] - rrs[i])
            sqDiffSum += diff * diff
            if (diff > 50.0) {
                nn50Count++
            }
        }

        val rmssd = sqrt(sqDiffSum / diffsCount)
        val pnn50 = (nn50Count.toDouble() / diffsCount) * 100.0

        // Transparent logarithmic mapping of RMSSD -> Stress Index (0..100)
        // Resting adult RMSSD ~10ms (high stress) to ~110ms (low stress)
        val clamped = rmssd.coerceIn(10.0, 110.0)
        val norm = (ln(clamped) - ln(10.0)) / (ln(110.0) - ln(10.0))
        val stressScore = ((1.0 - norm) * 85.0 + 10.0).roundToInt().coerceIn(5, 95)
        val stressLabel = when {
            stressScore < 35 -> "Düşük Stres"
            stressScore <= 60 -> "Dengeli"
            else -> "Yüksek Stres"
        }

        return HrvMetrics(
            rmssdMs = rmssd,
            sdnnMs = sdnn,
            pnn50 = pnn50,
            stressScore = stressScore,
            stressLabel = stressLabel,
            rrCount = rrs.size,
            isEstimated = !hasTrueBeatSource
        )
    }

    private fun buildNormalizedWaveform(): List<Float> {
        if (filteredSamples.isEmpty()) return emptyList()
        val tail = filteredSamples.toList().takeLast(waveformSize)
        val minV = tail.minOf { it.value }
        val maxV = tail.maxOf { it.value }
        val span = maxV - minV
        if (span < 1e-6) {
            return List(tail.size) { 0.5f }
        }
        return tail.map { ((it.value - minV) / span).toFloat().coerceIn(0f, 1f) }
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }
}
