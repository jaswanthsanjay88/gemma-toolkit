package com.gemmatoolkit.tools.see

import android.graphics.Bitmap
import kotlin.math.sqrt

/**
 * Code-enforced safety and image-quality policy for See.
 * Tested independently with JUnit unit tests.
 */
object SeeSafetyGuard {

    const val PATH_SAFETY_DISCLAIMER = "I can't judge if it's safe. Check with your cane or a guide."
    const val CANT_TELL_RESPONSE = "I can't tell from this picture."
    const val DARK_OR_COVERED_MESSAGE = "The camera looks dark or covered. Add light or uncover the lens and try again."
    const val BLURRY_MESSAGE = "The picture looks blurry. Hold the phone steady and try again."

    data class QualityResult(
        val isUsable: Boolean,
        val reasonMessage: String? = null
    )

    private val PATH_QUESTION_PATTERNS = listOf(
        Regex("\\bcan i (go|walk|cross|step|move|pass|proceed)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bshould i (go|walk|cross|step|move|proceed)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bis (it|the path|the way|ahead|this) (safe|clear|ok|okay)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(path|way|walkway|hallway|corridor|stairs|road|street|sidewalk)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bobstacle", RegexOption.IGNORE_CASE),
        Regex("\\bsafe to (go|walk|cross|step|move|proceed)\\b", RegexOption.IGNORE_CASE)
    )

    private val UNSAFE_ASSURANCE_PATTERNS = listOf(
        Regex("\\b(it is|it's|its|looks|seems|appears) (completely |totally |very )?(safe|clear|ok|okay|fine)\\b[^.!?]*[.!?]?", RegexOption.IGNORE_CASE),
        Regex("\\b(the )?(path|way|area|walkway|road) (is|looks|appears|seems) (completely |totally )?(clear|safe|free|open|unobstructed)\\b[^.!?]*[.!?]?", RegexOption.IGNORE_CASE),
        Regex("\\byou (can|may|should) (safely )?(go|walk|cross|step|proceed|move forward)\\b[^.!?]*[.!?]?", RegexOption.IGNORE_CASE),
        Regex("\\bgo ahead\\b[^.!?]*[.!?]?", RegexOption.IGNORE_CASE),
        Regex("\\ball clear\\b[^.!?]*[.!?]?", RegexOption.IGNORE_CASE),
        Regex("\\bno obstacles\\b[^.!?]*[.!?]?", RegexOption.IGNORE_CASE)
    )

    private val NOTHING_DETECTED_PATTERNS = listOf(
        Regex("^\\s*(nothing|none|empty|blank|unclear|unreadable)\\s*[.!?]*\\s*$", RegexOption.IGNORE_CASE),
        Regex("\\b(nothing|no object|no objects|nothing visible|nothing detected|can't see anything|cannot see anything)\\b", RegexOption.IGNORE_CASE)
    )

    fun isPathOrSafetyQuestion(question: String): Boolean {
        val q = question.trim()
        if (q.isEmpty()) return false
        return PATH_QUESTION_PATTERNS.any { it.containsMatchIn(q) }
    }

    /**
     * Checks raw luma / contrast / Laplacian-like sharpness on a small grid of pixels.
     * Works identically on hardware bitmaps (sampled via a software copy if needed).
     */
    fun assessImageQuality(bitmap: Bitmap): QualityResult {
        val sw = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else bitmap
        val gridW = 64
        val gridH = 64
        val scaled = Bitmap.createScaledBitmap(sw, gridW, gridH, true)
        val lumas = DoubleArray(gridW * gridH)
        var sum = 0.0
        for (y in 0 until gridH) {
            for (x in 0 until gridW) {
                val px = scaled.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                val luma = 0.299 * r + 0.587 * g + 0.114 * b
                lumas[y * gridW + x] = luma
                sum += luma
            }
        }
        val result = assessLumaGrid(lumas, gridW, gridH, sum)
        if (scaled !== sw && scaled !== bitmap) scaled.recycle()
        if (sw !== bitmap) sw.recycle()
        return result
    }

    /** Pure Kotlin luma grid analyzer for JVM unit testing. */
    fun assessLumaGrid(lumas: DoubleArray, width: Int, height: Int, precomputedSum: Double? = null): QualityResult {
        if (lumas.isEmpty() || width < 3 || height < 3) {
            return QualityResult(isUsable = false, reasonMessage = CANT_TELL_RESPONSE)
        }
        val sum = precomputedSum ?: lumas.sum()
        val mean = sum / lumas.size
        if (mean < 24.0) {
            return QualityResult(isUsable = false, reasonMessage = DARK_OR_COVERED_MESSAGE)
        }

        var varSum = 0.0
        for (v in lumas) {
            val d = v - mean
            varSum += d * d
        }
        val stdDev = sqrt(varSum / lumas.size)
        if (stdDev < 10.0) {
            return QualityResult(isUsable = false, reasonMessage = DARK_OR_COVERED_MESSAGE)
        }

        var lapSum = 0.0
        var lapCount = 0
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val c = lumas[y * width + x]
                val lap = lumas[(y - 1) * width + x] +
                    lumas[(y + 1) * width + x] +
                    lumas[y * width + (x - 1)] +
                    lumas[y * width + (x + 1)] -
                    4.0 * c
                lapSum += lap * lap
                lapCount++
            }
        }
        val edgeVariance = if (lapCount == 0) 0.0 else lapSum / lapCount
        if (edgeVariance < 35.0) {
            return QualityResult(isUsable = false, reasonMessage = BLURRY_MESSAGE)
        }
        return QualityResult(isUsable = true)
    }

    /**
     * Enforces See safety rules on every model response before displaying or speaking aloud.
     */
    fun enforcePolicy(rawAnswer: String, question: String): String {
        val isPath = isPathOrSafetyQuestion(question)
        var text = rawAnswer
            .replace(Regex("[*_`#]+"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()

        if (text.isBlank() || NOTHING_DETECTED_PATTERNS.any { it.containsMatchIn(text) }) {
            return if (isPath) "$CANT_TELL_RESPONSE $PATH_SAFETY_DISCLAIMER" else CANT_TELL_RESPONSE
        }

        if (isPath) {
            for (pattern in UNSAFE_ASSURANCE_PATTERNS) {
                text = pattern.replace(text, "").trim()
            }
            text = text.replace(Regex("\\s{2,}"), " ").trim()
            // Remove duplicate disclaimer if the model already included it
            val disclaimerIdx = text.indexOf(PATH_SAFETY_DISCLAIMER, ignoreCase = true)
            if (disclaimerIdx >= 0) {
                text = text.removeRange(disclaimerIdx, disclaimerIdx + PATH_SAFETY_DISCLAIMER.length).trim()
            }
            return if (text.isBlank()) {
                "$CANT_TELL_RESPONSE $PATH_SAFETY_DISCLAIMER"
            } else {
                val needsPeriod = !text.endsWith(".") && !text.endsWith("!") && !text.endsWith("?")
                val body = if (needsPeriod) "$text." else text
                "$body $PATH_SAFETY_DISCLAIMER"
            }
        }

        return text
    }
}
