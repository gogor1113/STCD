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
    val shimHook = """
        <script>
        (function() {
          if (window.__stdcAndroidShim) return;
          window.__stdcAndroidShim = true;
          function makeMem() {
            var m = Object.create(null);
            return {
              get length() { return Object.keys(m).length; },
              key: function(i) { return Object.keys(m)[i] || null; },
              getItem: function(k) { k = String(k); return Object.prototype.hasOwnProperty.call(m, k) ? m[k] : null; },
              setItem: function(k, v) { m[String(k)] = String(v); },
              removeItem: function(k) { delete m[String(k)]; },
              clear: function() { m = Object.create(null); }
            };
          }
          ['localStorage', 'sessionStorage'].forEach(function(n) {
            try { var s = window[n]; s.setItem('__t', '1'); s.removeItem('__t'); }
            catch (_) { try { Object.defineProperty(window, n, { value: makeMem(), configurable: true }); } catch (__) {} }
          });
          function safeStr(v) {
            if (v === null) return 'null';
            if (v === undefined) return 'undefined';
            if (typeof v === 'string') return v;
            if (v instanceof Error || (typeof v === 'object' && typeof v.message === 'string' && typeof v.name === 'string' && /Error$/.test(v.name))) return v.name + ': ' + v.message;
            if (typeof v === 'object') {
              var seen = new WeakSet();
              try {
                return JSON.stringify(v, function(k, val) {
                  if (typeof val === 'object' && val !== null) {
                    if (seen.has(val)) return '[Circular]';
                    seen.add(val);
                  }
                  return val;
                });
              } catch (_) { return Object.prototype.toString.call(v); }
            }
            return String(v);
          }
          var _log = console.log, _err = console.error, _warn = console.warn;
          console.log = function() { _log(Array.prototype.slice.call(arguments).map(safeStr).join(' ')); };
          console.warn = function() { _warn(Array.prototype.slice.call(arguments).map(safeStr).join(' ')); };
          console.error = function() { _err(Array.prototype.slice.call(arguments).map(safeStr).join(' ')); };
          window.alert = function(m) { console.log('[ALERT] ' + safeStr(m)); };
          window.confirm = function(m) { console.warn('[CONFIRM auto-OK] ' + safeStr(m)); return true; };
          window.prompt = function(m, d) { console.warn('[PROMPT default] ' + safeStr(m)); return d !== undefined ? String(d) : ''; };
          window.addEventListener('error', function(e) {
            _err('Error: ' + (e.message || 'Runtime error') + (e.lineno ? ' (baris ' + e.lineno + ')' : ''));
          });
          window.addEventListener('unhandledrejection', function(e) {
            _err('Unhandled Promise: ' + safeStr(e.reason));
          });
        })();
        </script>
    """.trimIndent()

    val isHtml = language == SnippetLanguage.HTML ||
        Regex("^\\s*(<!doctype\\s+html|<html[\\s>]|<head[\\s>]|<body[\\s>]|<style[\\s>]|<script[\\s>]|<div[\\s>]|<section[\\s>]|<main[\\s>]|<h[1-6][\\s>]|<p[\\s>]|<svg[\\s>]|<canvas[\\s>]|<table[\\s>]|<form[\\s>])", RegexOption.IGNORE_CASE)
            .containsMatchIn(code)

    return when {
        isHtml -> {
            val headRegex = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
            val headMatch = headRegex.find(code)
            val htmlMatch = Regex("<html[^>]*>", RegexOption.IGNORE_CASE).find(code)
            val doctypeMatch = Regex("<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(code)
            when {
                headMatch != null -> {
                    val insertAt = headMatch.range.last + 1
                    code.substring(0, insertAt) + "\n$shimHook" + code.substring(insertAt)
                }
                htmlMatch != null -> {
                    val insertAt = htmlMatch.range.last + 1
                    code.substring(0, insertAt) + "\n<head>$shimHook</head>" + code.substring(insertAt)
                }
                doctypeMatch != null -> {
                    val insertAt = doctypeMatch.range.last + 1
                    code.substring(0, insertAt) + "\n$shimHook" + code.substring(insertAt)
                }
                else -> "<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">$shimHook</head><body>$code</body></html>"
            }
        }

        language == SnippetLanguage.CSS -> """
            <!DOCTYPE html>
            <html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            $shimHook
            <style>$code</style></head>
            <body style="font-family:sans-serif;padding:16px;">
              <h3>Preview CSS</h3>
              <p>Paragraf contoh untuk menguji aturan CSS Anda.</p>
              <button>Tombol Contoh</button>
              <div class="card box container">Blok Kontainer (.card / .box / .container)</div>
            </body></html>
        """.trimIndent()

        else -> {
            val stripped = code.replace(Regex("//[^\\n]*|/\\*[\\s\\S]*?\\*/|\"(?:\\\\.|[^\"])*\"|'(?:\\\\.|[^'])*'|`(?:\\\\.|[^`])*`"), "")
            val needsAsync = Regex("\\bawait\\b").containsMatchIn(stripped) &&
                !Regex("\\basync\\s+(?:function|\\(|\\w+\\s*=>)").containsMatchIn(stripped)
            val runnable = if (needsAsync) "(async () => {\n$code\n})()" else code
            val safeQuoted = org.json.JSONObject.quote(runnable)
                .replace(Regex("</script", RegexOption.IGNORE_CASE), "<\\\\/script")
            """
            <!DOCTYPE html>
            <html><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
            $shimHook
            <style>
              body { background:#0B1424; color:#EDF2F7; font-family:monospace; padding:12px; font-size:13px; }
              .badge { color:#34D399; font-size:11px; margin-bottom:8px; }
            </style></head>
            <body>
              <div class="badge">Sandbox JS Aktif</div>
              <div id="app"></div>
              <script>
                (function() {
                  try {
                    var __result = (0, eval)($safeQuoted);
                    if (__result && typeof __result.then === 'function') {
                      __result.then(function(v) {
                        if (v !== undefined) console.log(v);
                      }).catch(function(err) {
                        console.error(err);
                      });
                    } else if (__result !== undefined) {
                      console.log(__result);
                    }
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
