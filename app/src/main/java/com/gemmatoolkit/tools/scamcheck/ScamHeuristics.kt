package com.gemmatoolkit.tools.scamcheck

enum class ScamRiskLevel(val label: String) {
    LOW("No clear red flags"),
    CAUTION("Be careful"),
    LIKELY_SCAM("Likely scam")
}

data class ScamFinding(
    val title: String,
    val detail: String,
    val weight: Int
)

data class ScamReport(
    val level: ScamRiskLevel,
    val score: Int,
    val findings: List<ScamFinding>,
    val urlsFound: List<String>,
    val safeNextStep: String
)

/**
 * Deterministic, offline, zero-latency smishing & UPI scam heuristic analyzer.
 * Never claims a message is "guaranteed safe".
 */
object ScamHeuristics {

    private val URL_REGEX = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+""")
    private val IP_URL_REGEX = Regex("""(?i)\bhttps?://\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?(?:/[^\s]*)?""")
    private val VPA_REGEX = Regex("""\b[a-zA-Z0-9.\-_]{3,32}@(?:ybl|okaxis|okhdfcbank|okicici|oksbi|paytm|ibl|axl|upi|apl)\b""", RegexOption.IGNORE_CASE)

    private val SHORTENER_HOSTS = setOf(
        "bit.ly", "tinyurl.com", "t.co", "cutt.ly", "rb.gy",
        "shorturl.at", "goo.gl", "is.gd", "rebrand.ly", "tiny.cc", "ow.ly"
    )

    private val SUSPICIOUS_TLDS = listOf(
        ".xyz", ".top", ".click", ".tk", ".ml", ".ga", ".cf",
        ".zip", ".shop", ".vip", ".icu", ".rest", ".loan"
    )

    private val OFFICIAL_FINANCE_HINTS = listOf(
        "sbi", "hdfc", "icici", "axis", "kotak", "pnb", "npci",
        "paytm", "phonepe", "gpay", "bhim", "upi", "kyc", "pan"
    )

    private val URGENCY_TERMS = listOf(
        "will be blocked", "account blocked", "suspended", "disconnected tonight",
        "power will be disconnected", "electricity disconnected", "final notice",
        "within 24 hours", "within 2 hours", "immediately", "urgent action",
        "legal action", "account frozen", "deactivated today", "last warning"
    )

    private val CREDENTIAL_TRAP_TERMS = listOf(
        "share otp", "send otp", "tell otp", "enter otp", "enter your pin",
        "upi pin", "cvv", "atm pin", "remote access", "anydesk", "teamviewer",
        "quicksupport", "rustdesk", "install apk", "download apk", ".apk"
    )

    private val KYC_VERIFY_TERMS = listOf(
        "update kyc", "kyc expired", "kyc pending", "complete kyc",
        "verify pan", "update pan", "link aadhaar", "re-verify", "pan card expired"
    )

    private val RECEIVE_MONEY_TERMS = listOf(
        "receive money", "get refund", "claim refund", "cashback", "won prize",
        "lottery", "reward points", "lucky draw", "claim your prize", "bonus credited"
    )

    private val PIN_OR_COLLECT_TERMS = listOf(
        "pin", "approve", "collect request", "scan qr", "pay rs", "send ₹", "click to claim"
    )

    private val JOB_OR_PARCEL_LURES = listOf(
        "work from home", "part-time job", "daily income", "telegram",
        "parcel held", "customs duty", "undelivered package", "incomplete address"
    )

    fun analyze(rawText: String): ScamReport {
        val text = rawText.trim()
        if (text.isEmpty()) {
            return ScamReport(
                level = ScamRiskLevel.LOW,
                score = 0,
                findings = emptyList(),
                urlsFound = emptyList(),
                safeNextStep = "Paste a message or scan a screenshot first."
            )
        }

        val lower = text.lowercase()
        val findings = mutableListOf<ScamFinding>()
        val urls = URL_REGEX.findAll(text).map { it.value.trimEnd('.', ',', ')', ';') }.distinct().toList()

        // 1. Credential / OTP / remote-access / APK traps
        val matchedCred = CREDENTIAL_TRAP_TERMS.firstOrNull { lower.contains(it) }
        if (matchedCred != null) {
            findings.add(
                ScamFinding(
                    title = "Asks for PIN, OTP, remote app, or APK",
                    detail = "Matched \"$matchedCred\". Banks and genuine apps never ask you to share OTPs, enter a PIN to get help, or install APKs.",
                    weight = 50
                )
            )
        }

        // 2. UPI / refund "enter PIN to receive money" trap
        val hasReceive = RECEIVE_MONEY_TERMS.any { lower.contains(it) }
        val hasPinOrCollect = PIN_OR_COLLECT_TERMS.any { lower.contains(it) }
        if (hasReceive && hasPinOrCollect) {
            findings.add(
                ScamFinding(
                    title = "Possible receive-money or refund trap",
                    detail = "You never need to enter a PIN, scan a QR code, or approve a collect request to receive money or a refund.",
                    weight = 45
                )
            )
        } else if (hasReceive) {
            findings.add(
                ScamFinding(
                    title = "Unsolicited reward or refund lure",
                    detail = "Unexpected prizes, cashback, or refunds are common lures.",
                    weight = 20
                )
            )
        }

        // 3. Urgency and threat language
        val matchedUrgency = URGENCY_TERMS.firstOrNull { lower.contains(it) }
        if (matchedUrgency != null) {
            findings.add(
                ScamFinding(
                    title = "Urgent threat or deadline",
                    detail = "Matched \"$matchedUrgency\". Scammers push panic so you act before checking.",
                    weight = 30
                )
            )
        }

        // 4. KYC / PAN update lures
        val matchedKyc = KYC_VERIFY_TERMS.firstOrNull { lower.contains(it) }
        if (matchedKyc != null) {
            findings.add(
                ScamFinding(
                    title = "KYC or ID update request",
                    detail = "Matched \"$matchedKyc\". Always check KYC inside your bank's official app, never from a message link.",
                    weight = 30
                )
            )
        }

        // 5. Job / parcel / customs lures
        val matchedLure = JOB_OR_PARCEL_LURES.firstOrNull { lower.contains(it) }
        if (matchedLure != null) {
            findings.add(
                ScamFinding(
                    title = "Common job or delivery scam pattern",
                    detail = "Matched \"$matchedLure\". Verify orders directly on the courier or store website.",
                    weight = 20
                )
            )
        }

        // 6. URL inspection (offline structural checks)
        if (IP_URL_REGEX.containsMatchIn(text)) {
            findings.add(
                ScamFinding(
                    title = "Link uses a raw IP address",
                    detail = "Legitimate banks and stores do not ask you to sign in on bare numeric IP links.",
                    weight = 45
                )
            )
        }

        for (url in urls) {
            val host = extractHost(url) ?: continue
            if (SHORTENER_HOSTS.any { host == it || host.endsWith(".$it") }) {
                findings.add(
                    ScamFinding(
                        title = "Shortened link hides destination",
                        detail = "$host hides the real website address.",
                        weight = 25
                    )
                )
            }
            if (SUSPICIOUS_TLDS.any { host.endsWith(it) }) {
                findings.add(
                    ScamFinding(
                        title = "High-risk link domain ending",
                        detail = "$host uses a domain ending frequently abused by phishing sites.",
                        weight = 30
                    )
                )
            }
            if (OFFICIAL_FINANCE_HINTS.any { host.contains(it) } &&
                (host.contains("-") || host.endsWith(".com") && !host.endsWith("onlinesbi.sbi") &&
                    (host.contains("verify") || host.contains("kyc") || host.contains("update") || host.contains("refund")))
            ) {
                findings.add(
                    ScamFinding(
                        title = "Possible lookalike banking or payment link",
                        detail = "$host mixes a financial keyword with a verification/update pattern.",
                        weight = 40
                    )
                )
            }
        }

        // 7. UPI handle inside an urgent or lure message
        if (VPA_REGEX.containsMatchIn(text) && (matchedUrgency != null || hasReceive || matchedKyc != null)) {
            findings.add(
                ScamFinding(
                    title = "Payment handle in urgent message",
                    detail = "Do not send money or approve requests for an unknown UPI ID.",
                    weight = 25
                )
            )
        }

        val score = findings.sumOf { it.weight }.coerceIn(0, 100)
        val level = when {
            score >= 45 -> ScamRiskLevel.LIKELY_SCAM
            score >= 20 -> ScamRiskLevel.CAUTION
            else -> ScamRiskLevel.LOW
        }

        val nextStep = when (level) {
            ScamRiskLevel.LIKELY_SCAM ->
                "Do not tap any link, reply, or share OTPs or PINs. Block the sender and check inside your official app."
            ScamRiskLevel.CAUTION ->
                "Pause before acting. Verify using the company's official app, website, or phone number printed on your card or bill."
            ScamRiskLevel.LOW ->
                "No clear heuristic red flags found, but stay careful. Scammers can write polite messages too."
        }

        return ScamReport(
            level = level,
            score = score,
            findings = findings,
            urlsFound = urls,
            safeNextStep = nextStep
        )
    }

    private fun extractHost(rawUrl: String): String? {
        val stripped = rawUrl.lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
        val hostPart = stripped.substringBefore('/').substringBefore('?').substringBefore(':')
        return hostPart.takeIf { it.isNotBlank() }
    }
}
