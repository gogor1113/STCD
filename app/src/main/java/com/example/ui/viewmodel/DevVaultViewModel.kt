package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.DevVaultRepository
import com.example.data.firebase.friendlyFirestoreMessage
import com.example.data.model.AppDestination
import com.example.data.model.AuditLogItem
import com.example.data.model.DriveFileItem
import com.example.data.model.RunResult
import com.example.data.model.SheetConfig
import com.example.data.model.SnippetItem
import com.example.data.model.SnippetLanguage
import com.example.data.model.SyncFeedback
import com.example.data.model.UiState
import com.example.data.sheets.GoogleWorkspaceClient
import com.example.data.sheets.SheetRemoteSnippet
import com.example.data.sheets.SheetsSyncClient
import com.example.utils.CodeUtils
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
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
    private val workspaceClient: GoogleWorkspaceClient,
    private val currentUserId: String,
    private val currentUserEmail: String? = null,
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

    private val _driveFilesState = MutableStateFlow<UiState<List<DriveFileItem>>>(UiState.Success(emptyList()))
    val driveFilesState: StateFlow<UiState<List<DriveFileItem>>> = _driveFilesState.asStateFlow()

    private val _workspaceAuthorized = MutableStateFlow(false)
    val workspaceAuthorized: StateFlow<Boolean> = _workspaceAuthorized.asStateFlow()

    private val _workspaceStatus = MutableStateFlow("Menunggu izin Google Drive & Sheets")
    val workspaceStatus: StateFlow<String> = _workspaceStatus.asStateFlow()

    @Volatile
    private var inMemoryWorkspaceToken: String? = null

    private var loginLogged = false
    private var initialWorkspaceSynced = false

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
                detail = "Masuk akun Google (${currentUserEmail ?: currentUserId.take(8)}) & memuat vault otomatis",
                status = "SUCCESS",
            )
        }
    }

    fun onWorkspaceAccessTokenGranted(token: String) {
        inMemoryWorkspaceToken = token
        _workspaceAuthorized.value = true
        _workspaceStatus.value = "Google Drive & Sheets terhubung"
        if (!initialWorkspaceSynced) {
            initialWorkspaceSynced = true
            autoLoadWorkspaceData()
        }
    }

    fun onWorkspaceAuthorizationMissing(reason: String) {
        _workspaceStatus.value = reason
    }

    fun clearWorkspaceToken() {
        inMemoryWorkspaceToken = null
        _workspaceAuthorized.value = false
    }

    fun autoLoadWorkspaceData() {
        val token = inMemoryWorkspaceToken
        if (token.isNullOrBlank()) {
            val config = sheetConfigState.value
            if (config.isConfigured) {
                pullFromGoogleSheet()
            } else {
                _workspaceStatus.value = "Ketuk Hubungkan Drive & Sheets untuk memuat data otomatis."
            }
            return
        }

        viewModelScope.launch {
            _driveFilesState.value = UiState.Loading
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Memuat Google Drive & mencari Spreadsheet...")
            _workspaceStatus.value = "Memindai file Google Drive akun ini..."

            val driveResult = workspaceClient.listDriveFiles(token)
            driveResult.onSuccess { files ->
                _driveFilesState.value = UiState.Success(files)
                val currentConfig = repository.observeSheetConfig(currentUserId).firstOrNull()
                    ?: sheetConfigState.value

                val matchedSpreadsheetId = currentConfig.spreadsheetId.takeIf { id ->
                    id.isNotBlank() && files.any { it.id == id }
                } ?: workspaceClient.findBestStdcSpreadsheet(files)?.id.orEmpty()

                if (matchedSpreadsheetId.isNotBlank()) {
                    _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Spreadsheet ditemukan, memuat data otomatis...")
                    connectAndPullSpreadsheetInternal(token, matchedSpreadsheetId, currentConfig.sheetName, currentConfig)
                } else {
                    val sheetCount = files.count { it.isSpreadsheet }
                    _workspaceStatus.value = if (sheetCount > 0) {
                        "$sheetCount Spreadsheet ditemukan di Drive. Pilih salah satu atau buat Spreadsheet STDC baru."
                    } else {
                        "Belum ada Spreadsheet STDC. Ketuk 'Buat Spreadsheet Otomatis' untuk membuatnya."
                    }
                    _syncFeedback.value = SyncFeedback(
                        isSyncing = false,
                        message = "Drive dimuat (${files.size} file). Siap buat atau hubungkan Spreadsheet.",
                    )
                }
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Gagal memuat Google Drive."
                if (msg.contains("kedaluwarsa", ignoreCase = true)) {
                    clearWorkspaceToken()
                }
                _driveFilesState.value = UiState.Error(msg)
                _workspaceStatus.value = msg
                _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
            }
        }
    }

    fun createAndConnectSpreadsheet(customTitle: String = "") {
        val token = inMemoryWorkspaceToken
        if (token.isNullOrBlank()) {
            val config = sheetConfigState.value
            if (config.isConfigured) {
                viewModelScope.launch {
                    val title = customTitle.ifBlank {
                        val acct = currentUserEmail?.substringBefore('@') ?: currentUserId.take(8)
                        "${GoogleWorkspaceClient.DEFAULT_SPREADSHEET_TITLE} - $acct"
                    }
                    _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Membuat Spreadsheet baru via Apps Script...")
                    sheetsClient.createSpreadsheet(config, currentUserId, currentIdTokenProvider(), title)
                        .onSuccess { response ->
                            saveConnectedConfigAndNotify(config, response.spreadsheetId, response.spreadsheetUrl, response.sheetName, response.rowCount, response.message)
                            if (response.driveFiles.isNotEmpty()) {
                                _driveFilesState.value = UiState.Success(response.driveFiles)
                            }
                        }
                        .onFailure { err ->
                            val msg = err.localizedMessage ?: "Gagal membuat Spreadsheet baru."
                            _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                            notifyMessage(msg)
                        }
                }
            } else {
                notifyMessage("Hubungkan izin Google Drive & Sheets terlebih dahulu.")
            }
            return
        }

        viewModelScope.launch {
            val currentConfig = sheetConfigState.value
            val acctLabel = currentUserEmail?.substringBefore('@') ?: currentUserId.take(8)
            val title = customTitle.trim().ifBlank {
                "${GoogleWorkspaceClient.DEFAULT_SPREADSHEET_TITLE} - $acctLabel"
            }
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Membuat '$title' di Google Drive...")
            workspaceClient.createSpreadsheet(token, title, currentConfig.sheetName)
                .onSuccess { created ->
                    val items = (snippetsState.value as? UiState.Success)?.data.orEmpty()
                    var pushed = 0
                    if (items.isNotEmpty()) {
                        pushed = workspaceClient.pushAllSnippetsToSpreadsheet(
                            token, created.spreadsheetId, created.sheetName, currentUserId, items
                        ).getOrNull()?.totalUserRows ?: 0
                        workspaceClient.upsertDriveBackupJson(token, currentUserId, items)
                        items.forEach { if (!it.sheetSynced) repository.markSnippetSynced(currentUserId, it.id, true) }
                    }
                    saveConnectedConfigAndNotify(
                        baseConfig = currentConfig,
                        spreadsheetId = created.spreadsheetId,
                        spreadsheetUrl = created.spreadsheetUrl,
                        sheetName = created.sheetName,
                        rowCount = pushed,
                        statusMsg = "Spreadsheet '${title}' dibuat & backup Drive permanen aktif ($pushed baris)",
                    )
                    // Refresh Drive list so the newly created spreadsheet shows up immediately
                    workspaceClient.listDriveFiles(token).onSuccess { _driveFilesState.value = UiState.Success(it) }
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Gagal membuat Spreadsheet di Google Drive."
                    repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                    notifyMessage(msg)
                }
        }
    }

    fun connectDriveSpreadsheet(file: DriveFileItem) {
        val token = inMemoryWorkspaceToken
        if (token.isNullOrBlank()) {
            notifyMessage("Hubungkan izin Google Drive & Sheets terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Menghubungkan '${file.name}'...")
            connectAndPullSpreadsheetInternal(token, file.id, sheetConfigState.value.sheetName, sheetConfigState.value)
        }
    }

    fun importDriveFile(file: DriveFileItem) {
        val token = inMemoryWorkspaceToken
        if (token.isNullOrBlank()) {
            notifyMessage("Hubungkan izin Google Drive & Sheets terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Memuat '${file.name}' dari Google Drive...")
            workspaceClient.downloadDriveFileAsSnippet(token, file)
                .onSuccess { imported ->
                    val count = mergeRemoteSnippets(imported, markSynced = false)
                    repository.appendAuditLog(currentUserId, "IMPORT_JSON", "Muat $count item dari Drive '${file.name}'", "SUCCESS")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = "$count item dimuat dari '${file.name}'.")
                    notifyMessage("Berhasil memuat $count data dari Google Drive.")
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Gagal memuat file Drive."
                    repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                    notifyMessage(msg)
                }
        }
    }

    private suspend fun connectAndPullSpreadsheetInternal(
        token: String,
        spreadsheetId: String,
        sheetName: String,
        baseConfig: SheetConfig,
    ) {
        workspaceClient.pullSnippetsFromSpreadsheet(
            accessToken = token,
            spreadsheetId = spreadsheetId,
            preferredSheetName = sheetName,
            activeUserId = currentUserId,
            activeUserEmail = currentUserEmail,
        ).onSuccess { result ->
            // Merge both Sheet rows and permanent Drive JSON backup (preserves >49k-char snippets)
            val driveBackup = workspaceClient.pullDriveBackupJson(token, currentUserId).getOrDefault(emptyList())
            val combinedRemote = combineRemoteSnippets(result.snippets, driveBackup)
            val updatedCount = mergeRemoteSnippets(combinedRemote, markSynced = true)

            // Non-destructive push back so local-only items also persist permanently to Sheet & Drive
            val localAfterMerge = repository.observeSnippets(currentUserId).firstOrNull()
                ?: (snippetsState.value as? UiState.Success)?.data.orEmpty()
            var finalRowCount = result.rowCount
            if (baseConfig.autoSync && localAfterMerge.isNotEmpty()) {
                val pushRes = workspaceClient.pushAllSnippetsToSpreadsheet(
                    token, result.spreadsheetId, result.sheetName, currentUserId, localAfterMerge
                ).getOrNull()
                if (pushRes != null) {
                    finalRowCount = pushRes.totalUserRows
                }
                workspaceClient.upsertDriveBackupJson(token, currentUserId, localAfterMerge)
                localAfterMerge.forEach { if (!it.sheetSynced) repository.markSnippetSynced(currentUserId, it.id, true) }
            }

            saveConnectedConfigAndNotify(
                baseConfig = baseConfig,
                spreadsheetId = result.spreadsheetId,
                spreadsheetUrl = result.spreadsheetUrl,
                sheetName = result.sheetName,
                rowCount = finalRowCount,
                statusMsg = "Sinkron permanen aktif ($finalRowCount baris, $updatedCount diperbarui)",
            )
            _workspaceStatus.value = "Sinkron permanen: ${result.sheetName} ($finalRowCount baris + backup Drive)"
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Gagal memuat data Spreadsheet."
            repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
            _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
            notifyMessage(msg)
        }
    }

    private fun combineRemoteSnippets(
        sheetItems: List<SheetRemoteSnippet>,
        driveBackupItems: List<SheetRemoteSnippet>,
    ): List<SheetRemoteSnippet> {
        val map = LinkedHashMap<String, SheetRemoteSnippet>()
        sheetItems.forEach { map[it.id] = it }
        driveBackupItems.forEach { drv ->
            val existing = map[drv.id]
            if (existing == null ||
                drv.syncVersion > existing.syncVersion ||
                (drv.syncVersion == existing.syncVersion && drv.code.length > existing.code.length)
            ) {
                map[drv.id] = drv
            }
        }
        return map.values.toList()
    }

    private suspend fun mergeRemoteSnippets(
        remotes: List<SheetRemoteSnippet>,
        markSynced: Boolean,
    ): Int {
        val existingMap = (snippetsState.value as? UiState.Success)?.data
            ?.associateBy { it.id }
            .orEmpty()
        var count = 0
        remotes.forEach { remote ->
            val local = existingMap[remote.id]
            if (local == null) {
                val created = repository.createSnippet(
                    userId = currentUserId,
                    title = remote.title,
                    language = remote.language,
                    code = remote.code,
                    forcedId = remote.id,
                    sheetSynced = markSynced,
                )
                if (created.isSuccess) count++
            } else if (remote.syncVersion > local.syncVersion) {
                val updated = repository.updateSnippet(
                    userId = currentUserId,
                    snippetId = local.id,
                    title = remote.title,
                    language = remote.language,
                    code = remote.code,
                    nextVersion = remote.syncVersion,
                    sheetSynced = markSynced,
                )
                if (updated.isSuccess) count++
            }
        }
        return count
    }

    private suspend fun saveConnectedConfigAndNotify(
        baseConfig: SheetConfig,
        spreadsheetId: String,
        spreadsheetUrl: String,
        sheetName: String,
        rowCount: Int,
        statusMsg: String,
    ) {
        val now = System.currentTimeMillis()
        repository.saveSheetConfig(
            currentUserId,
            baseConfig.copy(
                userId = currentUserId,
                spreadsheetId = spreadsheetId.ifBlank { baseConfig.spreadsheetId },
                spreadsheetUrl = spreadsheetUrl.ifBlank { baseConfig.spreadsheetUrl },
                sheetName = sheetName.ifBlank { baseConfig.sheetName },
                lastSyncAtMillis = now,
                lastSyncStatus = statusMsg.take(200),
                lastSyncCount = rowCount.toLong().coerceAtLeast(0L),
            ),
        )
        repository.appendAuditLog(currentUserId, "SHEET_INIT", statusMsg.take(280), "SUCCESS")
        _syncFeedback.value = SyncFeedback(isSyncing = false, message = statusMsg)
        notifyMessage(statusMsg)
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

                val token = inMemoryWorkspaceToken
                if (config.autoSync && (!token.isNullOrBlank() && config.hasSpreadsheetLinked || config.isConfigured)) {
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
        val token = inMemoryWorkspaceToken
        if (!token.isNullOrBlank() && config.spreadsheetId.isNotBlank()) {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Auto-sync permanen ke Sheet & Drive...")
            val currentItems = (snippetsState.value as? UiState.Success)?.data.orEmpty()
                .filter { it.id != snippet.id } + snippet
            workspaceClient.pushAllSnippetsToSpreadsheet(
                token, config.spreadsheetId, config.sheetName, currentUserId, currentItems
            ).onSuccess { pushResult ->
                // Pull any newer remote rows discovered during merge without losing local edits
                mergeRemoteSnippets(pushResult.mergedSnippets, markSynced = true)
                val fullItems = (repository.observeSnippets(currentUserId).firstOrNull() ?: currentItems)
                    .filter { it.id != snippet.id } + snippet
                workspaceClient.upsertDriveBackupJson(token, currentUserId, fullItems)
                repository.markSnippetSynced(currentUserId, snippet.id, true)
                repository.saveSheetConfig(
                    currentUserId,
                    config.copy(
                        lastSyncAtMillis = System.currentTimeMillis(),
                        lastSyncStatus = "Auto-sync permanen: ${snippet.title}",
                        lastSyncCount = pushResult.totalUserRows.toLong(),
                    ),
                )
                _syncFeedback.value = SyncFeedback(isSyncing = false, message = "Tersinkron permanen ke Sheet & Drive.")
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Gagal auto-sync Google Sheets."
                repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
            }
            return
        }
        if (!config.isConfigured) return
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
                        "Hapus manual: ${snippet.title}",
                        "WARNING",
                    )
                    notifyMessage("Snippet '${snippet.title}' dihapus manual.")
                    val config = sheetConfigState.value
                    val token = inMemoryWorkspaceToken
                    if (!token.isNullOrBlank() && config.spreadsheetId.isNotBlank()) {
                        workspaceClient.deleteSnippetFromSpreadsheet(
                            accessToken = token,
                            spreadsheetId = config.spreadsheetId,
                            preferredSheetName = config.sheetName,
                            userId = currentUserId,
                            snippetId = snippet.id,
                        ).onFailure { err ->
                            repository.appendAuditLog(
                                currentUserId,
                                "SHEET_SYNC_ERROR",
                                err.localizedMessage ?: "Gagal menghapus baris di Sheet",
                                "ERROR",
                            )
                        }
                        val remaining = (snippetsState.value as? UiState.Success)?.data.orEmpty()
                            .filter { it.id != snippet.id }
                        workspaceClient.upsertDriveBackupJson(token, currentUserId, remaining)
                    } else if (config.isConfigured && config.autoSync) {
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
        val token = inMemoryWorkspaceToken
        val items = (snippetsState.value as? UiState.Success)?.data.orEmpty()

        if (!token.isNullOrBlank() && config.spreadsheetId.isNotBlank()) {
            viewModelScope.launch {
                _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Sinkronisasi permanen ${items.size} snippet ke Sheet & Drive...")
                val driveBackup = workspaceClient.pullDriveBackupJson(token, currentUserId).getOrDefault(emptyList())
                if (driveBackup.isNotEmpty()) {
                    mergeRemoteSnippets(driveBackup, markSynced = true)
                }
                val latestLocal = repository.observeSnippets(currentUserId).firstOrNull() ?: items
                workspaceClient.pushAllSnippetsToSpreadsheet(
                    token, config.spreadsheetId, config.sheetName, currentUserId, latestLocal
                ).onSuccess { mergeResult ->
                    val pulledBack = mergeRemoteSnippets(mergeResult.mergedSnippets, markSynced = true)
                    val finalItems = repository.observeSnippets(currentUserId).firstOrNull() ?: latestLocal
                    workspaceClient.upsertDriveBackupJson(token, currentUserId, finalItems)
                    finalItems.forEach { if (!it.sheetSynced) repository.markSnippetSynced(currentUserId, it.id, true) }
                    repository.saveSheetConfig(
                        currentUserId,
                        config.copy(
                            lastSyncAtMillis = System.currentTimeMillis(),
                            lastSyncStatus = "Sync permanen (${mergeResult.totalUserRows} baris, $pulledBack ditarik)",
                            lastSyncCount = mergeResult.totalUserRows.toLong(),
                        ),
                    )
                    repository.appendAuditLog(
                        currentUserId,
                        "SHEET_SYNC_PUSH",
                        "Merge permanen ${mergeResult.pushedCount} item (total ${mergeResult.totalUserRows} + Drive backup)",
                        "SUCCESS",
                    )
                    _syncFeedback.value = SyncFeedback(
                        isSyncing = false,
                        message = "Sync permanen selesai (${mergeResult.totalUserRows} baris di Sheet & Drive).",
                    )
                    notifyMessage("Data permanen tersinkron (${mergeResult.totalUserRows} baris).")
                }.onFailure { err ->
                    val msg = err.localizedMessage ?: "Gagal sinkronisasi Google Sheets."
                    repository.appendAuditLog(currentUserId, "SHEET_SYNC_ERROR", msg, "ERROR")
                    _syncFeedback.value = SyncFeedback(isSyncing = false, message = msg, isError = true)
                    notifyMessage(msg)
                }
            }
            return
        }

        if (!config.isConfigured) {
            notifyMessage("Hubungkan Google Drive & Sheets atau buat Spreadsheet terlebih dahulu.")
            return
        }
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
        val token = inMemoryWorkspaceToken
        if (!token.isNullOrBlank() && config.spreadsheetId.isNotBlank()) {
            viewModelScope.launch {
                _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Memuat data dari Google Sheets...")
                connectAndPullSpreadsheetInternal(token, config.spreadsheetId, config.sheetName, config)
            }
            return
        }
        if (!config.isConfigured) {
            notifyMessage("Hubungkan Google Drive & Sheets atau URL Web App terlebih dahulu.")
            return
        }
        viewModelScope.launch {
            _syncFeedback.value = SyncFeedback(isSyncing = true, message = "Memuat data dari Google Sheets...")
            sheetsClient.pullSnippets(config, currentUserId, currentIdTokenProvider())
                .onSuccess { response ->
                    val importedCount = mergeRemoteSnippets(response.snippets, markSynced = true)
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
        const val TAG = "STDC_VM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val PAGE_SIZE = 25
    }
}
