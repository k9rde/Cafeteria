package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CafeTableEntity::class,
        MenuCategoryEntity::class,
        MenuItemEntity::class,
        OrderItemEntity::class,
        ClosedSaleEntity::class,
        SoldItemLogEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CafeteriaDatabase : RoomDatabase() {
    abstract fun cafeDao(): CafeDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cafe_tables ADD COLUMN reservedForName TEXT NOT NULL DEFAULT ''")
            }
        }

        @Volatile
        private var INSTANCE: CafeteriaDatabase? = null

        fun getInstance(context: Context): CafeteriaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CafeteriaDatabase::class.java,
                    "cafeteria_pos.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
