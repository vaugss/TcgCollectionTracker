package app.tcgcollectiontracker.backend.firebase

import app.tcgcollectiontracker.domain.account.AuthError
import app.tcgcollectiontracker.domain.account.AuthException
import app.tcgcollectiontracker.domain.account.AuthService
import app.tcgcollectiontracker.domain.account.NewAccount
import app.tcgcollectiontracker.domain.account.UserProfile
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

/**
 * Firebase Auth for signing in; the profile is the Firestore document users/{uid}, which the
 * security rules let only that user read and write (see docs/firebase-setup.md).
 */
class FirebaseAuthService internal constructor(
    private val auth: FirebaseAuth,
    private val db: FirebaseFirestore,
) : AuthService {
    /** On the default Firebase app, which the google-services config sets up. */
    constructor() : this(FirebaseAuth.getInstance(), FirebaseFirestore.getInstance())

    @OptIn(ExperimentalCoroutinesApi::class)
    override val currentUser: Flow<UserProfile?> = signedIn().flatMapLatest { user ->
        if (user == null) flowOf(null) else profileOf(user)
    }

    private fun signedIn(): Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged { a, b -> a?.uid == b?.uid }

    /** The profile as stored, kept current; what the sign-in knows until the document exists. */
    private fun profileOf(user: FirebaseUser): Flow<UserProfile?> = callbackFlow {
        val registration = doc(user.uid).addSnapshotListener { snapshot, _ ->
            trySend(snapshot?.takeIf { it.exists() }?.toProfile(user) ?: fallbackProfile(user))
        }
        awaitClose { registration.remove() }
    }

    override suspend fun signInWithGoogle(idToken: String): UserProfile = mapErrors {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val user = requireNotNull(auth.signInWithCredential(credential).await().user)
        val snapshot = doc(user.uid).get().await()
        if (snapshot.exists()) snapshot.toProfile(user)
        else fallbackProfile(user).also { save(it, creating = true) }
    }

    override suspend fun signInWithEmail(email: String, password: String): UserProfile = mapErrors {
        val user = requireNotNull(auth.signInWithEmailAndPassword(email.trim(), password).await().user)
        val snapshot = doc(user.uid).get().await()
        snapshot.takeIf { it.exists() }?.toProfile(user) ?: fallbackProfile(user)
    }

    override suspend fun register(profile: NewAccount, password: String): UserProfile = mapErrors {
        val user = requireNotNull(auth.createUserWithEmailAndPassword(profile.email.trim(), password).await().user)
        val created = UserProfile(user.uid, profile.name, profile.surname, profile.birthdate, profile.country, user.email ?: profile.email.trim())
        save(created, creating = true)
        created
    }

    override suspend fun sendPasswordReset(email: String) = mapErrors {
        auth.sendPasswordResetEmail(email.trim()).await()
        Unit
    }

    override suspend fun updateProfile(profile: UserProfile) = mapErrors {
        val user = auth.currentUser ?: throw AuthException(AuthError.REQUIRES_RECENT_LOGIN)
        save(profile.copy(uid = user.uid, email = user.email ?: profile.email), creating = false)
    }

    override suspend fun signOut() = auth.signOut()

    override suspend fun deleteAccount() = mapErrors {
        val user = auth.currentUser ?: throw AuthException(AuthError.REQUIRES_RECENT_LOGIN)
        // Firebase only deletes a sign-in made in the last few minutes. Ask for a fresh one before
        // deleting any data, so the synced collections aren't lost with the account left standing.
        val signedInAt = user.metadata?.lastSignInTimestamp ?: 0
        if (System.currentTimeMillis() - signedInAt > RECENT_SIGN_IN_MILLIS) throw AuthException(AuthError.REQUIRES_RECENT_LOGIN)
        FirestoreSyncBackend.deleteAll(db, user.uid)
        // The rules only let a signed-in user touch their document: delete it first, and put it
        // back if Firebase then refuses to delete the sign-in (it wants a recent one).
        val saved = doc(user.uid).get().await().data
        doc(user.uid).delete().await()
        try {
            user.delete().await()
        } catch (e: Exception) {
            if (saved != null) {
                try { doc(user.uid).set(saved).await() } catch (restore: Exception) { e.addSuppressed(restore) }
            }
            throw e
        }
        auth.signOut()
    }

    private fun doc(uid: String) = db.collection(USERS).document(uid)

    private suspend fun save(profile: UserProfile, creating: Boolean) {
        val data = buildMap<String, Any?> {
            put(NAME, profile.name)
            put(SURNAME, profile.surname)
            put(BIRTHDATE, profile.birthdate?.toString())
            put(COUNTRY, profile.country)
            put(EMAIL, profile.email)
            put(UPDATED_AT, FieldValue.serverTimestamp())
            if (creating) put(CREATED_AT, FieldValue.serverTimestamp())
        }
        doc(profile.uid).set(data, SetOptions.merge()).await()
    }

    private fun DocumentSnapshot.toProfile(user: FirebaseUser) = UserProfile(
        uid = user.uid,
        name = getString(NAME).orEmpty(),
        surname = getString(SURNAME).orEmpty(),
        birthdate = getString(BIRTHDATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        country = getString(COUNTRY),
        email = user.email ?: getString(EMAIL).orEmpty(),
    )

    /** A new Google account: the name Google gives, split into name and surname. */
    private fun fallbackProfile(user: FirebaseUser): UserProfile {
        val display = user.displayName.orEmpty().trim()
        return UserProfile(
            uid = user.uid,
            name = display.substringBefore(' '),
            surname = display.substringAfter(' ', "").trim(),
            birthdate = null,
            country = null,
            email = user.email.orEmpty(),
        )
    }

    private suspend fun <T> mapErrors(block: suspend () -> T): T = try {
        block()
    } catch (e: AuthException) {
        throw e
    } catch (e: Exception) {
        throw AuthException(errorOf(e), e)
    }

    private fun errorOf(e: Exception): AuthError = when (e) {
        is FirebaseAuthWeakPasswordException -> AuthError.WEAK_PASSWORD
        is FirebaseAuthUserCollisionException -> AuthError.EMAIL_IN_USE
        is FirebaseAuthRecentLoginRequiredException -> AuthError.REQUIRES_RECENT_LOGIN
        is FirebaseAuthInvalidCredentialsException ->
            if (e.errorCode == "ERROR_INVALID_EMAIL") AuthError.INVALID_EMAIL else AuthError.INVALID_CREDENTIALS
        is FirebaseAuthInvalidUserException -> AuthError.INVALID_CREDENTIALS
        is FirebaseNetworkException -> AuthError.NETWORK
        is FirebaseTooManyRequestsException -> AuthError.TOO_MANY_REQUESTS
        is FirebaseFirestoreException ->
            if (e.code == FirebaseFirestoreException.Code.UNAVAILABLE) AuthError.NETWORK else AuthError.UNKNOWN
        else -> AuthError.UNKNOWN
    }

    private companion object {
        /** Firebase asks for a new sign-in before deleting an account when the last one is older (5 minutes). */
        private const val RECENT_SIGN_IN_MILLIS = 4 * 60 * 1000L
        const val USERS = "users"
        const val NAME = "name"
        const val SURNAME = "surname"
        const val BIRTHDATE = "birthdate"
        const val COUNTRY = "country"
        const val EMAIL = "email"
        const val CREATED_AT = "createdAt"
        const val UPDATED_AT = "updatedAt"
    }
}
