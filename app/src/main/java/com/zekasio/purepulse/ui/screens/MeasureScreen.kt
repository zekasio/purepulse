package com.zekasio.purepulse.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zekasio.purepulse.model.MeasurementSource
import com.zekasio.purepulse.model.PulseUiState
import com.zekasio.purepulse.model.SignalQuality
import com.zekasio.purepulse.model.SourceMode
import com.zekasio.purepulse.ui.components.WaveformCanvas
import com.zekasio.purepulse.ui.theme.BorderSubtle
import com.zekasio.purepulse.ui.theme.CalmBlue
import com.zekasio.purepulse.ui.theme.HrvTeal
import com.zekasio.purepulse.ui.theme.PulseCrimson
import com.zekasio.purepulse.ui.theme.SurfaceCard
import com.zekasio.purepulse.ui.theme.SurfaceElevated
import com.zekasio.purepulse.ui.theme.TextPrimary
import com.zekasio.purepulse.ui.theme.TextSecondary
import com.zekasio.purepulse.ui.theme.WarnAmber
import java.util.Locale

@Composable
fun MeasureScreen(
    state: PulseUiState,
    onSelectMode: (SourceMode) -> Unit,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val heartScale = remember { Animatable(1f) }
    LaunchedEffect(state.beatTick) {
        if (state.beatTick > 0L && state.isMeasuring) {
            heartScale.snapTo(1.20f)
            heartScale.animateTo(1f, animationSpec = tween(durationMillis = 280))
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Source mode selector chips
        SourceSelectorRow(
            selectedMode = state.sourceMode,
            hasHardwareSensor = state.hasHardwareSensor,
            enabled = !state.isMeasuring,
            onSelectMode = onSelectMode
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Active engine status pill
        ActiveSourcePill(
            activeSource = state.activeSource,
            quality = state.signalQuality,
            isMeasuring = state.isMeasuring
        )

        Spacer(modifier = Modifier.height(18.dp))

        // Central BPM ring
        Box(
            modifier = Modifier
                .size(186.dp)
                .clip(CircleShape)
                .background(SurfaceCard)
                .border(
                    width = 3.dp,
                    color = if (state.isMeasuring && state.currentBpm > 0) PulseCrimson else BorderSubtle,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = if (state.isMeasuring) PulseCrimson else TextSecondary,
                    modifier = Modifier
                        .size(28.dp)
                        .scale(heartScale.value)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (state.currentBpm > 0) "${state.currentBpm}" else "--",
                    color = TextPrimary,
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "BPM",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = state.statusMessage,
            color = TextSecondary,
            fontSize = 13.sp
        )

        if (state.isMeasuring) {
            Spacer(modifier = Modifier.height(12.dp))
            val progress = (state.elapsedSec.toFloat() / state.targetDurationSec.toFloat()).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = PulseCrimson,
                    trackColor = SurfaceElevated
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "${state.elapsedSec}s / ${state.targetDurationSec}s",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Live PPG / pulse waveform
        WaveformCanvas(
            samples = state.waveform,
            isActive = state.isMeasuring
        )

        Spacer(modifier = Modifier.height(14.dp))

        // HRV & BPM metrics grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricCard(
                title = "HRV (RMSSD)",
                value = if (state.hrv.rmssdMs > 0.0) {
                    "${"%.1f".format(Locale.US, state.hrv.rmssdMs)} ms"
                } else {
                    "--"
                },
                subtitle = if (state.hrv.isEstimated && state.hrv.rmssdMs > 0.0) {
                    "Tahmini (${state.hrv.rrCount} atım)"
                } else {
                    "${state.hrv.rrCount} RR aralığı"
                },
                accent = HrvTeal,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                title = "Stres Tahmini",
                value = if (state.hrv.stressScore > 0) "${state.hrv.stressScore}/100" else "--",
                subtitle = state.hrv.stressLabel,
                accent = when {
                    state.hrv.stressScore == 0 -> TextSecondary
                    state.hrv.stressScore < 35 -> HrvTeal
                    state.hrv.stressScore <= 60 -> CalmBlue
                    else -> WarnAmber
                },
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricCard(
                title = "SDNN / pNN50",
                value = if (state.hrv.sdnnMs > 0.0) {
                    "${"%.1f".format(Locale.US, state.hrv.sdnnMs)} ms"
                } else {
                    "--"
                },
                subtitle = if (state.hrv.rrCount >= 4) {
                    "pNN50: ${"%.0f".format(Locale.US, state.hrv.pnn50)}%"
                } else {
                    "Min 4 atım gerekli"
                },
                accent = CalmBlue,
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                title = "Min / Ort / Maks",
                value = if (state.avgBpm > 0) "${state.avgBpm} BPM" else "--",
                subtitle = if (state.minBpm > 0) "${state.minBpm} - ${state.maxBpm} BPM" else "Aralık bekleniyor",
                accent = PulseCrimson,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Start / Stop button
        Button(
            onClick = { if (state.isMeasuring) onStopClick() else onStartClick() },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isMeasuring) SurfaceElevated else PulseCrimson,
                contentColor = Color.White
            )
        ) {
            Icon(
                imageVector = if (state.isMeasuring) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                contentDescription = null
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (state.isMeasuring) "Ölçümü Durdur" else "Ölçümü Başlat",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Tıbbi cihaz değildir; HRV ve stres değerleri bilgilendirme amaçlıdır.",
            color = TextSecondary.copy(alpha = 0.7f),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun SourceSelectorRow(
    selectedMode: SourceMode,
    hasHardwareSensor: Boolean,
    enabled: Boolean,
    onSelectMode: (SourceMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SourceMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val label = when (mode) {
                SourceMode.AUTO -> "Otomatik"
                SourceMode.SENSOR_ONLY -> if (hasHardwareSensor) "Sensör" else "Sensör (Yok)"
                SourceMode.CAMERA_ONLY -> "Kamera + Flaş"
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) SurfaceElevated else Color.Transparent)
                    .clickable(enabled = enabled) { onSelectMode(mode) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = if (selected) TextPrimary else TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun ActiveSourcePill(
    activeSource: MeasurementSource,
    quality: SignalQuality,
    isMeasuring: Boolean
) {
    val qualityColor = when (quality) {
        SignalQuality.NO_FINGER -> TextSecondary
        SignalQuality.WEAK -> WarnAmber
        SignalQuality.GOOD -> CalmBlue
        SignalQuality.EXCELLENT -> HrvTeal
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(SurfaceCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (activeSource == MeasurementSource.HARDWARE_SENSOR) {
                Icons.Rounded.Sensors
            } else {
                Icons.Rounded.CameraAlt
            },
            contentDescription = null,
            tint = PulseCrimson,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = activeSource.label,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        if (isMeasuring) {
            Text(
                text = "  •  ${quality.label}",
                color = qualityColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun MetricCard(
    title: String,
    value: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Text(
            text = title,
            color = TextSecondary,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            color = accent,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            color = TextSecondary,
            fontSize = 11.sp
        )
    }
}
