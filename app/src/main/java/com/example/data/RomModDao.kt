package com.example.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface RomModDao {
    @Query("SELECT * FROM rom_mods ORDER BY timestamp DESC")
    fun getAllMods(): Flow<List<RomMod>>

    @Query("SELECT * FROM rom_mods WHERE id = :id")
    suspend fun getModById(id: Int): RomMod?

    @Query("SELECT * FROM rom_mod_files WHERE modId = :modId")
    suspend fun getFilesForMod(modId: Int): List<RomModFile>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMod(mod: RomMod): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertModFiles(files: List<RomModFile>)

    @Transaction
    suspend fun saveModWithFiles(mod: RomMod, files: List<RomModFile>) {
        val modId = insertMod(mod).toInt()
        val filesWithModId = files.map { it.copy(modId = modId) }
        insertModFiles(filesWithModId)
    }

    @Query("DELETE FROM rom_mods WHERE id = :id")
    suspend fun deleteModById(id: Int)
}
