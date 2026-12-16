package com.brovsbro.app.feature.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/** How asking the device for a Google account ended. Only [Success] carries something to send to the backend. */
sealed interface GoogleSignInResult {
    /** [idToken] is the signed Google id token; the backend verifies it. */
    data class Success(val idToken: String) : GoogleSignInResult

    /** The user closed the account sheet. Not an error: the UI stays silent. */
    data object Cancelled : GoogleSignInResult

    /** No Google account on the device (and none was added from the sheet). */
    data object NoAccount : GoogleSignInResult

    /** Anything else: Play services missing or outdated, misconfigured OAuth client, an unreadable credential. */
    data object Failed : GoogleSignInResult
}

/** Gets a Google id token from the device. Behind an interface so the sign-in ViewModel is testable. */
interface GoogleSignInClient {
    /** Shows the Google account sheet. Never throws for expected outcomes; see [GoogleSignInResult]. */
    suspend fun signIn(): GoogleSignInResult

    /**
     * Forgets the selected account so the next [signIn] lets the user pick another one. May throw;
     * callers treat it as best effort.
     */
    suspend fun clearState()
}

/**
 * AndroidX Credential Manager with the explicit "Sign in with Google" flow.
 *
 * [context] must be an Activity for [signIn] (the sheet is hosted by it), so build one per screen
 * and do not keep it in a ViewModel. An application context is enough for [clearState].
 * [webClientId] is the *Web* OAuth client id (`BuildConfig.GOOGLE_WEB_CLIENT_ID`), used as the server
 * client id: the id token's audience, which the backend checks against its `GOOGLE_CLIENT_IDS`.
 */
class CredentialManagerGoogleSignInClient(
    private val context: Context,
    private val webClientId: String,
) : GoogleSignInClient {

    private val credentialManager = CredentialManager.create(context)

    override suspend fun signIn(): GoogleSignInResult {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(webClientId).build())
            .build()
        return try {
            val credential = credentialManager.getCredential(context, request).credential
            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleSignInResult.Success(GoogleIdTokenCredential.createFrom(credential.data).idToken)
            } else {
                GoogleSignInResult.Failed
            }
        } catch (_: GetCredentialCancellationException) {
            GoogleSignInResult.Cancelled
        } catch (_: NoCredentialException) {
            GoogleSignInResult.NoAccount
        } catch (_: GetCredentialException) {
            GoogleSignInResult.Failed
        } catch (_: GoogleIdTokenParsingException) {
            GoogleSignInResult.Failed
        }
    }

    override suspend fun clearState() {
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
    }
}
