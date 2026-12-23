package com.example.utils

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.example.data.model.SnippetLanguage
import com.example.ui.theme.SynComment
import com.example.ui.theme.SynKeyword
import com.example.ui.theme.SynNumber
import com.example.ui.theme.SynString
import com.example.ui.theme.SynTag
import com.example.ui.theme.VaultTextPrimary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object CodeUtils {
    const val SAFE_HIGHLIGHT_LIMIT = 50_000
    const val MAX_FIRESTORE_CODE_CHARS = 250_000
    const val SHEETS_CELL_SAFE_CHARS = 49_000

    private val JS_KEYWORDS = setOf(
        "const", "let", "var", "function", "return", "if", "else", "for", "while",
        "switch", "case", "break", "continue", "try", "catch", "finally", "throw",
        "async", "await", "class", "extends", "new", "this", "import", "export",
        "from", "default", "true", "false", "null", "undefined", "typeof", "of", "in",
    )

    private val PY_KEYWORDS = setOf(
        "def", "return", "if", "elif", "else", "for", "while", "in", "not", "and",
        "or", "class", "import", "from", "as", "try", "except", "finally", "with",
        "pass", "break", "continue", "True", "False", "None", "lambda", "yield", "async", "await",
    )

    private val CPP_KEYWORDS = setOf(
        "int", "double", "float", "bool", "void", "char", "string", "auto", "const",
        "if", "else", "for", "while", "switch", "case", "return", "class", "struct",
        "public", "private", "include", "define", "input", "extern", "true", "false", "nullptr",
    )

    private val REGEX_STRING = Regex("\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*'|`[^`]*`")
    private val REGEX_COMMENT_SLASH = Regex("//[^\\n]*|/\\*[\\s\\S]*?\\*/")
    private val REGEX_COMMENT_HASH = Regex("#[^\\n]*")
    private val REGEX_HTML_TAG = Regex("</?[a-zA-Z][a-zA-Z0-9\\-]*(?:\\s[^>]*)?/?>")
    private val REGEX_NUMBER = Regex("\\b\\d+(?:\\.\\d+)?\\b")
    private val REGEX_WORD = Regex("\\b[a-zA-Z_][a-zA-Z0-9_]*\\b")

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    fun utf8ByteSize(text: String): Long = text.toByteArray(Charsets.UTF_8).size.toLong()

    fun formatWib(epochMillis: Long): String {
        if (epochMillis <= 0L) return "Belum pernah"
        val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm 'WIB'", Locale("id", "ID"))
        formatter.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return formatter.format(Date(epochMillis))
    }

    fun formatShortTimeWib(epochMillis: Long): String {
        if (epochMillis <= 0L) return "-"
        val formatter = SimpleDateFormat("HH:mm:ss 'WIB'", Locale("id", "ID"))
        formatter.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return formatter.format(Date(epochMillis))
    }

    fun sanitizeFileName(rawTitle: String, extension: String): String {
        val clean = rawTitle.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").trim('_').lowercase()
        val base = clean.ifBlank { "snippet" }.take(60)
        return "$base.$extension"
    }

    fun highlight(code: String, language: SnippetLanguage): AnnotatedString {
        if (code.length > SAFE_HIGHLIGHT_LIMIT) {
            return AnnotatedString(code, spanStyle = SpanStyle(color = VaultTextPrimary))
        }

        val keywords = when (language) {
            SnippetLanguage.JAVASCRIPT -> JS_KEYWORDS
            SnippetLanguage.PYTHON -> PY_KEYWORDS
            SnippetLanguage.CPP -> CPP_KEYWORDS
            SnippetLanguage.HTML, SnippetLanguage.CSS -> emptySet()
        }

        return buildAnnotatedString {
            append(code)
            addStyle(SpanStyle(color = VaultTextPrimary), 0, code.length)

            REGEX_NUMBER.findAll(code).forEach { match ->
                addStyle(SpanStyle(color = SynNumber), match.range.first, match.range.last + 1)
            }

            if (language == SnippetLanguage.HTML || language == SnippetLanguage.CSS) {
                REGEX_HTML_TAG.findAll(code).forEach { match ->
                    addStyle(SpanStyle(color = SynTag), match.range.first, match.range.last + 1)
                }
            } else {
                REGEX_WORD.findAll(code).forEach { match ->
                    if (keywords.contains(match.value)) {
                        addStyle(SpanStyle(color = SynKeyword), match.range.first, match.range.last + 1)
                    }
                }
            }

            REGEX_STRING.findAll(code).forEach { match ->
                addStyle(SpanStyle(color = SynString), match.range.first, match.range.last + 1)
            }

            val commentRegex = if (language == SnippetLanguage.PYTHON) {
                REGEX_COMMENT_HASH
            } else {
                REGEX_COMMENT_SLASH
            }
            commentRegex.findAll(code).forEach { match ->
                addStyle(SpanStyle(color = SynComment), match.range.first, match.range.last + 1)
            }
        }
    }
}
