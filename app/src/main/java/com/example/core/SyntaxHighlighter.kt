package com.example.core

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.ui.theme.SyntaxAttr
import com.example.ui.theme.SyntaxComment
import com.example.ui.theme.SyntaxFunction
import com.example.ui.theme.SyntaxKeyword
import com.example.ui.theme.SyntaxNumber
import com.example.ui.theme.SyntaxString
import com.example.ui.theme.SyntaxTag
import com.example.ui.theme.TextPrimary

class CodeSyntaxTransformation(private val extension: String) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val highlighted = when (extension.lowercase()) {
            "py" -> highlightPython(text.text)
            "html", "htm", "xml", "svg" -> highlightHtml(text.text)
            "css", "js", "ts", "json" -> highlightWeb(text.text)
            else -> text
        }
        return TransformedText(highlighted, OffsetMapping.Identity)
    }

    companion object {
        private val pyKeywords = Regex(
            """\b(and|as|assert|async|await|break|class|continue|def|del|elif|else|except|False|finally|for|from|global|if|import|in|is|lambda|None|nonlocal|not|or|pass|raise|return|True|try|while|with|yield)\b"""
        )
        private val pyBuiltins = Regex(
            """\b(print|input|len|range|int|str|float|list|dict|set|tuple|bool|open|enumerate|zip|map|filter|sum|min|max|abs|round|sorted|type|isinstance|super|getattr|setattr)\b"""
        )
        private val pyStrings = Regex("""(\"\"\"[\s\S]*?\"\"\"|\'\'\'[\s\S]*?\'\'\'|f?"(?:\\.|[^"\\])*"|f?'(?:\\.|[^'\\])*')""")
        private val pyComments = Regex("""#[^\n]*""")
        private val pyNumbers = Regex("""\b\d+(\.\d+)?\b""")
        private val pyDecorators = Regex("""@[A-Za-z_][A-Za-z0-9_.]*""")

        private val htmlComment = Regex("""<!--[\s\S]*?-->""")
        private val htmlTag = Regex("""</?[A-Za-z0-9!-]+""")
        private val htmlAttr = Regex("""\s([A-Za-z_:][A-Za-z0-9_.:-]*)(?=\s*=)""")
        private val htmlString = Regex(""""[^"]*"|'[^']*'""")

        private val webKeywords = Regex("""\b(const|let|var|function|return|if|else|for|while|class|new|async|await|true|false|null|undefined|import|export|from|try|catch)\b""")
        private val webComments = Regex("""//[^\n]*|/\*[\s\S]*?\*/""")

        private fun highlightPython(code: String): AnnotatedString = buildAnnotatedString {
            append(code)
            addStyle(SpanStyle(color = TextPrimary), 0, code.length)
            applyColor(code, pyNumbers, SyntaxNumber)
            applyColor(code, pyBuiltins, SyntaxFunction)
            applyColor(code, pyKeywords, SyntaxKeyword)
            applyColor(code, pyDecorators, SyntaxTag)
            applyColor(code, pyStrings, SyntaxString)
            applyColor(code, pyComments, SyntaxComment)
        }

        private fun highlightHtml(code: String): AnnotatedString = buildAnnotatedString {
            append(code)
            addStyle(SpanStyle(color = TextPrimary), 0, code.length)
            applyColor(code, htmlAttr, SyntaxAttr, group = 1)
            applyColor(code, htmlTag, SyntaxTag)
            applyColor(code, htmlString, SyntaxString)
            applyColor(code, htmlComment, SyntaxComment)
        }

        private fun highlightWeb(code: String): AnnotatedString = buildAnnotatedString {
            append(code)
            addStyle(SpanStyle(color = TextPrimary), 0, code.length)
            applyColor(code, pyNumbers, SyntaxNumber)
            applyColor(code, webKeywords, SyntaxKeyword)
            applyColor(code, htmlString, SyntaxString)
            applyColor(code, webComments, SyntaxComment)
        }

        private fun AnnotatedString.Builder.applyColor(
            text: String,
            regex: Regex,
            color: Color,
            group: Int = 0,
        ) {
            regex.findAll(text).forEach { m ->
                val g = m.groups[group] ?: return@forEach
                addStyle(SpanStyle(color = color), g.range.first, g.range.last + 1)
            }
        }
    }
}
