package app.cardvault.domain.account

import java.time.LocalDate
import java.time.Period
import kotlinx.coroutines.flow.Flow

/** Sign-in with Google or email/password. Implemented in Phase 3 (Firebase Auth by default). */
interface AuthService {
    val currentUser: Flow<UserProfile?>
    suspend fun signInWithGoogle(idToken: String): UserProfile
    suspend fun signInWithEmail(email: String, password: String): UserProfile
    suspend fun register(profile: NewAccount, password: String): UserProfile
    suspend fun updateProfile(profile: UserProfile)
    suspend fun signOut()
    suspend fun deleteAccount()
}

data class UserProfile(
    val uid: String,
    val name: String,
    val surname: String,
    val birthdate: LocalDate?,
    val country: String?,
    val email: String,
) {
    /** Computed, never stored, so it cannot go stale. */
    fun age(today: LocalDate = LocalDate.now()): Int? = birthdate?.let { Period.between(it, today).years }
}

data class NewAccount(
    val name: String,
    val surname: String,
    val birthdate: LocalDate,
    val country: String,
    val email: String,
)

/** Pushes local collection changes to the cloud and pulls remote ones. Phase 3. */
interface SyncBackend {
    suspend fun push(changes: ChangeSet)
    suspend fun pull(sinceEpochMillis: Long): ChangeSet
}

/** Serialized collection changes; the concrete shape is defined with the sync implementation. */
data class ChangeSet(val json: String, val untilEpochMillis: Long)
