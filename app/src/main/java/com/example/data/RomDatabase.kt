package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [RomMod::class, RomModFile::class], version = 2, exportSchema = false)
abstract class RomDatabase : RoomDatabase() {
    abstract fun romModDao(): RomModDao

    companion object {
        @Volatile
        private var INSTANCE: RomDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rom_mod_files_modId` ON `rom_mod_files` (`modId`)"
                )
            }
        }

        fun getDatabase(context: Context): RomDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    RomDatabase::class.java,
                    "rom_kitchen_database"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
