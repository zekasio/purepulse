package com.zekasio.purepulse.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zekasio.purepulse.model.PulseUiState
import com.zekasio.purepulse.ui.theme.BorderSubtle
import com.zekasio.purepulse.ui.theme.CalmBlue
import com.zekasio.purepulse.ui.theme.HrvTeal
import com.zekasio.purepulse.ui.theme.PulseCrimson
import com.zekasio.purepulse.ui.theme.SurfaceCard
import com.zekasio.purepulse.ui.theme.SurfaceElevated
import com.zekasio.purepulse.ui.theme.TextPrimary
import com.zekasio.purepulse.ui.theme.TextSecondary
import com.zekasio.purepulse.ui.theme.WarnAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SensorDiagSheet(
    state: PulseUiState,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onGrantRoot: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Sensör ve Root Tanı",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Yenile",
                        tint = CalmBlue
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Permission badges
            PermissionRow(
                name = "BODY_SENSORS (Nabız Sensörü)",
                granted = state.hasBodySensorsPermission
            )
            Spacer(modifier = Modifier.height(6.dp))
            PermissionRow(
                name = "CAMERA (Kamera + Flaş PPG)",
                granted = state.hasCameraPermission
            )

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Algılanan Nabız / HRM Sensörleri (${state.detectedSensors.size})",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))

            if (state.detectedSensors.isEmpty()) {
                Text(
                    text = "Donanımsal nabız sensörü bulunamadı. Kamera + Flaş PPG otomatik kullanılacak.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SurfaceElevated)
                        .padding(12.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.detectedSensors.forEach { sensor ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(SurfaceElevated)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "${sensor.name} (Tip: ${sensor.type})",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "${sensor.vendor} • ${sensor.stringType.ifBlank { "oem.hrm" }}",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = onGrantRoot,
                enabled = !state.isRootBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCrimson,
                    contentColor = Color.White
                )
            ) {
                if (state.isRootBusy) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null)
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Root (su) ile Sensör İzni Ver",
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (state.rootCommandMessage != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = state.rootCommandMessage,
                    color = HrvTeal,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun PermissionRow(name: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceElevated)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = name, color = TextPrimary, fontSize = 12.sp)
        Text(
            text = if (granted) "Verildi" else "Yok",
            color = if (granted) HrvTeal else WarnAmber,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
