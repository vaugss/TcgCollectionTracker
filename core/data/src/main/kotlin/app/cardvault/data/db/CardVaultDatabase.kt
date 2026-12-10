package app.cardvault.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [CollectionEntity::class, OwnedCardEntity::class, PriceEntity::class], version = 2, exportSchema = true)
abstract class CardVaultDatabase : RoomDatabase() {
    abstract fun collectionDao(): CollectionDao

    companion object {
        const val NAME = "cardvault.db"
        fun build(context: Context): CardVaultDatabase =
            Room.databaseBuilder(context, CardVaultDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
