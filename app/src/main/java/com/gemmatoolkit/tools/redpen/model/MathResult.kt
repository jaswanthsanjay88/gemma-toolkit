package com.gemmatoolkit.tools.redpen.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Normalized bounding box in image space (0f..1f).
 */
data class NormalizedBox(
    val top: Float,
    val left: Float,
    val bottom: Float,
    val right: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun isValid(): Boolean =
        top in 0f..1f && left in 0f..1f &&
            bottom in 0f..1f && right in 0f..1f &&
            width >= 0.04f && height >= 0.02f

    companion object {
        fun fromJsonArray(arr: JSONArray?): NormalizedBox? {
            if (arr == null || arr.length() < 4) return null
            val raw0 = arr.optDouble(0, Double.NaN)
            val raw1 = arr.optDouble(1, Double.NaN)
            val raw2 = arr.optDouble(2, Double.NaN)
            val raw3 = arr.optDouble(3, Double.NaN)
            if (raw0.isNaN() || raw1.isNaN() || raw2.isNaN() || raw3.isNaN()) return null

            val maxVal = maxOf(raw0, raw1, raw2, raw3)
            val scale = if (maxVal > 1.5) 1000.0 else 1.0
            val ymin = (minOf(raw0, raw2) / scale).toFloat().coerceIn(0f, 1f)
            val ymax = (maxOf(raw0, raw2) / scale).toFloat().coerceIn(0f, 1f)
            val xmin = (minOf(raw1, raw3) / scale).toFloat().coerceIn(0f, 1f)
            val xmax = (maxOf(raw1, raw3) / scale).toFloat().coerceIn(0f, 1f)

            val candidate = NormalizedBox(top = ymin, left = xmin, bottom = ymax, right = xmax)
            return candidate.takeIf { it.isValid() }
        }
    }
}

data class MathLine(
    val number: Int,
    val text: String,
    val correct: Boolean,
    val box: NormalizedBox? = null
)

enum class CheckStatus {
    Wrong, Correct, Unreadable
}

data class MathCheckResult(
    val status: CheckStatus,
    val lines: List<MathLine>,
    val firstWrongLine: Int?,
    val wrongBox: NormalizedBox? = null,
    val expectedStep: String = "",
    val reason: String,
    val practiceProblem: String,
    val practiceHint: String,
    val rawOutput: String = ""
) {
    /**
     * Returns ONLY the exact detected mistake box (from ML Kit text alignment or Gemma).
     * Never invents a fake floating oval when no box was found.
     */
    fun resolveWrongCircleBox(): NormalizedBox? {
        if (status != CheckStatus.Wrong) return null
        if (wrongBox != null && wrongBox.isValid()) return wrongBox
        val targetLine = firstWrongLine ?: return null
        val lineBox = lines.firstOrNull { it.number == targetLine }?.box
        return lineBox?.takeIf { it.isValid() }
    }

    companion object {
        fun parse(raw: String): MathCheckResult {
            val cleaned = extractJsonObject(raw)
            if (cleaned != null) {
                try {
                    val obj = JSONObject(cleaned)
                    val statusStr = obj.optString("status", "").lowercase().trim()
                    val linesArr = obj.optJSONArray("lines") ?: JSONArray()
                    val parsedLines = mutableListOf<MathLine>()
                    for (i in 0 until linesArr.length()) {
                        val item = linesArr.optJSONObject(i) ?: continue
                        val num = item.optInt("number", i + 1)
                        val text = item.optString("text", "").trim()
                        val correct = item.optBoolean("correct", true)
                        val box = NormalizedBox.fromJsonArray(item.optJSONArray("box"))
                        parsedLines.add(MathLine(num, text, correct, box))
                    }

                    val firstWrongRaw = if (obj.isNull("first_wrong_line")) null
                    else obj.optInt("first_wrong_line", -1).takeIf { it > 0 }

                    val firstWrong = firstWrongRaw
                        ?: parsedLines.firstOrNull { !it.correct && it.text.isNotBlank() }?.number

                    val wrongBox = NormalizedBox.fromJsonArray(obj.optJSONArray("wrong_box"))

                    val status = when {
                        statusStr == "unreadable" -> CheckStatus.Unreadable
                        statusStr == "correct" && firstWrong == null -> CheckStatus.Correct
                        statusStr == "wrong" || firstWrong != null -> CheckStatus.Wrong
                        parsedLines.isEmpty() -> CheckStatus.Unreadable
                        parsedLines.any { it.text.isBlank() } -> CheckStatus.Unreadable
                        else -> CheckStatus.Correct
                    }

                    val expectedStep = if (obj.isNull("expected")) "" else obj.optString("expected", "").trim()

                    val reason = obj.optString("reason", "").trim().ifBlank {
                        when (status) {
                            CheckStatus.Wrong -> "Check the circled step above."
                            CheckStatus.Correct -> "Every step follows cleanly."
                            CheckStatus.Unreadable -> "Try retaking with brighter light and flat paper."
                        }
                    }

                    val practiceProblem = obj.optString("practice_problem", "").trim()
                        .ifBlank { "Expand (x + 3)²" }
                    val practiceHint = obj.optString("practice_hint", "").trim()
                        .ifBlank { "Double-check every term before simplifying." }

                    return MathCheckResult(
                        status = status,
                        lines = parsedLines,
                        firstWrongLine = if (status == CheckStatus.Wrong) firstWrong else null,
                        wrongBox = if (status == CheckStatus.Wrong) wrongBox else null,
                        expectedStep = expectedStep,
                        reason = reason,
                        practiceProblem = practiceProblem,
                        practiceHint = practiceHint,
                        rawOutput = raw
                    )
                } catch (_: Exception) {
                    // Fall through to plain text fallback.
                }
            }

            val trimmed = raw.trim()
            val lower = trimmed.lowercase()
            val lineMatch = Regex("line\\s*(\\d+)", RegexOption.IGNORE_CASE).find(trimmed)
            val lineNum = lineMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            val status = when {
                trimmed.isBlank() || lower.contains("unreadable") || lower.contains("cannot read") || lower.contains("can't read") ->
                    CheckStatus.Unreadable
                lineNum != null || lower.contains("wrong") || lower.contains("mistake") || lower.contains("error") || lower.contains("incorrect") ->
                    CheckStatus.Wrong
                lower.contains("correct") || lower.contains("checks out") ->
                    CheckStatus.Correct
                else -> CheckStatus.Unreadable
            }
            val firstSentence = trimmed
                .replace(Regex("```[a-zA-Z]*"), "")
                .replace("```", "")
                .trim()
                .take(180)
                .ifBlank { "I couldn't clearly read that photo. Try again with brighter light." }

            return MathCheckResult(
                status = status,
                lines = emptyList(),
                firstWrongLine = if (status == CheckStatus.Wrong) (lineNum ?: 1) else null,
                wrongBox = null,
                expectedStep = "",
                reason = firstSentence,
                practiceProblem = "Try another line-by-line check",
                practiceHint = "Keep each step on its own line so Gemma can verify it easily.",
                rawOutput = raw
            )
        }

        private fun extractJsonObject(raw: String): String? {
            val s = raw.trim()
            val fenceRegex = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```", RegexOption.IGNORE_CASE)
            fenceRegex.find(s)?.let { return it.groupValues[1].trim() }
            val start = s.indexOf('{')
            val end = s.lastIndexOf('}')
            if (start >= 0 && end > start) {
                return s.substring(start, end + 1)
            }
            return null
        }
    }
}
