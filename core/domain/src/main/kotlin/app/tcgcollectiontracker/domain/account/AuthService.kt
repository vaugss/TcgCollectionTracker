package app.tcgcollectiontracker.domain.account

import java.time.LocalDate
import java.time.Period
import kotlinx.coroutines.flow.Flow

/**
 * Sign-in with Google or email and password, and the signed-in user's profile. Firebase Auth with
 * the profile in Firestore in the app; [InMemoryAuthService] for tests and builds without Firebase.
 * Failures are thrown as [AuthException].
 */
interface AuthService {
    /** The signed-in user, or null when signed out. The app works fully signed out. */
    val currentUser: Flow<UserProfile?>
    /** [idToken] is a Google ID token, from Credential Manager on Android. */
    suspend fun signInWithGoogle(idToken: String): UserProfile
    suspend fun signInWithEmail(email: String, password: String): UserProfile
    suspend fun register(profile: NewAccount, password: String): UserProfile
    /** Emails a link to choose a new password. */
    suspend fun sendPasswordReset(email: String)
    /** Saves the profile fields; the email and uid stay as they are. */
    suspend fun updateProfile(profile: UserProfile)
    suspend fun signOut()
    /** Deletes the account and its profile, then signs out. */
    suspend fun deleteAccount()
}

data class UserProfile(
    val uid: String,
    val name: String,
    val surname: String,
    val birthdate: LocalDate?,
    /** ISO 3166 two-letter code, e.g. "BR". */
    val country: String?,
    val email: String,
) {
    /** Computed, never stored, so it cannot go stale. */
    fun age(today: LocalDate = LocalDate.now()): Int? = birthdate?.let { Period.between(it, today).years }

    /** Accounts made with Google start with only a name and an email. */
    val isComplete: Boolean get() = name.isNotBlank() && surname.isNotBlank() && birthdate != null && !country.isNullOrBlank()
}

data class NewAccount(
    val name: String,
    val surname: String,
    val birthdate: LocalDate,
    val country: String,
    val email: String,
)

class AuthException(val error: AuthError, cause: Throwable? = null) : Exception(error.name, cause)

enum class AuthError {
    /** Wrong email or password. */
    INVALID_CREDENTIALS,
    EMAIL_IN_USE,
    WEAK_PASSWORD,
    INVALID_EMAIL,
    NETWORK,
    /** Deleting the account needs a fresh sign-in. */
    REQUIRES_RECENT_LOGIN,
    /** Too many attempts; try later. */
    TOO_MANY_REQUESTS,
    /** The user closed the Google account picker. */
    CANCELLED,
    /** Google sign-in can't run: no Google account on the device, or Firebase isn't set up. */
    GOOGLE_UNAVAILABLE,
    UNKNOWN,
}

/** Pushes local collection changes to the cloud and pulls remote ones. Phase 3. */
interface SyncBackend {
    suspend fun push(changes: ChangeSet)
    suspend fun pull(sinceEpochMillis: Long): ChangeSet
}

/** Serialized collection changes; the concrete shape is defined with the sync implementation. */
data class ChangeSet(val json: String, val untilEpochMillis: Long)
