package app.tcgcollectiontracker.domain.account

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Accounts kept in memory, for tests and for builds without Firebase: the screens can be tried
 * out, but accounts are gone when the app closes. Behaves like the real service where the screens
 * can tell: the same errors for a taken email, a wrong password or a weak one.
 */
class InMemoryAuthService(
    /** The email a Google sign-in returns, as if picked in the account chooser. */
    private val googleEmail: String = "google.tester@example.com",
) : AuthService {
    private data class Account(val profile: UserProfile, val password: String?)

    private val accounts = mutableMapOf<String, Account>()
    private val lock = Mutex()
    private val user = MutableStateFlow<UserProfile?>(null)
    override val currentUser: StateFlow<UserProfile?> = user

    /** Emails a reset was asked for, for tests. */
    val resetRequests = mutableListOf<String>()

    private fun key(email: String) = email.trim().lowercase()

    override suspend fun signInWithGoogle(idToken: String): UserProfile = lock.withLock {
        if (idToken.isBlank()) throw AuthException(AuthError.INVALID_CREDENTIALS)
        val account = accounts.getOrPut(key(googleEmail)) {
            Account(UserProfile(UUID.randomUUID().toString(), "Google", "", null, null, googleEmail), password = null)
        }
        account.profile.also { user.value = it }
    }

    override suspend fun signInWithEmail(email: String, password: String): UserProfile = lock.withLock {
        val account = accounts[key(email)]
        if (account == null || account.password != password) throw AuthException(AuthError.INVALID_CREDENTIALS)
        account.profile.also { user.value = it }
    }

    override suspend fun register(profile: NewAccount, password: String): UserProfile = lock.withLock {
        if (AccountValidation.email(profile.email) != null) throw AuthException(AuthError.INVALID_EMAIL)
        if (AccountValidation.newPassword(password) != null) throw AuthException(AuthError.WEAK_PASSWORD)
        if (key(profile.email) in accounts) throw AuthException(AuthError.EMAIL_IN_USE)
        val created = UserProfile(
            UUID.randomUUID().toString(), profile.name, profile.surname, profile.birthdate, profile.country, profile.email.trim(),
        )
        accounts[key(profile.email)] = Account(created, password)
        created.also { user.value = it }
    }

    override suspend fun sendPasswordReset(email: String) {
        if (AccountValidation.email(email) != null) throw AuthException(AuthError.INVALID_EMAIL)
        // Like Firebase, it doesn't tell whether the email has an account.
        lock.withLock { resetRequests += key(email) }
    }

    override suspend fun updateProfile(profile: UserProfile) = lock.withLock {
        val me = user.value ?: throw AuthException(AuthError.REQUIRES_RECENT_LOGIN)
        val saved = profile.copy(uid = me.uid, email = me.email)
        accounts[key(me.email)] = accounts.getValue(key(me.email)).copy(profile = saved)
        user.value = saved
    }

    override suspend fun signOut() {
        user.value = null
    }

    override suspend fun deleteAccount() = lock.withLock {
        val me = user.value ?: throw AuthException(AuthError.REQUIRES_RECENT_LOGIN)
        accounts.remove(key(me.email))
        user.value = null
    }
}
