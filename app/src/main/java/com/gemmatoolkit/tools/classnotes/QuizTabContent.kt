package com.gemmatoolkit.tools.classnotes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gemmatoolkit.core.theme.ToolkitThemeAccess
import com.gemmatoolkit.core.theme.rememberReducedMotion
import com.gemmatoolkit.core.ui.CheckIcon
import com.gemmatoolkit.core.ui.CrossIcon

@Composable
fun QuizTabContent(
    quizPack: QuizPack?,
    isGenerating: Boolean,
    errorMessage: String?,
    onGenerate: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens

    if (isGenerating) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Building quiz from your transcript…",
                color = tokens.foreground,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(CircleShape),
                color = tokens.accent,
                trackColor = tokens.hairline,
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp
            )
        }
        return
    }

    if (quizPack == null || quizPack.questions.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Quiz & flashcards",
                color = tokens.foreground,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = errorMessage
                    ?: "Creates 5 to 10 multiple-choice questions and flashcards using only what was said in the transcript.",
                color = tokens.muted,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onGenerate,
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
                Text("Generate quiz", style = MaterialTheme.typography.labelLarge)
            }
        }
        return
    }

    var mode by remember { mutableIntStateOf(0) } // 0 = Quiz, 1 = Flashcards

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact pill mode switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { mode = 0 },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (mode == 0) tokens.foreground else tokens.itemContainer,
                    contentColor = if (mode == 0) tokens.sheetBackground else tokens.foreground
                )
            ) {
                Text("Quiz (${quizPack.questions.size})", style = MaterialTheme.typography.labelLarge)
            }
            Button(
                onClick = { mode = 1 },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (mode == 1) tokens.foreground else tokens.itemContainer,
                    contentColor = if (mode == 1) tokens.sheetBackground else tokens.foreground
                )
            ) {
                Text("Flashcards (${quizPack.flashcards.size})", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (mode == 0) {
            MultipleChoiceRunner(questions = quizPack.questions, onRegenerate = onGenerate)
        } else {
            FlashcardDeck(cards = quizPack.flashcards)
        }
    }
}

@Composable
private fun MultipleChoiceRunner(
    questions: List<QuizQuestion>,
    onRegenerate: () -> Unit
) {
    val tokens = ToolkitThemeAccess.tokens
    var activeQuestions by remember(questions) { mutableStateOf(questions) }
    var currentIndex by remember(activeQuestions) { mutableIntStateOf(0) }
    var selectedOption by remember(activeQuestions, currentIndex) { mutableIntStateOf(-1) }
    var wrongOnes by remember(activeQuestions) { mutableStateOf<List<QuizQuestion>>(emptyList()) }
    var correctCount by remember(activeQuestions) { mutableIntStateOf(0) }
    var finished by remember(activeQuestions) { mutableStateOf(false) }

    if (finished) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "$correctCount / ${activeQuestions.size}",
                color = tokens.foreground,
                style = MaterialTheme.typography.displayLarge,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (wrongOnes.isEmpty()) "You got every question right." else "${wrongOnes.size} to review.",
                color = tokens.muted,
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(28.dp))
            if (wrongOnes.isNotEmpty()) {
                Button(
                    onClick = {
                        activeQuestions = wrongOnes
                        wrongOnes = emptyList()
                        currentIndex = 0
                        selectedOption = -1
                        correctCount = 0
                        finished = false
                    },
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
                    Text("Retry wrong ones", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(8.dp))
            }
            TextButton(
                onClick = {
                    activeQuestions = questions
                    wrongOnes = emptyList()
                    currentIndex = 0
                    selectedOption = -1
                    correctCount = 0
                    finished = false
                }
            ) {
                Text("Restart quiz", color = tokens.foreground, style = MaterialTheme.typography.labelLarge)
            }
            TextButton(onClick = onRegenerate) {
                Text("Regenerate", color = tokens.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }

    val q = activeQuestions[currentIndex]
    val answered = selectedOption >= 0
    val progress = ((currentIndex + if (answered) 1 else 0).toFloat() / activeQuestions.size.coerceAtLeast(1).toFloat())
        .coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Question ${currentIndex + 1} of ${activeQuestions.size}",
            color = tokens.muted,
            style = MaterialTheme.typography.labelSmall
        )
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape),
            color = tokens.accent,
            trackColor = tokens.hairline,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = q.question,
            color = tokens.foreground,
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(4.dp))

        q.options.forEachIndexed { idx, opt ->
            val isSelected = idx == selectedOption
            val isCorrect = idx == q.correctIndex
            val borderMod = when {
                answered && isCorrect -> Modifier.border(2.dp, tokens.foreground, RoundedCornerShape(16.dp))
                answered && isSelected && !isCorrect -> Modifier.border(2.dp, tokens.muted, RoundedCornerShape(16.dp))
                else -> Modifier
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .then(borderMod)
                    .clickable(enabled = !answered, role = Role.Button) {
                        selectedOption = idx
                        if (idx == q.correctIndex) correctCount++
                        else wrongOnes = wrongOnes + q
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = buildString {
                            append(opt)
                            if (answered && isCorrect) append(". Correct answer.")
                            else if (answered && isSelected) append(". Incorrect.")
                        }
                    },
                shape = RoundedCornerShape(16.dp),
                color = tokens.itemContainer,
                tonalElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = opt,
                        color = tokens.foreground,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    if (answered && (isCorrect || isSelected)) {
                        Spacer(Modifier.width(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (isCorrect) {
                                CheckIcon(tint = tokens.foreground, modifier = Modifier.size(18.dp))
                                Text("Correct", color = tokens.foreground, style = MaterialTheme.typography.labelSmall)
                            } else {
                                CrossIcon(tint = tokens.muted, modifier = Modifier.size(18.dp))
                                Text("Wrong", color = tokens.muted, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        if (answered) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = tokens.headerBackground,
                tonalElevation = 0.dp
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (selectedOption == q.correctIndex) "Right — ${q.explanation}" else "Wrong — ${q.explanation}",
                        color = tokens.foreground,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Source: \"${q.sourceLine}\"",
                        color = tokens.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Button(
                onClick = {
                    if (currentIndex + 1 < activeQuestions.size) {
                        currentIndex++
                        selectedOption = -1
                    } else {
                        finished = true
                    }
                },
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
                Text(
                    if (currentIndex + 1 < activeQuestions.size) "Next" else "See score",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun FlashcardDeck(cards: List<Flashcard>) {
    val tokens = ToolkitThemeAccess.tokens
    val reducedMotion = rememberReducedMotion()
    if (cards.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("No flashcards were generated for this transcript.", color = tokens.muted, style = MaterialTheme.typography.bodyLarge)
        }
        return
    }

    var index by remember(cards) { mutableIntStateOf(0) }
    var flipped by remember(index) { mutableStateOf(false) }

    val rotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 320),
        label = "flashcardFlip"
    )
    val card = cards[index]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Card ${index + 1} of ${cards.size} · Tap to flip",
            color = tokens.muted,
            style = MaterialTheme.typography.labelSmall
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 20.dp)
                .graphicsLayer {
                    rotationY = rotation
                    cameraDistance = 12f * density
                }
                .clickable(role = Role.Button) { flipped = !flipped }
                .semantics {
                    contentDescription = if (flipped) "Back: ${card.back}. Source: ${card.sourceLine}. Tap to flip."
                    else "Front: ${card.front}. Tap to reveal answer."
                },
            shape = RoundedCornerShape(28.dp),
            color = tokens.itemContainer,
            tonalElevation = 0.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(28.dp)
                    .graphicsLayer {
                        // Un-mirror text on the back face
                        if (rotation > 90f) rotationY = 180f
                    },
                contentAlignment = Alignment.Center
            ) {
                if (rotation <= 90f) {
                    Text(
                        text = card.front,
                        color = tokens.foreground,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.headlineMedium
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = card.back,
                            color = tokens.foreground,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Source: \"${card.sourceLine}\"",
                            color = tokens.muted,
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { if (index > 0) index-- },
                enabled = index > 0,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.itemContainer,
                    contentColor = tokens.foreground
                )
            ) {
                Text("Previous", style = MaterialTheme.typography.labelLarge)
            }
            Button(
                onClick = { if (index + 1 < cards.size) index++ },
                enabled = index + 1 < cards.size,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp),
                shape = CircleShape,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = tokens.onAccent
                )
            ) {
                Text("Next", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
