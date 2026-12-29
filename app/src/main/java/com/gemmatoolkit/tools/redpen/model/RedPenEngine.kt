package com.gemmatoolkit.tools.redpen.model

import android.util.Log
import com.gemmatoolkit.core.inference.LiteRtEngine
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

class RedPenEngine(private val sharedEngine: LiteRtEngine) {
    val backendLabel: StateFlow<String> = sharedEngine.activeModelLabel

    val isLoaded: Boolean
        get() = sharedEngine.isInitialized

    suspend fun ensureInitialized(
        modelFile: File,
        onStatus: (String) -> Unit = {}
    ): Result<Unit> {
        val spec = sharedEngine.currentSpec()
            ?: return Result.failure(IllegalStateException("No model selected."))
        return sharedEngine.ensureInitialized(spec, modelFile, onStatus)
    }

    suspend fun checkImage(
        modelFile: File,
        preparedImageFile: File,
        detectedOcrLines: List<DetectedTextLine>,
        onStatus: (String) -> Unit,
        onStreamChunk: (String) -> Unit
    ): Result<MathCheckResult> = withContext(Dispatchers.IO) {
        val spec = sharedEngine.currentSpec()
        sharedEngine.withEngine(spec = spec, modelFile = modelFile, onStatus = onStatus) { activeEngine ->
            onStatus("Reading handwriting…")
            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(SYSTEM_PROMPT),
                samplerConfig = SamplerConfig(
                    topK = 20,
                    topP = 0.85,
                    temperature = 0.05,
                    seed = 42
                ),
                maxOutputToken = 768,
                thinkingConfig = ThinkingConfig(enableThinking = false)
            )

            val ocrHint = if (detectedOcrLines.isNotEmpty()) {
                val rows = detectedOcrLines.mapIndexed { idx, line ->
                    "  ${idx + 1}. ${line.text}"
                }.joinToString("\n")
                "\nRough OCR line count hint (trust the photo if superscripts/symbols differ):\n$rows\n"
            } else ""

            val prompt = """
                Read every handwritten math line in this photo from top to bottom. Do not skip Line 1.
                $ocrHint
                Check each step mathematically, compute what the first wrong line SHOULD be, and put it in "expected".
                Return ONLY the valid JSON object using plain Unicode math (NO $ signs, NO LaTeX).
            """.trimIndent()

            val output = StringBuilder()
            activeEngine.createConversation(convConfig).use { conversation ->
                val messageContents = Contents.of(
                    Content.ImageFile(preparedImageFile.absolutePath),
                    Content.Text(prompt)
                )
                var firstToken = true
                conversation.sendMessageAsync(messageContents).collect { msg ->
                    val chunk = msg.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                    if (chunk.isNotEmpty()) {
                        if (firstToken) {
                            firstToken = false
                            onStatus("Checking each step…")
                        }
                        output.append(chunk)
                        onStreamChunk(output.toString())
                    }
                }
            }
            val raw = output.toString()
            Log.d(TAG, "Raw model output: $raw")
            val parsed = MathCheckResult.parse(raw)
            // Ground the red circle using pixel-exact ML Kit line bounding boxes!
            val exactWrongBox = if (parsed.status == CheckStatus.Wrong) {
                val wrongLineText = parsed.firstWrongLine
                    ?.let { num -> parsed.lines.firstOrNull { it.number == num }?.text }
                LineLocator.matchWrongBox(
                    wrongLineText = wrongLineText,
                    wrongLineNumber = parsed.firstWrongLine,
                    allGemmaLines = parsed.lines,
                    detectedLines = detectedOcrLines
                ) ?: parsed.wrongBox
            } else null

            val groundedLines = parsed.lines.map { line ->
                val matched = if (detectedOcrLines.isNotEmpty()) {
                    LineLocator.matchWrongBox(
                        wrongLineText = line.text,
                        wrongLineNumber = line.number,
                        allGemmaLines = parsed.lines,
                        detectedLines = detectedOcrLines
                    )
                } else line.box
                line.copy(box = matched)
            }

            parsed.copy(
                lines = groundedLines,
                wrongBox = exactWrongBox
            )
        }
    }

    suspend fun checkEditedLines(
        modelFile: File,
        lines: List<String>,
        previousBoxes: Map<Int, NormalizedBox>,
        detectedOcrLines: List<DetectedTextLine>,
        onStatus: (String) -> Unit,
        onStreamChunk: (String) -> Unit
    ): Result<MathCheckResult> = withContext(Dispatchers.IO) {
        val spec = sharedEngine.currentSpec()
        sharedEngine.withEngine(spec = spec, modelFile = modelFile, onStatus = onStatus) { activeEngine ->
            onStatus("Rechecking edited lines…")
            val numbered = lines.mapIndexed { idx, line ->
                "Line ${idx + 1}: $line"
            }.joinToString("\n")

            val convConfig = ConversationConfig(
                systemInstruction = Contents.of(SYSTEM_PROMPT),
                samplerConfig = SamplerConfig(
                    topK = 20,
                    topP = 0.85,
                    temperature = 0.05,
                    seed = 42
                ),
                maxOutputToken = 512,
                thinkingConfig = ThinkingConfig(enableThinking = false)
            )

            val output = StringBuilder()
            activeEngine.createConversation(convConfig).use { conversation ->
                val prompt = """
                    Verify these math solution steps line by line:
                    $numbered

                    Compute what the first wrong step SHOULD be in "expected".
                    Return ONLY the valid JSON object using plain Unicode math (NO $ signs, NO LaTeX).
                """.trimIndent()
                conversation.sendMessageAsync(prompt).collect { msg ->
                    val chunk = msg.contents.contents
                        .filterIsInstance<Content.Text>()
                        .joinToString("") { it.text }
                    if (chunk.isNotEmpty()) {
                        output.append(chunk)
                        onStreamChunk(output.toString())
                    }
                }
            }
            val parsed = MathCheckResult.parse(output.toString())
            val mergedLines = parsed.lines.map { line ->
                val box = previousBoxes[line.number]
                    ?: LineLocator.matchWrongBox(line.text, line.number, parsed.lines, detectedOcrLines)
                line.copy(box = box)
            }
            val wrongBox = if (parsed.status == CheckStatus.Wrong) {
                parsed.firstWrongLine?.let { previousBoxes[it] }
                    ?: LineLocator.matchWrongBox(
                        wrongLineText = parsed.firstWrongLine?.let { num -> parsed.lines.firstOrNull { it.number == num }?.text },
                        wrongLineNumber = parsed.firstWrongLine,
                        allGemmaLines = parsed.lines,
                        detectedLines = detectedOcrLines
                    )
            } else null
            parsed.copy(lines = mergedLines, wrongBox = wrongBox)
        }
    }

    fun close() {
        // Shared engine stays alive across tools; toolkit owns lifecycle.
    }

    companion object {
        private const val TAG = "RedPenEngine"

        private val SYSTEM_PROMPT = """
            You are RedPen, an accurate math teacher checking a student's handwritten work step by step.
            Respond with ONLY a single valid JSON object (no markdown fences, no extra text):
            {
              "status": "wrong" | "correct" | "unreadable",
              "lines": [
                {"number": 1, "text": "(x + 2)² = 16", "correct": true}
              ],
              "first_wrong_line": 3,
              "expected": "x² + 4x + 4 = 16",
              "reason": "When expanding (x + 2)(x + 2), you missed the middle term 4x.",
              "practice_problem": "Expand (x + 3)²",
              "practice_hint": "Use (a + b)² = a² + 2ab + b²."
            }
            CRITICAL RULES:
            - NEVER use LaTeX or $ signs. Use plain Unicode symbols: ², ³, ×, ÷, ·, √, ±, ≠, ≤, ≥.
            - Include EVERY line from the photo starting at Line 1. Do NOT skip the problem statement on Line 1.
            - Only mark the FIRST mathematically invalid line and later wrong lines with "correct": false. Earlier valid steps MUST have "correct": true.
            - Always double-check algebra carefully: (x + a)² = x² + 2ax + a² (NOT x² + a²).
            - Fill "expected" with the correct version of the first wrong line BEFORE writing "reason".
            - Set "first_wrong_line" and "expected" to null when status is "correct" or "unreadable".
            - Keep "reason" to ONE crisp, accurate sentence with zero contradictions.
        """.trimIndent()
    }
}
