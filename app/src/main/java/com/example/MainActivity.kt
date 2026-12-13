package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.service.AudioMonitorService
import com.example.ui.dashboard.CarDashboardScreen
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.settings.SettingsAndToolsScreen
import com.example.ui.theme.AAVisualizerTheme
import com.example.ui.visualizer.VisualizerScreen
import com.example.viewmodel.MainViewModel

const val ROUTE_VISUALIZER = "visualizer"
const val ROUTE_LYRICS = "lyrics"
const val ROUTE_CAR_DASHBOARD = "car_dashboard"
const val ROUTE_SETTINGS = "settings"

private data class NavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val APP_TABS = listOf(
    NavTab(ROUTE_CAR_DASHBOARD, "Viz", Icons.Default.Equalizer),
    NavTab(ROUTE_VISUALIZER, "Styles", Icons.Default.GraphicEq),
    NavTab(ROUTE_LYRICS, "Lyrics", Icons.Default.Lyrics),
    NavTab(ROUTE_SETTINGS, "Engine", Icons.Default.Tune)
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        startMonitorService()

        val initialTab = intent?.getStringExtra(EXTRA_START_TAB) ?: ROUTE_CAR_DASHBOARD

        setContent {
            val config by viewModel.visualizerConfig.collectAsStateWithLifecycle()
            AAVisualizerTheme(
                themeStyle = config.themeStyle,
                accentHex = config.customAccentHex
            ) {
                AAVisualizerRoot(
                    viewModel = viewModel,
                    startRoute = initialTab,
                    resumeTick = resumeTick
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatus()
        viewModel.reattachActiveAudioSource()
        resumeTick++
    }

    private fun startMonitorService() {
        val intent = Intent(this, AudioMonitorService::class.java).apply {
            action = AudioMonitorService.ACTION_START
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    companion object {
        const val EXTRA_START_TAB = "start_tab"
    }
}

@Composable
fun AAVisualizerRoot(
    viewModel: MainViewModel,
    startRoute: String = ROUTE_CAR_DASHBOARD,
    resumeTick: Int = 0
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: startRoute

    val config by viewModel.visualizerConfig.collectAsStateWithLifecycle()
    val playback by viewModel.currentPlayback.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val albumBitmap by viewModel.albumBitmap.collectAsStateWithLifecycle()
    val albumColors by viewModel.albumAccentColors.collectAsStateWithLifecycle()
    val activeSource by viewModel.activeInputSource.collectAsStateWithLifecycle()
    val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
    val currentDevice by viewModel.currentDevice.collectAsStateWithLifecycle()
    val autoLyricsEnabled by viewModel.autoLyricsEnabled.collectAsStateWithLifecycle()
    val notificationAccessGranted by viewModel.notificationAccessGranted.collectAsStateWithLifecycle()
    val firstRunPermissionsPrompted by viewModel.firstRunPermissionsPrompted.collectAsStateWithLifecycle()
    val mediaVolumePercent by viewModel.mediaVolumePercent.collectAsStateWithLifecycle()
    val isFullscreen by viewModel.isFullscreen.collectAsStateWithLifecycle()
    val isVizFullscreen by viewModel.isVizFullscreen.collectAsStateWithLifecycle()
    val isLyricsFullscreen by viewModel.isLyricsFullscreen.collectAsStateWithLifecycle()

    var permCheckNonce by androidx.compose.runtime.remember { mutableIntStateOf(0) }
    val checkTrigger = resumeTick + permCheckNonce
    val recordAudioGranted = androidx.compose.runtime.remember(checkTrigger) {
        hasPermission(context, Manifest.permission.RECORD_AUDIO)
    }
    val postNotificationsGranted = androidx.compose.runtime.remember(checkTrigger) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
    }
    val bluetoothConnectGranted = androidx.compose.runtime.remember(checkTrigger) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
    }

    val openNotificationListenerSettings = {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        Unit
    }

    val runtimePermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = {
            permCheckNonce++
            viewModel.refreshSystemStatus()
            viewModel.reattachActiveAudioSource()
            if (!notificationAccessGranted) {
                openNotificationListenerSettings()
            } else {
                viewModel.markFirstRunPermissionsPrompted()
            }
        }
    )

    val missingRuntimePermissions = buildList {
        if (!recordAudioGranted) add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !postNotificationsGranted) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !bluetoothConnectGranted) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    val allPermissionsGranted = recordAudioGranted &&
        postNotificationsGranted &&
        bluetoothConnectGranted &&
        notificationAccessGranted

    LaunchedEffect(firstRunPermissionsPrompted, allPermissionsGranted) {
        if (firstRunPermissionsPrompted == false && allPermissionsGranted) {
            viewModel.markFirstRunPermissionsPrompted()
        }
    }

    if (firstRunPermissionsPrompted == false && !allPermissionsGranted) {
        FirstRunPermissionsDialog(
            recordAudioGranted = recordAudioGranted,
            postNotificationsGranted = postNotificationsGranted,
            bluetoothConnectGranted = bluetoothConnectGranted,
            notificationAccessGranted = notificationAccessGranted,
            onAllowAll = {
                if (missingRuntimePermissions.isNotEmpty()) {
                    runtimePermissionsLauncher.launch(missingRuntimePermissions.toTypedArray())
                } else if (!notificationAccessGranted) {
                    openNotificationListenerSettings()
                } else {
                    viewModel.markFirstRunPermissionsPrompted()
                }
            },
            onOpenMediaAccess = openNotificationListenerSettings,
            onDismiss = { viewModel.markFirstRunPermissionsPrompted() }
        )
    }

    val frame by viewModel.analysisFrame.collectAsStateWithLifecycle()

    val hideChrome = (isFullscreen && currentRoute == ROUTE_VISUALIZER) ||
        (isVizFullscreen && currentRoute == ROUTE_CAR_DASHBOARD) ||
        (isLyricsFullscreen && currentRoute == ROUTE_LYRICS)

    fun navigateTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = if (hideChrome) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail && !hideChrome) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        APP_TABS.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !hideChrome) {
                    NavigationRail {
                        APP_TABS.forEach { tab ->
                            NavigationRailItem(
                                selected = currentRoute == tab.route,
                                onClick = { navigateTab(tab.route) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = startRoute,
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    composable(ROUTE_CAR_DASHBOARD) {
                        CarDashboardScreen(
                            frame = frame,
                            config = config,
                            playback = playback,
                            currentDevice = currentDevice,
                            activeSource = activeSource,
                            mediaVolumePercent = mediaVolumePercent,
                            lyricsState = lyricsState,
                            albumBitmap = albumBitmap,
                            albumColors = albumColors,
                            isFullscreen = isVizFullscreen,
                            onSetFullscreen = viewModel::setVizFullscreen,
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onNextTrack = viewModel::nextTrack,
                            onPrevTrack = viewModel::prevTrack,
                            onSeekTo = viewModel::seekTo,
                            onCycleVisualizer = viewModel::cycleVisualizer,
                            onCycleColorScheme = viewModel::cycleColorScheme,
                            onToggleFavorite = viewModel::toggleFavoriteStyle,
                            onSetFavoritesOnly = viewModel::setFavoritesOnlyMode,
                            onAdjustVolume = viewModel::adjustMediaVolume,
                            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
                            onUpdateConfig = viewModel::updateVisualizerConfig,
                            onNavigateVisualizerStyles = { navigateTab(ROUTE_VISUALIZER) },
                            onNavigateLyrics = { navigateTab(ROUTE_LYRICS) },
                            onNavigateSettings = { navigateTab(ROUTE_SETTINGS) },
                            onCycleLyricFontSize = { viewModel.cycleLyricFontSize() },
                            onCycleLyricTransitionEffect = { viewModel.cycleLyricTransitionEffect() },
                            onSetBigVisualizerLyrics = viewModel::setBigVisualizerLyrics,
                            onCycleBigLyricAnimation = viewModel::cycleBigLyricAnimation,
                            onSetBigLyricPosition = viewModel::setBigLyricPosition,
                            onCycleModernAnimationStyle = viewModel::cycleModernLyricAnimationStyle,
                            onSetModernLyricPosition = viewModel::setModernLyricPosition
                        )
                    }
                    composable(ROUTE_VISUALIZER) {
                        VisualizerScreen(
                            frame = frame,
                            config = config,
                            playback = playback,
                            lyricsState = lyricsState,
                            albumBitmap = albumBitmap,
                            albumColors = albumColors,
                            activeSource = activeSource,
                            engineStatus = engineStatus,
                            isFullscreen = isFullscreen,
                            onToggleFullscreen = { viewModel.setFullscreen(!isFullscreen) },
                            onEnterFullscreen = { viewModel.setFullscreen(true) },
                            onTogglePlayPause = viewModel::togglePlayPause,
                            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
                            onSelectStyle = viewModel::selectVisualizerStyle,
                            onToggleFavorite = viewModel::toggleFavoriteStyle,
                            onSetFavoritesOnly = viewModel::setFavoritesOnlyMode,
                            onCycleVisualizer = viewModel::cycleVisualizer,
                            onCycleColorScheme = viewModel::cycleColorScheme,
                            onUpdateConfig = viewModel::updateVisualizerConfig,
                            onCycleLyricFontSize = { viewModel.cycleLyricFontSize() },
                            onCycleLyricTransitionEffect = viewModel::cycleLyricTransitionEffect,
                            onSetBigVisualizerLyrics = viewModel::setBigVisualizerLyrics,
                            onCycleBigLyricAnimation = viewModel::cycleBigLyricAnimation,
                            onSetBigLyricPosition = viewModel::setBigLyricPosition,
                            onCycleModernAnimationStyle = viewModel::cycleModernLyricAnimationStyle,
                            onSetModernLyricPosition = viewModel::setModernLyricPosition,
                            onSelectVideo = viewModel::selectVisualizerVideo,
                            onImportVideo = viewModel::importUserVisualizerVideo,
                            onDeleteVideo = viewModel::deleteUserVisualizerVideo
                        )
                    }
                    composable(ROUTE_LYRICS) {
                        LyricsScreen(
                            playback = playback,
                            lyricsState = lyricsState,
                            autoLyricsEnabled = autoLyricsEnabled,
                            lyricFontSize = config.lyricFontSize,
                            lyricFontFamily = config.lyricFontFamily,
                            lyricTransitionEffect = config.lyricTransitionEffect,
                            showBigVisualizerLyrics = config.showBigVisualizerLyrics,
                            bigLyricAnimation = config.bigLyricAnimation,
                            bigLyricColor = config.bigLyricColor,
                            bigLyricTransparencyPercent = config.bigLyricTransparencyPercent,
                            lyricVisualEffect = config.lyricVisualEffect,
                            classicWordMode = config.classicWordMode,
                            onSelectClassicWordMode = viewModel::setClassicLyricWordMode,
                            hasCustomBigLyricPosition = config.bigLyricOffsetX != 0f || config.bigLyricOffsetY != 0f,
                            onSetAutoLyrics = viewModel::setAutoLyrics,
                            onRefreshLyrics = viewModel::fetchLyrics,
                            onAdjustOffset = viewModel::adjustLyricsOffset,
                            onCycleFontSize = { viewModel.cycleLyricFontSize() },
                            onCycleTransitionEffect = { viewModel.cycleLyricTransitionEffect() },
                            onSelectFontSize = { size ->
                                viewModel.updateVisualizerConfig { it.copy(lyricFontSize = size) }
                            },
                            onSelectFontFamily = viewModel::setLyricFontFamily,
                            onSelectTransitionEffect = { eff ->
                                viewModel.updateVisualizerConfig { it.copy(lyricTransitionEffect = eff) }
                            },
                            onSetBigVisualizerLyrics = viewModel::setBigVisualizerLyrics,
                            onCycleBigLyricAnimation = { viewModel.cycleBigLyricAnimation() },
                            onSelectBigLyricAnimation = viewModel::setBigLyricAnimation,
                            onSelectBigLyricColor = viewModel::setBigLyricColor,
                            onSetBigLyricTransparencyPercent = viewModel::setBigLyricTransparencyPercent,
                            onSelectVisualEffect = viewModel::setLyricVisualEffect,
                            onCycleVisualEffect = { viewModel.cycleLyricVisualEffect() },
                            onResetBigLyricPosition = viewModel::resetBigLyricPosition,
                            lyricEngineStyle = config.lyricEngineStyle,
                            modernAnimationStyle = config.modernLyricAnimationStyle,
                            modernWordMode = config.modernLyricWordMode,
                            modernWordZoomEnabled = config.modernLyricWordZoomEnabled,
                            modernNeonStyle = config.modernLyricNeonStyle,
                            modernIntensity = config.modernLyricIntensity,
                            modernSpeed = config.modernLyricSpeed,
                            modernAnimationsEnabled = config.modernLyricAnimationsEnabled,
                            modernOffsetX = config.modernLyricOffsetX,
                            modernOffsetY = config.modernLyricOffsetY,
                            modernDragEnabled = config.modernLyricDragEnabled,
                            modernDoubleTapStyleEnabled = config.modernLyricDoubleTapStyleEnabled,
                            isFullscreen = isLyricsFullscreen,
                            onSetFullscreen = viewModel::setLyricsFullscreen,
                            frame = frame,
                            albumColors = albumColors,
                            onSelectEngineStyle = viewModel::setLyricEngineStyle,
                            onSelectModernAnimationStyle = viewModel::setModernLyricAnimationStyle,
                            onCycleModernAnimationStyle = { viewModel.cycleModernLyricAnimationStyle() },
                            onSelectModernWordMode = viewModel::setModernLyricWordMode,
                            onSetModernWordZoomEnabled = viewModel::setModernLyricWordZoomEnabled,
                            onSelectModernNeonStyle = viewModel::setModernLyricNeonStyle,
                            onSetModernIntensity = viewModel::setModernLyricIntensity,
                            onSetModernSpeed = viewModel::setModernLyricSpeed,
                            onSetModernAnimationsEnabled = viewModel::setModernLyricAnimationsEnabled,
                            onSetModernPosition = viewModel::setModernLyricPosition,
                            onResetModernPosition = viewModel::resetModernLyricPosition,
                            onSetModernDragEnabled = viewModel::setModernLyricDragEnabled,
                            onSetModernDoubleTapStyleEnabled = viewModel::setModernLyricDoubleTapStyleEnabled,
                            cinemaIntensity = config.cinemaIntensity,
                            cinemaSpeed = config.cinemaSpeed,
                            cinemaScale = config.cinemaScale,
                            cinemaSpacing = config.cinemaSpacing,
                            cinemaOpacity = config.cinemaOpacity,
                            cinemaMatchVideoMotion = config.cinemaMatchVideoMotion,
                            onSetCinemaIntensity = viewModel::setCinemaIntensity,
                            onSetCinemaSpeed = viewModel::setCinemaSpeed,
                            onSetCinemaScale = viewModel::setCinemaScale,
                            onSetCinemaSpacing = viewModel::setCinemaSpacing,
                            onSetCinemaOpacity = viewModel::setCinemaOpacity,
                            onSetCinemaMatchVideoMotion = viewModel::setCinemaMatchVideoMotion,
                            wordZoomLevel = config.wordZoomLevel,
                            wordGapScale = config.wordGapScale,
                            onSelectWordZoomLevel = viewModel::setWordZoomLevel,
                            onSetWordGapScale = viewModel::setWordGapScale,
                            onSeekTo = viewModel::seekTo,
                            config = config,
                            albumBitmap = albumBitmap
                        )
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsAndToolsScreen(
                            activeSource = activeSource,
                            engineStatus = engineStatus,
                            config = config,
                            frame = frame,
                            playback = playback,
                            lyricsState = lyricsState,
                            albumBitmap = albumBitmap,
                            albumColors = albumColors,
                            onSelectInputSource = viewModel::switchInputSource,
                            onPickLocalFile = viewModel::playLocalAudioUri,
                            onMediaProjectionResult = viewModel::startPlaybackCaptureWithProjection,
                            onSetTargetFps = viewModel::setTargetFps,
                            onUpdateConfig = viewModel::updateVisualizerConfig
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstRunPermissionsDialog(
    recordAudioGranted: Boolean,
    postNotificationsGranted: Boolean,
    bluetoothConnectGranted: Boolean,
    notificationAccessGranted: Boolean,
    onAllowAll: () -> Unit,
    onOpenMediaAccess: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("first_run_permissions_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = "Permissions setup",
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Enable Notification & Media Access")
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Allow Notification and Media Access so MXM Vis can read External Player Sessions and display track metadata & synced lyrics.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PermissionStatusRow(
                    title = "Audio & Visualizer Session",
                    granted = recordAudioGranted
                )
                PermissionStatusRow(
                    title = "Notifications",
                    granted = postNotificationsGranted
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PermissionStatusRow(
                        title = "Bluetooth Audio Devices",
                        granted = bluetoothConnectGranted
                    )
                }
                PermissionStatusRow(
                    title = "Notification & Media Access",
                    granted = notificationAccessGranted
                )
                if (!notificationAccessGranted) {
                    OutlinedButton(
                        onClick = onOpenMediaAccess,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("open_notification_access_button")
                    ) {
                        Text("Open Media & Notification Access")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onAllowAll,
                modifier = Modifier.testTag("grant_first_run_permissions_button")
            ) {
                Text("Grant All")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_first_run_permissions_button")
            ) {
                Text("Later")
            }
        }
    )
}

@Composable
private fun PermissionStatusRow(
    title: String,
    granted: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (granted) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            if (granted) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Granted",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Granted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Text(
                    text = "Required",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun hasPermission(context: Context, permission: String): Boolean {
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
