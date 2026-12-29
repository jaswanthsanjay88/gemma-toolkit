package com.gemmatoolkit.tools.redpen.ui

import android.graphics.Bitmap
import android.view.Gravity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.gemmatoolkit.core.model.ModelSpec
import com.gemmatoolkit.tools.redpen.model.CheckStatus
import com.gemmatoolkit.tools.redpen.model.DetectedTextLine
import com.gemmatoolkit.tools.redpen.model.LineLocator
import com.gemmatoolkit.tools.redpen.model.MathCheckResult
import com.gemmatoolkit.tools.redpen.model.NormalizedBox
import com.gemmatoolkit.tools.redpen.model.RedPenEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class AppScreen { Home, Camera, Checking, Result }

@Composable
fun RedPenApp(
    sharedEngine: LiteRtEngine,
    modelFile: File?,
    onExit: () -> Unit,
    onDeleteModel: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val engine = remember(sharedEngine) { RedPenEngine(sharedEngine) }
    val backendLabel by engine.backendLabel.collectAsState()

    var screen by remember { mutableStateOf(AppScreen.Home) }

    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var currentOcrLines by remember { mutableStateOf<List<DetectedTextLine>>(emptyList()) }
    var currentResult by remember { mutableStateOf<MathCheckResult?>(null) }
    var checkingStatus by remember { mutableStateOf("Reading handwriting…") }
    var streamPreview by remember { mutableStateOf("") }
    var activeCheckJob by remember { mutableStateOf<Job?>(null) }
    var showModelSheet by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            activeCheckJob?.cancel()
        }
    }

    fun startImageCheck(file: File) {
        val activeFile = modelFile ?: sharedEngine.currentModelFile()
        if (activeFile == null || !activeFile.exists()) {
            currentResult = MathCheckResult(
                status = CheckStatus.Unreadable,
                lines = emptyList(),
                firstWrongLine = null,
                wrongBox = null,
                reason = "Download the Gemma 4 model from Gemma ToolKit setup first.",
                practiceProblem = "Download model to check photos",
                practiceHint = "Return to Tools and tap Tools to open model setup."
            )
            screen = AppScreen.Result
            return
        }
        activeCheckJob?.cancel()
        streamPreview = ""
        checkingStatus = "Aligning page…"
        screen = AppScreen.Checking

        activeCheckJob = scope.launch {
            val rawBitmap = withContext(Dispatchers.IO) {
                runCatching { ImagePrep.loadBitmapWithExif(file.absolutePath, maxDim = 1440) }.getOrNull()
            }
            if (rawBitmap == null) {
                screen = AppScreen.Camera
                return@launch
            }
            currentBitmap = rawBitmap

            // Auto-orient sideways/upside-down notebook photos AND get pixel-exact line boxes via ML Kit.
            val scan = withContext(Dispatchers.Default) {
                LineLocator.detectAndOrient(rawBitmap)
            }
            android.util.Log.i(
                "RedPenDiag",
                "raw=${rawBitmap.width}x${rawBitmap.height} upright=${scan.uprightBitmap.width}x${scan.uprightBitmap.height} rot=${scan.rotationAppliedDegrees} ocrLines=${scan.detectedLines.size}"
            )
            scan.detectedLines.forEachIndexed { idx, l ->
                android.util.Log.i("RedPenDiag", "ocr[$idx]='${l.text}' box=${l.box}")
            }
            currentBitmap = scan.uprightBitmap
            currentOcrLines = scan.detectedLines

            val prepared = withContext(Dispatchers.IO) {
                runCatching { ImagePrep.saveBitmapForModel(context, scan.uprightBitmap, maxDim = 1024) }
            }
            val preparedFile = prepared.getOrElse {
                screen = AppScreen.Camera
                return@launch
            }

            val result = engine.checkImage(
                modelFile = activeFile,
                preparedImageFile = preparedFile,
                detectedOcrLines = scan.detectedLines,
                onStatus = { status -> checkingStatus = status },
                onStreamChunk = { partial -> streamPreview = partial }
            )

            result.onSuccess { parsed ->
                android.util.Log.i(
                    "RedPenDiag",
                    "status=${parsed.status} firstWrongLine=${parsed.firstWrongLine} wrongBox=${parsed.wrongBox} resolved=${parsed.resolveWrongCircleBox()} gemmaLines=${parsed.lines.size}"
                )
                currentResult = parsed
                screen = AppScreen.Result
            }.onFailure { err ->
                currentResult = MathCheckResult(
                    status = CheckStatus.Unreadable,
                    lines = emptyList(),
                    firstWrongLine = null,
                    wrongBox = null,
                    reason = err.message ?: "Could not check this photo on-device.",
                    practiceProblem = "Try retaking in brighter light",
                    practiceHint = "Hold the phone flat above your notebook page."
                )
                screen = AppScreen.Result
            }
        }
    }

    fun recheckEditedLines(updatedLines: List<String>) {
        val activeFile = modelFile ?: sharedEngine.currentModelFile() ?: return
        val previousBoxes = currentResult?.lines
            ?.mapNotNull { line -> line.box?.let { line.number to it } }
            ?.toMap()
            .orEmpty()

        activeCheckJob?.cancel()
        streamPreview = ""
        checkingStatus = "Rechecking edited lines…"
        screen = AppScreen.Checking

        activeCheckJob = scope.launch {
            val result = engine.checkEditedLines(
                modelFile = activeFile,
                lines = updatedLines,
                previousBoxes = previousBoxes,
                detectedOcrLines = currentOcrLines,
                onStatus = { status -> checkingStatus = status },
                onStreamChunk = { partial -> streamPreview = partial }
            )
            result.onSuccess { parsed ->
                currentResult = parsed
                screen = AppScreen.Result
            }.onFailure { err ->
                currentResult = currentResult?.copy(reason = "Recheck failed: ${err.message}")
                screen = AppScreen.Result
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    runCatching { ImagePrep.copyUriToCache(context, uri) }
                }
                copied.onSuccess { file -> startImageCheck(file) }
            }
        }
    }

    RedPenTheme {
        when (screen) {
            AppScreen.Home -> {
                BackHandler(onBack = onExit)
                HomeScreen(
                    onTakePhoto = { screen = AppScreen.Camera },
                    onChooseGallery = { galleryLauncher.launch("image/*") },
                    modelBadge = backendLabel,
                    onOpenModelInfo = { showModelSheet = true }
                )
            }

            AppScreen.Camera -> {
                BackHandler { screen = AppScreen.Home }
                CameraScreen(
                    modelBadge = backendLabel,
                    onPhotoCaptured = { file -> startImageCheck(file) },
                    onChooseGallery = { galleryLauncher.launch("image/*") },
                    onOpenModelInfo = { showModelSheet = true }
                )
            }

            AppScreen.Checking -> CheckingScreen(
                bitmap = currentBitmap,
                statusText = checkingStatus,
                streamPreview = streamPreview,
                onCancel = {
                    activeCheckJob?.cancel()
                    screen = AppScreen.Home
                }
            )

            AppScreen.Result -> {
                BackHandler { screen = AppScreen.Home }
                ResultScreen(
                    bitmap = currentBitmap,
                    result = currentResult ?: MathCheckResult(
                        status = CheckStatus.Unreadable,
                        lines = emptyList(),
                        firstWrongLine = null,
                        wrongBox = null,
                        reason = "No result yet.",
                        practiceProblem = "Expand (x + 3)²",
                        practiceHint = "Keep each step on its own line."
                    ),
                    onNewPhoto = { screen = AppScreen.Camera },
                    onRecheckLines = { updated -> recheckEditedLines(updated) }
                )
            }
        }

        if (showModelSheet) {
            val activeFile = modelFile ?: sharedEngine.currentModelFile()
            val activeName = sharedEngine.currentSpec()?.displayName ?: "Gemma 4 E2B"
            BottomPanel("Model & storage", { showModelSheet = false }) {
                Text(
                    "$activeName · ${ModelSpec.formatBinaryGb(activeFile?.length() ?: 0L)}",
                    color = Ink,
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Running 100% offline via LiteRT-LM (${backendLabel}). No photos or equations leave your phone.",
                    color = Ink.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Action("Close", { showModelSheet = false }, Modifier.weight(1f), primary = false)
                    Action("Delete model", {
                        activeCheckJob?.cancel()
                        showModelSheet = false
                        onDeleteModel()
                    }, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun ResultScreen(
    bitmap: Bitmap?,
    result: MathCheckResult,
    onNewPhoto: () -> Unit,
    onRecheckLines: (List<String>) -> Unit
) {
    var sheet by remember { mutableStateOf<Int?>(null) } // -1 = practice, >=0 = edit line index
    var draft by remember { mutableStateOf("") }
    var showHint by remember { mutableStateOf(false) }

    val wrong = result.status == CheckStatus.Wrong
    val editableLines = remember(result) { result.lines }
    val circleBox = remember(result) { result.resolveWrongCircleBox() }

    val formattedReason = remember(result.reason) { MathText.format(result.reason) }
    val formattedExpected = remember(result.expectedStep) { MathText.format(result.expectedStep) }
    val formattedPractice = remember(result.practiceProblem) { MathText.format(result.practiceProblem) }
    val formattedHint = remember(result.practiceHint) { MathText.format(result.practiceHint) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Paper)
    ) {
        val available = maxHeight
        Layout(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = available),
            content = {
                // Top photo pane: LOCKED, exact ML Kit bounding-box red pen loop around the mistake.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Ink)
                ) {
                    if (bitmap != null) {
                        AnnotatedMistakePhoto(
                            bitmap = bitmap,
                            circleBox = if (wrong) circleBox else null,
                            modifier = Modifier.matchParentSize()
                        )
                    }

                    // Top-left brand mark pill
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(top = 14.dp, start = 18.dp)
                            .clip(CircleShape)
                            .background(Ink.copy(alpha = 0.72f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        RedPenMark(size = 20.dp, lineColor = Yellow, loopColor = Red)
                        Text(
                            when {
                                wrong && circleBox != null -> "Mistake circled"
                                wrong -> "Mistake found"
                                result.status == CheckStatus.Correct -> "Verified"
                                else -> "Retake"
                            },
                            color = Paper,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        )
                    }

                    // Top-right "New photo" camera pill
                    CameraControl(
                        "New photo",
                        onNewPhoto,
                        Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 12.dp, end = 20.dp)
                            .size(48.dp)
                    )
                }

                // Bottom verdict + recognised lines + actions panel
                Column(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 24.dp, end = 24.dp, top = 26.dp, bottom = 24.dp)
                ) {
                    if (wrong) {
                        val lineNum = result.firstWrongLine ?: 1
                        Text(
                            "Line $lineNum",
                            modifier = Modifier.semantics { heading() },
                            color = Ink,
                            style = Hero.copy(fontFamily = Orbitron, fontSize = 40.sp, lineHeight = 44.sp)
                        )
                        Spacer(Modifier.height(6.dp))
                        // Red pen underline flourish
                        Canvas(Modifier.fillMaxWidth(0.45f).height(8.dp)) {
                            val stroke = Path().apply {
                                moveTo(0f, size.height * 0.7f)
                                cubicTo(
                                    size.width * 0.3f, size.height * 0.2f,
                                    size.width * 0.7f, size.height * 0.9f,
                                    size.width, size.height * 0.2f
                                )
                            }
                            drawPath(stroke, Red, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            formattedReason,
                            color = Ink,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (formattedExpected.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .clip(BlockShape)
                                    .background(Ink)
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Should be",
                                    color = Yellow,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    formattedExpected,
                                    color = Paper,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    } else {
                        val title = if (result.status == CheckStatus.Correct) {
                            "Every line checks out."
                        } else {
                            "I couldn't read that clearly."
                        }
                        Text(
                            title,
                            modifier = Modifier.semantics { heading() },
                            color = Ink,
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            formattedReason,
                            color = Ink.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }

                    if (editableLines.isNotEmpty()) {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            "Recognised lines (tap to fix & recheck)",
                            color = Grey,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            editableLines.forEachIndexed { index, line ->
                                // ONLY highlight the single first wrong line!
                                val isWrongLine = wrong && line.number == result.firstWrongLine
                                val formattedLine = remember(line.text) { MathText.format(line.text) }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(BlockShape)
                                        .background(White)
                                        .then(
                                            if (isWrongLine) Modifier.border(2.5.dp, Red, BlockShape)
                                            else Modifier
                                        )
                                        .clickable {
                                            draft = formattedLine
                                            sheet = index
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .background(if (isWrongLine) Red else Ink, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            "${line.number}",
                                            color = if (isWrongLine) White else Yellow,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.sp
                                            )
                                        )
                                    }
                                    Text(
                                        formattedLine.ifBlank { "Unreadable line" },
                                        color = if (formattedLine.isBlank()) Grey else Ink,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))
                    Action(
                        "Try one",
                        {
                            showHint = false
                            sheet = -1
                        },
                        Modifier.fillMaxWidth()
                    )
                }
            }
        ) { children, constraints ->
            val panel = children[1].measure(constraints.copy(minHeight = 0))
            val photoHeight = (constraints.minHeight - panel.height).coerceAtLeast(280.dp.roundToPx())
            val photo = children[0].measure(
                constraints.copy(minHeight = photoHeight, maxHeight = photoHeight)
            )
            layout(constraints.maxWidth, photo.height + panel.height) {
                photo.placeRelative(0, 0)
                panel.placeRelative(0, photo.height)
            }
        }
    }

    val active = sheet
    if (active == -1) {
        BottomPanel(null, { sheet = null }) {
            Text(
                formattedPractice,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { heading() },
                color = Ink,
                textAlign = TextAlign.Center,
                style = Hero.copy(fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.8).sp)
            )
            Spacer(Modifier.height(16.dp))
            if (showHint) {
                Text(
                    formattedHint,
                    color = Ink.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                Action("Show hint", { showHint = true }, Modifier.fillMaxWidth(), primary = false)
            }
        }
    } else if (active != null && active in editableLines.indices) {
        BottomPanel("Edit line ${editableLines[active].number}", { sheet = null }) {
            TextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Recognised text") },
                singleLine = true,
                shape = BlockShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = White,
                    unfocusedContainerColor = White,
                    focusedIndicatorColor = Ink,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action("Cancel", { sheet = null }, Modifier.weight(1f), primary = false)
                Action(
                    "Save & recheck",
                    {
                        if (draft.isNotBlank()) {
                            val updated = editableLines.mapIndexed { idx, line ->
                                if (idx == active) draft.trim() else MathText.format(line.text)
                            }
                            sheet = null
                            onRecheckLines(updated)
                        }
                    },
                    Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Renders the auto-oriented notebook photo using ContentScale.Fit (never crops equations)
 * and draws a LOCKED, crisp, transparent hand-drawn red pen loop directly around `circleBox`.
 */
@Composable
private fun AnnotatedMistakePhoto(
    bitmap: Bitmap,
    circleBox: NormalizedBox?,
    modifier: Modifier = Modifier
) {
    val reduced = rememberReducedMotion()
    val reveal = remember { Animatable(0f) }

    LaunchedEffect(circleBox, reduced) {
        if (circleBox == null) {
            reveal.snapTo(0f)
        } else if (reduced) {
            reveal.snapTo(1f)
        } else {
            reveal.snapTo(0f)
            reveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing)
            )
        }
    }

    Box(modifier) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Checked notebook photo with circled mistake",
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Fit
        )

        if (circleBox != null) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val fitRect = computeFitRect(
                    bitmap.width.toFloat(),
                    bitmap.height.toFloat(),
                    size.width,
                    size.height
                )

                val padX = 14.dp.toPx()
                val padY = 9.dp.toPx()
                val left = (fitRect.left + circleBox.left * fitRect.width - padX).coerceAtLeast(fitRect.left + 2.dp.toPx())
                val right = (fitRect.left + circleBox.right * fitRect.width + padX).coerceAtMost(fitRect.right - 2.dp.toPx())
                val top = (fitRect.top + circleBox.top * fitRect.height - padY).coerceAtLeast(fitRect.top + 2.dp.toPx())
                val bottom = (fitRect.top + circleBox.bottom * fitRect.height + padY).coerceAtMost(fitRect.bottom - 2.dp.toPx())

                val w = (right - left).coerceAtLeast(42.dp.toPx())
                val h = (bottom - top).coerceAtLeast(28.dp.toPx())

                // Crisp transparent hand-drawn red pen loop (NO muddy pink fill covering handwriting)
                val loopPath = Path().apply {
                    moveTo(left + w * 0.82f, top + h * 0.06f)
                    cubicTo(
                        left + w * 0.45f, top - h * 0.08f,
                        left - w * 0.02f, top + h * 0.10f,
                        left - w * 0.01f, top + h * 0.52f
                    )
                    cubicTo(
                        left + w * 0.01f, top + h * 0.96f,
                        left + w * 0.42f, bottom + h * 0.08f,
                        left + w * 0.84f, top + h * 0.88f
                    )
                    cubicTo(
                        right + w * 0.05f, top + h * 0.72f,
                        right + w * 0.04f, top + h * 0.16f,
                        left + w * 0.74f, top + h * 0.04f
                    )
                    cubicTo(
                        left + w * 0.56f, top + h * 0.01f,
                        left + w * 0.40f, top + h * 0.06f,
                        left + w * 0.30f, top + h * 0.11f
                    )
                }

                val measure = PathMeasure().apply { setPath(loopPath, false) }
                val segment = Path()
                measure.getSegment(0f, measure.length * reveal.value, segment, true)

                // Clean white contrast halo + vivid red ink stroke
                drawPath(
                    segment,
                    color = White.copy(alpha = 0.72f),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    segment,
                    color = Red,
                    style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
    }
}

private fun computeFitRect(
    imgW: Float,
    imgH: Float,
    boxW: Float,
    boxH: Float
): Rect {
    if (imgW <= 0f || imgH <= 0f || boxW <= 0f || boxH <= 0f) {
        return Rect(0f, 0f, boxW, boxH)
    }
    val scale = minOf(boxW / imgW, boxH / imgH)
    val drawnW = imgW * scale
    val drawnH = imgH * scale
    val left = (boxW - drawnW) / 2f
    val top = (boxH - drawnH) / 2f
    return Rect(left, top, left + drawnW, top + drawnH)
}

@Composable
private fun BottomPanel(
    title: String?,
    dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect {
            window?.setWindowAnimations(0)
            window?.setGravity(Gravity.BOTTOM)
        }
        PanelBody(title, dismiss, content)
    }
}

@Composable
private fun PanelBody(
    title: String?,
    dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val currentDismiss by rememberUpdatedState(dismiss)
    val practice = title == null
    val swipe = if (practice) Modifier.pointerInput(Unit) {
        var distance = 0f
        detectVerticalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = { if (distance > 48.dp.toPx()) currentDismiss() }
        ) { change, delta ->
            change.consume()
            distance += delta
        }
    } else Modifier.verticalScroll(rememberScrollState())

    Box(
        Modifier
            .fillMaxWidth()
            .background(Yellow)
            .navigationBarsPadding()
            .imePadding()
            .then(swipe)
            .heightIn(min = if (practice) 260.dp else 0.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp)
        ) {
            if (title != null) {
                Text(
                    title,
                    modifier = Modifier.semantics { heading() },
                    color = Ink,
                    style = MaterialTheme.typography.headlineMedium
                )
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
        if (practice) Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .size(width = 32.dp, height = 4.dp)
                .background(Ink, CircleShape)
        )
    }
}
