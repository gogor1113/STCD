package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class SnippetLanguage(
    val id: String,
    val label: String,
    val shortLabel: String,
    val runnable: Boolean,
) {
    JAVASCRIPT("javascript", "JavaScript", "JS", true),
    HTML("html", "HTML", "HTML", true),
    CSS("css", "CSS", "CSS", true),
    PYTHON("python", "Python", "PY", false),
    CPP("cpp", "C++ / MQL5", "C++", false);

    companion object {
        fun fromRaw(raw: String?): SnippetLanguage {
            val normalized = raw?.trim()?.lowercase()
            return entries.firstOrNull { it.id == normalized } ?: JAVASCRIPT
        }
    }
}

@Keep
@IgnoreExtraProperties
data class SnippetItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val language: String = SnippetLanguage.JAVASCRIPT.id,
    val code: String = "",
    val sizeBytes: Long = 0L,
    val sheetSynced: Boolean = false,
    val syncVersion: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val languageEnum: SnippetLanguage
        get() = SnippetLanguage.fromRaw(language)
}

@Keep
@IgnoreExtraProperties
data class SheetConfig(
    val userId: String = "",
    val appsScriptUrl: String = "",
    val spreadsheetId: String = "",
    val spreadsheetUrl: String = "",
    val sheetName: String = DEFAULT_SHEET_NAME,
    val autoSync: Boolean = true,
    val lastSyncAtMillis: Long = 0L,
    val lastSyncStatus: String = "Belum terhubung",
    val lastSyncCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val isConfigured: Boolean
        get() = appsScriptUrl.startsWith("https://") && appsScriptUrl.contains("script.google")

    val hasSpreadsheetLinked: Boolean
        get() = spreadsheetId.isNotBlank() && spreadsheetUrl.startsWith("https://")

    companion object {
        const val DEFAULT_SHEET_NAME = "STDC_Snippets"
    }
}

data class DriveFileItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val modifiedTime: String = "",
    val sizeBytes: Long = 0L,
    val webViewLink: String = "",
) {
    val isSpreadsheet: Boolean
        get() = mimeType == "application/vnd.google-apps.spreadsheet"
}

@Keep
@IgnoreExtraProperties
data class AuditLogItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = "",
    val detail: String = "",
    val status: String = "SUCCESS",
    @ServerTimestamp val createdAt: Timestamp? = null,
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AppDestination(val route: String) {
    VAULT("vault"),
    EDITOR("editor"),
    RUNNER("runner"),
    SHEETS("sheets"),
}

data class SyncFeedback(
    val isSyncing: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
)

data class RunResult(
    val snippetTitle: String = "",
    val language: SnippetLanguage = SnippetLanguage.JAVASCRIPT,
    val code: String = "",
    val executionId: Long = 0L,
)
