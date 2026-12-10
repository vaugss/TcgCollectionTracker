package app.tcgcollectiontracker.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), TcgCollectionTrackerDatabase::class.java)

    @Test
    fun version1PricesMoveToThePricesTable(): Unit {
        helper.createDatabase(name, 1).use { db ->
            db.execSQL("INSERT INTO collections VALUES ('c1', 'Binder', 'MTG', 0)")
            db.execSQL(
                "INSERT INTO owned_cards VALUES ('o1', 'c1', 'p1', 'EN', 'NEAR_MINT', 'NONFOIL', 2, 'scan.webp', NULL, 5, " +
                    "'{}', 'Sol Ring', 149, 'USD', 'scryfall-tcgplayer', 0, 1000, 'https://example.test/sol')"
            )
            db.execSQL(
                "INSERT INTO owned_cards VALUES ('o2', 'c1', 'p2', 'EN', 'NEAR_MINT', 'FOIL', 1, NULL, NULL, 6, " +
                    "'{}', 'Teferi', NULL, NULL, NULL, NULL, NULL, NULL)"
            )
        }

        // Also checks the result against the exported version 2 schema.
        val db = helper.runMigrationsAndValidate(name, 2, true, MIGRATION_1_2)

        db.query("SELECT id, quantity, front_image, card_name FROM owned_cards ORDER BY id").use { c ->
            assertEquals(2, c.count)
            c.moveToFirst()
            assertEquals(listOf("o1", "2", "scan.webp", "Sol Ring"), (0..3).map { c.getString(it) })
        }
        db.query("SELECT owned_card_id, broker_id, amount_minor, currency, condition_specific, fetched_at, url FROM prices").use { c ->
            assertEquals(1, c.count)
            c.moveToFirst()
            assertEquals(
                listOf("o1", "scryfall-tcgplayer", "149", "USD", "0", "1000", "https://example.test/sol"),
                (0..6).map { c.getString(it) },
            )
        }
        // The prices hang off the new owned_cards: deleting the collection still clears everything.
        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("DELETE FROM collections")
        db.query("SELECT COUNT(*) FROM prices").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }

    @Test
    fun version3AddsSyncStateWithoutLosingAnything(): Unit {
        helper.createDatabase(name, 2).use { db ->
            db.execSQL("INSERT INTO collections VALUES ('c1', 'Binder', 'MTG', 1000)")
            db.execSQL("INSERT INTO owned_cards VALUES ('o1', 'c1', 'p1', 'EN', 'NEAR_MINT', 'NONFOIL', 2, 'scan.webp', NULL, 2000, '{}', 'Sol Ring')")
            db.execSQL("INSERT INTO prices VALUES ('o1', 'scryfall-tcgplayer', 149, 'USD', 0, 3000, NULL)")
        }

        val db = helper.runMigrationsAndValidate(name, 3, true, MIGRATION_2_3)

        // Existing rows: changed when they were made, not pushed yet, and on this phone only.
        db.query("SELECT name, updated_at, owner_uid, local_only, dirty FROM collections").use { c ->
            c.moveToFirst()
            assertEquals("Binder", c.getString(0))
            assertEquals(1000L, c.getLong(1))
            assertTrue(c.isNull(2))
            assertEquals(listOf(0, 1), listOf(c.getInt(3), c.getInt(4)))
        }
        db.query("SELECT quantity, front_image, updated_at, dirty FROM owned_cards").use { c ->
            c.moveToFirst()
            assertEquals(listOf("2", "scan.webp", "2000", "1"), (0..3).map { c.getString(it) })
        }
        db.query("SELECT COUNT(*) FROM prices").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM sync_tombstones").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
    }
}
