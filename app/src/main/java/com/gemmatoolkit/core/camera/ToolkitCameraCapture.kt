package com.gemmatoolkit.core.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import kotlinx.coroutines.delay
import java.io.File

/**
 * Shared minimal CameraX capture pane for See and Form helper.
 * Asks for CAMERA permission only when first rendered.
 */
@Composable
fun ToolkitCameraCapture(
    permissionTitle: String,
    permissionBody: String,
    captureLabel: String = "Take photo",
    autoCaptureOnce: Boolean = false,
    autoCaptureSettleMs: Long = 450L,
    captureSignal: Int = 0,
    onCaptured: (File) -> Unit,
    onChooseGallery: (() -> Unit)? = null,
    overlayContent: @Composable BoxScope.(takePhoto: () -> Unit, isCapturing: Boolean) -> Unit
) {
    val context = LocalContext.current
    val tokens = ToolkitThemeAccess.tokens

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    if (!hasPermission) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(tokens.sheetBackground)
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = permissionTitle,
                color = tokens.foreground,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = permissionBody,
                color = tokens.muted,
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = { launcher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = tokens.onAccent
                )
            ) {
                Text("Allow camera", style = MaterialTheme.typography.labelLarge)
            }
            if (onChooseGallery != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onChooseGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = "Choose from gallery",
                        color = tokens.foreground,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
        return
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            clipToOutline = true
        }
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    var cameraBound by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var didAutoCapture by remember { mutableStateOf(false) }

    fun takePhoto() {
        if (!cameraBound || isCapturing) return
        isCapturing = true
        val out = File(context.cacheDir, "tk_capture_${System.currentTimeMillis()}.jpg")
        val opts = ImageCapture.OutputFileOptions.Builder(out).build()
        imageCapture.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    isCapturing = false
                    onCaptured(out)
                }

                override fun onError(exception: ImageCaptureException) {
                    isCapturing = false
                }
            }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
                cameraBound = true
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            cameraBound = false
            runCatching { if (future.isDone) future.get().unbindAll() }
        }
    }

    LaunchedEffect(cameraBound, autoCaptureOnce) {
        if (autoCaptureOnce && cameraBound && !didAutoCapture) {
            didAutoCapture = true
            delay(autoCaptureSettleMs)
            takePhoto()
        }
    }

    LaunchedEffect(captureSignal, cameraBound) {
        if (captureSignal > 0 && cameraBound) {
            takePhoto()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(tokens.foreground)
            .semantics { contentDescription = "$captureLabel viewfinder" }
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        )
        Box(modifier = Modifier.fillMaxSize()) {
            overlayContent(::takePhoto, isCapturing)
        }
    }
}
