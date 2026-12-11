package com.zekasio.purepulse

import com.zekasio.purepulse.dsp.PulseSignalProcessor
import com.zekasio.purepulse.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PulseSignalProcessorTest {

    @Test
    fun syntheticOpticalSignalDetects60BpmAndHrv() {
        val processor = PulseSignalProcessor()
        // 30 fps synthetic inverted PPG at 1.0 Hz (60 BPM) for 10 seconds
        val fps = 30
        val totalFrames = 10 * fps
        var snap = processor.snapshot()

        for (i in 0 until totalFrames) {
            val tMs = i * (1000L / fps)
            val phase = 2.0 * PI * (tMs / 1000.0) * 1.0
            // Blood absorbs light -> minimum reflection at systole
            val intensity = 190.0 - 8.0 * sin(phase)
            snap = processor.addOpticalSample(
                timestampMs = tMs,
                intensity = intensity,
                fingerPresent = true,
                invertForAbsorption = true
            )
        }

        assertTrue("Expected BPM near 60, got ${snap.currentBpm}", snap.currentBpm in 55..65)
        assertTrue("Expected >= 5 RR intervals, got ${snap.hrv.rrCount}", snap.hrv.rrCount >= 5)
        assertTrue("Expected waveform samples", snap.waveform.isNotEmpty())
    }

    @Test
    fun beatTimestampsComputeExactRmssdAndSdnn() {
        val processor = PulseSignalProcessor()
        // Alternating RR intervals: 800ms, 860ms, 800ms, 860ms, 800ms -> diff = 60ms consistently
        val intervals = listOf(800L, 860L, 800L, 860L, 800L, 860L)
        var t = 10_000L
        processor.addBeatTimestamp(t)
        for (rr in intervals) {
            t += rr
            processor.addBeatTimestamp(t)
        }

        val snap = processor.snapshot()
        assertEquals(false, snap.hrv.isEstimated)
        assertEquals(6, snap.hrv.rrCount)
        assertEquals(60.0, snap.hrv.rmssdMs, 1.0)
        assertEquals(30.0, snap.hrv.sdnnMs, 1.0)
        assertEquals(100.0, snap.hrv.pnn50, 0.1)
        assertTrue("Expected BPM around 72, got ${snap.currentBpm}", snap.currentBpm in 70..75)
    }

    @Test
    fun noFingerMarksSignalNoFinger() {
        val processor = PulseSignalProcessor()
        val snap = processor.addOpticalSample(
            timestampMs = 1000L,
            intensity = 40.0,
            fingerPresent = false
        )
        assertEquals(SignalQuality.NO_FINGER, snap.signalQuality)
        assertEquals(0, snap.currentBpm)
    }
}
