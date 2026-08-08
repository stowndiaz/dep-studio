package com.depstudio.camera

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppMode(val label: String) {
    Controller("Controller"),
    Camera("Camara"),
    Studio("Studio"),
}

class MainActivity : ComponentActivity() {
    private var hasCameraPermission by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasCameraPermission = granted
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        setContent {
            DepCameraApp(
                hasCameraPermission = hasCameraPermission,
                onRequestPermission = {
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                },
            )
        }
    }
}

@Composable
private fun DepCameraApp(
    hasCameraPermission: Boolean,
    onRequestPermission: () -> Unit,
) {
    var appMode by remember { mutableStateOf(AppMode.Camera) }

    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            when (appMode) {
                AppMode.Controller -> ControllerScreen(
                    appMode = appMode,
                    onModeSelected = { appMode = it },
                )

                AppMode.Camera,
                AppMode.Studio -> {
                    if (hasCameraPermission) {
                        CameraScreen(
                            appMode = appMode,
                            onModeSelected = { appMode = it },
                        )
                    } else {
                        PermissionScreen(
                            onRequestPermission = onRequestPermission,
                            appMode = appMode,
                            onModeSelected = { appMode = it },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ControllerScreen(
    appMode: AppMode,
    onModeSelected: (AppMode) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    webViewClient = WebViewClient()
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    loadUrl(studioPanelUrl)
                }
            },
            update = { webView ->
                if (webView.url != studioPanelUrl) {
                    webView.loadUrl(studioPanelUrl)
                }
            },
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .background(Color(0xDD05070A))
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeDropdown(
                appMode = appMode,
                onModeSelected = onModeSelected,
            )
        }
    }
}

@Composable
private fun CameraScreen(
    appMode: AppMode,
    onModeSelected: (AppMode) -> Unit,
) {
    val context = LocalContext.current
    var selectedLens by remember { mutableStateOf(CameraLens.Back) }
    var selectedProfile by remember { mutableStateOf(streamProfiles.first()) }
    var transmitting by remember { mutableStateOf(false) }
    var transmissionStats by remember { mutableStateOf(TransmissionStats()) }
    var diagnostics by remember { mutableStateOf<DeviceDiagnostics?>(null) }

    LaunchedEffect(Unit) {
        diagnostics = readDeviceDiagnostics(context)
    }
    LaunchedEffect(diagnostics, selectedLens) {
        val currentDiagnostics = diagnostics ?: return@LaunchedEffect
        if (!currentDiagnostics.profileSupport(selectedLens, selectedProfile).supported) {
            selectedProfile = streamProfiles.firstOrNull { profile ->
                currentDiagnostics.profileSupport(selectedLens, profile).supported
            } ?: streamProfiles.first()
        }
    }

    Row(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            StreamingPreview(
                lens = selectedLens,
                profile = selectedProfile,
                transmitting = transmitting,
                onTransmissionStats = { transmissionStats = it },
                modifier = Modifier.fillMaxSize(),
            )

            Text(
                text = diagnostics?.shortSummary(selectedLens) ?: "Leyendo capacidades...",
                color = Color(0xCCFFFFFF),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .background(Color(0x9905070A))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xCC05070A))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "${transmissionStats.message} | ${transmissionStats.bitrateKbps} kbps | ${transmissionStats.fps} fps",
                            color = if (transmissionStats.active) Color(0xFFFFD166) else Color(0xFFB8B8B8),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                selectedLens = when (selectedLens) {
                                    CameraLens.Back -> CameraLens.Front
                                    CameraLens.Front -> CameraLens.Back
                                }
                            },
                            shape = RoundedCornerShape(0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF00E5FF),
                                contentColor = Color(0xFF05070A),
                            ),
                        ) {
                            Text(text = selectedLens.label)
                        }
                        Button(
                            onClick = { transmitting = !transmitting },
                            shape = RoundedCornerShape(0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (transmitting) Color(0xFF00FF66) else Color(0xFF181818),
                                contentColor = if (transmitting) Color(0xFF05070A) else Color.White,
                            ),
                        ) {
                            Text(text = if (transmitting) "Transmitir ON" else "Transmitir")
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModeDropdown(
                        appMode = appMode,
                        onModeSelected = onModeSelected,
                    )
                    ProfileDropdown(
                        selectedProfile = selectedProfile,
                        selectedLens = selectedLens,
                        diagnostics = diagnostics,
                        onProfileSelected = { selectedProfile = it },
                    )
                }
            }
        }

        if (appMode == AppMode.Studio) {
            StudioSidecar(
                modifier = Modifier
                    .width(330.dp)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun ModeDropdown(
    appMode: AppMode,
    onModeSelected: (AppMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(
            onClick = { expanded = true },
            shape = RoundedCornerShape(0.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFFFF200),
                contentColor = Color(0xFF05070A),
            ),
        ) {
            Text(text = appMode.label, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Color(0xFF05070A)),
        ) {
            AppMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = mode.label,
                            color = if (mode == appMode) Color(0xFF00FF66) else Color.White,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    onClick = {
                        expanded = false
                        onModeSelected(mode)
                    },
                )
            }
        }
    }
}

@Composable
private fun ProfileDropdown(
    selectedProfile: StreamProfile,
    selectedLens: CameraLens,
    diagnostics: DeviceDiagnostics?,
    onProfileSelected: (StreamProfile) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        Button(
            onClick = { expanded = true },
            shape = RoundedCornerShape(0.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF00E5FF),
                contentColor = Color(0xFF05070A),
            ),
        ) {
            Text(text = selectedProfile.label, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(Color(0xFF05070A)),
        ) {
            streamProfiles.forEach { profile ->
                val support = diagnostics?.profileSupport(selectedLens, profile)
                val enabled = support?.supported != false
                DropdownMenuItem(
                    enabled = enabled,
                    text = {
                        Text(
                            text = if (enabled) profile.label else "${profile.label} No",
                            color = when {
                                profile == selectedProfile -> Color(0xFF00FF66)
                                enabled -> Color.White
                                else -> Color(0xFFFF2B6D)
                            },
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    onClick = {
                        expanded = false
                        onProfileSelected(profile)
                    },
                )
            }
        }
    }
}

@Composable
private fun StudioSidecar(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(Color(0xEE05070A))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioPreview(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        )
        StudioPad(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        )
    }
}

@Composable
private fun StudioPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var status by remember { mutableStateOf("RTSP") }
    val player = remember {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                250,
                900,
                120,
                180,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build()
            .apply {
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = true
            setMediaSource(
                RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .createMediaSource(MediaItem.fromUri(Uri.parse(studioProgramRtspUrl))),
            )
            addListener(
                object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        status = when (playbackState) {
                            Player.STATE_BUFFERING -> "Buffer"
                            Player.STATE_READY -> "Programa"
                            Player.STATE_ENDED -> "Fin"
                            else -> "RTSP"
                        }
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        status = "RTSP error"
                    }
                },
            )
            prepare()
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                PlayerView(context).apply {
                    useController = false
                    this.player = player
                }
            },
            update = { view ->
                view.player = player
            },
        )
        Text(
            text = status,
            color = Color(0xFF05070A),
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .background(Color(0xFFFFF200))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StudioPad(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var busyAction by remember { mutableStateOf<String?>(null) }
    var activeScene by remember { mutableStateOf<String?>(null) }
    var connectionError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val result = withContext(Dispatchers.IO) {
                readStudioCurrentScene()
            }
            result.onSuccess { sceneName ->
                activeScene = sceneName
                connectionError = false
            }.onFailure {
                connectionError = true
            }
            delay(1000)
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        studioPadActions.chunked(2).forEach { rowActions ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowActions.forEach { action ->
                    StudioPadButton(
                        action = action,
                        activeScene = activeScene,
                        busyAction = busyAction,
                        onPressed = {
                            busyAction = action.label
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    sendStudioPadAction(action)
                                }
                                result.onSuccess {
                                    activeScene = action.sceneName ?: activeScene
                                    connectionError = false
                                }.onFailure {
                                    connectionError = true
                                }
                                busyAction = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        if (connectionError) {
            Text(
                text = "DEP OFF",
                color = Color(0xFFFF2B6D),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun StudioPadButton(
    action: StudioPadAction,
    activeScene: String?,
    busyAction: String?,
    onPressed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isReplay = action.commandType == "trigger-replay"
    val isActive = action.sceneName != null && action.sceneName == activeScene
    val containerColor = when {
        isActive -> Color(0xFF00FF66)
        isReplay -> Color(0xFFFF2B6D)
        else -> Color(0xFF00E5FF)
    }

    Button(
        onClick = onPressed,
        enabled = busyAction == null,
        shape = RoundedCornerShape(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color(0xFF05070A),
            disabledContainerColor = Color(0xFF39414D),
            disabledContentColor = Color(0xFFB8B8B8),
        ),
        modifier = modifier,
    ) {
        Text(
            text = if (busyAction == action.label) "..." else action.label,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun StreamingPreview(
    lens: CameraLens,
    profile: StreamProfile,
    transmitting: Boolean,
    onTransmissionStats: (TransmissionStats) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val surfaceView = remember { SurfaceView(context) }
    val transmission = remember(lens, profile) {
        SrtTransmission(
            context = context.applicationContext,
            profile = profile,
            lens = lens,
        ) { stats ->
            mainHandler.post { onTransmissionStats(stats) }
        }
    }

    DisposableEffect(transmission, surfaceView) {
        transmission.attachPreview(surfaceView)

        onDispose {
            transmission.release()
        }
    }

    LaunchedEffect(transmission, transmitting) {
        if (transmitting) transmission.start() else transmission.stop()
    }

    AndroidView(
        modifier = modifier,
        factory = { surfaceView },
    )
}

@Composable
private fun ProfileButton(
    profile: StreamProfile,
    selected: Boolean,
    support: ProfileSupport?,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(0.dp)
    val enabled = support?.supported != false
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                selected -> Color.White
                enabled -> Color(0x88F7F7F2)
                else -> Color(0x55F45B69)
            },
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) Color(0xFF00FF66) else Color.Transparent,
            contentColor = when {
                selected -> Color(0xFF05070A)
                enabled -> Color.White
                else -> Color(0xFFF45B69)
            },
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Color(0xFFF45B69),
        ),
        modifier = Modifier.border(
            width = 0.dp,
            color = Color.Transparent,
            shape = shape,
        ),
    ) {
        Text(text = if (enabled) profile.label else "${profile.label} No")
    }
}

@Composable
private fun PermissionScreen(
    onRequestPermission: () -> Unit,
    appMode: AppMode,
    onModeSelected: (AppMode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05070A))
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "DEP Camera necesita acceso a la camara",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onRequestPermission) {
            Text(text = "Permitir camara")
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeDropdown(
                appMode = appMode,
                onModeSelected = onModeSelected,
            )
        }
    }
}
