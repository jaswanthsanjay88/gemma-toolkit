package com.gemmatoolkit.tools.redpen.model

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs

data class DetectedTextLine(
    val text: String,
    val box: NormalizedBox,
    val rawRect: Rect
)

data class PreparedScan(
    val uprightBitmap: Bitmap,
    val rotationAppliedDegrees: Int,
    val detectedLines: List<DetectedTextLine>
)

/**
 * Uses on-device ML Kit Text Recognition (100% offline) to:
 * 1) Automatically detect sideways/upside-down notebook photos and rotate them upright.
 * 2) Capture pixel-exact bounding boxes for every handwritten line on the page.
 * 3) Match Gemma 4 E2B's `first_wrong_line` text to its exact visual box in the photo.
 */
object LineLocator {
    private const val TAG = "LineLocator"

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun detectAndOrient(source: Bitmap): PreparedScan {
        val candidates = listOf(0, 90, 270, 180)
        var bestBitmap = source
        var bestRotation = 0
        var bestLines = emptyList<DetectedTextLine>()
        var bestScore = Double.NEGATIVE_INFINITY

        for (deg in candidates) {
            val rotated = if (deg == 0) source else rotateBitmap(source, deg)
            val result = runOcr(rotated)
            val lines = extractLines(result, rotated.width, rotated.height)
            val score = orientationScore(lines, rotated.width, rotated.height)
            Log.d(TAG, "deg=$deg lines=${lines.size} score=$score")

            if (score > bestScore) {
                if (bestBitmap !== source && bestBitmap !== rotated) {
                    bestBitmap.recycle()
                }
                bestBitmap = rotated
                bestRotation = deg
                bestLines = lines
                bestScore = score
            } else if (rotated !== source) {
                rotated.recycle()
            }

            // Fast path: 0° already looks clearly upright with horizontal lines.
            if (deg == 0 && lines.isNotEmpty() && isClearlyUpright(lines)) {
                break
            }
        }

        // Also check aspect: if 0° won with 0 lines, keep original 0° untouched.
        val sorted = bestLines.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        return PreparedScan(
            uprightBitmap = bestBitmap,
            rotationAppliedDegrees = bestRotation,
            detectedLines = sorted
        )
    }

    /**
     * Finds the exact pixel-accurate bounding box of the wrong line using ML Kit detections.
     */
    fun matchWrongBox(
        wrongLineText: String?,
        wrongLineNumber: Int?,
        allGemmaLines: List<MathLine>,
        detectedLines: List<DetectedTextLine>
    ): NormalizedBox? {
        if (detectedLines.isEmpty()) return null

        val targetRaw = wrongLineText?.takeIf { it.isNotBlank() }
            ?: wrongLineNumber?.let { num -> allGemmaLines.firstOrNull { it.number == num }?.text }
            ?: return detectedLines.getOrNull(((wrongLineNumber ?: 1) - 1).coerceIn(0, detectedLines.lastIndex))?.box

        val totalGemma = allGemmaLines.size.coerceAtLeast(1)
        val expectedNorm = if (wrongLineNumber != null) {
            ((wrongLineNumber - 1).toFloat() / (totalGemma - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        } else null

        val targetCanon = canonicalize(targetRaw)
        if (targetCanon.isNotEmpty()) {
            var bestLine: DetectedTextLine? = null
            var bestScore = 0.0
            var bestTextSim = 0.0
            detectedLines.forEachIndexed { idx, line ->
                val candCanon = canonicalize(line.text)
                if (candCanon.isEmpty()) return@forEachIndexed
                val textSim = similarity(targetCanon, candCanon)
                // Position tie-break so repeated algebra steps (e.g. sharing "x2" and "=16")
                // match the correct row instead of jumping to Line 1.
                val posScore = if (expectedNorm != null && detectedLines.size > 1) {
                    val candNorm = idx.toFloat() / (detectedLines.size - 1).toFloat()
                    1.0 - abs(expectedNorm - candNorm).toDouble()
                } else 0.5
                val combined = textSim * 0.72 + posScore * 0.28
                if (combined > bestScore) {
                    bestScore = combined
                    bestTextSim = textSim
                    bestLine = line
                }
            }
            if (bestLine != null && bestTextSim >= 0.25) {
                Log.i(TAG, "Matched wrong line #$wrongLineNumber '$targetRaw' -> '${bestLine!!.text}' (textSim=$bestTextSim combined=$bestScore) box=${bestLine!!.box}")
                return bestLine!!.box
            }
        }

        // Secondary fallback: align by vertical position / index if counts roughly match.
        val idx = ((wrongLineNumber ?: totalGemma) - 1).coerceIn(0, totalGemma - 1)
        val mappedIdx = if (detectedLines.size == totalGemma) {
            idx
        } else if (wrongLineNumber == totalGemma) {
            detectedLines.lastIndex
        } else {
            ((idx.toFloat() / totalGemma.toFloat()) * detectedLines.size)
                .toInt()
                .coerceIn(0, detectedLines.lastIndex)
        }
        Log.i(TAG, "Fallback matched wrong line #$wrongLineNumber -> index $mappedIdx '${detectedLines[mappedIdx].text}' box=${detectedLines[mappedIdx].box}")
        return detectedLines[mappedIdx].box
    }

    private suspend fun runOcr(bitmap: Bitmap): Text? = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { text ->
                if (cont.isActive) cont.resume(text)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private fun extractLines(result: Text?, imgW: Int, imgH: Int): List<DetectedTextLine> {
        if (result == null || imgW <= 0 || imgH <= 0) return emptyList()
        val out = mutableListOf<DetectedTextLine>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isEmpty()) continue
                val box = NormalizedBox(
                    top = (rect.top.toFloat() / imgH).coerceIn(0f, 1f),
                    left = (rect.left.toFloat() / imgW).coerceIn(0f, 1f),
                    bottom = (rect.bottom.toFloat() / imgH).coerceIn(0f, 1f),
                    right = (rect.right.toFloat() / imgW).coerceIn(0f, 1f)
                )
                if (box.isValid()) {
                    out.add(DetectedTextLine(text = text, box = box, rawRect = rect))
                }
            }
        }
        return out
    }

    private fun isClearlyUpright(lines: List<DetectedTextLine>): Boolean {
        val horizontalCount = lines.count { it.rawRect.width() >= it.rawRect.height() * 1.4f }
        val mathChars = lines.sumOf { line ->
            line.text.count { it in "=+-*/()^0123456789xyzXYZ" }
        }
        return lines.size >= 2 && horizontalCount >= lines.size - 0 && mathChars >= 6
    }

    private fun orientationScore(lines: List<DetectedTextLine>, imgW: Int, imgH: Int): Double {
        if (lines.isEmpty()) return -1.0
        var total = 0.0
        for (line in lines) {
            val w = line.rawRect.width().coerceAtLeast(1)
            val h = line.rawRect.height().coerceAtLeast(1)
            val aspect = w.toDouble() / h.toDouble()
            val horizontalBonus = if (aspect > 1.3) aspect.coerceAtMost(8.0) * 3.0 else -6.0
            val mathChars = line.text.count { it in "=+-*/()^0123456789xyzXYZ" }
            val alnum = line.text.count { it.isLetterOrDigit() }
            total += horizontalBonus + mathChars * 2.0 + alnum * 0.5
        }
        // Slight preference for lines stacked vertically with readable spacing.
        val avgLeftDiff = if (lines.size >= 2) {
            lines.zipWithNext().map { abs(it.second.box.left - it.first.box.left) }.average()
        } else 0.0
        if (avgLeftDiff < 0.25 && lines.size >= 2) total += 4.0
        return total
    }

    private fun canonicalize(s: String): String {
        return s.lowercase()
            .replace("$", "")
            .replace("²", "2")
            .replace("³", "3")
            .replace("×", "x")
            .replace("*", "x")
            .replace("−", "-")
            .replace("–", "-")
            .replace("^", "")
            .replace(" ", "")
            .replace("{", "")
            .replace("}", "")
            .filter { it.isLetterOrDigit() || it in "+-=()." }
    }

    private fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) {
            val ratio = minOf(a.length, b.length).toDouble() / maxOf(a.length, b.length).toDouble()
            return 0.65 + 0.35 * ratio
        }
        if (a.length < 2 || b.length < 2) return 0.0
        val bigramsA = a.windowed(2).groupingBy { it }.eachCount()
        val bigramsB = b.windowed(2).groupingBy { it }.eachCount()
        var overlap = 0
        for ((bg, countA) in bigramsA) {
            val countB = bigramsB[bg] ?: 0
            overlap += minOf(countA, countB)
        }
        return (2.0 * overlap) / (a.length - 1 + b.length - 1).toDouble()
    }

    private fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }
}
