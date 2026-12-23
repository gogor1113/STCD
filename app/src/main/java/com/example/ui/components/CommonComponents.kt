package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.SnippetItem
import com.example.data.model.SnippetLanguage
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TabularNumberStyle
import com.example.ui.theme.VaultBorder
import com.example.ui.theme.VaultDanger
import com.example.ui.theme.VaultDownload
import com.example.ui.theme.VaultOnAccent
import com.example.ui.theme.VaultPrimary
import com.example.ui.theme.VaultSecondary
import com.example.ui.theme.VaultSuccess
import com.example.ui.theme.VaultSurface
import com.example.ui.theme.VaultSurfaceCode
import com.example.ui.theme.VaultSurfaceElevated
import com.example.ui.theme.VaultSurfaceHeader
import com.example.ui.theme.VaultTextMuted
import com.example.ui.theme.VaultTextSecondary
import com.example.ui.theme.VaultWarning
import com.example.utils.CodeUtils

fun languageAccentColor(language: SnippetLanguage): Color = when (language) {
    SnippetLanguage.JAVASCRIPT -> VaultWarning
    SnippetLanguage.HTML -> VaultPrimary
    SnippetLanguage.CSS -> VaultSecondary
    SnippetLanguage.PYTHON -> VaultSuccess
    SnippetLanguage.CPP -> VaultDownload
}

@Composable
fun KpiStatCard(
    label: String,
    value: String,
    accent: Color,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = VaultSurface,
        border = BorderStroke(1.dp, VaultBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = VaultTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = TabularNumberStyle.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = VaultTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SnippetCard(
    snippet: SnippetItem,
    onRun: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onExportTxt: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lang = snippet.languageEnum
    val accent = languageAccentColor(lang)
    val previewText = remember(snippet.code, lang) {
        val clipped = if (snippet.code.length > 900) {
            snippet.code.take(900) + "\n// ... (${snippet.code.length - 900} karakter lainnya)"
        } else {
            snippet.code
        }
        CodeUtils.highlight(clipped, lang)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("snippet_item_card_${snippet.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = VaultSurfaceElevated),
        border = BorderStroke(1.dp, VaultBorder),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            // Left accent bar inspired by DevVault Pro HTML source
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height(220.dp)
                    .background(
                        Brush.verticalGradient(listOf(accent, VaultSecondary.copy(alpha = 0.6f)))
                    )
            )
            Column(modifier = Modifier.weight(1f)) {
                // Title & Metadata Row
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = snippet.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = if (snippet.sheetSynced) Icons.Outlined.CloudDone else Icons.Outlined.CloudQueue,
                            contentDescription = if (snippet.sheetSynced) "Tersinkron ke Google Sheets" else "Menunggu sinkronisasi Google Sheets",
                            tint = if (snippet.sheetSynced) VaultSuccess else VaultTextMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = accent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                        ) {
                            Text(
                                text = lang.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                        Text(
                            text = CodeUtils.formatBytes(snippet.sizeBytes),
                            style = TabularNumberStyle.copy(fontSize = 11.sp, color = VaultTextSecondary),
                        )
                        Text(
                            text = "v${snippet.syncVersion}",
                            style = TabularNumberStyle.copy(fontSize = 11.sp, color = VaultTextMuted),
                        )
                    }
                }

                // Action Bar (48dp touch targets preserved on all IconButtons)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(VaultSurfaceHeader)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Button(
                        onClick = onRun,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VaultSuccess,
                            contentColor = VaultOnAccent,
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.testTag("run_snippet_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Jalankan kode",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Jalankan",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onCopy,
                            modifier = Modifier.testTag("copy_snippet_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Salin kode",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onEdit,
                            modifier = Modifier.testTag("edit_snippet_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = "Edit snippet",
                                tint = VaultWarning,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onExportTxt,
                            modifier = Modifier.testTag("export_txt_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = "Unduh file teks",
                                tint = VaultDownload,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_snippet_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus snippet",
                                tint = VaultDanger,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Code Preview Area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(VaultSurfaceCode)
                        .horizontalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    Text(
                        text = previewText,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun VaultSkeletonList() {
    val transition = rememberInfiniteTransition(label = "skeleton_pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.7f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "alpha",
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(3) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
                shape = RoundedCornerShape(16.dp),
                color = VaultSurfaceElevated.copy(alpha = alpha),
                border = BorderStroke(1.dp, VaultBorder.copy(alpha = alpha)),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(18.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(VaultSurfaceHeader)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.3f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(VaultSurfaceHeader)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VaultSurfaceCode)
                    )
                }
            }
        }
    }
}

@Composable
fun DeleteSnippetDialog(
    snippetTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultSurface,
        title = {
            Text(
                text = "Hapus Snippet?",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = "Snippet \"$snippetTitle\" akan dihapus dari Cloud Vault dan disinkronkan ke Google Sheets jika Auto-Sync aktif.",
                style = MaterialTheme.typography.bodyMedium,
                color = VaultTextSecondary,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = VaultDanger,
                    contentColor = VaultOnAccent,
                ),
                modifier = Modifier.testTag("confirm_delete_button"),
            ) {
                Text("Hapus Data")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = VaultTextSecondary)
            }
        },
    )
}

@Composable
fun StatusDotBadge(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
