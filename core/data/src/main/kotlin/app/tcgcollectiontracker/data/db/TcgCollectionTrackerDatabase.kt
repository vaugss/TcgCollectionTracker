package app.tcgcollectiontracker.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [CollectionEntity::class, OwnedCardEntity::class, PriceEntity::class, TombstoneEntity::class], version = 3, exportSchema = true)
abstract class TcgCollectionTrackerDatabase : RoomDatabase() {
    abstract fun collectionDao(): CollectionDao
    abstract fun syncDao(): SyncDao

    companion object {
        const val NAME = "tcgcollectiontracker.db"
        fun build(context: Context): TcgCollectionTrackerDatabase =
            Room.databaseBuilder(context, TcgCollectionTrackerDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
