package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.DevVaultRepository
import com.example.data.firebase.friendlyFirestoreMessage
import com.example.data.model.AppDestination
import com.example.data.model.AuditLogItem
import com.example.data.model.RunResult
import com.example.data.model.SheetConfig
import com.example.data.model.SnippetItem
import com.example.data.model.SnippetLanguage
import com.example.data.model.SyncFeedback
import com.example.data.model.UiState
import com.example.data.sheets.SheetsSyncClient
import com.example.utils.CodeUtils
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EditorState(
    val editingId: String? = null,
    val editingVersion: Long = 1L,
    val title: String = "",
    val language: SnippetLanguage = SnippetLanguage.JAVASCRIPT,
    val code: String = "",
    val isSaving: Boolean = false,
)

class DevVaultViewModel(
    private val repository: DevVaultRepository,
    private val sheetsClient: SheetsSyncClient,
    private val currentUserId: String,
    private val currentIdTokenProvider: () -> String? = { null },
) : ViewModel() {

    val snippetsState: StateFlow<UiState<List<SnippetItem>>> = repository.observeSnippets(currentUserId)
        .map<List<SnippetItem>, UiState<List<SnippetItem>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing snippets", firestoreError ?: error)
            emit(UiState.Error(friendlyFirestoreMessage(firestoreError ?: error)))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading,
        )

    val sheetConfigState: StateFlow<SheetConfig> = repository.observeSheetConfig(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing sheet config", firestoreError ?: error)
            emit(SheetConfig(userId = currentUserId))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SheetConfig(userId = currentUserId),
        )

    val auditLogsState: StateFlow<List<AuditLogItem>> = repository.observeAuditLogs(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing audit logs", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList(),
        )

    private val _currentDestination = MutableStateFlow(AppDestination.VAULT)
    val currentDestination: StateFlow<AppDestination> = _currentDestination.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedLanguageFilter = MutableStateFlow<SnippetLanguage?>(null)
    val selectedLanguageFilter: StateFlow<SnippetLanguage?> = _selectedLanguageFilter.asStateFlow()

    private val _visibleLimit = MutableStateFlow(PAGE_SIZE)
    val visibleLimit: StateFlow<Int> = _visibleLimit.asStateFlow()

    private val _editorState = MutableStateFlow(EditorState())
    val editorState: StateFlow<EditorState> = _editorState.asStateFlow()

    private val _runnerState = MutableStateFlow(RunResult())
    val runnerState: StateFlow<RunResult> = _runnerState.asStateFlow()

    private val _syncFeedback = MutableStateFlow(SyncFeedback())
    val syncFeedback: StateFlow<SyncFeedback> = _syncFeedback.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var loginLogged = false

    init {
        logLoginOnce()
    }

    private fun logLoginOnce() {
        if (loginLogged) return
        loginLogged = true
        viewModelScope.launch {
            repository.appendAuditLog(
                userId = currentUserId,
                action = "LOGIN_SUCCESS",
                detail = "Masuk akun Google & memuat brankas otomatis",
                status = "SUCCESS",
            )
        }
    }

    fun navigateTo(destination: AppDestination) {
        _currentDestination.value = destination
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        _visibleLimit.value = PAGE_SIZE
    }

    fun onLanguageFilterSelected(language: SnippetLanguage?) {
        _selectedLanguageFilter.value = language
        _visibleLimit.value = PAGE_SIZE
    }

    fun loadMoreSnippets() {
        _visibleLimit.update { it + PAGE_SIZE }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun notifyMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun onEditorTitleChanged(title: String) {
        _editorState.update { it.copy(title = title.take(DevVaultRepository.MAX_TITLE_LENGTH)) }
    }

    fun onEditorLanguageChanged(language: SnippetLanguage) {
        _editorState.update { it.copy(language = language) }
    }

    fun onEditorCodeChanged(code: String) {
        _editorState.update { it.copy(code = code) }
    }

    fun startNewSnippet() {
        _editorState.value = EditorState()
        _currentDestination.value = AppDestination.EDITOR
    }

    fun startEditSnippet(snippet: SnippetItem) {
        _editorState.value = EditorState(
            editingId = snippet.id,
            editingVersion = snippet.syncVersion,
            title = snippet.title,
            language = snippet.languageEnum,
            code = snippet.code,
        )
        _currentDestination.value = AppDestination.EDITOR
    }

    fun cancelEdit() {
        _editorState.value = EditorState()
    }

    fun runSnippet(snippet: SnippetItem) {
        _runnerState.value = RunResult(
            snippetTitle = snippet.title,
            language = snippet.languageEnum,
            code = snippet.code,
            executionId = System.currentTimeMillis(),
        )
        _currentDestination.value = AppDestination.RUNNER
    }

    fun runDraftInEditor() {
        val draft = _editorState.value
        if (draft.code.isBlank()) {
            notifyMessage("Tempel kode terlebih dahulu sebelum menjalankan.")
            return
        }
        _runnerState.value = RunResult(
            snippetTitle = draft.title.ifBlank { "Draft Editor" },
            language = draft.language,
            code = draft.code,
            executionId = System.currentTimeMillis(),
        )
        _currentDestination.value = AppDestination.RUNNER
    }

    fun saveEditorSnippet() {
        val state = _editorState.value
        val title = state.title.trim()
        val code = state.code
        if (title.isEmpty() || code.isBlank()) {
            notifyMessage("Judul dan kode snippet tidak boleh kosong.")
            return
        }
        if (code.length > CodeUtils.MAX_FIRESTORE_CODE_CHARS) {
            notifyMessage("Ukuran kode melebihi batas aman 250.000 karakter per dokumen.")
            return
        }

        _editorState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val isEditing = !state.editingId.isNullOrBlank()
            val config = sheetConfigState.value
            val resultId: Result<String> = if (isEditing) {
                val targetId = state.editingId!!
                val nextVer = state.editingVersion + 1L
                repository.updateSnippet(
                    userId = currentUserId,
                    snippetId = targetId,
                    title = title,
                    language = state.language,
                    code = code,
                    nextVersion = nextVer,
                    sheetSynced = false,
                ).map { targetId }
            } else {
                repository.createSnippet(
                    userId = currentUserId,
                    title = title,
                    language = state.language,
                    code = code,
                    sheetSynced = false,
                )
            }

            resultId.onSuccess { savedId ->
                val action = if (isEditing) "SNIPPET_UPDATED" else "SNIPPET_CREATED"
                val detail = "${if (isEditing) "Diperbarui" else "Disimpan"}: $title (${state.language.shortLabel})"
                repository.appendAuditLog(currentUserId, action, detail, "SUCCESS")

                _editorState.value = EditorState()
                _currentDestination.value = AppDestination.VAULT
                notifyMessage(
                    if (isEditing) "Snippet diperbarui di Cloud Vault."
                    else "Snippet tersimpan di Cloud Vault."
                )

                if (config.isConfigured && config.autoSync) {
                    val tempItem = SnippetItem(
                        id = savedId,
                        userId = currentUserId,
                        title = title,
                        language = state.language.id,
                        code = code,
                        sizeBytes = CodeUtils.utf8ByteSize(code),
                        syncVersion = if (isEditing) state.editingVersion + 1L else 1L,
                    )
                    autoUpsertToSheet(config, tempItem)
                }
            }.onFailure { err ->
                _editorState.update { it.copy(isSaving = false) }
                notifyMessage(friendlyFirestoreMessage(err))
            }
        }
    }

    private suspend fun autoUpsertToSheet(config: SheetConfig, snippet: SnippetItem) {
        _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Menyinkronkan ke Google Sheets...")
        val res = sheetsClient.upsertSnippet(config, currentUserId, currentIdTokenProvider(), snippet)
        res.onSuccess { response ->
            repository.markSnippetSynced(currentUserId, snippet.id, true)
            val now = System.currentTimeMillis()
            repository.saveSheetConfig(
                currentUserId,
                config.copy(
                    spreadsheetId = response.spreadsheetId.ifBlank { config.spreadsheetId },
                    spreadsheetUrl = response.spreadsheetUrl.ifBlank { config.spreadsheetUrl },
                    sheetName = response.sheetName.ifBlank { config.sheetName },
                    lastSyncAtMillis = now,
                    lastSyncStatus = "Auto-sync berhasil: ${snippet.title}",
                ),
            )
            _syncFeedback.value = SyncFeedback(isSyncing = false, message = "Tersinkron ke Google Sheets.")
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Gagal auto-sync Google Sheets."
            repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
            _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
        }
    }

    fun deleteSnippet(snippet: SnippetItem) {
        viewModelScope.launch {
            repository.deleteSnippet(currentUserId, snippet.id)
                .onSuccess {
                    repository.appendAuditLog(
                        currentUserId,
                        "SNIPPET_DELETED",
                        "Dihapus: ${snippet.title}",
                        "WARNING",
                    )
                    notifyMessage("Snippet '${snippet.title}' dihapus.")
                    val config = sheetConfigState.value
                    if (config.isConfigured && config.autoSync) {
                        sheetsClient.deleteSnippet(
                            config,
                            currentUserId,
                            currentIdTokenProvider(),
                            snippet.id,
                        )
                    }
                }
                .onFailure { err ->
                    notifyMessage(friendlyFirestoreMessage(err))
                }
        }
    }

    fun saveSheetSettings(
        appsScriptUrl: String,
        sheetName: String,
        autoSync: Boolean,
    ) {
        viewModelScope.launch {
            val current = sheetConfigState.value
            val updated = current.copy(
                userId = currentUserId,
                appsScriptUrl = appsScriptUrl.trim(),
                sheetName = sheetName.trim().ifBlank { SheetConfig.DEFAULT_SHEET_NAME },
                autoSync = autoSync,
                lastSyncStatus = if (appsScriptUrl.trim().startsWith("https://")) {
                    "Konfigurasi tersimpan, siap inisialisasi"
                } else {
                    "Menunggu URL Web App HTTPS"
                },
            )
            repository.saveSheetConfig(currentUserId, updated)
                .onSuccess {
                    notifyMessage("Konfigurasi Google Sheets disimpan.")
                }
                .onFailure { err ->
                    notifyMessage(err.localizedMessage ?: "Gagal menyimpan konfigurasi.")
                }
        }
    }

    fun initializeGoogleSheet(appsScriptUrl: String, sheetName: String, autoSync: Boolean) {
        val url = appsScriptUrl.trim()
        if (!url.startsWith("https://")) {
            notifyMessage("Masukkan URL Web App Google Apps Script berawalan https:// terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Menyiapkan Spreadsheet & header otomatis...")
            val current = sheetConfigState.value
            val candidate = current.copy(
                userId = currentUserId,
                appsScriptUrl = url,
                sheetName = sheetName.trim().ifBlank { SheetConfig.DEFAULT_SHEET_NAME },
                autoSync = autoSync,
            )
            sheetsClient.initSheet(candidate, currentUserId, currentIdTokenProvider())
                .onSuccess { response ->
                    val now = System.currentTimeMillis()
                    val saved = candidate.copy(
                        spreadsheetId = response.spreadsheetId,
                        spreadsheetUrl = response.spreadsheetUrl,
                        sheetName = response.sheetName,
                        lastSyncAtMillis = now,
                        lastSyncStatus = "Spreadsheet siap (${response.rowCount} baris)",
                        lastSyncCount = response.rowCount.toLong(),
                    )
                    repository.saveSheetConfig(currentUserId, saved)
                    repository.appendAuditLog(
                        currentUserId,
                        "SHEET_INIT",
                        "Sheet '${response.sheetName}' aktif (${response.rowCount} baris)",
                        "SUCCESS",
                    )
                    _syncFeedback.value = SyncFeedback(
                        isSyncing = false,
                        message = "Spreadsheet & header otomatis siap digunakan.",
                    )
                    notifyMessage("Google Sheets terhubung otomatis!")
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Inisialisasi Google Sheets gagal."
                    repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                    notifyMessage(msg)
                }
        }
    }

    fun pushAllToGoogleSheet() {
        val config = sheetConfigState.value
        if (!config.isConfigured) {
            notifyMessage("Hubungkan URL Web App Google Apps Script terlebih dahulu.")
            return
        }
        val items = (snippetsState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Mengirim ${items.size} snippet ke Sheets...")
            sheetsClient.bulkSyncPush(config, currentUserId, currentIdTokenProvider(), items)
                .onSuccess { response ->
                    items.forEach { item ->
                        if (!item.sheetSynced) {
                            repository.markSnippetSynced(currentUserId, item.id, true)
                        }
                    }
                    val now = System.currentTimeMillis()
                    repository.saveSheetConfig(
                        currentUserId,
                        config.copy(
                            spreadsheetId = response.spreadsheetId.ifBlank { config.spreadsheetId },
                            spreadsheetUrl = response.spreadsheetUrl.ifBlank { config.spreadsheetUrl },
                            sheetName = response.sheetName.ifBlank { config.sheetName },
                            lastSyncAtMillis = now,
                            lastSyncStatus = "Push selesai (${response.rowCount} baris)",
                            lastSyncCount = response.rowCount.toLong(),
                        ),
                    )
                    repository.appendAuditLog(
                        currentUserId,
                        "SHEET_SYNC_PUSH",
                        "Push ${items.size} snippet ke Google Sheets",
                        "SUCCESS",
                    )
                    _syncFeedback.value = SyncFeedback(
                        isSyncing = false,
                        message = "Push selesai (${response.rowCount} baris di Google Sheets).",
                    )
                    notifyMessage("Berhasil sinkronisasi ${items.size} snippet ke Google Sheets.")
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Gagal mengirim data ke Google Sheets."
                    repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                    notifyMessage(msg)
                }
        }
    }

    fun pullFromGoogleSheet() {
        val config = sheetConfigState.value
        if (!config.isConfigured) {
            notifyMessage("Hubungkan URL Web App Google Apps Script terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Memuat data dari Google Sheets...")
            sheetsClient.pullSnippets(config, currentUserId, currentIdTokenProvider())
                .onSuccess { response ->
                    val existingMap = (snippetsState.value as? UiState.Success)?.data
                        ?.associateBy { it.id }
                        .orEmpty()
                    var importedCount = 0
                    response.snippets.forEach { remote ->
                        val local = existingMap[remote.id]
                        if (local == null) {
                            val created = repository.createSnippet(
                                userId = currentUserId,
                                title = remote.title,
                                language = remote.language,
                                code = remote.code,
                                forcedId = remote.id,
                                sheetSynced = true,
                            )
                            if (created.isSuccess) importedCount++
                        } else if (remote.syncVersion > local.syncVersion) {
                            val updated = repository.updateSnippet(
                                userId = currentUserId,
                                snippetId = local.id,
                                title = remote.title,
                                language = remote.language,
                                code = remote.code,
                                nextVersion = remote.syncVersion,
                                sheetSynced = true,
                            )
                            if (updated.isSuccess) importedCount++
                        }
                    }
                    val now = System.currentTimeMillis()
                    repository.saveSheetConfig(
                        currentUserId,
                        config.copy(
                            spreadsheetId = response.spreadsheetId.ifBlank { config.spreadsheetId },
                            spreadsheetUrl = response.spreadsheetUrl.ifBlank { config.spreadsheetUrl },
                            sheetName = response.sheetName.ifBlank { config.sheetName },
                            lastSyncAtMillis = now,
                            lastSyncStatus = "Pull selesai ($importedCount diperbarui)",
                            lastSyncCount = response.snippets.size.toLong(),
                        ),
                    )
                    repository.appendAuditLog(
                        currentUserId,
                        "SHEET_SYNC_PULL",
                        "Pull ${response.snippets.size} baris ($importedCount diperbarui)",
                        "SUCCESS",
                    )
                    _syncFeedback.value = SyncFeedback(
                        isSyncing = false,
                        message = "Pull selesai ($importedCount snippet baru/diperbarui).",
                    )
                    notifyMessage("Data Google Sheets berhasil dimuat ($importedCount diperbarui).")
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Gagal memuat data dari Google Sheets."
                    repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                    notifyMessage(msg)
                }
        }
    }

    fun importJsonContent(rawJson: String) {
        viewModelScope.launch {
            try {
                val parsed = SheetsSyncClient.parseImportJson(rawJson)
                if (parsed.isEmpty()) {
                    notifyMessage("Tidak ada snippet valid di dalam file JSON.")
                    return@launch
                }
                var count = 0
                parsed.forEach { item ->
                    val res = repository.createSnippet(
                        userId = currentUserId,
                        title = item.title,
                        language = item.language,
                        code = item.code,
                        forcedId = item.id,
                        sheetSynced = false,
                    )
                    if (res.isSuccess) count++
                }
                repository.appendAuditLog(
                    currentUserId,
                    "IMPORT_JSON",
                    "Impor $count snippet dari file JSON",
                    "SUCCESS",
                )
                notifyMessage("Berhasil mengimpor $count snippet dari JSON.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notifyMessage("File JSON tidak valid: ${e.localizedMessage}")
            }
        }
    }

    fun recordExportEvent(format: String, count: Int) {
        viewModelScope.launch {
            val action = if (format.equals("CSV", ignoreCase = true)) "EXPORT_CSV" else "EXPORT_JSON"
            repository.appendAuditLog(
                currentUserId,
                action,
                "Ekspor $count snippet ke format $format",
                "SUCCESS",
            )
        }
    }

    private companion object {
        const val TAG = "DevVaultVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val PAGE_SIZE = 25
    }
}
