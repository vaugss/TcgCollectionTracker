package app.tcgcollectiontracker.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 2 keeps one price per broker (USD and EUR side by side) in a `prices` table instead of
 * one price on each owned card. The price each card had is copied over; the old columns go.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_1_2_SQL.forEach(db::execSQL)
    }
}

/**
 * SQLite can't drop columns before 3.35 (Android 14), so owned_cards is rebuilt: the old table is
 * renamed out of the way first, so dropping it at the end can't cascade into the new prices.
 */
internal val MIGRATION_1_2_SQL = listOf(
    "ALTER TABLE `owned_cards` RENAME TO `owned_cards_v1`",
    "CREATE TABLE IF NOT EXISTS `owned_cards` (`id` TEXT NOT NULL, `collection_id` TEXT NOT NULL, " +
        "`printing_id` TEXT NOT NULL, `language` TEXT NOT NULL, `condition` TEXT NOT NULL, `finish` TEXT NOT NULL, " +
        "`quantity` INTEGER NOT NULL, `front_image` TEXT, `back_image` TEXT, `added_at` INTEGER NOT NULL, " +
        "`card_json` TEXT NOT NULL, `card_name` TEXT NOT NULL, PRIMARY KEY(`id`), " +
        "FOREIGN KEY(`collection_id`) REFERENCES `collections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "INSERT INTO `owned_cards` (`id`, `collection_id`, `printing_id`, `language`, `condition`, `finish`, `quantity`, " +
        "`front_image`, `back_image`, `added_at`, `card_json`, `card_name`) " +
        "SELECT `id`, `collection_id`, `printing_id`, `language`, `condition`, `finish`, `quantity`, " +
        "`front_image`, `back_image`, `added_at`, `card_json`, `card_name` FROM `owned_cards_v1`",
    "CREATE TABLE IF NOT EXISTS `prices` (`owned_card_id` TEXT NOT NULL, `broker_id` TEXT NOT NULL, " +
        "`amount_minor` INTEGER NOT NULL, `currency` TEXT NOT NULL, `condition_specific` INTEGER NOT NULL, " +
        "`fetched_at` INTEGER NOT NULL, `url` TEXT, PRIMARY KEY(`owned_card_id`, `broker_id`), " +
        "FOREIGN KEY(`owned_card_id`) REFERENCES `owned_cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "INSERT INTO `prices` (`owned_card_id`, `broker_id`, `amount_minor`, `currency`, `condition_specific`, `fetched_at`, `url`) " +
        "SELECT `id`, `price_broker`, `price_minor`, `price_currency`, COALESCE(`price_condition_specific`, 0), " +
        "COALESCE(`price_fetched_at`, 0), `price_url` FROM `owned_cards_v1` " +
        "WHERE `price_minor` IS NOT NULL AND `price_currency` IS NOT NULL AND `price_broker` IS NOT NULL",
    "DROP TABLE `owned_cards_v1`",
    "CREATE INDEX IF NOT EXISTS `index_owned_cards_collection_id` ON `owned_cards` (`collection_id`)",
    "CREATE INDEX IF NOT EXISTS `index_owned_cards_collection_id_printing_id_language_condition_finish` " +
        "ON `owned_cards` (`collection_id`, `printing_id`, `language`, `condition`, `finish`)",
)

/**
 * Version 3 adds what sync needs: when each collection and stack last changed and whether that
 * change is pushed yet, which account a collection belongs to, and a table of deletions not
 * pushed yet. Existing rows count as changed when they were made and as not pushed.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        MIGRATION_2_3_SQL.forEach(db::execSQL)
    }
}

internal val MIGRATION_2_3_SQL = listOf(
    "ALTER TABLE `collections` ADD COLUMN `updated_at` INTEGER NOT NULL DEFAULT 0",
    "UPDATE `collections` SET `updated_at` = `created_at`",
    "ALTER TABLE `collections` ADD COLUMN `owner_uid` TEXT",
    "ALTER TABLE `collections` ADD COLUMN `local_only` INTEGER NOT NULL DEFAULT 0",
    "ALTER TABLE `collections` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 1",
    "ALTER TABLE `owned_cards` ADD COLUMN `updated_at` INTEGER NOT NULL DEFAULT 0",
    "UPDATE `owned_cards` SET `updated_at` = `added_at`",
    "ALTER TABLE `owned_cards` ADD COLUMN `dirty` INTEGER NOT NULL DEFAULT 1",
    "CREATE TABLE IF NOT EXISTS `sync_tombstones` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
        "`collection_id` TEXT NOT NULL, `owner_uid` TEXT NOT NULL, `deleted_at` INTEGER NOT NULL, PRIMARY KEY(`id`))",
)
