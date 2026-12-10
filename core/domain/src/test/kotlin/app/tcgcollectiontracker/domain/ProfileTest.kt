package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.account.UserProfile
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ProfileTest {
    @Test fun `age is computed from birthdate`() {
        val p = UserProfile("u", "Ana", "Silva", LocalDate.of(1990, 12, 10), "BR", "a@example.com")
        assertEquals(35, p.age(LocalDate.of(2026, 12, 9)))
        assertEquals(36, p.age(LocalDate.of(2026, 12, 10)))
    }
}
