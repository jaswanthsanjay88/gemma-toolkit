package com.gemmatoolkit.tools.formhelper

/**
 * Masks sensitive ID, bank, and card numbers BEFORE anything is saved to disk.
 * Never persists raw sensitive digits.
 */
object SensitiveDataMasker {
    const val MASKED_PLACEHOLDER = "[masked — not saved]"

    private val SENSITIVE_LABEL_REGEX = Regex(
        pattern = """\b(id|id\s*no|id\s*number|national\s*id|aadhaar|aadhar|pan|ssn|social\s*security|passport|licen[cs]e|bank|account|acct|card|credit\s*card|debit\s*card|cvv|cvc|routing|iban|ifsc|swift|sort\s*code|tax\s*id|ein|tin|pin)\b""",
        option = RegexOption.IGNORE_CASE
    )

    // SSN: 123-45-6789
    private val SSN_REGEX = Regex("""\b\d{3}-\d{2}-\d{4}\b""")

    // Indian PAN: ABCDE1234F
    private val PAN_REGEX = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""", RegexOption.IGNORE_CASE)

    // Indian IFSC: SBIN0001234
    private val IFSC_REGEX = Regex("""\b[A-Z]{4}0[A-Z0-9]{6}\b""", RegexOption.IGNORE_CASE)

    // IBAN: 2 letters + 2 digits + 11..30 alphanumerics (spaces allowed in groups)
    private val IBAN_REGEX = Regex("""\b[A-Z]{2}\d{2}(?:\s?[A-Z0-9]){11,30}\b""", RegexOption.IGNORE_CASE)

    // Contiguous or space/hyphen grouped digits (card 13–19, Aadhaar 12, bank account >=9)
    private val LONG_DIGITS_REGEX = Regex("""(?<!\d)(?:\d[\s-]?){9,19}(?!\d)""")

    fun isSensitiveLabel(label: String): Boolean {
        val cleaned = label.trim()
        if (cleaned.isEmpty()) return false
        return SENSITIVE_LABEL_REGEX.containsMatchIn(cleaned)
    }

    fun containsSensitiveNumber(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        if (SSN_REGEX.containsMatchIn(trimmed)) return true
        if (PAN_REGEX.containsMatchIn(trimmed)) return true
        if (IFSC_REGEX.containsMatchIn(trimmed)) return true
        if (IBAN_REGEX.containsMatchIn(trimmed)) return true
        val matches = LONG_DIGITS_REGEX.findAll(trimmed)
        for (match in matches) {
            val digitCount = match.value.count { it.isDigit() }
            if (digitCount in 9..19) {
                // Exclude 10-digit phone numbers only if label isn't sensitive;
                // Wait: safer to mask 10+ digit numbers unless clearly a phone field?
                // Keep strict for ID/bank/card safety: >= 12 digits or 9-digit SSN/routing always masked.
                if (digitCount == 9 || digitCount >= 11) return true
            }
        }
        return false
    }

    fun isSensitiveFieldOrValue(label: String, value: String): Boolean {
        if (label.contains("phone", ignoreCase = true) || label.contains("mobile", ignoreCase = true)) {
            val digits = value.count { it.isDigit() }
            // Still mask if someone enters a 13–19 digit card number in a phone box.
            return digits >= 13
        }
        return isSensitiveLabel(label) || containsSensitiveNumber(value)
    }

    fun maskForStorage(label: String, answer: String): String {
        val trimmed = answer.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed == MASKED_PLACEHOLDER) return MASKED_PLACEHOLDER
        return if (isSensitiveFieldOrValue(label, trimmed)) MASKED_PLACEHOLDER else trimmed
    }

    fun sanitizeFields(fields: List<FormFieldItem>): List<FormFieldItem> =
        fields.map { field ->
            field.copy(answer = maskForStorage(field.label, field.answer))
        }
}
