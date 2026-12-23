package com.jaybharti.vocabwall.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [WordEntity::class, ImpressionEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun wordDao(): WordDao
    abstract fun impressionDao(): ImpressionDao

    companion object {
        const val NAME = "vocab-wall.db"

        /**
         * 0.3.0 adds the impression log. A real migration, so the word cache and any pending
         * "known" change not yet pushed survive the update. The SQL matches what Room generates for
         * [ImpressionEntity]; Room validates it after migrating (see DatabaseMigrationTest).
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `impressions` (`id` TEXT NOT NULL, `item_id` INTEGER NOT NULL, " +
                        "`started_at` INTEGER NOT NULL, `visible_ms` INTEGER NOT NULL, `ended` INTEGER NOT NULL, " +
                        "`posted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_impressions_started_at` ON `impressions` (`started_at`)")
            }
        }

        /** Builds the database. Opening is lazy: no disk I/O until the first query. */
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build()
    }
}
