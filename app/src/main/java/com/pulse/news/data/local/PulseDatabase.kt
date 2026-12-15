package com.pulse.news.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [HotNewsEntity::class, FavoriteNewsEntity::class],
    version = 2,
    exportSchema = false
)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun hotNewsDao(): HotNewsDao
    abstract fun favoriteNewsDao(): FavoriteNewsDao

    companion object {
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE hot_news ADD COLUMN originalTitle TEXT")
                db.execSQL("ALTER TABLE hot_news ADD COLUMN originalSummary TEXT")
                db.execSQL("ALTER TABLE favorite_news ADD COLUMN originalTitle TEXT")
                db.execSQL("ALTER TABLE favorite_news ADD COLUMN originalSummary TEXT")
            }
        }

        fun create(context: Context): PulseDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                PulseDatabase::class.java,
                "pulse_news.db"
            )
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build()
        }
    }
}
