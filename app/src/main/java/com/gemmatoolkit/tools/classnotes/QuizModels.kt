package com.gemmatoolkit.tools.classnotes

import org.json.JSONArray
import org.json.JSONObject

data class QuizQuestion(
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val sourceLine: String
)

data class Flashcard(
    val front: String,
    val back: String,
    val sourceLine: String
)

data class QuizPack(
    val questions: List<QuizQuestion>,
    val flashcards: List<Flashcard>
)

sealed interface QuizParseResult {
    data class Valid(val pack: QuizPack, val rawJson: String) : QuizParseResult
    data class TooLittleSpeech(val reason: String) : QuizParseResult
    data class Invalid(val reason: String) : QuizParseResult
}

object QuizParser {
    const val MIN_TRANSCRIPT_WORDS = 35
    const val MIN_QUESTIONS = 5
    const val MAX_QUESTIONS = 10

    fun hasEnoughSpeech(transcript: String): Boolean {
        val wordCount = transcript.trim().split(Regex("\\s+")).count { it.isNotBlank() }
        return wordCount >= MIN_TRANSCRIPT_WORDS
    }

    fun parseAndValidate(raw: String, transcript: String): QuizParseResult {
        if (!hasEnoughSpeech(transcript)) {
            return QuizParseResult.TooLittleSpeech(
                "Too little speech to build a quiz. Record more of the lesson and try again."
            )
        }
        val jsonStr = extractJsonObject(raw)
            ?: return QuizParseResult.Invalid("Could not read quiz format. Please try again.")

        return try {
            val root = JSONObject(jsonStr)
            if (root.optBoolean("insufficient_speech", false)) {
                return QuizParseResult.TooLittleSpeech(
                    "Too little speech to build a quiz. Record more of the lesson and try again."
                )
            }

            val qArr = root.optJSONArray("questions") ?: JSONArray()
            val validQuestions = mutableListOf<QuizQuestion>()
            for (i in 0 until qArr.length()) {
                val obj = qArr.optJSONObject(i) ?: continue
                val questionText = obj.optString("question", "").trim()
                val optsArr = obj.optJSONArray("options") ?: continue
                val options = mutableListOf<String>()
                for (j in 0 until optsArr.length()) {
                    val opt = optsArr.optString(j, "").trim()
                    if (opt.isNotEmpty()) options.add(opt)
                }
                val correctIdx = obj.optInt("correct_index", -1)
                val explanation = obj.optString("explanation", "").trim()
                val sourceLine = obj.optString("source_line", "").trim()

                // Strictly validate: non-empty question, 2..6 distinct options, exactly one valid correct_index, source_line present.
                val hasDistinctOptions = options.size in 2..6 && options.distinct().size == options.size
                val hasValidIndex = correctIdx in options.indices
                if (questionText.isNotEmpty() && hasDistinctOptions && hasValidIndex && sourceLine.isNotEmpty()) {
                    validQuestions.add(
                        QuizQuestion(
                            question = questionText,
                            options = options,
                            correctIndex = correctIdx,
                            explanation = explanation.ifBlank { "Supported by the transcript quote below." },
                            sourceLine = sourceLine
                        )
                    )
                }
            }

            val fArr = root.optJSONArray("flashcards") ?: JSONArray()
            val validCards = mutableListOf<Flashcard>()
            for (i in 0 until fArr.length()) {
                val obj = fArr.optJSONObject(i) ?: continue
                val front = obj.optString("front", "").trim()
                val back = obj.optString("back", "").trim()
                val sourceLine = obj.optString("source_line", "").trim()
                if (front.isNotEmpty() && back.isNotEmpty() && sourceLine.isNotEmpty()) {
                    validCards.add(Flashcard(front = front, back = back, sourceLine = sourceLine))
                }
            }

            if (validQuestions.size < MIN_QUESTIONS) {
                return QuizParseResult.TooLittleSpeech(
                    "Only ${validQuestions.size} valid questions could be grounded in what was said. Need at least $MIN_QUESTIONS."
                )
            }

            val capped = validQuestions.take(MAX_QUESTIONS)
            val normalizedJson = serialize(QuizPack(capped, validCards))
            QuizParseResult.Valid(QuizPack(capped, validCards), normalizedJson)
        } catch (e: Exception) {
            QuizParseResult.Invalid("Quiz JSON was invalid: ${e.message}")
        }
    }

    fun parseStored(json: String): QuizPack? {
        if (json.isBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            val qArr = root.optJSONArray("questions") ?: JSONArray()
            val qs = mutableListOf<QuizQuestion>()
            for (i in 0 until qArr.length()) {
                val obj = qArr.optJSONObject(i) ?: continue
                val optsArr = obj.optJSONArray("options") ?: continue
                val opts = List(optsArr.length()) { optsArr.optString(it) }
                val idx = obj.optInt("correct_index", -1)
                if (idx in opts.indices) {
                    qs.add(
                        QuizQuestion(
                            question = obj.getString("question"),
                            options = opts,
                            correctIndex = idx,
                            explanation = obj.optString("explanation", ""),
                            sourceLine = obj.optString("source_line", "")
                        )
                    )
                }
            }
            val fArr = root.optJSONArray("flashcards") ?: JSONArray()
            val cards = mutableListOf<Flashcard>()
            for (i in 0 until fArr.length()) {
                val obj = fArr.optJSONObject(i) ?: continue
                cards.add(
                    Flashcard(
                        front = obj.getString("front"),
                        back = obj.getString("back"),
                        sourceLine = obj.optString("source_line", "")
                    )
                )
            }
            if (qs.isEmpty() && cards.isEmpty()) null else QuizPack(qs, cards)
        }.getOrNull()
    }

    fun serialize(pack: QuizPack): String {
        val root = JSONObject()
        val qArr = JSONArray()
        for (q in pack.questions) {
            val o = JSONObject()
            o.put("question", q.question)
            o.put("options", JSONArray(q.options))
            o.put("correct_index", q.correctIndex)
            o.put("explanation", q.explanation)
            o.put("source_line", q.sourceLine)
            qArr.put(o)
        }
        val fArr = JSONArray()
        for (c in pack.flashcards) {
            val o = JSONObject()
            o.put("front", c.front)
            o.put("back", c.back)
            o.put("source_line", c.sourceLine)
            fArr.put(o)
        }
        root.put("questions", qArr)
        root.put("flashcards", fArr)
        return root.toString()
    }

    fun extractTitleWords(rawTitle: String, transcript: String): String {
        val cleaned = rawTitle
            .replace(Regex("[\"'`#*:.!?\\n]+"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        val words = cleaned.split(" ").filter { it.isNotBlank() }
        if (words.size in 3..6) return words.joinToString(" ")
        if (words.size > 6) return words.take(6).joinToString(" ")
        val fallback = transcript
            .replace(Regex("[^A-Za-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 2 }
            .take(4)
        return if (fallback.isNotEmpty()) fallback.joinToString(" ") else "Class note"
    }

    private fun extractJsonObject(raw: String): String? {
        val s = raw.trim()
        val fence = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```", RegexOption.IGNORE_CASE)
        fence.find(s)?.let { return it.groupValues[1].trim() }
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        return if (start >= 0 && end > start) s.substring(start, end + 1) else null
    }
}
