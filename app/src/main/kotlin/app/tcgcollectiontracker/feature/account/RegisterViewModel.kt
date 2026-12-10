package app.tcgcollectiontracker.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.domain.account.AccountField
import app.tcgcollectiontracker.domain.account.AccountValidation
import app.tcgcollectiontracker.domain.account.AuthError
import app.tcgcollectiontracker.domain.account.AuthException
import app.tcgcollectiontracker.domain.account.AuthService
import app.tcgcollectiontracker.domain.account.FieldProblem
import app.tcgcollectiontracker.domain.account.RegistrationForm
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class RegisterViewModel @Inject constructor(private val auth: AuthService) : ViewModel() {
    data class UiState(
        val form: RegistrationForm = RegistrationForm(),
        val problems: Map<AccountField, FieldProblem> = emptyMap(),
        val busy: Boolean = false,
        val error: AuthError? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** Changes the form; the problem shown for [field] goes away as it is edited. */
    fun edit(field: AccountField, change: (RegistrationForm) -> RegistrationForm) = _state.update {
        it.copy(form = change(it.form), problems = it.problems - field, error = null)
    }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun register(onDone: () -> Unit) {
        val s = _state.value
        if (s.busy) return
        val problems = AccountValidation.registration(s.form, Countries.codes)
        if (problems.isNotEmpty()) return _state.update { it.copy(problems = problems) }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                auth.register(AccountValidation.toNewAccount(s.form), s.form.password)
                _state.update { it.copy(busy = false) }
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = (e as? AuthException)?.error ?: AuthError.UNKNOWN
                _state.update {
                    it.copy(
                        busy = false,
                        error = error,
                        // Point at the field the service refused.
                        problems = if (error == AuthError.INVALID_EMAIL) it.problems + (AccountField.EMAIL to FieldProblem.INVALID_EMAIL) else it.problems,
                    )
                }
            }
        }
    }
}
