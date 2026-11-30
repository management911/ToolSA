package com.example.data

import kotlinx.coroutines.flow.Flow

class RomModRepository(private val romModDao: RomModDao) {
    val allMods: Flow<List<RomMod>> = romModDao.getAllMods()

    suspend fun getModById(id: Int): RomMod? = romModDao.getModById(id)

    suspend fun getFilesForMod(modId: Int): List<RomModFile> = romModDao.getFilesForMod(modId)

    suspend fun saveMod(mod: RomMod, files: List<RomModFile>) {
        romModDao.saveModWithFiles(mod, files)
    }

    suspend fun deleteMod(id: Int) {
        romModDao.deleteModById(id)
    }
}
