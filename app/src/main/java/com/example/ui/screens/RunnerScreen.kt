package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.RunResult
import com.example.data.model.SnippetItem
import com.example.data.model.UiState
import com.example.ui.components.SandboxedRunnerView
import com.example.ui.components.StatusDotBadge
import com.example.ui.components.languageAccentColor
import com.example.ui.theme.VaultBorder
import com.example.ui.theme.VaultOnAccent
import com.example.ui.theme.VaultPrimary
import com.example.ui.theme.VaultSuccess
import com.example.ui.theme.VaultSurface
import com.example.ui.theme.VaultTextSecondary

@Composable
fun RunnerScreen(
    runState: RunResult,
    snippetsState: UiState<List<SnippetItem>>,
    onSelectSnippet: (SnippetItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snippets = (snippetsState as? UiState.Success)?.data.orEmpty()
    var reloadNonce by remember { mutableLongStateOf(0L) }
    val activeExecId = runState.executionId + reloadNonce

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 860.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (snippets.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Pilih Snippet Cepat",
                    style = MaterialTheme.typography.labelMedium,
                    color = VaultTextSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    snippets.take(12).forEach { item ->
                        val isSelected = item.title == runState.snippetTitle && item.code == runState.code
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectSnippet(item) },
                            label = { Text("${item.languageEnum.shortLabel} · ${item.title.take(18)}") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VaultSuccess.copy(alpha = 0.2f),
                                selectedLabelColor = VaultSuccess,
                            ),
                        )
                    }
                }
            }
        }

        if (runState.code.isBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = VaultSurface,
                border = BorderStroke(1.dp, VaultBorder),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        tint = VaultPrimary,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "Sandbox Runner Siap",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Pilih tombol Jalankan pada salah satu snippet di Vault atau tekan Uji di Editor untuk melihat output langsung.",
                        style = MaterialTheme.typography.bodySmall,
                        color = VaultTextSecondary,
                    )
                    val firstRunnable = snippets.firstOrNull { it.languageEnum.runnable } ?: snippets.firstOrNull()
                    if (firstRunnable != null) {
                        Button(
                            onClick = { onSelectSnippet(firstRunnable) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = VaultSuccess,
                                contentColor = VaultOnAccent,
                            ),
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier.testTag("runner_run_first_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Jalankan ${firstRunnable.title.take(20)}")
                        }
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = VaultSurface,
                border = BorderStroke(1.dp, VaultBorder),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = runState.snippetTitle,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        StatusDotBadge(
                            label = if (runState.language.runnable) {
                                "${runState.language.label} · Sandbox WebView"
                            } else {
                                "${runState.language.label} · Mode Referensi"
                            },
                            color = languageAccentColor(runState.language),
                        )
                    }
                    Button(
                        onClick = { reloadNonce++ },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VaultSuccess,
                            contentColor = VaultOnAccent,
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.testTag("runner_rerun_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Jalankan ulang",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ulang")
                    }
                }
            }

            SandboxedRunnerView(
                code = runState.code,
                language = runState.language,
                executionId = activeExecId,
            )
        }

        Spacer(modifier = Modifier.height(72.dp))
    }
}
