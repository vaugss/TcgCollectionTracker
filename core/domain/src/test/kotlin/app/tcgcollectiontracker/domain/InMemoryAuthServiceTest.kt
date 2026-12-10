package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.account.AuthError
import app.tcgcollectiontracker.domain.account.AuthException
import app.tcgcollectiontracker.domain.account.InMemoryAuthService
import app.tcgcollectiontracker.domain.account.NewAccount
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class InMemoryAuthServiceTest {
    private val ana = NewAccount("Ana", "Silva", LocalDate.of(1990, 5, 1), "BR", "ana@example.com")

    private suspend fun failsWith(error: AuthError, block: suspend () -> Unit) =
        assertEquals(error, assertFailsWith<AuthException> { block() }.error)

    @Test fun `register signs in, sign out and back in`() = runTest {
        val auth = InMemoryAuthService()
        val me = auth.register(ana, "secret123")
        assertEquals(me, auth.currentUser.value)
        auth.signOut()
        assertNull(auth.currentUser.value)
        assertEquals(me, auth.signInWithEmail("ANA@example.com ", "secret123"))
    }

    @Test fun `wrong password, taken email and weak password are refused`() = runTest {
        val auth = InMemoryAuthService()
        auth.register(ana, "secret123")
        auth.signOut()
        failsWith(AuthError.INVALID_CREDENTIALS) { auth.signInWithEmail("ana@example.com", "secret124") }
        failsWith(AuthError.INVALID_CREDENTIALS) { auth.signInWithEmail("bob@example.com", "secret123") }
        failsWith(AuthError.EMAIL_IN_USE) { auth.register(ana, "other1234") }
        failsWith(AuthError.WEAK_PASSWORD) { auth.register(ana.copy(email = "bob@example.com"), "short") }
    }

    @Test fun `profile edits keep the uid and email`() = runTest {
        val auth = InMemoryAuthService()
        val me = auth.register(ana, "secret123")
        auth.updateProfile(me.copy(uid = "other", email = "x@example.com", country = "IT"))
        val saved = auth.currentUser.value!!
        assertEquals(me.uid, saved.uid)
        assertEquals(me.email, saved.email)
        assertEquals("IT", saved.country)
        auth.signOut()
        assertEquals("IT", auth.signInWithEmail("ana@example.com", "secret123").country)
    }

    @Test fun `a deleted account is gone`() = runTest {
        val auth = InMemoryAuthService()
        auth.register(ana, "secret123")
        auth.deleteAccount()
        assertNull(auth.currentUser.value)
        failsWith(AuthError.INVALID_CREDENTIALS) { auth.signInWithEmail("ana@example.com", "secret123") }
        assertEquals(ana.email, auth.register(ana, "secret123").email)
    }

    @Test fun `Google sign-in gives the same account each time, incomplete at first`() = runTest {
        val auth = InMemoryAuthService()
        val first = auth.signInWithGoogle("token")
        auth.signOut()
        assertEquals(first.uid, auth.signInWithGoogle("token").uid)
        assertEquals(false, first.isComplete)
    }

    @Test fun `password reset needs a valid email`() = runTest {
        val auth = InMemoryAuthService()
        auth.sendPasswordReset("nobody@example.com")
        assertEquals(listOf("nobody@example.com"), auth.resetRequests)
        failsWith(AuthError.INVALID_EMAIL) { auth.sendPasswordReset("nobody") }
    }
}
