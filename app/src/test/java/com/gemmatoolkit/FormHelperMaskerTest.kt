package com.gemmatoolkit.tools.formhelper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormHelperMaskerTest {

    @Test
    fun masksSensitiveLabelsAndNeverStoresDigits() {
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Card Number", "4111 1111 1111 1234")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Bank Account", "123456789012")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("National ID", "1234 5678 9012")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Passport No", "P1234567")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("SSN", "123-45-6789")
        )
    }

    @Test
    fun masksSensitiveNumberPatternsEvenInNeutralLabel() {
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Notes", "4532-0151-1283-0366")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Reference", "123-45-6789")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Code", "ABCDE1234F")
        )
        assertEquals(
            SensitiveDataMasker.MASKED_PLACEHOLDER,
            SensitiveDataMasker.maskForStorage("Branch", "SBIN0001234")
        )
    }

    @Test
    fun preservesNormalNonSensitiveFields() {
        assertEquals("Ravi Kumar", SensitiveDataMasker.maskForStorage("Full Name", "Ravi Kumar"))
        assertEquals("14 Main Street", SensitiveDataMasker.maskForStorage("Address", "14 Main Street"))
        assertEquals("1999-05-12", SensitiveDataMasker.maskForStorage("Date of Birth", "1999-05-12"))
        assertEquals("9876543210", SensitiveDataMasker.maskForStorage("Phone Number", "9876543210"))
        assertFalse(SensitiveDataMasker.isSensitiveLabel("City"))
        assertFalse(SensitiveDataMasker.isSensitiveLabel("Email Address"))
        assertTrue(SensitiveDataMasker.isSensitiveLabel("Aadhaar Number"))
    }
}
