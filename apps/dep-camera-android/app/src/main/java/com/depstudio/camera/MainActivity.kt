package com.depstudio.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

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
    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            if (hasCameraPermission) {
                CameraScreen()
            } else {
                PermissionScreen(onRequestPermission = onRequestPermission)
            }
        }
    }
}

@Composable
private fun CameraScreen() {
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

    Box(modifier = Modifier.fillMaxSize()) {
        StreamingPreview(
            lens = selectedLens,
            profile = selectedProfile,
            transmitting = transmitting,
            onTransmissionStats = { transmissionStats = it },
            modifier = Modifier.fillMaxSize(),
        )

        Text(
            text = diagnostics?.shortSummary(selectedLens) ?: "Leyendo capacidades...",
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Color(0x9905070A))
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                        text = "DEP Camera",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${selectedLens.label} | ${selectedProfile.resolutionLabel} | ${selectedProfile.fps} FPS",
                        color = Color(0xFF7DE2C7),
                    )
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
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF7DE2C7),
                            contentColor = Color(0xFF05070A),
                        ),
                    ) {
                        Text(text = selectedLens.label)
                    }
                    Button(
                        onClick = { transmitting = !transmitting },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (transmitting) Color(0xFFFFD166) else Color(0xFF39414D),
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
                streamProfiles.forEach { profile ->
                    val support = diagnostics?.profileSupport(selectedLens, profile)
                    ProfileButton(
                        profile = profile,
                        selected = profile == selectedProfile,
                        support = support,
                        onClick = {
                            if (support?.supported != false) selectedProfile = profile
                        },
                    )
                }
            }
        }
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
    val shape = RoundedCornerShape(6.dp)
    val enabled = support?.supported != false
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        border = BorderStroke(
            width = 1.dp,
            color = when {
                selected -> Color(0xFF7DE2C7)
                enabled -> Color(0x88F7F7F2)
                else -> Color(0x55F45B69)
            },
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) Color(0x337DE2C7) else Color.Transparent,
            contentColor = when {
                selected -> Color(0xFF7DE2C7)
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
private fun PermissionScreen(onRequestPermission: () -> Unit) {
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
    }
}
