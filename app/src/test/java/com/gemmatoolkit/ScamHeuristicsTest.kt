package com.gemmatoolkit.tools.scamcheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScamHeuristicsTest {

    @Test
    fun flagsKycThreatWithShortenedLink() {
        val report = ScamHeuristics.analyze(
            "URGENT: Your bank account will be blocked today. Update KYC immediately at https://bit.ly/kyc-verify-now"
        )
        assertEquals(ScamRiskLevel.LIKELY_SCAM, report.level)
        assertTrue(report.findings.any { it.title.contains("Urgent", ignoreCase = true) })
        assertTrue(report.findings.any { it.title.contains("KYC", ignoreCase = true) })
        assertTrue(report.findings.any { it.title.contains("Shortened", ignoreCase = true) })
    }

    @Test
    fun flagsUpiPinToReceiveMoneyTrap() {
        val report = ScamHeuristics.analyze(
            "Congratulations! You got cashback of Rs 4500. Enter your UPI PIN to receive money from lucky@ybl"
        )
        assertEquals(ScamRiskLevel.LIKELY_SCAM, report.level)
        assertTrue(report.findings.any { it.title.contains("PIN", ignoreCase = true) })
    }

    @Test
    fun flagsRawIpPhishingLink() {
        val report = ScamHeuristics.analyze(
            "Your parcel held at customs. Pay fee here http://185.199.108.15/pay"
        )
        assertEquals(ScamRiskLevel.LIKELY_SCAM, report.level)
        assertTrue(report.findings.any { it.title.contains("IP address", ignoreCase = true) })
    }

    @Test
    fun neverClaimsGuaranteedSafeForBenignMessage() {
        val report = ScamHeuristics.analyze("Hi, are we still meeting for lunch at 1 pm?")
        assertEquals(ScamRiskLevel.LOW, report.level)
        assertTrue(report.safeNextStep.contains("careful", ignoreCase = true))
    }
}
