package app.tcgcollectiontracker.feature.account

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import app.tcgcollectiontracker.domain.account.AuthError
import app.tcgcollectiontracker.domain.account.AuthException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException

/**
 * Gets a Google ID token for [app.tcgcollectiontracker.domain.account.AuthService.signInWithGoogle]. Not tied
 * to Firebase: any backend that accepts Google ID tokens can use it.
 */
interface GoogleSignIn {
    /** Shows Google's account chooser; [context] must be an Activity. */
    suspend fun idToken(context: Context): String
    /** Forgets the chosen account, so the chooser shows again next time. */
    suspend fun signOut(context: Context)
}

/** Google's "Sign in with Google" through Credential Manager. */
class CredentialManagerGoogleSignIn(
    /** The OAuth web client ID the backend checks tokens against; null when none is set up. */
    private val webClientId: String?,
) : GoogleSignIn {
    override suspend fun idToken(context: Context): String {
        val clientId = webClientId ?: run {
            Log.w("GoogleSignIn", "No web client ID: enable Google sign-in in Firebase and download google-services.json again")
            throw AuthException(AuthError.GOOGLE_UNAVAILABLE)
        }
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build())
            .build()
        val credential = try {
            CredentialManager.create(context).getCredential(context, request).credential
        } catch (e: GetCredentialCancellationException) {
            throw AuthException(AuthError.CANCELLED, e)
        } catch (e: NoCredentialException) {
            throw AuthException(AuthError.GOOGLE_UNAVAILABLE, e)
        } catch (e: GetCredentialException) {
            throw AuthException(AuthError.UNKNOWN, e)
        }
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw AuthException(AuthError.UNKNOWN)
        }
        return try {
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (e: GoogleIdTokenParsingException) {
            throw AuthException(AuthError.UNKNOWN, e)
        }
    }

    override suspend fun signOut(context: Context) {
        // Only means the chooser may skip straight to the last account next time.
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (e: ClearCredentialException) {
            Log.w("GoogleSignIn", "Could not clear the chosen account", e)
        }
    }
}

/** For builds without a backend: "signs in" a test Google account without asking Google. */
class TestGoogleSignIn : GoogleSignIn {
    override suspend fun idToken(context: Context) = "test-google-id-token"
    override suspend fun signOut(context: Context) = Unit
}
