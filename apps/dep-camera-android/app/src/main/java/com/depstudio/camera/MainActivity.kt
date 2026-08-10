package com.depstudio.camera

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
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
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AppMode(val label: String) {
    Controller("Controller"),
    Camera("Camara"),
    Studio("Studio"),
}

private enum class SessionStep {
    Configure,
    Applying,
    ChooseMode,
    Active,
}

private object DepUi {
    val bg = Color(0xFF070808)
    val surface = Color(0xEE121515)
    val surfaceHigh = Color(0xF2202727)
    val line = Color(0x24F5F7F2)
    val text = Color(0xFFF5F7F2)
    val muted = Color(0xFF97A19A)
    val green = Color(0xFF00FF66)
    val cyan = Color(0xFF00E5FF)
    val yellow = Color(0xFFF8D84A)
    val magenta = Color(0xFFFF2B6D)
    val radius = 18.dp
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
                onScanSession = { onScanned ->
                    scanSessionQr(onScanned)
                },
            )
        }
    }

    private fun scanSessionQr(onScanned: (String) -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()

        GmsBarcodeScanning.getClient(this, options)
            .startScan()
            .addOnSuccessListener { barcode ->
                val value = barcode.rawValue
                if (value.isNullOrBlank()) {
                    Toast.makeText(this, "QR vacio.", Toast.LENGTH_SHORT).show()
                } else {
                    onScanned(value)
                }
            }
            .addOnCanceledListener {
                Toast.makeText(this, "Escaneo cancelado.", Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener { error ->
                Toast.makeText(this, "No pude leer QR: ${error.message}", Toast.LENGTH_LONG).show()
            }
    }
}

@Composable
private fun DepCameraApp(
    hasCameraPermission: Boolean,
    onRequestPermission: () -> Unit,
    onScanSession: ((String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val deviceConfiguration = LocalConfiguration.current
    var sessionStep by remember { mutableStateOf(SessionStep.Configure) }
    var appMode by remember { mutableStateOf(AppMode.Controller) }
    var studioConfig by remember { mutableStateOf(loadDepStudioConfig(context)) }
    var configMessage by remember { mutableStateOf("Listo para configurar") }

    AppOrientation(
        orientation = when {
            sessionStep != SessionStep.Active -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            appMode == AppMode.Controller -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        },
    )

    LaunchedEffect(sessionStep) {
        if (sessionStep == SessionStep.Applying) {
            delay(1100)
            sessionStep = SessionStep.ChooseMode
        }
    }

    fun scanAndSaveConfig() {
        onScanSession { rawValue ->
            parseDepStudioQr(rawValue)
                .onSuccess { config ->
                    saveDepStudioConfig(context, config)
                    studioConfig = config
                    configMessage = "Servidor ${config.host}"
                    sessionStep = SessionStep.Applying
                }
                .onFailure { error ->
                    configMessage = error.message ?: "QR invalido"
                }
        }
    }

    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = DepUi.bg,
        ) {
            when (sessionStep) {
                SessionStep.Configure -> SetupScreen(
                    configMessage = configMessage,
                    onScanSession = { scanAndSaveConfig() },
                )

                SessionStep.Applying -> ApplyingConfigScreen(studioConfig = studioConfig)

                SessionStep.ChooseMode -> ModeChoiceScreen(
                    studioConfig = studioConfig,
                    onModeSelected = { mode ->
                        appMode = mode
                        sessionStep = SessionStep.Active
                    },
                    onScanAgain = {
                        configMessage = "Listo para configurar"
                        sessionStep = SessionStep.Configure
                    },
                )

                SessionStep.Active -> {
                    when (appMode) {
                        AppMode.Controller -> ControllerScreen(
                            appMode = appMode,
                            studioConfig = studioConfig,
                            configMessage = configMessage,
                            onModeSelected = {
                                appMode = it
                                sessionStep = SessionStep.Active
                            },
                            onScanSession = {
                                configMessage = "Listo para configurar"
                                sessionStep = SessionStep.Configure
                            },
                        )

                        AppMode.Camera,
                        AppMode.Studio -> {
                            if (hasCameraPermission) {
                                if (deviceConfiguration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                                    CameraScreen(
                                        appMode = appMode,
                                        studioConfig = studioConfig,
                                        configMessage = configMessage,
                                        onModeSelected = {
                                            appMode = it
                                            sessionStep = SessionStep.Active
                                        },
                                        onScanSession = {
                                            configMessage = "Listo para configurar"
                                            sessionStep = SessionStep.Configure
                                        },
                                    )
                                } else {
                                    LandscapeLoadingScreen()
                                }
                            } else {
                                PermissionScreen(
                                    onRequestPermission = onRequestPermission,
                                    appMode = appMode,
                                    configMessage = configMessage,
                                    onModeSelected = {
                                        appMode = it
                                        sessionStep = SessionStep.Active
                                    },
                                    onScanSession = {
                                        configMessage = "Listo para configurar"
                                        sessionStep = SessionStep.Configure
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeLoadingScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DepUi.bg)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BentoCell(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            highlighted = true,
        ) {
            Text(
                text = "Preparando camara horizontal",
                color = DepUi.yellow,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AppOrientation(orientation: Int) {
    val activity = LocalContext.current as? Activity
    LaunchedEffect(activity, orientation) {
        activity?.requestedOrientation = orientation
    }
}

@Composable
private fun SetupScreen(
    configMessage: String,
    onScanSession: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(
                        DepUi.bg,
                        DepUi.surfaceHigh,
                    ),
                ),
            )
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BentoCell(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            highlighted = true,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(
                    text = "DEP Camera",
                    color = DepUi.text,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = configMessage,
                    color = DepUi.muted,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                BentoButton(
                    onClick = onScanSession,
                    containerColor = DepUi.green,
                    contentColor = DepUi.bg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Configurar transmision", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ApplyingConfigScreen(studioConfig: DepStudioConfig) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DepUi.bg)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BentoCell(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            highlighted = true,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "Configurando",
                    color = DepUi.yellow,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Servidor ${studioConfig.host}",
                    color = DepUi.text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "SRT ${studioConfig.srtPort} | Panel ${studioConfig.panelPort}",
                    color = DepUi.muted,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ModeChoiceScreen(
    studioConfig: DepStudioConfig,
    onModeSelected: (AppMode) -> Unit,
    onScanAgain: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(
                        DepUi.bg,
                        DepUi.surfaceHigh,
                    ),
                ),
            )
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BentoCell(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            highlighted = true,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Usar este dispositivo como",
                    color = DepUi.text,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Servidor ${studioConfig.host}",
                    color = DepUi.muted,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                BentoButton(
                    onClick = { onModeSelected(AppMode.Controller) },
                    containerColor = DepUi.yellow,
                    contentColor = DepUi.bg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Modo Control", fontWeight = FontWeight.Bold)
                }
                BentoButton(
                    onClick = { onModeSelected(AppMode.Camera) },
                    containerColor = DepUi.green,
                    contentColor = DepUi.bg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Modo Camara", fontWeight = FontWeight.Bold)
                }
                BentoButton(
                    onClick = { onModeSelected(AppMode.Studio) },
                    containerColor = DepUi.cyan,
                    contentColor = DepUi.bg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Modo Studio", fontWeight = FontWeight.Bold)
                }
                BentoButton(
                    onClick = onScanAgain,
                    containerColor = DepUi.surfaceHigh,
                    contentColor = DepUi.text,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Escanear otro QR", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ControllerScreen(
    appMode: AppMode,
    studioConfig: DepStudioConfig,
    configMessage: String,
    onModeSelected: (AppMode) -> Unit,
    onScanSession: () -> Unit,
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
                    loadUrl(studioConfig.panelUrl)
                }
            },
            update = { webView ->
                if (webView.url != studioConfig.panelUrl) {
                    webView.loadUrl(studioConfig.panelUrl)
                }
            },
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(DepUi.radius))
                .background(DepUi.surfaceHigh)
                .border(1.dp, DepUi.line, RoundedCornerShape(DepUi.radius))
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModeDropdown(
                appMode = appMode,
                onModeSelected = onModeSelected,
            )
            BentoButton(
                onClick = onScanSession,
                containerColor = DepUi.green,
                contentColor = DepUi.bg,
            ) {
                Text(text = "QR", fontWeight = FontWeight.Bold)
            }
            Text(
                text = configMessage,
                color = DepUi.muted,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun CameraScreen(
    appMode: AppMode,
    studioConfig: DepStudioConfig,
    configMessage: String,
    onModeSelected: (AppMode) -> Unit,
    onScanSession: () -> Unit,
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
                studioConfig = studioConfig,
                transmitting = transmitting,
                onTransmissionStats = { transmissionStats = it },
                modifier = Modifier.fillMaxSize(),
            )

            Text(
                text = "$configMessage | ${diagnostics?.shortSummary(selectedLens) ?: "Leyendo capacidades..."}",
                color = DepUi.text.copy(alpha = 0.82f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(DepUi.radius))
                    .background(DepUi.surface)
                    .border(1.dp, DepUi.line, RoundedCornerShape(DepUi.radius))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp)
                    .clip(RoundedCornerShape(DepUi.radius))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                DepUi.surfaceHigh,
                                DepUi.surface,
                            ),
                        ),
                    )
                    .border(1.dp, DepUi.line, RoundedCornerShape(DepUi.radius))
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
                            color = if (transmissionStats.active) DepUi.yellow else DepUi.muted,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BentoButton(
                            onClick = {
                                selectedLens = when (selectedLens) {
                                    CameraLens.Back -> CameraLens.Front
                                    CameraLens.Front -> CameraLens.Back
                                }
                            },
                            containerColor = DepUi.cyan,
                            contentColor = DepUi.bg,
                        ) {
                            Text(text = selectedLens.label)
                        }
                        BentoButton(
                            onClick = { transmitting = !transmitting },
                            containerColor = if (transmitting) DepUi.green else DepUi.surfaceHigh,
                            contentColor = if (transmitting) DepUi.bg else DepUi.text,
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
                    BentoButton(
                        onClick = onScanSession,
                        containerColor = DepUi.green,
                        contentColor = DepUi.bg,
                    ) {
                        Text(text = "QR", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (appMode == AppMode.Studio) {
            StudioSidecar(
                studioConfig = studioConfig,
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
        BentoButton(
            onClick = { expanded = true },
            containerColor = DepUi.yellow,
            contentColor = DepUi.bg,
        ) {
            Text(text = appMode.label, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(DepUi.surfaceHigh)
                .border(1.dp, DepUi.line),
        ) {
            AppMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = mode.label,
                            color = if (mode == appMode) DepUi.green else DepUi.text,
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
        BentoButton(
            onClick = { expanded = true },
            containerColor = DepUi.cyan,
            contentColor = DepUi.bg,
        ) {
            Text(text = selectedProfile.label, fontWeight = FontWeight.Bold)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .background(DepUi.surfaceHigh)
                .border(1.dp, DepUi.line),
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
                                profile == selectedProfile -> DepUi.green
                                enabled -> DepUi.text
                                else -> DepUi.magenta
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
private fun StudioSidecar(
    studioConfig: DepStudioConfig,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(DepUi.bg)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BentoCell(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            StudioPreview(
                studioConfig = studioConfig,
                modifier = Modifier.fillMaxSize(),
            )
        }
        BentoCell(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            StudioPad(
                studioConfig = studioConfig,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun StudioPreview(
    studioConfig: DepStudioConfig,
    modifier: Modifier = Modifier,
) {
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
                    .createMediaSource(MediaItem.fromUri(Uri.parse(studioConfig.programRtspUrl))),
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
            .clip(RoundedCornerShape(DepUi.radius - 6.dp))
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
            color = DepUi.bg,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(bottomEnd = 10.dp))
                .background(DepUi.yellow)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StudioPad(
    studioConfig: DepStudioConfig,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var busyAction by remember { mutableStateOf<String?>(null) }
    var activeScene by remember { mutableStateOf<String?>(null) }
    var connectionError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val result = withContext(Dispatchers.IO) {
                readStudioCurrentScene(studioConfig)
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
                                    sendStudioPadAction(studioConfig, action)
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
                color = DepUi.magenta,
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
        isActive -> DepUi.green
        isReplay -> DepUi.magenta
        else -> DepUi.cyan
    }

    BentoButton(
        onClick = onPressed,
        enabled = busyAction == null,
        containerColor = containerColor,
        contentColor = DepUi.bg,
        disabledContainerColor = Color(0xFF39414D),
        disabledContentColor = DepUi.muted,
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
    studioConfig: DepStudioConfig,
    transmitting: Boolean,
    onTransmissionStats: (TransmissionStats) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val surfaceView = remember { SurfaceView(context) }
    val transmission = remember(lens, profile, studioConfig) {
        SrtTransmission(
            context = context.applicationContext,
            profile = profile,
            lens = lens,
            studioConfig = studioConfig,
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
    val shape = RoundedCornerShape(DepUi.radius - 8.dp)
    val enabled = support?.supported != false
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                selected -> Color.White
                enabled -> DepUi.line
                else -> DepUi.magenta.copy(alpha = 0.34f)
            },
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) DepUi.green else Color.Transparent,
            contentColor = when {
                selected -> DepUi.bg
                enabled -> DepUi.text
                else -> DepUi.magenta
            },
            disabledContainerColor = Color.Transparent,
            disabledContentColor = DepUi.magenta,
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
    configMessage: String,
    onModeSelected: (AppMode) -> Unit,
    onScanSession: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(
                        DepUi.bg,
                        DepUi.surfaceHigh,
                    ),
                ),
            )
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BentoCell(
            modifier = Modifier.width(420.dp),
            highlighted = true,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "DEP Camera necesita acceso a la camara",
                    color = DepUi.text,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = configMessage,
                    color = DepUi.muted,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                BentoButton(
                    onClick = onRequestPermission,
                    containerColor = DepUi.green,
                    contentColor = DepUi.bg,
                ) {
                    Text(text = "Permitir camara")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ModeDropdown(
                        appMode = appMode,
                        onModeSelected = onModeSelected,
                    )
                    BentoButton(
                        onClick = onScanSession,
                        containerColor = DepUi.yellow,
                        contentColor = DepUi.bg,
                    ) {
                        Text(text = "QR", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun BentoCell(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .shadow(
                elevation = 18.dp,
                shape = RoundedCornerShape(DepUi.radius),
                clip = false,
            )
            .clip(RoundedCornerShape(DepUi.radius))
            .background(
                if (highlighted) {
                    Brush.linearGradient(
                        listOf(
                            DepUi.surfaceHigh,
                            DepUi.surface,
                        ),
                    )
                } else {
                    Brush.linearGradient(
                        listOf(
                            DepUi.surface,
                            DepUi.surface,
                        ),
                    )
                },
            )
            .border(1.dp, DepUi.line, RoundedCornerShape(DepUi.radius))
            .padding(12.dp),
    ) {
        content()
    }
}

@Composable
private fun BentoButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = DepUi.surfaceHigh,
    contentColor: Color = DepUi.text,
    disabledContainerColor: Color = Color(0xFF39414D),
    disabledContentColor: Color = DepUi.muted,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        label = "bento-button-scale",
    )

    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(DepUi.radius - 8.dp),
        border = BorderStroke(1.dp, DepUi.line),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = disabledContainerColor,
            disabledContentColor = disabledContentColor,
        ),
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    ) {
        content()
    }
}
