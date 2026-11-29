package com.example.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.model.MainTab
import com.example.ui.screens.AnalyzerScreen
import com.example.ui.screens.RadarScreen
import com.example.ui.screens.SourcesScreen
import com.example.ui.theme.SignalRadarTheme

private val REQUIRED_RADIO_PERMISSIONS: Array<String> = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.READ_PHONE_STATE)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
}.toTypedArray()

@Composable
fun SignalRadarApp(
    viewModel: SignalRadarViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var promptedOnce by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.setForegroundActive(true)
                Lifecycle.Event.ON_PAUSE -> viewModel.setForegroundActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setForegroundActive(false)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionsResult()
    }

    LaunchedEffect(state.permissionStatus.allGranted) {
        if (!state.permissionStatus.allGranted && !promptedOnce) {
            promptedOnce = true
            permissionLauncher.launch(REQUIRED_RADIO_PERMISSIONS)
        }
    }

    BackHandler(enabled = state.selectedTab != MainTab.RADAR) {
        viewModel.selectTab(MainTab.RADAR)
    }

    SignalRadarTheme(darkTheme = state.darkTheme) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            val useNavigationRail = maxWidth >= 680.dp

            if (useNavigationRail) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(modifier = Modifier.weight(1f))
                        MainTab.entries.forEach { tab ->
                            val selected = state.selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tabLabel(tab),
                                    )
                                },
                                label = { Text(tabLabel(tab)) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        ActiveTabContent(
                            state = state,
                            viewModel = viewModel,
                            onRequestPermissions = {
                                permissionLauncher.launch(REQUIRED_RADIO_PERMISSIONS)
                            },
                            onOpenAppSettings = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                )
                                context.startActivity(intent)
                            },
                            onOpenWifiSettings = {
                                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                            },
                            onOpenBluetoothSettings = {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            },
                        )
                    }
                }
            } else {
                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            MainTab.entries.forEach { tab ->
                                val selected = state.selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = {
                                        Icon(
                                            imageVector = tabIcon(tab, selected),
                                            contentDescription = tabLabel(tab),
                                        )
                                    },
                                    label = { Text(tabLabel(tab)) },
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
                                )
                            }
                        }
                    },
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        ActiveTabContent(
                            state = state,
                            viewModel = viewModel,
                            onRequestPermissions = {
                                permissionLauncher.launch(REQUIRED_RADIO_PERMISSIONS)
                            },
                            onOpenAppSettings = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                )
                                context.startActivity(intent)
                            },
                            onOpenWifiSettings = {
                                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                            },
                            onOpenBluetoothSettings = {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveTabContent(
    state: SignalRadarUiState,
    viewModel: SignalRadarViewModel,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    when (state.selectedTab) {
        MainTab.RADAR -> RadarScreen(
            state = state,
            onSelectSource = viewModel::lockSource,
            onSelectFilter = viewModel::setRadioFilter,
            onToggleOrientationMode = viewModel::toggleOrientationMode,
            onToggleSweepAnimation = viewModel::toggleSweepAnimation,
            onToggleSoundEffects = viewModel::toggleSoundEffects,
            onResetSweepCalibration = viewModel::resetSweepCalibration,
            onManualScan = viewModel::triggerManualScan,
            onToggleTheme = viewModel::toggleTheme,
            onSweepPulse = viewModel::onRadarSweepPulse,
            onZoomInteraction = viewModel::onZoomInteraction,
            onRequestPermissions = onRequestPermissions,
            onOpenAppSettings = onOpenAppSettings,
            onOpenWifiSettings = onOpenWifiSettings,
            onOpenBluetoothSettings = onOpenBluetoothSettings,
        )
        MainTab.ANALYZER -> AnalyzerScreen(
            state = state,
            onSelectAnalyzerBand = viewModel::setAnalyzerBand,
        )
        MainTab.SOURCES -> SourcesScreen(
            state = state,
            onSearchQueryChange = viewModel::setSearchQuery,
            onSelectSortMode = viewModel::setSortMode,
            onSelectFilter = viewModel::setRadioFilter,
            onLocateSource = viewModel::locateSourceOnRadar,
            onPinSpot = viewModel::pinSpotCheckpoint,
            onDeleteSpot = viewModel::deleteSpotCheckpoint,
        )
    }
}

@Composable
private fun tabLabel(tab: MainTab): String = when (tab) {
    MainTab.RADAR -> stringResource(R.string.nav_radar)
    MainTab.ANALYZER -> stringResource(R.string.nav_analyzer)
    MainTab.SOURCES -> stringResource(R.string.nav_sources)
}

private fun tabIcon(tab: MainTab, selected: Boolean) = when (tab) {
    MainTab.RADAR -> if (selected) Icons.Rounded.Radar else Icons.Outlined.Radar
    MainTab.ANALYZER -> if (selected) Icons.Rounded.Analytics else Icons.Outlined.Analytics
    MainTab.SOURCES -> if (selected) Icons.Rounded.ListAlt else Icons.Outlined.ListAlt
}
