package com.example.data.auth

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

private const val WORKSPACE_AUTH_TAG = "WorkspaceAuth"

val STDC_WORKSPACE_SCOPES: List<Scope> = listOf(
    Scope("https://www.googleapis.com/auth/spreadsheets"),
    Scope("https://www.googleapis.com/auth/drive.file"),
    Scope("https://www.googleapis.com/auth/drive.readonly"),
)

sealed interface WorkspaceAuthOutcome {
    data class Authorized(val accessToken: String) : WorkspaceAuthOutcome
    data class ResolutionRequired(val pendingIntent: PendingIntent) : WorkspaceAuthOutcome
    data class Error(val message: String) : WorkspaceAuthOutcome
}

/**
 * Requests an in-memory Google OAuth 2.0 access token for Drive & Sheets using
 * Play Services Identity AuthorizationClient.
 * Tokens are kept strictly in memory and never persisted or logged.
 */
suspend fun requestWorkspaceAuthorization(
    activity: Activity,
    accountEmail: String? = null,
): WorkspaceAuthOutcome {
    return try {
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(STDC_WORKSPACE_SCOPES)
        if (!accountEmail.isNullOrBlank()) {
            builder.setAccount(Account(accountEmail, "com.google"))
        }
        val result = Identity.getAuthorizationClient(activity)
            .authorize(builder.build())
            .await()
        mapAuthorizationResult(result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(WORKSPACE_AUTH_TAG, "Workspace authorization failed: ${e.message}")
        WorkspaceAuthOutcome.Error(
            e.localizedMessage ?: "Gagal meminta izin Google Drive & Sheets."
        )
    }
}

fun extractWorkspaceTokenFromIntent(
    activity: Activity,
    intent: Intent?,
): WorkspaceAuthOutcome {
    if (intent == null) {
        return WorkspaceAuthOutcome.Error("Izin Google Drive & Sheets dibatalkan.")
    }
    return try {
        val result = Identity.getAuthorizationClient(activity)
            .getAuthorizationResultFromIntent(intent)
        mapAuthorizationResult(result)
    } catch (e: Exception) {
        Log.w(WORKSPACE_AUTH_TAG, "Failed to read authorization intent: ${e.message}")
        WorkspaceAuthOutcome.Error(
            e.localizedMessage ?: "Gagal membaca hasil otorisasi Google."
        )
    }
}

private fun mapAuthorizationResult(result: AuthorizationResult): WorkspaceAuthOutcome {
    if (result.hasResolution()) {
        val pendingIntent = result.pendingIntent
        if (pendingIntent != null) {
            return WorkspaceAuthOutcome.ResolutionRequired(pendingIntent)
        }
        return WorkspaceAuthOutcome.Error("Dialog izin Google Drive & Sheets tidak tersedia.")
    }
    val token = result.accessToken
    if (!token.isNullOrBlank()) {
        return WorkspaceAuthOutcome.Authorized(token)
    }
    return WorkspaceAuthOutcome.Error("Token akses Google Drive & Sheets kosong.")
}
