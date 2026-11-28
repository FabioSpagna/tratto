package it.tratto.notes.core.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.tasks.await

/** Google wants the user to sign in or agree again (consent revoked, password changed…). */
class AuthorizationNeeded : IOException("Google authorization needed")

/** The first step of "Sign in with Google": either a token already, or a screen Google must show the user. */
sealed interface DriveAuthorization {
    data class Granted(val result: AuthorizationResult) : DriveAuthorization
    data class NeedsUser(val intent: PendingIntent) : DriveAuthorization
}

/**
 * Access to Google Drive with the drive.file permission through Google Play services (no password in Tratto,
 * no client secret: the app is identified by its package and signing certificate).
 */
@Singleton
class GoogleDriveAuth @Inject constructor(@ApplicationContext private val context: Context) {
    private val client get() = Identity.getAuthorizationClient(context)

    /** Starts authorization; Google shows the account choice and consent when needed. */
    suspend fun start(): DriveAuthorization {
        val result = client.authorize(request(account = null)).await()
        val intent = result.pendingIntent
        return if (result.hasResolution() && intent != null) DriveAuthorization.NeedsUser(intent) else DriveAuthorization.Granted(result)
    }

    /** The outcome of the screen Google showed. */
    fun resultOf(data: Intent?): AuthorizationResult = client.getAuthorizationResultFromIntent(data)

    /** A valid access token for [account], without any screen (blocking: call off the main thread). */
    fun token(account: String?): String {
        val result = Tasks.await(client.authorize(request(account)))
        if (result.hasResolution()) throw AuthorizationNeeded()
        return result.accessToken ?: throw AuthorizationNeeded()
    }

    private fun request(account: String?) = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(GoogleDriveTransport.SCOPE)))
        .apply { account?.let { setAccount(Account(it, GOOGLE_ACCOUNT_TYPE)) } }
        .build()

    private companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}
