package com.gemmatoolkit.tools.redpen.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.util.concurrent.TimeUnit

@Composable
fun CameraScreen(
    modelBadge: String,
    onPhotoCaptured: (File) -> Unit,
    onChooseGallery: () -> Unit,
    onOpenModelInfo: () -> Unit
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (!hasPermission) {
        CameraPermissionScreen(
            onGrantClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onChooseGallery = onChooseGallery
        )
        return
    }

    RealCameraViewfinder(
        modelBadge = modelBadge,
        onPhotoCaptured = onPhotoCaptured,
        onChooseGallery = onChooseGallery,
        onOpenModelInfo = onOpenModelInfo
    )
}

@Composable
private fun CameraPermissionScreen(
    onGrantClick: () -> Unit,
    onChooseGallery: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Yellow)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        Text(
            "Point at your\nmath notebook.",
            modifier = Modifier.semantics { heading() },
            color = Ink,
            style = Hero.copy(fontSize = 44.sp, lineHeight = 46.sp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Allow camera access to scan handwritten steps, or pick a photo from your gallery.",
            color = Ink.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(32.dp))
        Action("Allow camera", onGrantClick, Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Action("Choose from gallery", onChooseGallery, Modifier.fillMaxWidth(), primary = false)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RealCameraViewfinder(
    modelBadge: String,
    onPhotoCaptured: (File) -> Unit,
    onChooseGallery: () -> Unit,
    onOpenModelInfo: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var captureError by remember { mutableStateOf<String?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    val flashAlpha = remember { Animatable(0f) }

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val listener = Runnable {
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            }.onFailure {
                captureError = "Camera unavailable: ${it.message}"
            }
        }
        providerFuture.addListener(listener, executor)
        onDispose {
            runCatching {
                if (providerFuture.isDone) {
                    providerFuture.get().unbindAll()
                }
            }
        }
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            kotlinx.coroutines.delay(900)
            focusPoint = null
        }
    }

    fun takePhoto() {
        if (capturing) return
        capturing = true
        captureError = null
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val outFile = File(context.cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(outFile).build()
        imageCapture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    capturing = false
                    onPhotoCaptured(outFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    capturing = false
                    captureError = "Capture failed: ${exception.message}"
                }
            }
        )
    }

    LaunchedEffect(capturing) {
        if (capturing) {
            flashAlpha.snapTo(0.45f)
            flashAlpha.animateTo(0f, tween(220))
        }
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        AndroidView(
            factory = { view ->
                previewView.apply {
                    setOnTouchListener { v, event ->
                        if (event.action == MotionEvent.ACTION_UP) {
                            val point = meteringPointFactory.createPoint(event.x, event.y)
                            val action = FocusMeteringAction.Builder(point)
                                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                .build()
                            camera?.cameraControl?.startFocusAndMetering(action)
                            focusPoint = Offset(event.x, event.y)
                            v.performClick()
                        }
                        true
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Subtle notebook framing corners + focus ring
        Canvas(Modifier.fillMaxSize()) {
            val insetX = 32.dp.toPx()
            val topY = size.height * 0.22f
            val bottomY = size.height * 0.72f
            val len = 28.dp.toPx()
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            val cornerColor = Yellow.copy(alpha = 0.85f)

            val corners = Path().apply {
                // top-left
                moveTo(insetX, topY + len); lineTo(insetX, topY); lineTo(insetX + len, topY)
                // top-right
                moveTo(size.width - insetX - len, topY); lineTo(size.width - insetX, topY); lineTo(size.width - insetX, topY + len)
                // bottom-left
                moveTo(insetX, bottomY - len); lineTo(insetX, bottomY); lineTo(insetX + len, bottomY)
                // bottom-right
                moveTo(size.width - insetX - len, bottomY); lineTo(size.width - insetX, bottomY); lineTo(size.width - insetX, bottomY - len)
            }
            drawPath(corners, cornerColor, style = stroke)

            focusPoint?.let { pt ->
                drawCircle(
                    color = Yellow,
                    radius = 28.dp.toPx(),
                    center = pt,
                    style = Stroke(width = 2.dp.toPx())
                )
            }

            if (flashAlpha.value > 0f) {
                drawRect(Color.White.copy(alpha = flashAlpha.value))
            }
        }

        // Top controls: model status pill + flash toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Ink.copy(alpha = 0.72f))
                    .border(1.dp, Paper.copy(alpha = 0.25f), CircleShape)
                    .clickable(onClick = onOpenModelInfo)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(Modifier.size(8.dp).background(Yellow, CircleShape))
                Text(
                    modelBadge,
                    color = Paper,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp)
                )
            }

            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (torchOn) Yellow else Ink.copy(alpha = 0.72f))
                    .clickable {
                        val next = !torchOn
                        torchOn = next
                        camera?.cameraControl?.enableTorch(next)
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (torchOn) "ON" else "⚡",
                    color = if (torchOn) Ink else Paper,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp)
                )
            }
        }

        // Bottom shutter bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 28.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            captureError?.let { msg ->
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Red)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(msg, color = White, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(10.dp))
            }

            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Ink.copy(alpha = 0.65f))
                    .padding(horizontal = 14.dp, vertical = 5.dp)
            ) {
                Text(
                    "Frame all steps · Hold shutter for gallery",
                    color = Paper,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery button
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Paper.copy(alpha = 0.92f))
                        .semantics { contentDescription = "Open gallery" }
                        .clickable(role = Role.Button, onClick = onChooseGallery),
                    contentAlignment = Alignment.Center
                ) {
                    GalleryGlyph(Ink, Modifier.size(24.dp))
                }

                // Signature RedPen Shutter
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(Yellow)
                        .border(4.dp, Ink, CircleShape)
                        .semantics { contentDescription = "Take photo" }
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            role = Role.Button,
                            onLongClickLabel = "Open gallery",
                            onLongClick = onChooseGallery,
                            onClick = { takePhoto() }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .background(Ink, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        CameraGlyph(Yellow, Modifier.size(30.dp))
                    }
                }

                // Balanced spacer / tip pill
                Box(Modifier.size(56.dp))
            }
        }
    }
}

@Composable
private fun GalleryGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.12f, size.height * 0.16f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.76f, size.height * 0.68f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = stroke
        )
        drawCircle(color, radius = size.minDimension * 0.08f, center = Offset(size.width * 0.34f, size.height * 0.38f))
        val hills = Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.72f)
            lineTo(size.width * 0.44f, size.height * 0.48f)
            lineTo(size.width * 0.60f, size.height * 0.63f)
            lineTo(size.width * 0.72f, size.height * 0.52f)
            lineTo(size.width * 0.84f, size.height * 0.72f)
        }
        drawPath(hills, color, style = stroke)
    }
}
