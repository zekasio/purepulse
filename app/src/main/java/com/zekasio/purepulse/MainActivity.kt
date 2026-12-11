package com.zekasio.purepulse

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zekasio.purepulse.ui.PurePulseViewModel
import com.zekasio.purepulse.ui.screens.HistoryScreen
import com.zekasio.purepulse.ui.screens.MeasureScreen
import com.zekasio.purepulse.ui.screens.SensorDiagSheet
import com.zekasio.purepulse.ui.theme.BgObsidian
import com.zekasio.purepulse.ui.theme.PulseCrimson
import com.zekasio.purepulse.ui.theme.PurePulseTheme
import com.zekasio.purepulse.ui.theme.SurfaceCard
import com.zekasio.purepulse.ui.theme.TextPrimary
import com.zekasio.purepulse.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PurePulseTheme {
                PurePulseApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurePulseApp(vm: PurePulseViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var showDiagSheet by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.refreshCapabilities()
        if (granted) {
            vm.startMeasurement(lifecycleOwner)
        }
    }

    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "PurePulse",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    IconButton(onClick = {
                        vm.refreshCapabilities()
                        showDiagSheet = true
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Sensör ve Root Tanı",
                            tint = TextSecondary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BgObsidian
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Favorite, contentDescription = null) },
                    label = { Text("Ölçüm") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PulseCrimson,
                        selectedTextColor = TextPrimary,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = BgObsidian
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                    label = { Text("Geçmiş") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PulseCrimson,
                        selectedTextColor = TextPrimary,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = BgObsidian
                    )
                )
            }
        }
    ) { innerPadding ->
        if (selectedTab == 0) {
            MeasureScreen(
                state = state,
                onSelectMode = { vm.setSourceMode(it) },
                onStartClick = {
                    val needed = vm.requiredPermissionForActiveSource()
                    if (needed != null) {
                        permissionLauncher.launch(needed)
                    } else {
                        vm.startMeasurement(lifecycleOwner)
                    }
                },
                onStopClick = { vm.stopMeasurement(saveIfValid = true) },
                modifier = Modifier.padding(innerPadding)
            )
        } else {
            HistoryScreen(
                records = state.history,
                onDeleteRecord = { vm.deleteRecord(it) },
                onClearAll = { vm.clearHistory() },
                onExportCsv = {
                    val intent = vm.createShareCsvIntent()
                    context.startActivity(
                        android.content.Intent.createChooser(intent, "CSV Paylaş")
                    )
                },
                modifier = Modifier.padding(innerPadding)
            )
        }
    }

    if (showDiagSheet) {
        SensorDiagSheet(
            state = state,
            onDismiss = {
                vm.clearRootMessage()
                showDiagSheet = false
            },
            onRefresh = { vm.refreshCapabilities() },
            onGrantRoot = { vm.grantPermissionsViaRoot() }
        )
    }
}
