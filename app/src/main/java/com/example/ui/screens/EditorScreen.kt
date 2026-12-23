package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.SnippetLanguage
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TabularNumberStyle
import com.example.ui.theme.VaultBorder
import com.example.ui.theme.VaultOnAccent
import com.example.ui.theme.VaultPrimary
import com.example.ui.theme.VaultPrimaryDark
import com.example.ui.theme.VaultSecondary
import com.example.ui.theme.VaultSuccess
import com.example.ui.theme.VaultSurface
import com.example.ui.theme.VaultSurfaceCode
import com.example.ui.theme.VaultTextMuted
import com.example.ui.theme.VaultTextSecondary
import com.example.ui.theme.VaultWarning
import com.example.ui.viewmodel.EditorState
import com.example.utils.CodeUtils

@Composable
fun EditorScreen(
    state: EditorState,
    onTitleChanged: (String) -> Unit,
    onLanguageChanged: (SnippetLanguage) -> Unit,
    onCodeChanged: (String) -> Unit,
    onCancelEdit: () -> Unit,
    onRunDraft: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEditing = !state.editingId.isNullOrBlank()
    val byteSize = CodeUtils.utf8ByteSize(state.code)
    val overSheetCellLimit = state.code.length > CodeUtils.SHEETS_CELL_SAFE_CHARS

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (isEditing) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = VaultWarning.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, VaultWarning.copy(alpha = 0.5f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Mode Edit · Revisi v${state.editingVersion} -> v${state.editingVersion + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultWarning,
                    )
                    IconButton(onClick = onCancelEdit) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Batalkan edit",
                            tint = VaultWarning,
                        )
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = VaultSurface,
            border = BorderStroke(1.dp, VaultBorder),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = if (isEditing) "Edit Snippet" else "Tambah Snippet Baru",
                    style = MaterialTheme.typography.titleLarge,
                )

                OutlinedTextField(
                    value = state.title,
                    onValueChange = onTitleChanged,
                    label = { Text("Judul Snippet") },
                    placeholder = { Text("Contoh: Helper Fetch API JS", color = VaultTextMuted) },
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
                        .testTag("editor_title_input"),
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Bahasa Pemrograman",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultTextSecondary,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SnippetLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = state.language == lang,
                                onClick = { onLanguageChanged(lang) },
                                label = { Text(lang.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = VaultSecondary.copy(alpha = 0.22f),
                                    selectedLabelColor = VaultPrimary,
                                ),
                                modifier = Modifier.testTag("editor_lang_${lang.id}"),
                            )
                        }
                    }
                }

                // Size & character guard header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Kode Sumber",
                        style = MaterialTheme.typography.labelMedium,
                        color = VaultTextSecondary,
                    )
                    Text(
                        text = "${state.code.length} char · ${CodeUtils.formatBytes(byteSize)}",
                        style = TabularNumberStyle.copy(
                            fontSize = 11.sp,
                            color = if (overSheetCellLimit) VaultWarning else VaultPrimary,
                        ),
                    )
                }

                OutlinedTextField(
                    value = state.code,
                    onValueChange = onCodeChanged,
                    placeholder = {
                        Text(
                            text = "Tempel kode di sini...",
                            fontFamily = JetBrainsMonoFontFamily,
                            color = VaultTextMuted,
                        )
                    },
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VaultPrimary,
                        unfocusedBorderColor = VaultBorder,
                        focusedContainerColor = VaultSurfaceCode,
                        unfocusedContainerColor = VaultSurfaceCode,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 260.dp, max = 420.dp)
                        .testTag("editor_code_input"),
                )

                if (overSheetCellLimit) {
                    Text(
                        text = "Catatan: kode >49.000 karakter tetap tersimpan penuh di Cloud Vault, namun dipotong aman saat dikirim ke satu sel Google Sheets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultWarning,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onRunDraft,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, VaultSuccess.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("editor_run_draft_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = VaultSuccess,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Uji", color = VaultSuccess)
                    }

                    Button(
                        onClick = onSave,
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(28.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isEditing) VaultWarning else VaultPrimary,
                            contentColor = VaultOnAccent,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .background(
                                Brush.horizontalGradient(
                                    if (isEditing) listOf(VaultWarning, VaultWarning)
                                    else listOf(VaultPrimary, VaultPrimaryDark)
                                ),
                                shape = RoundedCornerShape(28.dp),
                            )
                            .testTag("editor_save_button"),
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = VaultOnAccent,
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Menyimpan...")
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isEditing) "Perbarui Snippet" else "Simpan Snippet",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(72.dp))
    }
}
