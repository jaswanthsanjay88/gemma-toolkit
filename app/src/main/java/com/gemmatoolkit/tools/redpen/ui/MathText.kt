package com.gemmatoolkit.tools.redpen.ui

/**
 * Converts raw LaTeX / ASCII math snippets emitted by LLMs (e.g. `$(x^2 + 4)$`, `\frac{a}{b}`,
 * `\times`, `x^{2}`) into clean, crisp Unicode math so Compose Text never shows raw `$` or `\`.
 */
object MathText {
    private val SUPERSCRIPTS = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
        'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ'
    )

    private val SUBSCRIPTS = mapOf(
        '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄',
        '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
        '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
        'a' to 'ₐ', 'e' to 'ₑ', 'i' to 'ᵢ', 'n' to 'ₙ', 'x' to 'ₓ'
    )

    fun format(input: String): String {
        if (input.isBlank()) return ""
        var s = input

        // Strip LaTeX math delimiters
        s = s.replace("$$", "")
        s = s.replace("\\(", "").replace("\\)", "")
        s = s.replace("\\[", "").replace("\\]", "")
        s = s.replace("$", "")

        // Replace common LaTeX commands
        s = s.replace(Regex("\\\\text\\{([^}]*)\\}"), "$1")
        s = s.replace(Regex("\\\\mathrm\\{([^}]*)\\}"), "$1")
        s = s.replace(Regex("\\\\mathbf\\{([^}]*)\\}"), "$1")
        s = s.replace(Regex("\\\\left"), "")
        s = s.replace(Regex("\\\\right"), "")

        // Fractions: \frac{a}{b} -> a/b or (a)/(b)
        s = s.replace(Regex("\\\\frac\\{([^}]*)\\}\\{([^}]*)\\}")) { m ->
            val num = m.groupValues[1].trim()
            val den = m.groupValues[2].trim()
            val numFmt = if (num.length <= 2 || !num.any { it in "+- " }) num else "($num)"
            val denFmt = if (den.length <= 2 || !den.any { it in "+- " }) den else "($den)"
            "$numFmt/$denFmt"
        }

        // Square roots: \sqrt{x} -> √x or √(x)
        s = s.replace(Regex("\\\\sqrt\\{([^}]*)\\}")) { m ->
            val inner = m.groupValues[1].trim()
            if (inner.length <= 2 && !inner.any { it in "+- " }) "√$inner" else "√($inner)"
        }

        val commands = listOf(
            "\\times" to "×",
            "\\cdot" to "·",
            "\\div" to "÷",
            "\\pm" to "±",
            "\\mp" to "∓",
            "\\neq" to "≠",
            "\\ne" to "≠",
            "\\leq" to "≤",
            "\\le" to "≤",
            "\\geq" to "≥",
            "\\ge" to "≥",
            "\\approx" to "≈",
            "\\equiv" to "≡",
            "\\infty" to "∞",
            "\\pi" to "π",
            "\\theta" to "θ",
            "\\alpha" to "α",
            "\\beta" to "β",
            "\\gamma" to "γ",
            "\\Delta" to "Δ",
            "\\delta" to "δ",
            "\\Rightarrow" to "⇒",
            "\\rightarrow" to "→",
            "\\to" to "→",
            "\\quad" to " ",
            "\\," to " ",
            "\\;" to " ",
            "\\ " to " "
        )
        for ((cmd, uni) in commands) {
            s = s.replace(cmd, uni)
        }

        // Exponents: ^{...} and ^d
        s = s.replace(Regex("\\^\\{([^}]*)\\}")) { m ->
            toScript(m.groupValues[1], SUPERSCRIPTS) ?: "^(${m.groupValues[1]})"
        }
        s = s.replace(Regex("\\^([0-9nxi+\\-])")) { m ->
            toScript(m.groupValues[1], SUPERSCRIPTS) ?: m.value
        }

        // Subscripts: _{...} and _d
        s = s.replace(Regex("_\\{([^}]*)\\}")) { m ->
            toScript(m.groupValues[1], SUBSCRIPTS) ?: "_${m.groupValues[1]}"
        }
        s = s.replace(Regex("_([0-9aeinx])")) { m ->
            toScript(m.groupValues[1], SUBSCRIPTS) ?: m.value
        }

        // Clean up any leftover stray braces or double spaces
        s = s.replace("{", "").replace("}", "")
        s = s.replace(Regex("\\s{2,}"), " ").trim()
        return s
    }

    private fun toScript(raw: String, table: Map<Char, Char>): String? {
        if (raw.isEmpty()) return null
        val out = StringBuilder(raw.length)
        for (ch in raw) {
            val mapped = table[ch] ?: return null
            out.append(mapped)
        }
        return out.toString()
    }
}
