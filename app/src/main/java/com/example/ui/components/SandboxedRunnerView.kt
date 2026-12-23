package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.SnippetLanguage
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TabularNumberStyle
import com.example.ui.theme.VaultBorder
import com.example.ui.theme.VaultDanger
import com.example.ui.theme.VaultPrimary
import com.example.ui.theme.VaultSuccess
import com.example.ui.theme.VaultSurfaceCode
import com.example.ui.theme.VaultTextSecondary
import com.example.ui.theme.VaultWarning

data class ConsoleEntry(
    val level: String,
    val message: String,
)

private fun buildSandboxedHtml(code: String, language: SnippetLanguage): String {
    return when {
        language == SnippetLanguage.HTML || code.contains("<html", true) || code.contains("<!doctype", true) -> {
            val hook = """
                <script>
                (function() {
                  var _log = console.log, _err = console.error, _warn = console.warn;
                  window.addEventListener('error', function(e) {
                    _err('Error: ' + (e.message || 'Runtime error'));
                  });
                })();
                </script>
            """.trimIndent()
            val headRegex = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
            val headMatch = headRegex.find(code)
            if (headMatch != null) {
                val insertAt = headMatch.range.last + 1
                code.substring(0, insertAt) + "\n$hook" + code.substring(insertAt)
            } else {
                "$hook\n$code"
            }
        }

        language == SnippetLanguage.CSS -> """
            <!DOCTYPE html>
            <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>$code</style></head>
            <body style="font-family:sans-serif;padding:16px;">
              <h3>Preview CSS</h3>
              <p>Paragraf contoh untuk menguji aturan CSS Anda.</p>
              <button>Tombol Contoh</button>
              <div class="card box container">Blok Kontainer (.card / .box / .container)</div>
            </body></html>
        """.trimIndent()

        else -> {
            val escapedForScript = code.replace("</script", "<\\/script")
            """
            <!DOCTYPE html>
            <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>
              body { background:#0B1424; color:#EDF2F7; font-family:monospace; padding:12px; font-size:13px; }
              .badge { color:#34D399; font-size:11px; margin-bottom:8px; }
            </style></head>
            <body>
              <div class="badge">Sandbox JS Aktif</div>
              <div id="out"></div>
              <script>
                (function() {
                  try {
                    const __result = eval(${org.json.JSONObject.quote(escapedForScript)});
                    if (__result !== undefined) console.log(String(__result));
                  } catch (err) {
                    console.error(err && err.message ? err.message : String(err));
                  }
                })();
              </script>
            </body></html>
            """.trimIndent()
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SandboxedRunnerView(
    code: String,
    language: SnippetLanguage,
    executionId: Long,
    modifier: Modifier = Modifier,
) {
    val consoleLogs = remember(executionId) { mutableStateListOf<ConsoleEntry>() }
    var elapsedMs by remember(executionId) { mutableLongStateOf(0L) }
    var webViewRef: WebView? = remember { null }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    LaunchedEffect(executionId) {
        consoleLogs.clear()
        if (!language.runnable) {
            consoleLogs.add(
                ConsoleEntry(
                    level = "INFO",
                    message = "${language.label} tidak dijalankan langsung di perangkat Android.",
                )
            )
            consoleLogs.add(
                ConsoleEntry(
                    level = "INFO",
                    message = "Kode disimpan sebagai referensi & otomatis tersinkron ke Cloud / Google Sheets.",
                )
            )
        } else {
            val start = System.currentTimeMillis()
            elapsedMs = System.currentTimeMillis() - start
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (language.runnable) {
            val htmlPayload = remember(code, language, executionId) {
                buildSandboxedHtml(code, language)
            }
            val startTime = remember(executionId) { System.currentTimeMillis() }

            Surface(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, VaultBorder),
                color = if (language == SnippetLanguage.JAVASCRIPT) VaultSurfaceCode else Color.White,
            ) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (language == SnippetLanguage.JAVASCRIPT) 110.dp else 280.dp)
                        .clip(RoundedCornerShape(14.dp)),
                    factory = { context ->
                        WebView(context).apply {
                            webViewRef = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.cacheMode = WebSettings.LOAD_NO_CACHE
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    // Block external navigation inside sandbox
                                    return true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    elapsedMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                                    if (consoleLogs.isEmpty()) {
                                        consoleLogs.add(
                                            ConsoleEntry(
                                                level = "SUCCESS",
                                                message = "Eksekusi selesai tanpa error.",
                                            )
                                        )
                                    }
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    if (consoleMessage != null) {
                                        val lvl = when (consoleMessage.messageLevel()) {
                                            ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                                            ConsoleMessage.MessageLevel.WARNING -> "WARN"
                                            else -> "LOG"
                                        }
                                        consoleLogs.add(ConsoleEntry(lvl, consoleMessage.message()))
                                    }
                                    return true
                                }
                            }
                        }
                    },
                    update = { webView ->
                        val tag = webView.tag as? Long
                        if (tag != executionId) {
                            webView.tag = executionId
                            webView.loadDataWithBaseURL(
                                null,
                                htmlPayload,
                                "text/html",
                                "UTF-8",
                                null,
                            )
                        }
                    },
                )
            }
        }

        // Terminal Console Output Panel
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = VaultSurfaceCode,
            border = BorderStroke(1.dp, VaultBorder),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "OUTPUT KONSOL",
                        style = MaterialTheme.typography.labelSmall,
                        color = VaultPrimary,
                    )
                    if (language.runnable) {
                        Text(
                            text = "${elapsedMs} ms",
                            style = TabularNumberStyle.copy(fontSize = 11.sp, color = VaultTextSecondary),
                        )
                    }
                }
                if (consoleLogs.isEmpty()) {
                    Text(
                        text = "Menjalankan kode di sandbox...",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = VaultTextSecondary,
                    )
                } else {
                    consoleLogs.forEach { entry ->
                        val color = when (entry.level) {
                            "ERROR" -> VaultDanger
                            "WARN" -> VaultWarning
                            "SUCCESS" -> VaultSuccess
                            "INFO" -> VaultPrimary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val prefix = when (entry.level) {
                            "ERROR" -> "[ERR] "
                            "WARN" -> "[WARN] "
                            "SUCCESS" -> "[OK] "
                            "INFO" -> "[INFO] "
                            else -> "> "
                        }
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "$prefix${entry.message}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = color,
                            )
                        }
                    }
                }
            }
        }
    }
}
