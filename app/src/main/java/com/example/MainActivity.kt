package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.compose.AsyncImage
import com.example.data.auth.WorkspaceAuthOutcome
import com.example.data.auth.extractWorkspaceTokenFromIntent
import com.example.data.auth.findActivity
import com.example.data.auth.requestWorkspaceAuthorization
import com.example.data.auth.signOutGoogle
import com.example.data.firebase.DevVaultRepository
import com.example.data.model.AppDestination
import com.example.data.model.SnippetItem
import com.example.data.model.UiState
import com.example.data.sheets.GoogleWorkspaceClient
import com.example.data.sheets.SheetsSyncClient
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.RunnerScreen
import com.example.ui.screens.SheetsSyncScreen
import com.example.ui.screens.VaultScreen
import com.example.ui.theme.DevVaultTheme
import com.example.ui.theme.VaultBg
import com.example.ui.theme.VaultBgDeep
import com.example.ui.theme.VaultOnAccent
import com.example.ui.theme.VaultPrimary
import com.example.ui.theme.VaultSurface
import com.example.ui.theme.VaultSurfaceHeader
import com.example.ui.theme.VaultTextSecondary
import com.example.ui.viewmodel.DevVaultViewModel
import com.example.utils.CodeUtils
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DevVaultTheme {
                DevVaultRootApp()
            }
        }
    }
}

private data class NavTab(
    val destination: AppDestination,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val NAV_TABS = listOf(
    NavTab(AppDestination.VAULT, "Vault", Icons.Rounded.FolderCopy, Icons.Outlined.FolderCopy),
    NavTab(AppDestination.EDITOR, "Editor", Icons.Rounded.EditNote, Icons.Outlined.EditNote),
    NavTab(AppDestination.RUNNER, "Runner", Icons.Rounded.PlayArrow, Icons.Outlined.PlayArrow),
    NavTab(AppDestination.SHEETS, "Drive", Icons.Rounded.TableChart, Icons.Outlined.TableChart),
)

@Composable
private fun DevVaultRootApp() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    var lastGoogleIdToken by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
            if (auth.currentUser == null) {
                lastGoogleIdToken = null
            }
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            onAuthSuccess = { token ->
                if (!token.isNullOrBlank()) {
                    lastGoogleIdToken = token
                }
                currentUser = Firebase.auth.currentUser
            },
        )
    } else {
        key(user.uid) {
            AuthenticatedDevVaultShell(
                user = user,
                googleIdTokenProvider = { lastGoogleIdToken },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedDevVaultShell(
    user: FirebaseUser,
    googleIdTokenProvider: () -> String?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: DevVaultViewModel = viewModel(
        key = user.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                DevVaultViewModel(
                    repository = DevVaultRepository(db),
                    sheetsClient = SheetsSyncClient(),
                    workspaceClient = GoogleWorkspaceClient(),
                    currentUserId = user.uid,
                    currentUserEmail = user.email,
                    currentIdTokenProvider = googleIdTokenProvider,
                )
            }
        },
    )

    val currentDestination by viewModel.currentDestination.collectAsStateWithLifecycle()
    val snippetsState by viewModel.snippetsState.collectAsStateWithLifecycle()
    val sheetConfig by viewModel.sheetConfigState.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogsState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedLanguage by viewModel.selectedLanguageFilter.collectAsStateWithLifecycle()
    val visibleLimit by viewModel.visibleLimit.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val runnerState by viewModel.runnerState.collectAsStateWithLifecycle()
    val syncFeedback by viewModel.syncFeedback.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val driveFilesState by viewModel.driveFilesState.collectAsStateWithLifecycle()
    val workspaceAuthorized by viewModel.workspaceAuthorized.collectAsStateWithLifecycle()
    val workspaceStatus by viewModel.workspaceStatus.collectAsStateWithLifecycle()

    val workspaceAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        val act = context.findActivity()
        if (activityResult.resultCode == Activity.RESULT_OK && act != null) {
            when (val outcome = extractWorkspaceTokenFromIntent(act, activityResult.data)) {
                is WorkspaceAuthOutcome.Authorized -> viewModel.onWorkspaceAccessTokenGranted(outcome.accessToken)
                is WorkspaceAuthOutcome.Error -> viewModel.onWorkspaceAuthorizationMissing(outcome.message)
                is WorkspaceAuthOutcome.ResolutionRequired -> Unit
            }
        } else {
            viewModel.onWorkspaceAuthorizationMissing("Izin Drive & Sheets belum disetujui. Ketuk Hubungkan Drive untuk memuat data.")
        }
    }

    val triggerWorkspaceAuth: () -> Unit = {
        val act = context.findActivity()
        if (act != null) {
            scope.launch {
                when (val outcome = requestWorkspaceAuthorization(act, user.email)) {
                    is WorkspaceAuthOutcome.Authorized -> viewModel.onWorkspaceAccessTokenGranted(outcome.accessToken)
                    is WorkspaceAuthOutcome.ResolutionRequired -> {
                        runCatching {
                            workspaceAuthLauncher.launch(
                                IntentSenderRequest.Builder(outcome.pendingIntent.intentSender).build()
                            )
                        }.onFailure {
                            viewModel.onWorkspaceAuthorizationMissing("Gagal membuka dialog izin Google Drive.")
                        }
                    }
                    is WorkspaceAuthOutcome.Error -> {
                        viewModel.onWorkspaceAuthorizationMissing(outcome.message)
                    }
                }
            }
        }
    }

    LaunchedEffect(user.uid) {
        triggerWorkspaceAuth()
    }

    var pendingExportText by remember { mutableStateOf<String?>(null) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val content = pendingExportText
        pendingExportText = null
        if (uri != null && content != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(content.toByteArray(Charsets.UTF_8))
                        }
                    }.isSuccess
                }
                if (ok) {
                    val count = (snippetsState as? UiState.Success)?.data?.size ?: 0
                    viewModel.recordExportEvent("JSON", count)
                    viewModel.notifyMessage("Cadangan JSON berhasil diekspor.")
                } else {
                    viewModel.notifyMessage("Gagal menulis file JSON.")
                }
            }
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val content = pendingExportText
        pendingExportText = null
        if (uri != null && content != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(content.toByteArray(Charsets.UTF_8))
                        }
                    }.isSuccess
                }
                if (ok) {
                    val count = (snippetsState as? UiState.Success)?.data?.size ?: 0
                    viewModel.recordExportEvent("CSV", count)
                    viewModel.notifyMessage("File CSV siap diimpor ke Google Sheets.")
                } else {
                    viewModel.notifyMessage("Gagal menulis file CSV.")
                }
            }
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val content = pendingExportText
        pendingExportText = null
        if (uri != null && content != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(content.toByteArray(Charsets.UTF_8))
                        }
                    }.isSuccess
                }
                viewModel.notifyMessage(
                    if (ok) "Snippet berhasil diunduh sebagai file .txt."
                    else "Gagal mengunduh file teks."
                )
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (!raw.isNullOrBlank()) {
                    viewModel.importJsonContent(raw)
                } else {
                    viewModel.notifyMessage("File JSON kosong atau tidak dapat dibaca.")
                }
            }
        }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    // Back handler returns secondary tabs to Vault
    BackHandler(enabled = currentDestination != AppDestination.VAULT) {
        viewModel.navigateTo(AppDestination.VAULT)
    }

    val copyToClipboard: (String, String, String) -> Unit = { label, text, feedback ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        viewModel.notifyMessage(feedback)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(VaultBgDeep, VaultBg))),
    ) {
        val useNavRail = maxWidth >= 700.dp

        val screenContent: @Composable (Modifier) -> Unit = { contentMod ->
            when (currentDestination) {
                AppDestination.VAULT -> VaultScreen(
                    snippetsState = snippetsState,
                    sheetConfig = sheetConfig,
                    syncFeedback = syncFeedback,
                    searchQuery = searchQuery,
                    selectedLanguage = selectedLanguage,
                    visibleLimit = visibleLimit,
                    onSearchChanged = viewModel::onSearchQueryChanged,
                    onLanguageSelected = viewModel::onLanguageFilterSelected,
                    onLoadMore = viewModel::loadMoreSnippets,
                    onNewSnippet = viewModel::startNewSnippet,
                    onRunSnippet = viewModel::runSnippet,
                    onCopySnippet = { s ->
                        copyToClipboard(s.title, s.code, "Kode '${s.title}' disalin ke clipboard.")
                    },
                    onEditSnippet = viewModel::startEditSnippet,
                    onExportTxt = { s ->
                        pendingExportText = s.code
                        exportTxtLauncher.launch(CodeUtils.sanitizeFileName(s.title, "txt"))
                    },
                    onDeleteSnippet = viewModel::deleteSnippet,
                    onImportJson = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                    onExportJson = { list: List<SnippetItem> ->
                        pendingExportText = SheetsSyncClient.exportToDevVaultJson(list)
                        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        exportJsonLauncher.launch("STDC_$dateStr.json")
                    },
                    onPushSync = viewModel::pushAllToGoogleSheet,
                    onOpenSheetsTab = { viewModel.navigateTo(AppDestination.SHEETS) },
                    modifier = contentMod,
                )

                AppDestination.EDITOR -> EditorScreen(
                    state = editorState,
                    onTitleChanged = viewModel::onEditorTitleChanged,
                    onLanguageChanged = viewModel::onEditorLanguageChanged,
                    onCodeChanged = viewModel::onEditorCodeChanged,
                    onCancelEdit = viewModel::cancelEdit,
                    onRunDraft = viewModel::runDraftInEditor,
                    onSave = viewModel::saveEditorSnippet,
                    modifier = contentMod,
                )

                AppDestination.RUNNER -> RunnerScreen(
                    runState = runnerState,
                    snippetsState = snippetsState,
                    onSelectSnippet = viewModel::runSnippet,
                    modifier = contentMod,
                )

                AppDestination.SHEETS -> SheetsSyncScreen(
                    accountLabel = user.email ?: user.displayName ?: user.uid.take(8),
                    workspaceAuthorized = workspaceAuthorized,
                    workspaceStatus = workspaceStatus,
                    driveFilesState = driveFilesState,
                    sheetConfig = sheetConfig,
                    auditLogs = auditLogs,
                    syncFeedback = syncFeedback,
                    onRequestWorkspaceAccess = triggerWorkspaceAuth,
                    onRefreshDrive = viewModel::autoLoadWorkspaceData,
                    onCreateNewSpreadsheet = { viewModel.createAndConnectSpreadsheet() },
                    onConnectDriveSheet = viewModel::connectDriveSpreadsheet,
                    onImportDriveFile = viewModel::importDriveFile,
                    onSaveSettings = viewModel::saveSheetSettings,
                    onInitSheet = viewModel::initializeGoogleSheet,
                    onPushAll = viewModel::pushAllToGoogleSheet,
                    onPullAll = viewModel::pullFromGoogleSheet,
                    onExportCsv = {
                        val list = (snippetsState as? UiState.Success)?.data.orEmpty()
                        pendingExportText = SheetsSyncClient.exportToCsv(list)
                        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        exportCsvLauncher.launch("STDC_Sheets_$dateStr.csv")
                    },
                    onCopyScript = { script ->
                        copyToClipboard(
                            "STDC_Code_gs",
                            script,
                            "Kode backend STDC Code.gs disalin ke clipboard.",
                        )
                    },
                    modifier = contentMod,
                )
            }
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = VaultBg,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = VaultSurfaceHeader,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Code,
                                contentDescription = null,
                                tint = VaultPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                            Column {
                                Text(
                                    text = "STDC",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = VaultPrimary,
                                )
                                Text(
                                    text = user.email ?: user.displayName ?: "Akun Google Aktif",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VaultTextSecondary,
                                    maxLines = 1,
                                )
                            }
                        }
                    },
                    actions = {
                        if (user.photoUrl != null) {
                            AsyncImage(
                                model = user.photoUrl,
                                contentDescription = "Foto profil Google",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        IconButton(
                            onClick = {
                                viewModel.clearWorkspaceToken()
                                signOutGoogle(credentialManager, scope)
                            },
                            modifier = Modifier.testTag("sign_out_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Logout,
                                contentDescription = "Keluar akun Google",
                                tint = VaultTextSecondary,
                            )
                        }
                    },
                )
            },
            floatingActionButton = {
                if (currentDestination == AppDestination.VAULT) {
                    FloatingActionButton(
                        onClick = viewModel::startNewSnippet,
                        containerColor = VaultPrimary,
                        contentColor = VaultOnAccent,
                        modifier = Modifier.testTag("fab_add_snippet"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Tambah snippet baru",
                        )
                    }
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = VaultSurface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        NAV_TABS.forEach { tab ->
                            val selected = currentDestination == tab.destination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(tab.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = VaultPrimary,
                                    selectedTextColor = VaultPrimary,
                                    indicatorColor = VaultPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = VaultTextSecondary,
                                    unselectedTextColor = VaultTextSecondary,
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.destination.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            if (useNavRail) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    NavigationRail(
                        containerColor = VaultSurface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        Spacer(modifier = Modifier.padding(top = 12.dp))
                        NAV_TABS.forEach { tab ->
                            val selected = currentDestination == tab.destination
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.navigateTo(tab.destination) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = VaultPrimary,
                                    selectedTextColor = VaultPrimary,
                                    indicatorColor = VaultPrimary.copy(alpha = 0.16f),
                                    unselectedIconColor = VaultTextSecondary,
                                    unselectedTextColor = VaultTextSecondary,
                                ),
                                modifier = Modifier.testTag("rail_tab_${tab.destination.route}"),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        screenContent(Modifier)
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    screenContent(Modifier)
                }
            }
        }
    }
}
