package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AddToDrive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.AuditLogItem
import com.example.data.model.DriveFileItem
import com.example.data.model.SheetConfig
import com.example.data.model.SyncFeedback
import com.example.data.model.UiState
import com.example.data.sheets.SheetsSyncClient
import com.example.ui.components.KpiStatCard
import com.example.ui.components.StatusDotBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TabularNumberStyle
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
fun SheetsSyncScreen(
    accountLabel: String,
    workspaceAuthorized: Boolean,
    workspaceStatus: String,
    driveFilesState: UiState<List<DriveFileItem>>,
    sheetConfig: SheetConfig,
    auditLogs: List<AuditLogItem>,
    syncFeedback: SyncFeedback,
    onRequestWorkspaceAccess: () -> Unit,
    onRefreshDrive: () -> Unit,
    onCreateNewSpreadsheet: () -> Unit,
    onConnectDriveSheet: (DriveFileItem) -> Unit,
    onImportDriveFile: (DriveFileItem) -> Unit,
    onSaveSettings: (url: String, sheetName: String, autoSync: Boolean) -> Unit,
    onInitSheet: (url: String, sheetName: String, autoSync: Boolean) -> Unit,
    onPushAll: () -> Unit,
    onPullAll: () -> Unit,
    onExportCsv: () -> Unit,
    onCopyScript: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var scriptUrl by remember(sheetConfig.appsScriptUrl) { mutableStateOf(sheetConfig.appsScriptUrl) }
    var sheetName by remember(sheetConfig.sheetName) { mutableStateOf(sheetConfig.sheetName) }
    var autoSync by remember(sheetConfig.autoSync) { mutableStateOf(sheetConfig.autoSync) }
    var showBackendCode by remember { mutableStateOf(false) }
    var showAppsScriptCard by remember { mutableStateOf(false) }

    val driveFiles = (driveFilesState as? UiState.Success)?.data.orEmpty()
    val isLinked = sheetConfig.hasSpreadsheetLinked || sheetConfig.isConfigured

    LaunchedEffect(sheetConfig.appsScriptUrl, sheetConfig.sheetName, sheetConfig.autoSync) {
        if (scriptUrl.isBlank() && sheetConfig.appsScriptUrl.isNotBlank()) {
            scriptUrl = sheetConfig.appsScriptUrl
        }
        sheetName = sheetConfig.sheetName
        autoSync = sheetConfig.autoSync
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // KPI Dashboard Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KpiStatCard(
                label = "Status Drive",
                value = if (workspaceAuthorized) "Aktif" else "Siap",
                accent = if (workspaceAuthorized) VaultSuccess else VaultWarning,
                subtitle = if (workspaceAuthorized) "OAuth OK" else "Ketuk Izin",
                modifier = Modifier.weight(1f),
            )
            KpiStatCard(
                label = "File Drive",
                value = driveFiles.size.toString(),
                accent = VaultPrimary,
                subtitle = "${driveFiles.count { it.isSpreadsheet }} Sheets",
                modifier = Modifier.weight(1f),
            )
            KpiStatCard(
                label = "Baris Sheet",
                value = sheetConfig.lastSyncCount.toString(),
                accent = VaultSecondary,
                subtitle = sheetConfig.sheetName.take(14),
                modifier = Modifier.weight(1f),
            )
        }

        // Direct Google Drive & Sheets Card (Primary Integration)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = VaultSurface,
            border = BorderStroke(1.dp, VaultBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Google Drive & Spreadsheet Otomatis",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "Akun: $accountLabel (data terisolasi)",
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StatusDotBadge(
                        label = if (isLinked) "Terhubung" else "Belum Terhubung",
                        color = if (isLinked) VaultSuccess else VaultWarning,
                    )
                }

                Text(
                    text = workspaceStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultTextSecondary,
                )
                Text(
                    text = "Sinkron terakhir: ${CodeUtils.formatWib(sheetConfig.lastSyncAtMillis)} · ${sheetConfig.lastSyncStatus}",
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultTextMuted,
                )

                if (syncFeedback.isSyncing && syncFeedback.message != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = VaultPrimary,
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = syncFeedback.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultPrimary,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            if (workspaceAuthorized) onRefreshDrive() else onRequestWorkspaceAccess()
                        },
                        enabled = !syncFeedback.isSyncing,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VaultPrimary,
                            contentColor = VaultOnAccent,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("drive_connect_refresh_button"),
                    ) {
                        Icon(
                            imageVector = if (workspaceAuthorized) Icons.Outlined.Refresh else Icons.Outlined.AddToDrive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (workspaceAuthorized) "Muat Drive & Sheet" else "Hubungkan Drive",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }

                    Button(
                        onClick = {
                            if (workspaceAuthorized || sheetConfig.isConfigured) {
                                onCreateNewSpreadsheet()
                            } else {
                                onRequestWorkspaceAccess()
                            }
                        },
                        enabled = !syncFeedback.isSyncing,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VaultSuccess,
                            contentColor = VaultOnAccent,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("create_spreadsheet_auto_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Buat Sheet Baru",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPushAll,
                        enabled = !syncFeedback.isSyncing && isLinked,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, VaultPrimary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheets_push_all_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = VaultPrimary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Push Semua", color = VaultPrimary)
                    }
                    OutlinedButton(
                        onClick = onPullAll,
                        enabled = !syncFeedback.isSyncing && isLinked,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, VaultSecondary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheets_pull_all_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = VaultSecondary,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pull Data", color = VaultSecondary)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onExportCsv,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, VaultBorder),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sheets_export_csv_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ekspor CSV")
                    }
                    if (sheetConfig.spreadsheetUrl.startsWith("https://")) {
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(sheetConfig.spreadsheetUrl))
                                context.startActivity(intent)
                            },
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.dp, VaultSuccess.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sheets_open_spreadsheet_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = VaultSuccess,
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Buka Sheet", color = VaultSuccess)
                        }
                    }
                }
            }
        }

        // Google Drive Files & Spreadsheets Explorer
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = VaultSurface,
            border = BorderStroke(1.dp, VaultBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "File & Spreadsheet di Google Drive Akun Ini",
                    style = MaterialTheme.typography.titleMedium,
                )
                when (driveFilesState) {
                    is UiState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = VaultPrimary,
                                strokeWidth = 2.dp,
                            )
                            Text("Memindai Google Drive...", style = MaterialTheme.typography.bodySmall, color = VaultTextSecondary)
                        }
                    }
                    is UiState.Error -> {
                        Text(
                            text = driveFilesState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = VaultDanger,
                        )
                    }
                    is UiState.Success -> {
                        if (driveFilesState.data.isEmpty()) {
                            Text(
                                text = if (workspaceAuthorized) {
                                    "Tidak ada file Spreadsheet/kode yang ditemukan. Ketuk 'Buat Sheet Baru' untuk membuat database STDC otomatis."
                                } else {
                                    "Hubungkan Google Drive terlebih dahulu untuk memuat semua Spreadsheet & file backup Anda secara otomatis."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = VaultTextSecondary,
                            )
                        } else {
                            driveFilesState.data.take(20).forEach { file ->
                                val isCurrentSheet = file.id == sheetConfig.spreadsheetId
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = VaultSurfaceCode,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isCurrentSheet) VaultSuccess.copy(alpha = 0.7f) else VaultBorder,
                                    ),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = if (file.isSpreadsheet) Icons.Outlined.TableChart else Icons.Outlined.Description,
                                                contentDescription = null,
                                                tint = if (file.isSpreadsheet) VaultSuccess else VaultPrimary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = file.name,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = if (file.isSpreadsheet) {
                                                        if (isCurrentSheet) "Google Spreadsheet · Terhubung" else "Google Spreadsheet"
                                                    } else {
                                                        "File Drive · ${CodeUtils.formatBytes(file.sizeBytes)}"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (isCurrentSheet) VaultSuccess else VaultTextMuted,
                                                )
                                            }
                                        }
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    if (file.isSpreadsheet) onConnectDriveSheet(file)
                                                    else onImportDriveFile(file)
                                                },
                                                enabled = !syncFeedback.isSyncing,
                                                shape = RoundedCornerShape(20.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    (if (file.isSpreadsheet) VaultSuccess else VaultPrimary).copy(alpha = 0.6f),
                                                ),
                                                modifier = Modifier.testTag("drive_action_${file.id}"),
                                            ) {
                                                Icon(
                                                    imageVector = if (file.isSpreadsheet) Icons.Outlined.Link else Icons.Outlined.CloudDownload,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                    tint = if (file.isSpreadsheet) VaultSuccess else VaultPrimary,
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = if (file.isSpreadsheet) {
                                                        if (isCurrentSheet) "Muat Ulang" else "Hubungkan"
                                                    } else {
                                                        "Muat ke Vault"
                                                    },
                                                    color = if (file.isSpreadsheet) VaultSuccess else VaultPrimary,
                                                )
                                            }
                                            if (file.webViewLink.startsWith("https://")) {
                                                OutlinedButton(
                                                    onClick = {
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, Uri.parse(file.webViewLink))
                                                        )
                                                    },
                                                    shape = RoundedCornerShape(20.dp),
                                                    border = BorderStroke(1.dp, VaultBorder),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Buka")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Optional Apps Script Mode (Collapsible for users who prefer custom Web App deployment)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = VaultSurface,
            border = BorderStroke(1.dp, VaultBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Mode Opsional: Backend Apps Script (v1.3.0)",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { showAppsScriptCard = !showAppsScriptCard },
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Icon(
                            imageVector = if (showAppsScriptCard) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (showAppsScriptCard) "Tutup" else "Atur")
                    }
                }

                AnimatedVisibility(visible = showAppsScriptCard) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = scriptUrl,
                            onValueChange = { scriptUrl = it },
                            label = { Text("URL Web App Apps Script (HTTPS)") },
                            placeholder = {
                                Text("https://script.google.com/macros/s/.../exec", color = VaultTextMuted)
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = VaultPrimary,
                                unfocusedBorderColor = VaultBorder,
                                focusedContainerColor = VaultSurfaceCode,
                                unfocusedContainerColor = VaultSurfaceCode,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sheets_url_input"),
                        )
                        OutlinedTextField(
                            value = sheetName,
                            onValueChange = { sheetName = it.take(64) },
                            label = { Text("Nama Tab Spreadsheet") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = VaultPrimary,
                                unfocusedBorderColor = VaultBorder,
                                focusedContainerColor = VaultSurfaceCode,
                                unfocusedContainerColor = VaultSurfaceCode,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sheets_tab_name_input"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Sinkronisasi Otomatis", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Kirim perubahan ke Google Sheets saat menyimpan snippet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VaultTextSecondary,
                                )
                            }
                            Switch(
                                checked = autoSync,
                                onCheckedChange = { autoSync = it },
                                colors = SwitchDefaults.colors(checkedTrackColor = VaultSuccess),
                                modifier = Modifier.testTag("sheets_autosync_switch"),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSaveSettings(scriptUrl, sheetName, autoSync) },
                                shape = RoundedCornerShape(24.dp),
                                border = BorderStroke(1.dp, VaultBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sheets_save_config_button"),
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Simpan")
                            }
                            Button(
                                onClick = { onInitSheet(scriptUrl, sheetName, autoSync) },
                                enabled = !syncFeedback.isSyncing,
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VaultSuccess,
                                    contentColor = VaultOnAccent,
                                ),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .testTag("sheets_init_auto_button"),
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Inisialisasi", fontWeight = FontWeight.Bold)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onCopyScript(SheetsSyncClient.EMBEDDED_APPS_SCRIPT_CODE) },
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = VaultPrimary,
                                    contentColor = VaultOnAccent,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("copy_apps_script_button"),
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salin Code.gs", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { showBackendCode = !showBackendCode },
                                shape = RoundedCornerShape(24.dp),
                            ) {
                                Text(if (showBackendCode) "Tutup Kode" else "Lihat Kode")
                            }
                        }
                        AnimatedVisibility(visible = showBackendCode) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(VaultSurfaceCode, RoundedCornerShape(12.dp))
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = SheetsSyncClient.EMBEDDED_APPS_SCRIPT_CODE,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Live Audit Trail Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = VaultSurface,
            border = BorderStroke(1.dp, VaultBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Riwayat Sinkronisasi & Audit Log",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (auditLogs.isEmpty()) {
                    Text(
                        text = "Belum ada aktivitas tercatat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultTextSecondary,
                    )
                } else {
                    auditLogs.take(15).forEach { log ->
                        val color = when (log.status) {
                            "ERROR" -> VaultDanger
                            "WARNING" -> VaultWarning
                            else -> VaultSuccess
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = VaultSurfaceCode,
                            border = BorderStroke(1.dp, VaultBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = log.action,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = color,
                                    )
                                    Text(
                                        text = log.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = CodeUtils.formatShortTimeWib(
                                        log.createdAt?.toDate()?.time ?: 0L
                                    ),
                                    style = TabularNumberStyle.copy(
                                        fontSize = 10.sp,
                                        color = VaultTextMuted,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(72.dp))
    }
}
