package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.account.AccountField
import app.tcgcollectiontracker.domain.account.AccountValidation
import app.tcgcollectiontracker.domain.account.FieldProblem
import app.tcgcollectiontracker.domain.account.RegistrationForm
import app.tcgcollectiontracker.domain.account.UserProfile
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountValidationTest {
    private val today = LocalDate.of(2026, 12, 10)
    private val countries = setOf("BR", "DE", "IT")
    private val good = RegistrationForm(
        name = "Ana", surname = "Silva", birthdate = LocalDate.of(1990, 5, 1), country = "BR",
        email = "ana@example.com", password = "secret123", confirmPassword = "secret123",
    )

    @Test fun `a complete form has no problems`() {
        assertEquals(emptyMap(), AccountValidation.registration(good, countries, today))
    }

    @Test fun `an empty form reports every required field at once`() {
        val problems = AccountValidation.registration(RegistrationForm(), countries, today)
        val required = setOf(
            AccountField.NAME, AccountField.SURNAME, AccountField.BIRTHDATE, AccountField.COUNTRY,
            AccountField.EMAIL, AccountField.PASSWORD, AccountField.CONFIRM_PASSWORD,
        )
        assertEquals(required, problems.filterValues { it == FieldProblem.REQUIRED }.keys)
    }

    @Test fun `blank names count as missing`() {
        val problems = AccountValidation.registration(good.copy(name = "  ", surname = "\t"), countries, today)
        assertEquals(FieldProblem.REQUIRED, problems[AccountField.NAME])
        assertEquals(FieldProblem.REQUIRED, problems[AccountField.SURNAME])
    }

    @Test fun `email format`() {
        assertNull(AccountValidation.email("ana@example.com"))
        assertNull(AccountValidation.email(" ana.silva+tcg@mail.example.co "))
        listOf("ana", "ana@", "@example.com", "ana@example", "ana@exa mple.com", "ana@example.c").forEach {
            assertEquals(FieldProblem.INVALID_EMAIL, AccountValidation.email(it), it)
        }
        assertEquals(FieldProblem.REQUIRED, AccountValidation.email(" "))
    }

    @Test fun `password rules`() {
        assertEquals(FieldProblem.REQUIRED, AccountValidation.newPassword(""))
        assertEquals(FieldProblem.PASSWORD_TOO_SHORT, AccountValidation.newPassword("abc123"))
        assertEquals(FieldProblem.PASSWORD_NEEDS_LETTER_AND_DIGIT, AccountValidation.newPassword("abcdefgh"))
        assertEquals(FieldProblem.PASSWORD_NEEDS_LETTER_AND_DIGIT, AccountValidation.newPassword("12345678"))
        assertNull(AccountValidation.newPassword("abcdefg1"))
    }

    @Test fun `passwords must match`() {
        val problems = AccountValidation.registration(good.copy(confirmPassword = "secret124"), countries, today)
        assertEquals(mapOf(AccountField.CONFIRM_PASSWORD to FieldProblem.PASSWORDS_DIFFER), problems)
        val empty = AccountValidation.registration(good.copy(confirmPassword = ""), countries, today)
        assertEquals(mapOf(AccountField.CONFIRM_PASSWORD to FieldProblem.REQUIRED), empty)
    }

    @Test fun `birthdate must be in the past and plausible`() {
        assertEquals(FieldProblem.BIRTHDATE_IN_FUTURE, AccountValidation.birthdate(today, today))
        assertEquals(FieldProblem.BIRTHDATE_IN_FUTURE, AccountValidation.birthdate(today.plusDays(1), today))
        assertNull(AccountValidation.birthdate(today.minusDays(1), today))
        assertEquals(FieldProblem.BIRTHDATE_TOO_OLD, AccountValidation.birthdate(today.minusYears(121), today))
    }

    @Test fun `country must be a known code, any case`() {
        assertNull(AccountValidation.country("br", countries))
        assertEquals(FieldProblem.UNKNOWN_COUNTRY, AccountValidation.country("XX", countries))
        assertEquals(FieldProblem.REQUIRED, AccountValidation.country(null, countries))
    }

    @Test fun `the new account is trimmed with an upper-case country`() {
        val account = AccountValidation.toNewAccount(good.copy(name = " Ana ", email = " ana@example.com ", country = "br"))
        assertEquals("Ana", account.name)
        assertEquals("ana@example.com", account.email)
        assertEquals("BR", account.country)
    }

    @Test fun `sign-in only needs an email and a password`() {
        assertEquals(emptyMap(), AccountValidation.signIn("ana@example.com", "x"))
        assertEquals(setOf(AccountField.EMAIL, AccountField.PASSWORD), AccountValidation.signIn("ana", "").keys)
    }

    @Test fun `a Google profile without the other fields is incomplete`() {
        val google = UserProfile("u", "Ana", "", null, null, "ana@gmail.com")
        assertFalse(google.isComplete)
        assertEquals(setOf(AccountField.SURNAME, AccountField.BIRTHDATE, AccountField.COUNTRY), AccountValidation.profile(google, countries, today).keys)
        assertTrue(google.copy(surname = "Silva", birthdate = LocalDate.of(1990, 1, 1), country = "BR").isComplete)
    }
}
