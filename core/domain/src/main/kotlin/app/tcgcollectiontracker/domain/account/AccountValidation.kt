package app.tcgcollectiontracker.domain.account

import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.limits.Limits
import java.time.LocalDate

/** What is wrong with a field of the sign-in or registration forms. */
enum class FieldProblem { REQUIRED, TOO_LONG, INVALID_EMAIL, PASSWORD_TOO_SHORT, PASSWORD_TOO_LONG, PASSWORD_NEEDS_LETTER_AND_DIGIT, PASSWORDS_DIFFER, BIRTHDATE_IN_FUTURE, BIRTHDATE_TOO_OLD, UNKNOWN_COUNTRY }

enum class AccountField { NAME, SURNAME, BIRTHDATE, COUNTRY, EMAIL, PASSWORD, CONFIRM_PASSWORD }

/** The registration form as typed. */
data class RegistrationForm(
    val name: String = "",
    val surname: String = "",
    val birthdate: LocalDate? = null,
    val country: String? = null,
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
)

/** The checks the forms run before anything is sent, so the user sees every problem at once. */
object AccountValidation {
    const val MIN_PASSWORD = Limits.PASSWORD_MIN
    const val MAX_PASSWORD = Limits.PASSWORD_MAX
    const val MAX_AGE = 120
    private val EMAIL = Regex("""^[^\s@]+@[^\s@]+\.[^\s@]{2,}$""")

    fun email(email: String): FieldProblem? = when {
        email.isBlank() -> FieldProblem.REQUIRED
        email.trim().length > Limits.EMAIL -> FieldProblem.TOO_LONG
        !EMAIL.matches(email.trim()) -> FieldProblem.INVALID_EMAIL
        else -> null
    }

    /** [MIN_PASSWORD] to [MAX_PASSWORD] characters, with a letter and a digit. */
    fun newPassword(password: String): FieldProblem? = when {
        password.isEmpty() -> FieldProblem.REQUIRED
        password.length < MIN_PASSWORD -> FieldProblem.PASSWORD_TOO_SHORT
        password.length > MAX_PASSWORD -> FieldProblem.PASSWORD_TOO_LONG
        password.none(Char::isLetter) || password.none(Char::isDigit) -> FieldProblem.PASSWORD_NEEDS_LETTER_AND_DIGIT
        else -> null
    }

    fun birthdate(date: LocalDate?, today: LocalDate = LocalDate.now()): FieldProblem? = when {
        date == null -> FieldProblem.REQUIRED
        !date.isBefore(today) -> FieldProblem.BIRTHDATE_IN_FUTURE
        date.isBefore(today.minusYears(MAX_AGE.toLong())) -> FieldProblem.BIRTHDATE_TOO_OLD
        else -> null
    }

    fun country(code: String?, known: Set<String>): FieldProblem? = when {
        code.isNullOrBlank() -> FieldProblem.REQUIRED
        code.uppercase() !in known -> FieldProblem.UNKNOWN_COUNTRY
        else -> null
    }

    fun required(text: String): FieldProblem? = if (text.isBlank()) FieldProblem.REQUIRED else null

    /** A name or surname: required, at most [Limits.PERSON_NAME] characters once cleaned. */
    fun personName(text: String): FieldProblem? = when {
        text.isBlank() -> FieldProblem.REQUIRED
        text.trim().length > Limits.PERSON_NAME -> FieldProblem.TOO_LONG
        else -> null
    }

    /** Sign-in only checks the email looks like one and a password was typed. */
    fun signIn(email: String, password: String): Map<AccountField, FieldProblem> = buildMap {
        email(email)?.let { put(AccountField.EMAIL, it) }
        when {
            password.isEmpty() -> put(AccountField.PASSWORD, FieldProblem.REQUIRED)
            // Longer than any password this app lets anyone set: no use sending it.
            password.length > MAX_PASSWORD -> put(AccountField.PASSWORD, FieldProblem.PASSWORD_TOO_LONG)
        }
    }

    fun registration(form: RegistrationForm, countries: Set<String>, today: LocalDate = LocalDate.now()): Map<AccountField, FieldProblem> = buildMap {
        personName(form.name)?.let { put(AccountField.NAME, it) }
        personName(form.surname)?.let { put(AccountField.SURNAME, it) }
        birthdate(form.birthdate, today)?.let { put(AccountField.BIRTHDATE, it) }
        country(form.country, countries)?.let { put(AccountField.COUNTRY, it) }
        email(form.email)?.let { put(AccountField.EMAIL, it) }
        newPassword(form.password)?.let { put(AccountField.PASSWORD, it) }
        when {
            form.confirmPassword.isEmpty() -> put(AccountField.CONFIRM_PASSWORD, FieldProblem.REQUIRED)
            form.confirmPassword != form.password -> put(AccountField.CONFIRM_PASSWORD, FieldProblem.PASSWORDS_DIFFER)
        }
    }

    /** The profile fields of an existing account (no email or password: those aren't edited here). */
    fun profile(profile: UserProfile, countries: Set<String>, today: LocalDate = LocalDate.now()): Map<AccountField, FieldProblem> = buildMap {
        personName(profile.name)?.let { put(AccountField.NAME, it) }
        personName(profile.surname)?.let { put(AccountField.SURNAME, it) }
        birthdate(profile.birthdate, today)?.let { put(AccountField.BIRTHDATE, it) }
        country(profile.country, countries)?.let { put(AccountField.COUNTRY, it) }
    }

    /** The form as a new account, trimmed; call only once [registration] finds nothing wrong. */
    fun toNewAccount(form: RegistrationForm) = NewAccount(
        name = TextInput.clean(form.name, Limits.PERSON_NAME),
        surname = TextInput.clean(form.surname, Limits.PERSON_NAME),
        birthdate = requireNotNull(form.birthdate),
        country = requireNotNull(form.country).uppercase(),
        email = form.email.trim(),
    )
}
