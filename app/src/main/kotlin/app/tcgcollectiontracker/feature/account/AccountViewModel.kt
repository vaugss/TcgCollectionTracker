package app.tcgcollectiontracker.feature.account

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.domain.account.AccountField
import app.tcgcollectiontracker.domain.account.AccountValidation
import app.tcgcollectiontracker.domain.account.AuthError
import app.tcgcollectiontracker.domain.account.AuthException
import app.tcgcollectiontracker.domain.account.AuthService
import app.tcgcollectiontracker.domain.account.FieldProblem
import app.tcgcollectiontracker.domain.account.UserProfile
import app.tcgcollectiontracker.domain.sync.SyncEngine
import app.tcgcollectiontracker.domain.sync.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The account screen: signing in while signed out, the profile while signed in. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val auth: AuthService,
    private val google: GoogleSignIn,
    private val sync: SyncEngine,
) : ViewModel() {

    sealed interface Session {
        data object Loading : Session
        data object SignedOut : Session
        data class SignedIn(val profile: UserProfile) : Session
    }

    data class ProfileDraft(val name: String, val surname: String, val birthdate: LocalDate?, val country: String?)

    data class UiState(
        val email: String = "",
        val password: String = "",
        val problems: Map<AccountField, FieldProblem> = emptyMap(),
        val busy: Boolean = false,
        val error: AuthError? = null,
        /** The reset dialog is open, with the email typed there. */
        val resetEmail: String? = null,
        val resetProblem: FieldProblem? = null,
        /** A reset link was asked for this address. */
        val resetSentTo: String? = null,
        /** The profile being edited, or null when only shown. */
        val draft: ProfileDraft? = null,
        val confirmDelete: Boolean = false,
        val saved: Boolean = false,
    )

    val session: StateFlow<Session> = auth.currentUser
        .map { if (it == null) Session.SignedOut else Session.SignedIn(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Session.Loading)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    val syncStatus: StateFlow<SyncStatus> = sync.status

    /**
     * Collections on this phone that aren't in the signed-in account yet and the user hasn't kept
     * local: when there are some, the screen asks whether to upload them. Zero when signed out
     * or when the build has no cloud.
     */
    val localToUpload: StateFlow<Int> = combine(session, sync.unclaimedCount()) { s, n ->
        if (s is Session.SignedIn && sync.status.value != SyncStatus.Unavailable) n else 0
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun syncNow() = viewModelScope.launch { sync.syncNow() }
    fun uploadLocalCollections() = viewModelScope.launch { sync.uploadLocalCollections() }
    fun keepLocalCollections() = viewModelScope.launch { sync.keepLocalCollections() }

    fun setEmail(v: String) = _state.update { it.copy(email = v, problems = it.problems - AccountField.EMAIL, error = null) }
    fun setPassword(v: String) = _state.update { it.copy(password = v, problems = it.problems - AccountField.PASSWORD, error = null) }
    fun dismissError() = _state.update { it.copy(error = null) }

    fun signIn() {
        val s = _state.value
        val problems = AccountValidation.signIn(s.email, s.password)
        if (problems.isNotEmpty()) return _state.update { it.copy(problems = problems) }
        run { auth.signInWithEmail(s.email, s.password); _state.update { it.copy(password = "") } }
    }

    fun signInWithGoogle(activity: Context) = run {
        auth.signInWithGoogle(google.idToken(activity))
    }

    fun openReset() = _state.update { it.copy(resetEmail = it.email, resetProblem = null) }
    fun setResetEmail(v: String) = _state.update { it.copy(resetEmail = v, resetProblem = null) }
    fun closeReset() = _state.update { it.copy(resetEmail = null, resetSentTo = null) }

    fun sendReset() {
        val email = _state.value.resetEmail.orEmpty()
        AccountValidation.email(email)?.let { p -> return _state.update { it.copy(resetProblem = p) } }
        run { auth.sendPasswordReset(email); _state.update { it.copy(resetSentTo = email.trim()) } }
    }

    fun startEditing() {
        val p = (session.value as? Session.SignedIn)?.profile ?: return
        _state.update { it.copy(draft = ProfileDraft(p.name, p.surname, p.birthdate, p.country), problems = emptyMap(), saved = false) }
    }

    fun editDraft(change: (ProfileDraft) -> ProfileDraft) = _state.update { s ->
        s.copy(draft = s.draft?.let(change), problems = emptyMap(), saved = false)
    }

    fun cancelEditing() = _state.update { it.copy(draft = null, problems = emptyMap()) }

    fun saveProfile() {
        val me = (session.value as? Session.SignedIn)?.profile ?: return
        val d = _state.value.draft ?: return
        val edited = me.copy(name = d.name.trim(), surname = d.surname.trim(), birthdate = d.birthdate, country = d.country?.uppercase())
        val problems = AccountValidation.profile(edited, Countries.codes)
        if (problems.isNotEmpty()) return _state.update { it.copy(problems = problems) }
        run { auth.updateProfile(edited); _state.update { it.copy(draft = null, saved = true) } }
    }

    fun signOut(context: Context) = run {
        auth.signOut()
        google.signOut(context)
        _state.value = UiState()
    }

    fun askDelete(ask: Boolean) = _state.update { it.copy(confirmDelete = ask) }

    fun deleteAccount(context: Context) {
        _state.update { it.copy(confirmDelete = false) }
        val uid = (session.value as? Session.SignedIn)?.profile?.uid ?: return
        run {
            auth.deleteAccount()
            sync.forgetAccount(uid)
            google.signOut(context)
            _state.value = UiState()
        }
    }

    /** Runs [block] showing progress, turning failures into the error shown. */
    private fun run(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val error = try {
                block(); null
            } catch (e: AuthException) {
                e.error
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AuthError.UNKNOWN
            }
            // Closing the Google chooser is not an error worth a message.
            _state.update { it.copy(busy = false, error = error?.takeIf { e -> e != AuthError.CANCELLED }) }
        }
    }
}
