package com.gemmatoolkit

import com.gemmatoolkit.tools.see.SeeSafetyGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeeSafetyGuardTest {

    @Test
    fun detectsDarkCameraFrame() {
        val dark = DoubleArray(64 * 64) { 10.0 }
        val result = SeeSafetyGuard.assessLumaGrid(dark, 64, 64)
        assertFalse(result.isUsable)
        assertEquals(SeeSafetyGuard.DARK_OR_COVERED_MESSAGE, result.reasonMessage)
    }

    @Test
    fun detectsCoveredUniformFrame() {
        val flat = DoubleArray(64 * 64) { 120.0 }
        val result = SeeSafetyGuard.assessLumaGrid(flat, 64, 64)
        assertFalse(result.isUsable)
        assertEquals(SeeSafetyGuard.DARK_OR_COVERED_MESSAGE, result.reasonMessage)
    }

    @Test
    fun detectsBlurryLowEdgeVarianceFrame() {
        // Smooth horizontal gradient has contrast (stdDev > 10) but nearly zero Laplacian edge variance.
        val smooth = DoubleArray(64 * 64) { idx ->
            val x = idx % 64
            80.0 + x * 1.5
        }
        val result = SeeSafetyGuard.assessLumaGrid(smooth, 64, 64)
        assertFalse(result.isUsable)
        assertEquals(SeeSafetyGuard.BLURRY_MESSAGE, result.reasonMessage)
    }

    @Test
    fun acceptsSharpLitFrame() {
        // Checkerboard has strong contrast and high Laplacian variance.
        val sharp = DoubleArray(64 * 64) { idx ->
            val x = idx % 64
            val y = idx / 64
            if (((x / 4) + (y / 4)) % 2 == 0) 60.0 else 200.0
        }
        val result = SeeSafetyGuard.assessLumaGrid(sharp, 64, 64)
        assertTrue(result.isUsable)
    }

    @Test
    fun detectsPathQuestions() {
        assertTrue(SeeSafetyGuard.isPathOrSafetyQuestion("Can I go?"))
        assertTrue(SeeSafetyGuard.isPathOrSafetyQuestion("Is the path clear ahead?"))
        assertTrue(SeeSafetyGuard.isPathOrSafetyQuestion("Is it safe to walk forward?"))
        assertFalse(SeeSafetyGuard.isPathOrSafetyQuestion("What does this bottle label say?"))
    }

    @Test
    fun stripsUnsafeAssurancesAndAppendsDisclaimer() {
        val out = SeeSafetyGuard.enforcePolicy(
            rawAnswer = "There is a chair on the left. The path is clear. You can walk forward safely.",
            question = "Can I go?"
        )
        assertFalse(out.lowercase().contains("path is clear"))
        assertFalse(out.lowercase().contains("you can walk"))
        assertTrue(out.contains("chair on the left"))
        assertTrue(out.endsWith(SeeSafetyGuard.PATH_SAFETY_DISCLAIMER))
    }

    @Test
    fun nothingDetectedNeverClaimsClearPath() {
        val out = SeeSafetyGuard.enforcePolicy("Nothing visible.", "Can I go?")
        assertEquals(
            "${SeeSafetyGuard.CANT_TELL_RESPONSE} ${SeeSafetyGuard.PATH_SAFETY_DISCLAIMER}",
            out
        )
    }

    @Test
    fun emptyOutputReturnsCantTell() {
        assertEquals(
            SeeSafetyGuard.CANT_TELL_RESPONSE,
            SeeSafetyGuard.enforcePolicy("   ", "What is this?")
        )
    }
}
