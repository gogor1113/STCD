package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.model.AuditLogItem
import com.example.data.model.SheetConfig
import com.example.data.model.SnippetItem
import com.example.data.model.SnippetLanguage
import com.example.utils.CodeUtils
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class DevVaultRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Sesi Google belum aktif. Silakan masuk terlebih dahulu.")
        if (expectedUserId != null && expectedUserId != uid) {
            throw IllegalStateException("Akun aktif berubah. Operasi dibatalkan demi keamanan.")
        }
        return uid
    }

    private fun newSafeId(prefix: String): String {
        val rand = UUID.randomUUID().toString().replace("-", "").take(12)
        return "${prefix}_${System.currentTimeMillis()}_$rand"
    }

    private fun sanitizeSnippetId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(100)
        return if (cleaned.isNotBlank()) cleaned else newSafeId("snip")
    }

    fun observeSnippets(userId: String): Flow<List<SnippetItem>> = flow {
        val path = "users/$userId/snippets"
        emitAll(
            db.collection("users").document(userId).collection("snippets")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SnippetItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSheetConfig(userId: String): Flow<SheetConfig> = flow {
        val path = "users/$userId/settings/$SHEET_CONFIG_DOC_ID"
        emitAll(
            db.collection("users").document(userId)
                .collection("settings").document(SHEET_CONFIG_DOC_ID)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        SheetConfig(userId = userId)
                    } else {
                        snapshot.toObject(
                            SheetConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        ) ?: SheetConfig(userId = userId)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeAuditLogs(userId: String): Flow<List<AuditLogItem>> = flow {
        val path = "users/$userId/auditLogs"
        emitAll(
            db.collection("users").document(userId).collection("auditLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(40)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AuditLogItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createSnippet(
        userId: String,
        title: String,
        language: SnippetLanguage,
        code: String,
        forcedId: String? = null,
        sheetSynced: Boolean = false,
    ): Result<String> {
        val docId = forcedId?.let(::sanitizeSnippetId) ?: newSafeId("snip")
        val path = "users/$userId/snippets/$docId"
        return try {
            val uid = requireUserId(userId)
            val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
            val cleanCode = code.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS)
            require(cleanTitle.isNotEmpty()) { "Judul snippet wajib diisi." }
            require(cleanCode.isNotBlank()) { "Kode snippet tidak boleh kosong." }

            val bytes = CodeUtils.utf8ByteSize(cleanCode)
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "language" to language.id,
                "code" to cleanCode,
                "sizeBytes" to bytes,
                "sheetSynced" to sheetSynced,
                "syncVersion" to 1L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("users").document(uid)
                .collection("snippets").document(docId)
                .set(payload)
                .await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSnippet(
        userId: String,
        snippetId: String,
        title: String,
        language: SnippetLanguage,
        code: String,
        nextVersion: Long,
        sheetSynced: Boolean = false,
    ): Result<Unit> {
        val path = "users/$userId/snippets/$snippetId"
        return try {
            val uid = requireUserId(userId)
            require(snippetId.isNotBlank()) { "ID snippet tidak valid." }
            val cleanTitle = title.trim().take(MAX_TITLE_LENGTH)
            val cleanCode = code.take(CodeUtils.MAX_FIRESTORE_CODE_CHARS)
            require(cleanTitle.isNotEmpty()) { "Judul snippet wajib diisi." }
            require(cleanCode.isNotBlank()) { "Kode snippet tidak boleh kosong." }

            val bytes = CodeUtils.utf8ByteSize(cleanCode)
            db.collection("users").document(uid)
                .collection("snippets").document(snippetId)
                .update(
                    mapOf(
                        "title" to cleanTitle,
                        "language" to language.id,
                        "code" to cleanCode,
                        "sizeBytes" to bytes,
                        "sheetSynced" to sheetSynced,
                        "syncVersion" to nextVersion.coerceAtLeast(1L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markSnippetSynced(
        userId: String,
        snippetId: String,
        synced: Boolean,
    ): Result<Unit> {
        val path = "users/$userId/snippets/$snippetId"
        return try {
            val uid = requireUserId(userId)
            require(snippetId.isNotBlank()) { "ID snippet tidak valid." }
            db.collection("users").document(uid)
                .collection("snippets").document(snippetId)
                .update(
                    mapOf(
                        "sheetSynced" to synced,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSnippet(userId: String, snippetId: String): Result<Unit> {
        val path = "users/$userId/snippets/$snippetId"
        return try {
            val uid = requireUserId(userId)
            require(snippetId.isNotBlank()) { "ID snippet tidak valid." }
            db.collection("users").document(uid)
                .collection("snippets").document(snippetId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun saveSheetConfig(
        userId: String,
        config: SheetConfig,
    ): Result<Unit> {
        val path = "users/$userId/settings/$SHEET_CONFIG_DOC_ID"
        return try {
            val uid = requireUserId(userId)
            val cleanUrl = config.appsScriptUrl.trim().take(500)
            require(cleanUrl.isEmpty() || cleanUrl.startsWith("https://")) {
                "URL Web App Apps Script harus menggunakan HTTPS."
            }
            val cleanSpreadsheetUrl = config.spreadsheetUrl.trim().take(500)
            require(cleanSpreadsheetUrl.isEmpty() || cleanSpreadsheetUrl.startsWith("https://")) {
                "URL Spreadsheet harus menggunakan HTTPS."
            }
            val cleanSheetName = config.sheetName.trim().ifBlank { SheetConfig.DEFAULT_SHEET_NAME }.take(64)

            val docRef = db.collection("users").document(uid)
                .collection("settings").document(SHEET_CONFIG_DOC_ID)
            val snapshot = docRef.get().await()

            if (!snapshot.exists()) {
                val createPayload = mapOf(
                    "userId" to uid,
                    "appsScriptUrl" to cleanUrl,
                    "spreadsheetId" to config.spreadsheetId.trim().take(128),
                    "spreadsheetUrl" to cleanSpreadsheetUrl,
                    "sheetName" to cleanSheetName,
                    "autoSync" to config.autoSync,
                    "lastSyncAtMillis" to config.lastSyncAtMillis.coerceAtLeast(0L),
                    "lastSyncStatus" to config.lastSyncStatus.take(200),
                    "lastSyncCount" to config.lastSyncCount.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createPayload).await()
            } else {
                docRef.update(
                    mapOf(
                        "appsScriptUrl" to cleanUrl,
                        "spreadsheetId" to config.spreadsheetId.trim().take(128),
                        "spreadsheetUrl" to cleanSpreadsheetUrl,
                        "sheetName" to cleanSheetName,
                        "autoSync" to config.autoSync,
                        "lastSyncAtMillis" to config.lastSyncAtMillis.coerceAtLeast(0L),
                        "lastSyncStatus" to config.lastSyncStatus.take(200),
                        "lastSyncCount" to config.lastSyncCount.coerceAtLeast(0L),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun appendAuditLog(
        userId: String,
        action: String,
        detail: String,
        status: String = "SUCCESS",
    ): Result<Unit> {
        val logId = newSafeId("log")
        val path = "users/$userId/auditLogs/$logId"
        return try {
            val uid = requireUserId(userId)
            val safeStatus = if (status in ALLOWED_LOG_STATUSES) status else "SUCCESS"
            val payload = mapOf(
                "userId" to uid,
                "action" to action,
                "detail" to detail.trim().take(300),
                "status" to safeStatus,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            db.collection("users").document(uid)
                .collection("auditLogs").document(logId)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    companion object {
        const val SHEET_CONFIG_DOC_ID = "sheetConfig"
        const val MAX_TITLE_LENGTH = 160
        private val ALLOWED_LOG_STATUSES = setOf("SUCCESS", "WARNING", "ERROR")
    }
}
