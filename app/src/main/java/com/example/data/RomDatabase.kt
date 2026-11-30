package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [RomMod::class, RomModFile::class], version = 1, exportSchema = false)
abstract class RomDatabase : RoomDatabase() {
    abstract fun romModDao(): RomModDao

    companion object {
        @Volatile
        private var INSTANCE: RomDatabase? = null

        fun getDatabase(context: Context): RomDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    RomDatabase::class.java,
                    "rom_kitchen_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
