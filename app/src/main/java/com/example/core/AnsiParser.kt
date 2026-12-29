package com.example.core

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/**
 * Parses ANSI SGR escape sequences (colors, bold, dim, italic, underline, reset)
 * into a Compose AnnotatedString and strips non-display control codes so raw
 * escape sequences like `\u001b[1;32m` or `\u001b[?25l` never clutter the UI.
 */
object AnsiParser {

    // Matches CSI sequences like \u001b[1;32m, \u001b[2J, \u001b[?25l
    private val csiRegex = Regex("""\u001B\[[0-?]*[ -/]*[@-~]""")
    // Matches OSC sequences like \u001b]0;Title\u0007 or \u001b]0;Title\u001b\\
    private val oscRegex = Regex("""\u001B\][^\u0007\u001B]*(?:\u0007|\u001B\\)""")
    // Matches single-char ESC sequences like \u001bc or \u001bM
    private val singleEscRegex = Regex("""\u001B[@-Z\\-_]""")
    // Detects screen-clear commands (\u001b[2J, \u001b[3J, \u001bc)
    private val clearScreenRegex = Regex("""\u001B\[(?:2|3)J|\u001Bc""")

    private val standardColors = arrayOf(
        Color(0xFF1F2937), // 0 black (visible on dark bg)
        Color(0xFFFF6B6B), // 1 red
        Color(0xFF10E588), // 2 green
        Color(0xFFFBBF24), // 3 yellow
        Color(0xFF60A5FA), // 4 blue
        Color(0xFFC084FC), // 5 magenta
        Color(0xFF22D3EE), // 6 cyan
        Color(0xFFE5E7EB), // 7 white
    )

    private val brightColors = arrayOf(
        Color(0xFF6B7280), // 0 bright black (gray)
        Color(0xFFFF8A8A), // 1 bright red
        Color(0xFF4ADE80), // 2 bright green
        Color(0xFFFDE047), // 3 bright yellow
        Color(0xFF93C5FD), // 4 bright blue
        Color(0xFFD8B4FE), // 5 bright magenta
        Color(0xFF67E8F9), // 6 bright cyan
        Color(0xFFFFFFFF), // 7 bright white
    )

    fun containsClearScreen(text: String): Boolean {
        return clearScreenRegex.containsMatchIn(text)
    }

    fun stripAnsi(text: String): String {
        if (!text.contains('\u001B')) return text
        var s = oscRegex.replace(text, "")
        s = csiRegex.replace(s, "")
        s = singleEscRegex.replace(s, "")
        return s
    }

    fun parse(text: String, defaultColor: Color): AnnotatedString {
        if (!text.contains('\u001B')) {
            return AnnotatedString(text)
        }
        val withoutOsc = oscRegex.replace(text, "")
        return buildAnnotatedString {
            var fg: Color = defaultColor
            var bg: Color? = null
            var bold = false
            var dim = false
            var italic = false
            var underline = false

            fun currentStyle(): SpanStyle {
                val effectiveFg = if (dim) fg.copy(alpha = 0.65f) else fg
                return SpanStyle(
                    color = effectiveFg,
                    background = bg ?: Color.Unspecified,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = if (underline) TextDecoration.Underline else TextDecoration.None,
                )
            }

            var cursor = 0
            for (match in csiRegex.findAll(withoutOsc)) {
                val start = match.range.first
                if (start > cursor) {
                    val chunk = singleEscRegex.replace(withoutOsc.substring(cursor, start), "")
                    if (chunk.isNotEmpty()) {
                        pushStyle(currentStyle())
                        append(chunk)
                        pop()
                    }
                }
                val seq = match.value
                val finalChar = seq.last()
                if (finalChar == 'm') {
                    val paramsRaw = seq.substring(2, seq.length - 1)
                    val params = if (paramsRaw.isEmpty()) {
                        listOf(0)
                    } else {
                        paramsRaw.split(';').mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(0) }
                    }
                    var i = 0
                    while (i < params.size) {
                        when (val code = params[i]) {
                            0 -> {
                                fg = defaultColor
                                bg = null
                                bold = false
                                dim = false
                                italic = false
                                underline = false
                            }
                            1 -> bold = true
                            2 -> dim = true
                            3 -> italic = true
                            4 -> underline = true
                            22 -> { bold = false; dim = false }
                            23 -> italic = false
                            24 -> underline = false
                            in 30..37 -> fg = standardColors[code - 30]
                            39 -> fg = defaultColor
                            in 40..47 -> bg = standardColors[code - 40].copy(alpha = 0.32f)
                            49 -> bg = null
                            in 90..97 -> fg = brightColors[code - 90]
                            in 100..107 -> bg = brightColors[code - 100].copy(alpha = 0.32f)
                            38, 48 -> {
                                val isFg = code == 38
                                val mode = params.getOrNull(i + 1)
                                if (mode == 5) {
                                    val c256 = params.getOrNull(i + 2)
                                    if (c256 != null) {
                                        val col = xterm256Color(c256)
                                        if (isFg) fg = col else bg = col.copy(alpha = 0.32f)
                                        i += 2
                                    }
                                } else if (mode == 2) {
                                    val r = params.getOrNull(i + 2)
                                    val g = params.getOrNull(i + 3)
                                    val b = params.getOrNull(i + 4)
                                    if (r != null && g != null && b != null) {
                                        val col = Color(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))
                                        if (isFg) fg = col else bg = col.copy(alpha = 0.32f)
                                        i += 4
                                    }
                                }
                            }
                        }
                        i++
                    }
                }
                cursor = match.range.last + 1
            }
            if (cursor < withoutOsc.length) {
                val tail = singleEscRegex.replace(withoutOsc.substring(cursor), "")
                if (tail.isNotEmpty()) {
                    pushStyle(currentStyle())
                    append(tail)
                    pop()
                }
            }
        }
    }

    private fun xterm256Color(code: Int): Color {
        val c = code.coerceIn(0, 255)
        return when {
            c < 8 -> standardColors[c]
            c < 16 -> brightColors[c - 8]
            c < 232 -> {
                val idx = c - 16
                val r = (idx / 36)
                val g = (idx % 36) / 6
                val b = idx % 6
                val levels = intArrayOf(0, 95, 135, 175, 215, 255)
                Color(levels[r], levels[g], levels[b])
            }
            else -> {
                val v = 8 + (c - 232) * 10
                Color(v, v, v)
            }
        }
    }

    /**
     * Resolves carriage returns (`\r`) inside a single line chunk so progress bars
     * and spinners overwrite cleanly instead of appending garbled duplicates.
     */
    fun applyCarriageReturns(text: String): String {
        if (!text.contains('\r')) return text
        val normalized = text.replace("\r\n", "\n")
        if (!normalized.contains('\r')) return normalized
        return normalized.split('\n').joinToString("\n") { line ->
            if (!line.contains('\r')) line
            else {
                val parts = line.split('\r')
                // Keep the last non-empty segment, matching real terminal redraw behavior
                parts.lastOrNull { it.isNotEmpty() } ?: ""
            }
        }
    }

    /**
     * Computes visual width in monospace character cells, approximating wide Unicode/emoji
     * glyphs as 2 cells so auto-fit calculates screen fit accurately.
     */
    fun displayWidth(text: String): Int {
        val clean = stripAnsi(text)
        var maxWidth = 0
        var cur = 0
        var i = 0
        while (i < clean.length) {
            val cp = clean.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (cp == '\n'.code) {
                if (cur > maxWidth) maxWidth = cur
                cur = 0
            } else if (cp == '\t'.code) {
                cur += 4 - (cur % 4)
            } else if (cp >= 0x20) {
                cur += if (isWideChar(cp)) 2 else 1
            }
            i += charCount
        }
        if (cur > maxWidth) maxWidth = cur
        return maxWidth
    }

    private fun isWideChar(cp: Int): Boolean {
        return cp in 0x1100..0x115F ||
            cp in 0x2E80..0xA4CF ||
            cp in 0xAC00..0xD7A3 ||
            cp in 0xF900..0xFAFF ||
            cp in 0xFE10..0xFE6F ||
            cp in 0xFF00..0xFF60 ||
            cp in 0x1F300..0x1FAFF
    }
}
