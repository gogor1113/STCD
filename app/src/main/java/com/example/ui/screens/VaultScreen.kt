package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.SheetConfig
import com.example.data.model.SnippetItem
import com.example.data.model.SnippetLanguage
import com.example.data.model.SyncFeedback
import com.example.data.model.UiState
import com.example.ui.components.DeleteSnippetDialog
import com.example.ui.components.KpiStatCard
import com.example.ui.components.SnippetCard
import com.example.ui.components.StatusDotBadge
import com.example.ui.components.VaultSkeletonList
import com.example.ui.theme.VaultBorder
import com.example.ui.theme.VaultDanger
import com.example.ui.theme.VaultOnAccent
import com.example.ui.theme.VaultPrimary
import com.example.ui.theme.VaultSecondary
import com.example.ui.theme.VaultSuccess
import com.example.ui.theme.VaultSurface
import com.example.ui.theme.VaultSurfaceCode
import com.example.ui.theme.VaultTextMuted
import com.example.ui.theme.VaultTextSecondary
import com.example.ui.theme.VaultWarning
import com.example.utils.CodeUtils

@Composable
fun VaultScreen(
    snippetsState: UiState<List<SnippetItem>>,
    sheetConfig: SheetConfig,
    syncFeedback: SyncFeedback,
    searchQuery: String,
    selectedLanguage: SnippetLanguage?,
    visibleLimit: Int,
    onSearchChanged: (String) -> Unit,
    onLanguageSelected: (SnippetLanguage?) -> Unit,
    onLoadMore: () -> Unit,
    onNewSnippet: () -> Unit,
    onRunSnippet: (SnippetItem) -> Unit,
    onCopySnippet: (SnippetItem) -> Unit,
    onEditSnippet: (SnippetItem) -> Unit,
    onExportTxt: (SnippetItem) -> Unit,
    onDeleteSnippet: (SnippetItem) -> Unit,
    onImportJson: () -> Unit,
    onExportJson: (List<SnippetItem>) -> Unit,
    onPushSync: () -> Unit,
    onOpenSheetsTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<SnippetItem?>(null) }

    val allSnippets = (snippetsState as? UiState.Success)?.data.orEmpty()
    val filteredSnippets by remember(allSnippets, searchQuery, selectedLanguage) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            allSnippets.filter { item ->
                val matchesLang = selectedLanguage == null || item.languageEnum == selectedLanguage
                val matchesQuery = q.isEmpty() ||
                    item.title.lowercase().contains(q) ||
                    item.languageEnum.label.lowercase().contains(q)
                matchesLang && matchesQuery
            }
        }
    }
    val visibleSnippets = remember(filteredSnippets, visibleLimit) {
        filteredSnippets.take(visibleLimit)
    }
    val syncedCount = remember(allSnippets) { allSnippets.count { it.sheetSynced } }
    val totalBytes = remember(allSnippets) { allSnippets.sumOf { it.sizeBytes } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 860.dp),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // KPI Summary Row (max 3 compact items with tabular numbers)
            item(key = "kpi_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KpiStatCard(
                        label = "Total Snippet",
                        value = allSnippets.size.toString(),
                        accent = VaultPrimary,
                        subtitle = "${filteredSnippets.size} tampil",
                        modifier = Modifier.weight(1f),
                    )
                    KpiStatCard(
                        label = "Sync Sheets",
                        value = "$syncedCount/${allSnippets.size}",
                        accent = if (sheetConfig.hasSpreadsheetLinked || sheetConfig.isConfigured) VaultSuccess else VaultWarning,
                        subtitle = if (sheetConfig.hasSpreadsheetLinked || sheetConfig.isConfigured) "Terhubung" else "Belum diatur",
                        modifier = Modifier.weight(1f),
                    )
                    KpiStatCard(
                        label = "Ukuran",
                        value = CodeUtils.formatBytes(totalBytes),
                        accent = VaultSecondary,
                        subtitle = "Cloud Vault",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Action Toolbar (Import, Export JSON, Sync Sheets)
            item(key = "action_strip") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onImportJson,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, VaultBorder),
                        modifier = Modifier.testTag("import_json_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = VaultPrimary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Impor JSON", color = MaterialTheme.colorScheme.onSurface)
                    }
                    OutlinedButton(
                        onClick = { onExportJson(allSnippets) },
                        enabled = allSnippets.isNotEmpty(),
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, VaultSuccess.copy(alpha = 0.6f)),
                        modifier = Modifier.testTag("export_json_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = VaultSuccess,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ekspor JSON", color = VaultSuccess)
                    }
                    OutlinedButton(
                        onClick = {
                            if (sheetConfig.hasSpreadsheetLinked || sheetConfig.isConfigured) onPushSync() else onOpenSheetsTab()
                        },
                        enabled = !syncFeedback.isSyncing,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, VaultSecondary.copy(alpha = 0.6f)),
                        modifier = Modifier.testTag("quick_sync_sheets_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudSync,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = VaultSecondary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (syncFeedback.isSyncing) "Menyinkronkan..."
                            else if (sheetConfig.hasSpreadsheetLinked || sheetConfig.isConfigured) "Sync Sheets"
                            else "Drive & Sheets",
                            color = VaultSecondary,
                        )
                    }
                }
            }

            if (syncFeedback.message != null) {
                item(key = "sync_status_banner") {
                    StatusDotBadge(
                        label = syncFeedback.message,
                        color = if (syncFeedback.isError) VaultDanger else VaultSuccess,
                    )
                }
            }

            // Search Bar
            item(key = "search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChanged,
                    placeholder = {
                        Text("Cari judul atau bahasa snippet...", color = VaultTextMuted)
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                            tint = VaultPrimary,
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChanged("") }) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Bersihkan pencarian",
                                    tint = VaultTextSecondary,
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(32.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VaultPrimary,
                        unfocusedBorderColor = VaultBorder,
                        focusedContainerColor = VaultSurfaceCode,
                        unfocusedContainerColor = VaultSurfaceCode,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_snippets_input"),
                )
            }

            // Language Filter Chips
            item(key = "filter_chips") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedLanguage == null,
                        onClick = { onLanguageSelected(null) },
                        label = { Text("Semua") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VaultPrimary.copy(alpha = 0.2f),
                            selectedLabelColor = VaultPrimary,
                        ),
                        modifier = Modifier.testTag("filter_chip_all"),
                    )
                    SnippetLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = selectedLanguage == lang,
                            onClick = { onLanguageSelected(lang) },
                            label = { Text(lang.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VaultPrimary.copy(alpha = 0.2f),
                                selectedLabelColor = VaultPrimary,
                            ),
                            modifier = Modifier.testTag("filter_chip_${lang.id}"),
                        )
                    }
                }
            }

            // Explicit 4 UI states
            when (snippetsState) {
                is UiState.Loading -> {
                    item(key = "loading_skeleton") {
                        VaultSkeletonList()
                    }
                }

                is UiState.Error -> {
                    item(key = "error_state") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = VaultDanger.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, VaultDanger.copy(alpha = 0.45f)),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "Gagal memuat snippet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = VaultDanger,
                                )
                                Text(
                                    text = snippetsState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VaultTextSecondary,
                                )
                                OutlinedButton(onClick = onPushSync) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Coba Lagi")
                                }
                            }
                        }
                    }
                }

                is UiState.Success -> {
                    if (filteredSnippets.isEmpty()) {
                        item(key = "empty_state") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = VaultSurface,
                                border = BorderStroke(1.dp, VaultBorder),
                            ) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.img_empty_vault_1798044966093),
                                        contentDescription = "Ilustrasi brankas kode kosong",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth(0.75f)
                                            .height(150.dp)
                                            .clip(RoundedCornerShape(14.dp)),
                                    )
                                    Text(
                                        text = if (allSnippets.isEmpty()) "Belum ada snippet tersimpan"
                                        else "Tidak ada hasil untuk pencarian ini",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = if (allSnippets.isEmpty()) {
                                            "Buat snippet pertama di Editor, muat otomatis dari Google Drive/Sheets, atau impor file JSON."
                                        } else {
                                            "Ubah kata kunci pencarian atau pilih filter bahasa lain."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = VaultTextSecondary,
                                    )
                                    Button(
                                        onClick = onNewSnippet,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = VaultPrimary,
                                            contentColor = VaultOnAccent,
                                        ),
                                        shape = RoundedCornerShape(28.dp),
                                        modifier = Modifier.testTag("empty_create_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Buat Snippet Baru")
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = visibleSnippets,
                            key = { it.id },
                        ) { snippet ->
                            SnippetCard(
                                snippet = snippet,
                                onRun = { onRunSnippet(snippet) },
                                onCopy = { onCopySnippet(snippet) },
                                onEdit = { onEditSnippet(snippet) },
                                onExportTxt = { onExportTxt(snippet) },
                                onDelete = { pendingDelete = snippet },
                            )
                        }

                        if (filteredSnippets.size > visibleLimit) {
                            item(key = "load_more") {
                                val remaining = filteredSnippets.size - visibleLimit
                                OutlinedButton(
                                    onClick = onLoadMore,
                                    shape = RoundedCornerShape(28.dp),
                                    border = BorderStroke(1.dp, VaultPrimary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("load_more_button"),
                                ) {
                                    Text(
                                        text = "Muat Lebih Banyak ($remaining tersisa)",
                                        color = VaultPrimary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }

    pendingDelete?.let { target ->
        DeleteSnippetDialog(
            snippetTitle = target.title,
            onConfirm = {
                onDeleteSnippet(target)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}
