package com.gemmatoolkit

import com.gemmatoolkit.tools.classnotes.QuizParseResult
import com.gemmatoolkit.tools.classnotes.QuizParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizParserTest {

    private val longTranscript =
        "Today we studied photosynthesis in green plants. Chlorophyll absorbs sunlight inside the chloroplasts. " +
            "Carbon dioxide enters through stomata while water travels up through xylem vessels. " +
            "Light reactions produce ATP and NADPH, and the Calvin cycle turns carbon dioxide into glucose. " +
            "Oxygen is released as a byproduct of splitting water. For homework, complete chapter four review questions one through five."

    @Test
    fun rejectsTooLittleSpeech() {
        val res = QuizParser.parseAndValidate("{}", "Hello everyone.")
        assertTrue(res is QuizParseResult.TooLittleSpeech)
    }

    @Test
    fun validatesValidFiveQuestionQuizAndFlashcards() {
        val json = """
            {
              "questions": [
                {"question":"Q1","options":["A","B","C","D"],"correct_index":0,"explanation":"E1","source_line":"S1"},
                {"question":"Q2","options":["A","B","C","D"],"correct_index":1,"explanation":"E2","source_line":"S2"},
                {"question":"Q3","options":["A","B","C","D"],"correct_index":2,"explanation":"E3","source_line":"S3"},
                {"question":"Q4","options":["A","B","C","D"],"correct_index":3,"explanation":"E4","source_line":"S4"},
                {"question":"Q5","options":["A","B","C","D"],"correct_index":0,"explanation":"E5","source_line":"S5"},
                {"question":"BadIndex","options":["A","B"],"correct_index":5,"explanation":"E","source_line":"S"},
                {"question":"NoSource","options":["A","B"],"correct_index":0,"explanation":"E","source_line":""}
              ],
              "flashcards": [
                {"front":"Chlorophyll","back":"Absorbs sunlight","source_line":"Chlorophyll absorbs sunlight inside the chloroplasts."}
              ]
            }
        """.trimIndent()
        val res = QuizParser.parseAndValidate(json, longTranscript)
        assertTrue(res is QuizParseResult.Valid)
        val valid = res as QuizParseResult.Valid
        assertEquals(5, valid.pack.questions.size)
        assertEquals(1, valid.pack.flashcards.size)
        assertEquals("S1", valid.pack.questions[0].sourceLine)
    }

    @Test
    fun extractsTitleWordsCleanly() {
        val title = QuizParser.extractTitleWords("Photosynthesis and Light Reactions Overview", longTranscript)
        assertEquals("Photosynthesis and Light Reactions Overview", title)
    }
}
