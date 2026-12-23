package com.example.data.sheets

import com.example.data.model.DriveFileItem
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
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class CreatedSpreadsheetInfo(
    val spreadsheetId: String,
    val spreadsheetUrl: String,
    val title: String,
    val sheetName: String,
)

data class DrivePullResult(
    val spreadsheetId: String,
    val spreadsheetUrl: String,
    val sheetName: String,
    val snippets: List<SheetRemoteSnippet>,
    val rowCount: Int,
)

data class MergePushResult(
    val totalUserRows: Int,
    val pushedCount: Int,
    val mergedSnippets: List<SheetRemoteSnippet>,
)

/**
 * Direct HTTPS client for Google Drive API v3 and Google Sheets API v4.
 * Every call uses an in-memory Bearer OAuth access token scoped to the active Google account.
 */
class GoogleWorkspaceClient(
    private val httpClient: OkHttpClient = defaultClient(),
) {
    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun requireValidId(id: String, label: String): String {
        val clean = id.trim()
        require(clean.isNotEmpty() && VALID_GOOGLE_ID.matches(clean)) {
            "$label tidak valid."
        }
        return clean
    }

    private fun authRequestBuilder(url: String, accessToken: String): Request.Builder {
        require(accessToken.isNotBlank()) { "Token akses Google belum tersedia." }
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .header("Accept", "application/json")
    }

    suspend fun listDriveFiles(accessToken: String): Result<List<DriveFileItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = "trashed = false and (" +
                    "mimeType = 'application/vnd.google-apps.spreadsheet' or " +
                    "mimeType = 'application/json' or " +
                    "mimeType = 'text/plain' or " +
                    "mimeType = 'text/javascript' or " +
                    "mimeType = 'text/html' or " +
                    "mimeType = 'text/css' or " +
                    "name contains '.json' or name contains '.txt' or " +
                    "name contains '.js' or name contains '.html' or " +
                    "name contains '.py' or name contains '.cpp'" +
                    ")"
                val fields = "files(id,name,mimeType,modifiedTime,size,webViewLink)"
                val url = "$DRIVE_API_BASE/files?pageSize=60&orderBy=modifiedTime%20desc" +
                    "&fields=${encode(fields)}&q=${encode(query)}"

                val request = authRequestBuilder(url, accessToken).get().build()
                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IOException(parseGoogleError(response.code, raw, "Gagal memuat Google Drive"))
                    }
                    val json = JSONObject(raw)
                    val arr = json.optJSONArray("files") ?: JSONArray()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optString("id").trim()
                            val name = obj.optString("name").trim()
                            if (id.isNotEmpty() && name.isNotEmpty()) {
                                val link = obj.optString("webViewLink").trim()
                                add(
                                    DriveFileItem(
                                        id = id,
                                        name = name,
                                        mimeType = obj.optString("mimeType"),
                                        modifiedTime = obj.optString("modifiedTime"),
                                        sizeBytes = obj.optString("size").toLongOrNull() ?: 0L,
                                        webViewLink = if (link.startsWith("https://")) link else "",
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

    fun findBestStdcSpreadsheet(files: List<DriveFileItem>): DriveFileItem? {
        val sheets = files.filter { it.isSpreadsheet }
        return sheets.firstOrNull {
            it.name.contains("STDC", ignoreCase = true)
        } ?: sheets.firstOrNull {
            it.name.contains("DevVault", ignoreCase = true)
        }
    }

    suspend fun createSpreadsheet(
        accessToken: String,
        title: String,
        sheetName: String = SheetConfig.DEFAULT_SHEET_NAME,
    ): Result<CreatedSpreadsheetInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = title.trim().ifBlank { DEFAULT_SPREADSHEET_TITLE }.take(120)
            val cleanTab = sanitizeSheetTitle(sheetName)
            val bodyJson = JSONObject().apply {
                put("properties", JSONObject().apply { put("title", cleanTitle) })
                put(
                    "sheets",
                    JSONArray().apply {
                        put(
                            JSONObject().apply {
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("title", cleanTab)
                                        put(
                                            "gridProperties",
                                            JSONObject().apply {
                                                put("frozenRowCount", 1)
                                            }
                                        )
                                    }
                                )
                            }
                        )
                        put(
                            JSONObject().apply {
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("title", LOG_SHEET_NAME)
                                        put(
                                            "gridProperties",
                                            JSONObject().apply {
                                                put("frozenRowCount", 1)
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
            }

            val req = authRequestBuilder("$SHEETS_API_BASE/spreadsheets", accessToken)
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val created = httpClient.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(parseGoogleError(response.code, raw, "Gagal membuat Spreadsheet baru"))
                }
                val json = JSONObject(raw)
                val id = requireValidId(json.optString("spreadsheetId"), "Spreadsheet ID")
                val url = json.optString("spreadsheetUrl").takeIf { it.startsWith("https://") }
                    ?: "https://docs.google.com/spreadsheets/d/$id/edit"
                CreatedSpreadsheetInfo(
                    spreadsheetId = id,
                    spreadsheetUrl = url,
                    title = cleanTitle,
                    sheetName = cleanTab,
                )
            }

            // Initialize header rows for both main and log sheets
            writeRowValues(accessToken, created.spreadsheetId, "${created.sheetName}!A1:I1", listOf(HEADERS))
            writeRowValues(accessToken, created.spreadsheetId, "$LOG_SHEET_NAME!A1:E1", listOf(LOG_HEADERS))
            created
        }
    }

    suspend fun ensureSheetTabAndHeaders(
        accessToken: String,
        spreadsheetId: String,
        preferredSheetName: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val id = requireValidId(spreadsheetId, "Spreadsheet ID")
            val metaUrl = "$SHEETS_API_BASE/spreadsheets/$id?fields=sheets.properties.title"
            val req = authRequestBuilder(metaUrl, accessToken).get().build()
            val sheetTitles = httpClient.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(parseGoogleError(response.code, raw, "Gagal membaca metadata Spreadsheet"))
                }
                val json = JSONObject(raw)
                val sheets = json.optJSONArray("sheets") ?: JSONArray()
                buildList {
                    for (i in 0 until sheets.length()) {
                        val title = sheets.optJSONObject(i)?.optJSONObject("properties")?.optString("title")
                        if (!title.isNullOrBlank()) add(title)
                    }
                }
            }

            val cleanPreferred = sanitizeSheetTitle(preferredSheetName)
            val resolvedTab = when {
                sheetTitles.any { it.equals(cleanPreferred, ignoreCase = true) } ->
                    sheetTitles.first { it.equals(cleanPreferred, ignoreCase = true) }
                sheetTitles.any { it.equals(SheetConfig.DEFAULT_SHEET_NAME, ignoreCase = true) } ->
                    sheetTitles.first { it.equals(SheetConfig.DEFAULT_SHEET_NAME, ignoreCase = true) }
                sheetTitles.any { it.equals("DevVault_Snippets", ignoreCase = true) } ->
                    sheetTitles.first { it.equals("DevVault_Snippets", ignoreCase = true) }
                sheetTitles.isNotEmpty() -> sheetTitles.first()
                else -> {
                    addSheetTab(accessToken, id, cleanPreferred)
                    cleanPreferred
                }
            }

            val headerCheck = readRangeValues(accessToken, id, "'$resolvedTab'!A1:I1")
            if (headerCheck.isEmpty() || headerCheck.first().all { it.isBlank() }) {
                writeRowValues(accessToken, id, "'$resolvedTab'!A1:I1", listOf(HEADERS))
            }
            resolvedTab
        }
    }

    suspend fun pullSnippetsFromSpreadsheet(
        accessToken: String,
        spreadsheetId: String,
        preferredSheetName: String,
        activeUserId: String,
        activeUserEmail: String?,
    ): Result<DrivePullResult> = withContext(Dispatchers.IO) {
        runCatching {
            val id = requireValidId(spreadsheetId, "Spreadsheet ID")
            val resolvedTab = ensureSheetTabAndHeaders(accessToken, id, preferredSheetName).getOrThrow()
            val rows = readRangeValues(accessToken, id, "'$resolvedTab'!A1:I2000")
            val snippets = parseSheetRows(rows, activeUserId, activeUserEmail)
            DrivePullResult(
                spreadsheetId = id,
                spreadsheetUrl = "https://docs.google.com/spreadsheets/d/$id/edit",
                sheetName = resolvedTab,
                snippets = snippets,
                rowCount = snippets.size,
            )
        }
    }

    /**
     * Non-destructive merge/push to Google Sheets.
     * NEVER calls :clear so existing Drive/Sheet data remains permanent unless explicitly deleted manually.
     */
    suspend fun pushAllSnippetsToSpreadsheet(
        accessToken: String,
        spreadsheetId: String,
        sheetName: String,
        userId: String,
        snippets: List<SnippetItem>,
    ): Result<MergePushResult> = withContext(Dispatchers.IO) {
        runCatching {
            val id = requireValidId(spreadsheetId, "Spreadsheet ID")
            val resolvedTab = ensureSheetTabAndHeaders(accessToken, id, sheetName).getOrThrow()
            val existingRows = readRangeValues(accessToken, id, "'$resolvedTab'!A2:I5000")

            val retainedOtherUsers = mutableListOf<List<String>>()
            val userRowMap = LinkedHashMap<String, List<String>>()

            existingRows.forEach { row ->
                val rowId = row.getOrNull(0).orEmpty().trim()
                if (rowId.isEmpty()) return@forEach
                val rowOwner = row.getOrNull(1).orEmpty().trim()
                if (rowOwner.isNotEmpty() && rowOwner != userId) {
                    retainedOtherUsers.add(normalizeRow(row))
                } else {
                    userRowMap[rowId] = normalizeRow(row)
                }
            }

            val nowIso = formatIso(Date())
            var pushedCount = 0

            snippets.forEach { s ->
                val localUpdatedIso = s.updatedAt?.toDate()?.let(::formatIso) ?: nowIso
                val localUpdatedMs = parseIsoMillis(localUpdatedIso)
                val localVer = s.syncVersion.coerceAtLeast(1L)
                val existing = userRowMap[s.id]

                if (existing == null) {
                    val createdIso = s.createdAt?.toDate()?.let(::formatIso) ?: localUpdatedIso
                    userRowMap[s.id] = listOf(
                        s.id,
                        userId,
                        s.title.take(160),
                        s.languageEnum.id,
                        s.code.take(CodeUtils.SHEETS_CELL_SAFE_CHARS),
                        s.sizeBytes.toString(),
                        localVer.toString(),
                        localUpdatedIso,
                        createdIso,
                    )
                    pushedCount++
                } else {
                    val remoteVer = existing.getOrNull(6)?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                    val remoteUpdatedMs = parseIsoMillis(existing.getOrNull(7).orEmpty())
                    val remoteCreated = existing.getOrNull(8).orEmpty().ifBlank { localUpdatedIso }

                    if (localVer > remoteVer || (localVer == remoteVer && localUpdatedMs >= remoteUpdatedMs)) {
                        userRowMap[s.id] = listOf(
                            s.id,
                            userId,
                            s.title.take(160),
                            s.languageEnum.id,
                            s.code.take(CodeUtils.SHEETS_CELL_SAFE_CHARS),
                            s.sizeBytes.toString(),
                            localVer.toString(),
                            localUpdatedIso,
                            remoteCreated,
                        )
                        pushedCount++
                    }
                }
            }

            val finalRows = retainedOtherUsers + userRowMap.values
            if (finalRows.isNotEmpty()) {
                val endRow = finalRows.size + 1
                writeRowValues(accessToken, id, "'$resolvedTab'!A2:I$endRow", finalRows)
            }

            val mergedSnippets = userRowMap.values.mapNotNull { row ->
                val rowId = row.getOrNull(0).orEmpty().trim()
                val title = restoreLeadingQuote(row.getOrNull(2).orEmpty()).trim()
                val code = restoreLeadingQuote(row.getOrNull(4).orEmpty())
                if (rowId.isEmpty() || title.isEmpty() || code.isBlank()) return@mapNotNull null
                SheetRemoteSnippet(
                    id = rowId,
                    title = title.take(160),
                    language = SnippetLanguage.fromRaw(row.getOrNull(3)),
                    code = code.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS),
                    sizeBytes = CodeUtils.utf8ByteSize(code),
                    syncVersion = row.getOrNull(6)?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L,
                )
            }

            appendAuditRowBestEffort(
                accessToken,
                id,
                userId,
                "SHEET_SYNC_PUSH",
                "SUCCESS",
                "Merge permanen: $pushedCount diperbarui (total ${userRowMap.size} baris)",
            )
            MergePushResult(
                totalUserRows = userRowMap.size,
                pushedCount = pushedCount,
                mergedSnippets = mergedSnippets,
            )
        }
    }

    /**
     * Explicitly removes a snippet row from Google Sheets.
     * Should ONLY be invoked when the user confirms manual deletion.
     */
    suspend fun deleteSnippetFromSpreadsheet(
        accessToken: String,
        spreadsheetId: String,
        preferredSheetName: String,
        userId: String,
        snippetId: String,
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val id = requireValidId(spreadsheetId, "Spreadsheet ID")
            val targetId = snippetId.trim()
            if (targetId.isEmpty()) return@runCatching false

            val metaUrl = "$SHEETS_API_BASE/spreadsheets/$id?fields=sheets.properties(sheetId,title)"
            val metaReq = authRequestBuilder(metaUrl, accessToken).get().build()
            val tabEntries = httpClient.newCall(metaReq).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(parseGoogleError(response.code, raw, "Gagal membaca tab Spreadsheet"))
                }
                val sheets = JSONObject(raw).optJSONArray("sheets") ?: JSONArray()
                buildList {
                    for (i in 0 until sheets.length()) {
                        val props = sheets.optJSONObject(i)?.optJSONObject("properties") ?: continue
                        val title = props.optString("title")
                        val sheetIdNum = props.optInt("sheetId", -1)
                        if (title.isNotBlank() && sheetIdNum >= 0) add(title to sheetIdNum)
                    }
                }
            }
            val cleanPref = sanitizeSheetTitle(preferredSheetName)
            val resolvedEntry = tabEntries.firstOrNull { it.first.equals(cleanPref, ignoreCase = true) }
                ?: tabEntries.firstOrNull { it.first.equals(SheetConfig.DEFAULT_SHEET_NAME, ignoreCase = true) }
                ?: tabEntries.firstOrNull { it.first.equals("DevVault_Snippets", ignoreCase = true) }
                ?: tabEntries.firstOrNull()
                ?: return@runCatching false

            val rows = readRangeValues(accessToken, id, "'${resolvedEntry.first}'!A1:B5000")
            val matchingIndicesDesc = buildList {
                for (r in 1 until rows.size) {
                    val rowId = rows[r].getOrNull(0).orEmpty().trim()
                    val rowOwner = rows[r].getOrNull(1).orEmpty().trim()
                    if (rowId == targetId && (rowOwner.isEmpty() || rowOwner == userId)) {
                        add(r)
                    }
                }
            }.sortedDescending()

            if (matchingIndicesDesc.isEmpty()) return@runCatching false

            val requests = JSONArray()
            matchingIndicesDesc.forEach { rowIdx ->
                requests.put(
                    JSONObject().put(
                        "deleteDimension",
                        JSONObject().put(
                            "range",
                            JSONObject()
                                .put("sheetId", resolvedEntry.second)
                                .put("dimension", "ROWS")
                                .put("startIndex", rowIdx)
                                .put("endIndex", rowIdx + 1)
                        )
                    )
                )
            }
            val batchUrl = "$SHEETS_API_BASE/spreadsheets/$id:batchUpdate"
            val req = authRequestBuilder(batchUrl, accessToken)
                .post(JSONObject().put("requests", requests).toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) {
                    val raw = res.body?.string().orEmpty()
                    throw IOException(parseGoogleError(res.code, raw, "Gagal menghapus baris di Spreadsheet"))
                }
            }
            appendAuditRowBestEffort(accessToken, id, userId, "SHEET_MANUAL_DELETE", "WARNING", "Hapus manual $targetId")
            true
        }
    }

    /**
     * Pulls the permanent JSON backup stored on Google Drive (preserves full snippets >49k chars).
     */
    suspend fun pullDriveBackupJson(
        accessToken: String,
        userId: String,
    ): Result<List<SheetRemoteSnippet>> = withContext(Dispatchers.IO) {
        runCatching {
            val fileId = findDriveBackupFileId(accessToken, userId) ?: return@runCatching emptyList()
            val url = "$DRIVE_API_BASE/files/$fileId?alt=media"
            val req = authRequestBuilder(url, accessToken).get().build()
            val text = httpClient.newCall(req).execute().use { response ->
                if (!response.isSuccessful) return@runCatching emptyList()
                response.body?.string().orEmpty()
            }
            if (text.isBlank()) return@runCatching emptyList()
            runCatching { SheetsSyncClient.parseImportJson(text) }.getOrDefault(emptyList())
        }
    }

    /**
     * Creates (once) or updates in place the permanent STDC JSON backup file on Google Drive.
     */
    suspend fun upsertDriveBackupJson(
        accessToken: String,
        userId: String,
        snippets: List<SnippetItem>,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = driveBackupFileName(userId)
            val jsonPayload = SheetsSyncClient.exportToDevVaultJson(snippets)
            val existingId = findDriveBackupFileId(accessToken, userId)

            if (existingId != null) {
                val url = "$DRIVE_UPLOAD_BASE/files/$existingId?uploadType=media"
                val req = authRequestBuilder(url, accessToken)
                    .patch(jsonPayload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) {
                        val raw = res.body?.string().orEmpty()
                        throw IOException(parseGoogleError(res.code, raw, "Gagal memperbarui backup Google Drive"))
                    }
                }
                existingId
            } else {
                val boundary = "stdc_boundary_${System.currentTimeMillis()}"
                val metadata = JSONObject()
                    .put("name", fileName)
                    .put("mimeType", "application/json")
                    .toString()
                val multipartBody = buildString {
                    append("--$boundary\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(metadata)
                    append("\r\n--$boundary\r\n")
                    append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                    append(jsonPayload)
                    append("\r\n--$boundary--\r\n")
                }
                val url = "$DRIVE_UPLOAD_BASE/files?uploadType=multipart&fields=id"
                val req = authRequestBuilder(url, accessToken)
                    .post(multipartBody.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        throw IOException(parseGoogleError(res.code, raw, "Gagal membuat backup permanen di Drive"))
                    }
                    JSONObject(raw).optString("id")
                }
            }
        }
    }

    private fun findDriveBackupFileId(accessToken: String, userId: String): String? {
        val fileName = driveBackupFileName(userId)
        val q = "name = '$fileName' and trashed = false"
        val url = "$DRIVE_API_BASE/files?pageSize=5&fields=files(id,name,modifiedTime)&orderBy=modifiedTime%20desc&q=${encode(q)}"
        val req = authRequestBuilder(url, accessToken).get().build()
        return httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@use null
            val raw = res.body?.string().orEmpty()
            val files = runCatching { JSONObject(raw).optJSONArray("files") }.getOrNull() ?: return@use null
            if (files.length() > 0) files.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() } else null
        }
    }

    private fun driveBackupFileName(userId: String): String {
        val safe = userId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(24).ifBlank { "default" }
        return "STDC_Drive_Backup_$safe.json"
    }

    private fun normalizeRow(row: List<String>): List<String> =
        List(HEADERS.size) { idx -> row.getOrNull(idx).orEmpty() }

    suspend fun downloadDriveFileAsSnippet(
        accessToken: String,
        file: DriveFileItem,
    ): Result<List<SheetRemoteSnippet>> = withContext(Dispatchers.IO) {
        runCatching {
            val id = requireValidId(file.id, "Drive File ID")
            val url = if (file.mimeType == "application/vnd.google-apps.document") {
                "$DRIVE_API_BASE/files/$id/export?mimeType=${encode("text/plain")}"
            } else {
                "$DRIVE_API_BASE/files/$id?alt=media"
            }
            val req = authRequestBuilder(url, accessToken).get().build()
            val text = httpClient.newCall(req).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(parseGoogleError(response.code, raw, "Gagal mengunduh file Google Drive"))
                }
                raw
            }
            if (text.isBlank()) {
                emptyList()
            } else if (file.name.endsWith(".json", ignoreCase = true) || text.trimStart().startsWith("[")) {
                runCatching { SheetsSyncClient.parseImportJson(text) }
                    .getOrElse {
                        listOf(
                            SheetRemoteSnippet(
                                id = "drv_$id",
                                title = file.name.take(160),
                                language = inferLanguageFromName(file.name),
                                code = text.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS),
                                sizeBytes = CodeUtils.utf8ByteSize(text),
                                syncVersion = 1L,
                            )
                        )
                    }
            } else {
                listOf(
                    SheetRemoteSnippet(
                        id = "drv_$id",
                        title = file.name.take(160),
                        language = inferLanguageFromName(file.name),
                        code = text.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS),
                        sizeBytes = CodeUtils.utf8ByteSize(text),
                        syncVersion = 1L,
                    )
                )
            }
        }
    }

    private fun parseSheetRows(
        rows: List<List<String>>,
        activeUserId: String,
        activeUserEmail: String?,
    ): List<SheetRemoteSnippet> {
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase() }
        val isStdcSchema = header.contains("title") && header.contains("code")
        val normalizedEmail = activeUserEmail?.trim()?.lowercase().orEmpty()

        return if (isStdcSchema) {
            val idIdx = header.indexOf("id")
            val userIdx = header.indexOf("user_id")
            val titleIdx = header.indexOf("title")
            val langIdx = header.indexOf("language")
            val codeIdx = header.indexOf("code")
            val verIdx = header.indexOf("sync_version")

            rows.drop(1).mapIndexedNotNull { idx, row ->
                val rowOwner = row.getOrNull(userIdx)?.trim().orEmpty()
                val matchesAccount = rowOwner.isEmpty() ||
                    rowOwner == activeUserId ||
                    (normalizedEmail.isNotEmpty() && rowOwner.equals(normalizedEmail, ignoreCase = true))
                if (!matchesAccount) return@mapIndexedNotNull null

                val title = restoreLeadingQuote(row.getOrNull(titleIdx).orEmpty()).trim()
                val code = restoreLeadingQuote(row.getOrNull(codeIdx).orEmpty())
                if (title.isEmpty() || code.isBlank()) return@mapIndexedNotNull null

                val rawId = row.getOrNull(idIdx)?.trim().orEmpty()
                    .ifBlank { "sheet_${System.currentTimeMillis()}_$idx" }
                val lang = SnippetLanguage.fromRaw(row.getOrNull(langIdx))
                val version = row.getOrNull(verIdx)?.toLongOrNull()?.coerceAtLeast(1L) ?: 1L
                SheetRemoteSnippet(
                    id = rawId,
                    title = title.take(160),
                    language = lang,
                    code = code.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS),
                    sizeBytes = CodeUtils.utf8ByteSize(code),
                    syncVersion = version,
                )
            }
        } else {
            // Generic spreadsheet fallback: import table preview as a clean CSV/JSON snippet or row entries
            rows.drop(1).mapIndexedNotNull { idx, row ->
                val nonEmpty = row.filter { it.isNotBlank() }
                if (nonEmpty.isEmpty()) return@mapIndexedNotNull null
                val title = row.getOrNull(0)?.trim()?.ifBlank { "Baris ${idx + 2}" } ?: "Baris ${idx + 2}"
                val content = header.mapIndexed { colIdx, colName ->
                    val label = colName.ifBlank { "kolom_${colIdx + 1}" }
                    "$label: ${row.getOrNull(colIdx).orEmpty()}"
                }.joinToString("\n")
                SheetRemoteSnippet(
                    id = "row_${idx + 2}_${title.hashCode().toUInt()}",
                    title = title.take(160),
                    language = inferLanguageFromContent(content),
                    code = content.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS),
                    sizeBytes = CodeUtils.utf8ByteSize(content),
                    syncVersion = 1L,
                )
            }
        }
    }

    private fun readRangeValues(
        accessToken: String,
        spreadsheetId: String,
        range: String,
    ): List<List<String>> {
        val url = "$SHEETS_API_BASE/spreadsheets/$spreadsheetId/values/${encode(range)}"
        val req = authRequestBuilder(url, accessToken).get().build()
        return httpClient.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(parseGoogleError(response.code, raw, "Gagal membaca baris Spreadsheet"))
            }
            val json = JSONObject(raw)
            val values = json.optJSONArray("values") ?: return emptyList()
            buildList {
                for (r in 0 until values.length()) {
                    val rowArr = values.optJSONArray(r) ?: continue
                    add(
                        buildList {
                            for (c in 0 until rowArr.length()) {
                                add(rowArr.optString(c, ""))
                            }
                        }
                    )
                }
            }
        }
    }

    private fun writeRowValues(
        accessToken: String,
        spreadsheetId: String,
        range: String,
        rows: List<List<String>>,
    ) {
        val url = "$SHEETS_API_BASE/spreadsheets/$spreadsheetId/values/${encode(range)}?valueInputOption=RAW"
        val valuesArr = JSONArray()
        rows.forEach { r ->
            val rowArr = JSONArray()
            r.forEach { cell -> rowArr.put(cell) }
            valuesArr.put(rowArr)
        }
        val body = JSONObject().apply { put("values", valuesArr) }
        val req = authRequestBuilder(url, accessToken)
            .put(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        httpClient.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(parseGoogleError(response.code, raw, "Gagal menulis ke Spreadsheet"))
            }
        }
    }

    private fun addSheetTab(accessToken: String, spreadsheetId: String, tabTitle: String) {
        val url = "$SHEETS_API_BASE/spreadsheets/$spreadsheetId:batchUpdate"
        val body = JSONObject().apply {
            put(
                "requests",
                JSONArray().put(
                    JSONObject().put(
                        "addSheet",
                        JSONObject().put("properties", JSONObject().put("title", tabTitle))
                    )
                )
            )
        }
        val req = authRequestBuilder(url, accessToken)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val raw = res.body?.string().orEmpty()
                throw IOException(parseGoogleError(res.code, raw, "Gagal menambahkan tab Spreadsheet"))
            }
        }
    }

    private fun appendAuditRowBestEffort(
        accessToken: String,
        spreadsheetId: String,
        userId: String,
        action: String,
        status: String,
        detail: String,
    ) {
        runCatching {
            val url = "$SHEETS_API_BASE/spreadsheets/$spreadsheetId/values/${encode("$LOG_SHEET_NAME!A:E")}:append?valueInputOption=RAW"
            val rowArr = JSONArray().apply {
                put(formatIso(Date()))
                put(userId)
                put(action)
                put(status)
                put(detail.take(200))
            }
            val body = JSONObject().apply { put("values", JSONArray().put(rowArr)) }
            val req = authRequestBuilder(url, accessToken)
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            httpClient.newCall(req).execute().close()
        }
    }

    private fun sanitizeSheetTitle(raw: String): String =
        raw.replace(Regex("[\\[\\]\\*\\?/\\\\:]"), "_").trim().ifBlank { SheetConfig.DEFAULT_SHEET_NAME }.take(64)

    private fun restoreLeadingQuote(s: String): String =
        if (s.length > 1 && s[0] == '\'' && s[1] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            s.substring(1)
        } else {
            s
        }

    private fun inferLanguageFromName(name: String): SnippetLanguage {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".html") || lower.endsWith(".htm") -> SnippetLanguage.HTML
            lower.endsWith(".css") -> SnippetLanguage.CSS
            lower.endsWith(".py") -> SnippetLanguage.PYTHON
            lower.endsWith(".cpp") || lower.endsWith(".c") || lower.endsWith(".mq5") -> SnippetLanguage.CPP
            else -> SnippetLanguage.JAVASCRIPT
        }
    }

    private fun inferLanguageFromContent(content: String): SnippetLanguage = when {
        content.contains("<html", ignoreCase = true) || content.contains("<!doctype", ignoreCase = true) -> SnippetLanguage.HTML
        content.contains("def ") && content.contains(":") -> SnippetLanguage.PYTHON
        else -> SnippetLanguage.JAVASCRIPT
    }

    private fun parseGoogleError(code: Int, rawBody: String, fallback: String): String {
        val detail = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message")
        }.getOrNull().orEmpty()
        return when (code) {
            401 -> "Sesi Google Drive/Sheets kedaluwarsa. Silakan hubungkan ulang."
            403 -> if (detail.isNotBlank()) "Akses ditolak: $detail" else "Izin Google Drive/Sheets belum diberikan."
            404 -> "File atau Spreadsheet tidak ditemukan di Google Drive akun ini."
            else -> if (detail.isNotBlank()) "$fallback ($code): $detail" else "$fallback (HTTP $code)."
        }
    }

    companion object {
        private const val DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"
        private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
        private const val SHEETS_API_BASE = "https://sheets.googleapis.com/v4"
        private const val LOG_SHEET_NAME = "Sync_Logs"
        const val DEFAULT_SPREADSHEET_TITLE = "STDC Database"
        private val VALID_GOOGLE_ID = Regex("^[a-zA-Z0-9_\\-]+$")
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HEADERS = listOf(
            "id", "user_id", "title", "language", "code",
            "size_bytes", "sync_version", "updated_at", "created_at",
        )
        private val LOG_HEADERS = listOf("timestamp", "user_id", "action", "status", "detail")

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()

        private fun formatIso(date: Date): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(date)
        }

        private fun parseIsoMillis(raw: String): Long {
            if (raw.isBlank()) return 0L
            val patterns = listOf(
                "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
            )
            for (pattern in patterns) {
                val parsed = runCatching {
                    val sdf = SimpleDateFormat(pattern, Locale.US)
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                    sdf.parse(raw.trim())?.time
                }.getOrNull()
                if (parsed != null) return parsed
            }
            return 0L
        }
    }
}
