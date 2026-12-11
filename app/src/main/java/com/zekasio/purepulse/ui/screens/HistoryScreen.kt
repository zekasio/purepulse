package com.zekasio.purepulse.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zekasio.purepulse.model.MeasurementRecord
import com.zekasio.purepulse.ui.theme.BorderSubtle
import com.zekasio.purepulse.ui.theme.CalmBlue
import com.zekasio.purepulse.ui.theme.HrvTeal
import com.zekasio.purepulse.ui.theme.PulseCrimson
import com.zekasio.purepulse.ui.theme.SurfaceCard
import com.zekasio.purepulse.ui.theme.SurfaceElevated
import com.zekasio.purepulse.ui.theme.TextPrimary
import com.zekasio.purepulse.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    records: List<MeasurementRecord>,
    onDeleteRecord: (Long) -> Unit,
    onClearAll: () -> Unit,
    onExportCsv: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (records.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Henüz kayıtlı ölçüm yok",
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "En az 6 saniyelik ölçümler otomatik kaydedilir.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            }
        }
        return
    }

    val avgBpm = records.map { it.bpm }.average().toInt()
    val validHrv = records.filter { it.rmssdMs > 0.0 }
    val avgRmssd = if (validHrv.isNotEmpty()) validHrv.map { it.rmssdMs }.average() else 0.0

    Column(modifier = modifier.fillMaxSize()) {
        // Summary header + actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                SummaryStat(label = "Kayıt", value = "${records.size}")
                SummaryStat(label = "Ort. Nabız", value = "$avgBpm BPM")
                SummaryStat(
                    label = "Ort. RMSSD",
                    value = if (avgRmssd > 0.0) "${"%.1f".format(Locale.US, avgRmssd)} ms" else "--"
                )
            }
            Row {
                IconButton(onClick = onExportCsv) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "CSV Paylaş",
                        tint = CalmBlue
                    )
                }
                TextButton(onClick = onClearAll) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Temizle", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(records, key = { it.id }) { item ->
                HistoryCard(item = item, onDelete = { onDeleteRecord(item.id) })
            }
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String) {
    Column {
        Text(text = label, color = TextSecondary, fontSize = 11.sp)
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun HistoryCard(
    item: MeasurementRecord,
    onDelete: () -> Unit
) {
    val dateStr = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
        .format(Date(item.timestampMs))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${item.bpm} BPM",
                    color = PulseCrimson,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = item.source.label,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceElevated)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            val hrvText = if (item.rmssdMs > 0.0) {
                "RMSSD: ${"%.1f".format(Locale.US, item.rmssdMs)} ms • ${item.stressLabel} (${item.stressScore}/100)"
            } else {
                "HRV: Yetersiz atım (${item.rrCount} RR)"
            }
            Text(text = hrvText, color = HrvTeal, fontSize = 12.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$dateStr  •  ${item.durationSec} sn  •  ${item.minBpm}-${item.maxBpm} BPM",
                color = TextSecondary,
                fontSize = 11.sp
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.Delete,
                contentDescription = "Sil",
                tint = TextSecondary
            )
        }
    }
}
