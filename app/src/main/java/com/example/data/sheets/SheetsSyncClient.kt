package com.example.data.sheets

import com.example.data.model.SheetConfig
import com.example.data.model.SnippetItem
import com.example.data.model.SnippetLanguage
import com.example.utils.CodeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class SheetRemoteSnippet(
    val id: String,
    val title: String,
    val language: SnippetLanguage,
    val code: String,
    val sizeBytes: Long,
    val syncVersion: Long,
)

data class SheetActionResponse(
    val ok: Boolean,
    val spreadsheetId: String = "",
    val spreadsheetUrl: String = "",
    val sheetName: String = SheetConfig.DEFAULT_SHEET_NAME,
    val rowCount: Int = 0,
    val message: String = "",
    val error: String = "",
    val snippets: List<SheetRemoteSnippet> = emptyList(),
)

/**
 * Real HTTPS client for Google Apps Script Web App backend (/backend/Code.gs).
 * Uses OkHttp with explicit timeouts and zero hardcoded secrets.
 */
class SheetsSyncClient(
    private val httpClient: OkHttpClient = defaultClient(),
) {
    private fun validateEndpoint(url: String): String {
        val trimmed = url.trim()
        require(trimmed.startsWith("https://")) {
            "URL Web App harus menggunakan HTTPS."
        }
        require(trimmed.contains("script.google")) {
            "URL harus mengarah ke deployment Google Apps Script (script.google.com)."
        }
        return trimmed
    }

    private suspend fun postJson(url: String, payload: JSONObject): SheetActionResponse =
        withContext(Dispatchers.IO) {
            val endpoint = validateEndpoint(url)
            val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(endpoint)
                .post(body)
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}: Respons Google Sheets gagal.")
                }
                if (!raw.trimStart().startsWith("{")) {
                    throw IOException(
                        "Respons bukan JSON. Pastikan akses deployment Web App disetel ke 'Anyone'."
                    )
                }
                val json = JSONObject(raw)
                val ok = json.optBoolean("ok", false)
                val snippetsArray = json.optJSONArray("snippets")
                val remoteSnippets = buildList {
                    if (snippetsArray != null) {
                        for (i in 0 until snippetsArray.length()) {
                            val obj = snippetsArray.optJSONObject(i) ?: continue
                            val id = obj.optString("id").trim()
                            val title = obj.optString("title").trim()
                            val code = obj.optString("code")
                            if (id.isNotBlank() && title.isNotBlank() && code.isNotBlank()) {
                                add(
                                    SheetRemoteSnippet(
                                        id = id,
                                        title = title,
                                        language = SnippetLanguage.fromRaw(obj.optString("language")),
                                        code = code,
                                        sizeBytes = obj.optLong("sizeBytes", CodeUtils.utf8ByteSize(code)),
                                        syncVersion = obj.optLong("syncVersion", 1L).coerceAtLeast(1L),
                                    )
                                )
                            }
                        }
                    }
                }
                SheetActionResponse(
                    ok = ok,
                    spreadsheetId = json.optString("spreadsheetId"),
                    spreadsheetUrl = json.optString("spreadsheetUrl"),
                    sheetName = json.optString("sheetName", SheetConfig.DEFAULT_SHEET_NAME),
                    rowCount = json.optInt("rowCount", remoteSnippets.size),
                    message = json.optString("message"),
                    error = json.optString("error"),
                    snippets = remoteSnippets,
                )
            }
        }

    suspend fun initSheet(
        config: SheetConfig,
        userId: String,
        idToken: String?,
    ): Result<SheetActionResponse> = runCatching {
        val payload = basePayload("init_sheet", config, userId, idToken)
        postJson(config.appsScriptUrl, payload).also {
            if (!it.ok) error(it.error.ifBlank { "Gagal inisialisasi Google Sheets." })
        }
    }

    suspend fun upsertSnippet(
        config: SheetConfig,
        userId: String,
        idToken: String?,
        snippet: SnippetItem,
    ): Result<SheetActionResponse> = runCatching {
        val payload = basePayload("upsert", config, userId, idToken).apply {
            put("snippet", snippetToJson(snippet))
        }
        postJson(config.appsScriptUrl, payload).also {
            if (!it.ok) error(it.error.ifBlank { "Gagal menyimpan baris ke Google Sheets." })
        }
    }

    suspend fun deleteSnippet(
        config: SheetConfig,
        userId: String,
        idToken: String?,
        snippetId: String,
    ): Result<SheetActionResponse> = runCatching {
        val payload = basePayload("delete", config, userId, idToken).apply {
            put("snippetId", snippetId)
        }
        postJson(config.appsScriptUrl, payload).also {
            if (!it.ok) error(it.error.ifBlank { "Gagal menghapus baris di Google Sheets." })
        }
    }

    suspend fun bulkSyncPush(
        config: SheetConfig,
        userId: String,
        idToken: String?,
        snippets: List<SnippetItem>,
    ): Result<SheetActionResponse> = runCatching {
        val arr = JSONArray()
        snippets.forEach { arr.put(snippetToJson(it)) }
        val payload = basePayload("bulk_sync", config, userId, idToken).apply {
            put("snippets", arr)
        }
        postJson(config.appsScriptUrl, payload).also {
            if (!it.ok) error(it.error.ifBlank { "Bulk sync ke Google Sheets gagal." })
        }
    }

    suspend fun pullSnippets(
        config: SheetConfig,
        userId: String,
        idToken: String?,
    ): Result<SheetActionResponse> = runCatching {
        val payload = basePayload("list", config, userId, idToken)
        postJson(config.appsScriptUrl, payload).also {
            if (!it.ok) error(it.error.ifBlank { "Gagal memuat data dari Google Sheets." })
        }
    }

    private fun basePayload(
        action: String,
        config: SheetConfig,
        userId: String,
        idToken: String?,
    ): JSONObject = JSONObject().apply {
        put("action", action)
        put("userId", userId)
        if (!idToken.isNullOrBlank()) {
            put("idToken", idToken)
        }
        put("spreadsheetId", config.spreadsheetId)
        put("sheetName", config.sheetName.ifBlank { SheetConfig.DEFAULT_SHEET_NAME })
    }

    private fun snippetToJson(snippet: SnippetItem): JSONObject {
        val safeCode = snippet.code.take(CodeUtils.SHEETS_CELL_SAFE_CHARS)
        val updatedIso = snippet.updatedAt?.toDate()?.let(::formatIso) ?: formatIso(Date())
        val createdIso = snippet.createdAt?.toDate()?.let(::formatIso) ?: updatedIso
        return JSONObject().apply {
            put("id", snippet.id)
            put("title", snippet.title)
            put("language", snippet.languageEnum.id)
            put("code", safeCode)
            put("sizeBytes", snippet.sizeBytes)
            put("syncVersion", snippet.syncVersion)
            put("updatedAt", updatedIso)
            put("createdAt", createdIso)
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private fun formatIso(date: Date): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(date)
        }

        /**
         * Exports snippets compatible with original DevVault Pro HTML JSON format ({ id, order, t, l, c }).
         */
        fun exportToDevVaultJson(snippets: List<SnippetItem>): String {
            val array = JSONArray()
            snippets.forEachIndexed { idx, s ->
                val order = s.updatedAt?.toDate()?.time ?: (System.currentTimeMillis() - idx)
                array.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("order", order)
                        put("t", s.title)
                        put("l", s.languageEnum.id)
                        put("c", s.code)
                        put("sizeBytes", s.sizeBytes)
                        put("syncVersion", s.syncVersion)
                    }
                )
            }
            return array.toString(2)
        }

        /**
         * Parses JSON backup from both Android DevVault Pro and legacy CODING3 HTML ({ t, l, c }).
         */
        fun parseImportJson(rawJson: String): List<SheetRemoteSnippet> {
            val array = JSONArray(rawJson)
            return buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val title = obj.optString("title").ifBlank { obj.optString("t") }.trim()
                    val lang = obj.optString("language").ifBlank { obj.optString("l") }
                    val code = obj.optString("code").ifBlank { obj.optString("c") }
                    val id = obj.optString("id").trim()
                        .ifBlank { "imp_${System.currentTimeMillis()}_$i" }
                    if (title.isNotBlank() && code.isNotBlank()) {
                        add(
                            SheetRemoteSnippet(
                                id = id,
                                title = title.take(160),
                                language = SnippetLanguage.fromRaw(lang),
                                code = code.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS),
                                sizeBytes = CodeUtils.utf8ByteSize(code),
                                syncVersion = obj.optLong("syncVersion", 1L).coerceAtLeast(1L),
                            )
                        )
                    }
                }
            }
        }

        /**
         * Exports formula-injection-safe CSV ready for direct upload to Google Sheets.
         */
        fun exportToCsv(snippets: List<SnippetItem>): String {
            fun csvCell(value: String): String {
                val safe = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
                    "'$value"
                } else {
                    value
                }
                return "\"" + safe.replace("\"", "\"\"") + "\""
            }
            val sb = StringBuilder()
            sb.appendLine("id,user_id,title,language,code,size_bytes,sync_version,updated_at")
            snippets.forEach { s ->
                val updated = s.updatedAt?.toDate()?.let(::formatIso).orEmpty()
                sb.appendLine(
                    listOf(
                        csvCell(s.id),
                        csvCell(s.userId),
                        csvCell(s.title),
                        csvCell(s.languageEnum.id),
                        csvCell(s.code.take(CodeUtils.SHEETS_CELL_SAFE_CHARS)),
                        s.sizeBytes.toString(),
                        s.syncVersion.toString(),
                        csvCell(updated),
                    ).joinToString(",")
                )
            }
            return sb.toString()
        }

        val EMBEDDED_APPS_SCRIPT_CODE = """
// DevVault Pro · Full Auto Google Sheets Backend (v1.1.0)
// File lengkap juga tersedia di /backend/Code.gs repositori GitHub Anda.
const APP_VERSION = 'v1.1.0';
const DEFAULT_SHEET_NAME = 'DevVault_Snippets';
const LOG_SHEET_NAME = 'Sync_Logs';
const SPREADSHEET_TITLE = 'DevVault Pro Database';
const HEADERS = ['id','user_id','title','language','code','size_bytes','sync_version','updated_at','created_at'];
const LOG_HEADERS = ['timestamp','user_id','action','status','detail'];
const ALLOWED_LANGUAGES = ['javascript','python','cpp','html','css'];

function jsonResponse(payload) {
  return ContentService.createTextOutput(JSON.stringify(payload))
    .setMimeType(ContentService.MimeType.JSON);
}

function getOrCreateSpreadsheet(preferredId) {
  const props = PropertiesService.getScriptProperties();
  const storedId = preferredId || props.getProperty('SPREADSHEET_ID') || '';
  if (storedId) {
    try {
      const ss = SpreadsheetApp.openById(storedId);
      props.setProperty('SPREADSHEET_ID', ss.getId());
      return ss;
    } catch (_) {}
  }
  const created = SpreadsheetApp.create(SPREADSHEET_TITLE);
  props.setProperty('SPREADSHEET_ID', created.getId());
  return created;
}

function ensureSheet(ss, name, headers) {
  let sheet = ss.getSheetByName(name);
  if (!sheet) {
    const first = ss.getSheets()[0];
    if (name === DEFAULT_SHEET_NAME && first && first.getLastRow() === 0 && first.getName() === 'Sheet1') {
      first.setName(name);
      sheet = first;
    } else {
      sheet = ss.insertSheet(name);
    }
  }
  if (sheet.getLastRow() === 0) {
    const r = sheet.getRange(1, 1, 1, headers.length);
    r.setValues([headers]).setBackground('#0B1121').setFontColor('#60CFFF').setFontWeight('bold');
    sheet.setFrozenRows(1);
    sheet.getRange(1, 1, sheet.getMaxRows(), headers.length).setNumberFormat('@');
  }
  return sheet;
}

function safeCell(v) {
  const s = String(v == null ? '' : v);
  return /^[=+\-@\t\r]/.test(s) ? "'" + s : s;
}

function restoreCell(v) {
  const s = String(v == null ? '' : v);
  return (s.length > 1 && s[0] === "'" && /^[=+\-@\t\r]/.test(s[1])) ? s.slice(1) : s;
}

function doGet() {
  return jsonResponse({ ok: true, service: 'DevVault Pro Sheets Backend', version: APP_VERSION });
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  lock.waitLock(15000);
  try {
    const body = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    const action = String(body.action || '');
    const userId = String(body.userId || '').trim();
    if (!userId) return jsonResponse({ ok: false, error: 'userId wajib diisi' });
    const ss = getOrCreateSpreadsheet(String(body.spreadsheetId || ''));
    const sheetName = String(body.sheetName || DEFAULT_SHEET_NAME).trim().slice(0, 64);
    const sheet = ensureSheet(ss, sheetName, HEADERS);
    const logSheet = ensureSheet(ss, LOG_SHEET_NAME, LOG_HEADERS);

    if (action === 'init_sheet') {
      logSheet.appendRow([new Date().toISOString(), userId, 'SHEET_INIT', 'SUCCESS', 'Sheet siap']);
      return jsonResponse({ ok: true, spreadsheetId: ss.getId(), spreadsheetUrl: ss.getUrl(), sheetName: sheet.getName(), rowCount: Math.max(0, sheet.getLastRow() - 1), message: 'Spreadsheet otomatis siap digunakan.' });
    }
    if (action === 'list') {
      const vals = sheet.getDataRange().getValues();
      const snippets = [];
      for (let i = 1; i < vals.length; i++) {
        if (String(vals[i][1]) === userId && vals[i][0]) {
          snippets.push({ id: String(vals[i][0]), userId, title: restoreCell(vals[i][2]), language: String(vals[i][3] || 'javascript'), code: restoreCell(vals[i][4]), sizeBytes: Number(vals[i][5]) || 0, syncVersion: Math.max(1, Number(vals[i][6]) || 1) });
        }
      }
      return jsonResponse({ ok: true, spreadsheetId: ss.getId(), spreadsheetUrl: ss.getUrl(), sheetName: sheet.getName(), snippets, rowCount: snippets.length });
    }
    if (action === 'upsert') {
      const it = body.snippet || {};
      const vals = sheet.getDataRange().getValues();
      let rowIdx = -1;
      for (let i = 1; i < vals.length; i++) {
        if (String(vals[i][0]) === String(it.id) && String(vals[i][1]) === userId) { rowIdx = i + 1; break; }
      }
      const now = new Date().toISOString();
      const row = [String(it.id), userId, safeCell(it.title), ALLOWED_LANGUAGES.includes(it.language) ? it.language : 'javascript', safeCell(String(it.code || '').slice(0, 49000)), Number(it.sizeBytes) || 0, Number(it.syncVersion) || 1, it.updatedAt || now, rowIdx > 0 ? vals[rowIdx - 1][8] : (it.createdAt || now)];
      if (rowIdx > 0) sheet.getRange(rowIdx, 1, 1, HEADERS.length).setValues([row]); else sheet.appendRow(row);
      logSheet.appendRow([now, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Upsert ' + it.id]);
      return jsonResponse({ ok: true, spreadsheetId: ss.getId(), spreadsheetUrl: ss.getUrl(), sheetName: sheet.getName() });
    }
    if (action === 'delete') {
      const vals = sheet.getDataRange().getValues();
      for (let i = vals.length - 1; i >= 1; i--) {
        if (String(vals[i][0]) === String(body.snippetId) && String(vals[i][1]) === userId) sheet.deleteRow(i + 1);
      }
      return jsonResponse({ ok: true });
    }
    if (action === 'bulk_sync') {
      const items = Array.isArray(body.snippets) ? body.snippets : [];
      const vals = sheet.getDataRange().getValues();
      const kept = [], map = {};
      for (let i = 1; i < vals.length; i++) {
        if (String(vals[i][1]) === userId && vals[i][0]) map[String(vals[i][0])] = vals[i];
        else if (vals[i][0]) kept.push(vals[i]);
      }
      const now = new Date().toISOString();
      items.forEach(it => {
        if (!it || !it.id) return;
        const prev = map[String(it.id)];
        map[String(it.id)] = [String(it.id), userId, safeCell(it.title), ALLOWED_LANGUAGES.includes(it.language) ? it.language : 'javascript', safeCell(String(it.code || '').slice(0, 49000)), Number(it.sizeBytes) || 0, Number(it.syncVersion) || 1, it.updatedAt || now, prev ? prev[8] : (it.createdAt || now)];
      });
      const out = kept.concat(Object.values(map));
      if (sheet.getLastRow() > 1) sheet.getRange(2, 1, sheet.getLastRow() - 1, HEADERS.length).clearContent();
      if (out.length > 0) sheet.getRange(2, 1, out.length, HEADERS.length).setValues(out);
      logSheet.appendRow([now, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Bulk sync ' + items.length + ' item']);
      return jsonResponse({ ok: true, spreadsheetId: ss.getId(), spreadsheetUrl: ss.getUrl(), sheetName: sheet.getName(), rowCount: Object.keys(map).length });
    }
    return jsonResponse({ ok: false, error: 'Action tidak dikenal' });
  } catch (err) {
    return jsonResponse({ ok: false, error: err.message });
  } finally {
    lock.releaseLock();
  }
}
        """.trimIndent()
    }
}
