package com.example.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "rom_mods")
data class RomMod(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val description: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRooted: Boolean = false
)

@Entity(
    tableName = "rom_mod_files",
    indices = [Index(value = ["modId"])],
    foreignKeys = [
        ForeignKey(
            entity = RomMod::class,
            parentColumns = ["id"],
            childColumns = ["modId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class RomModFile(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val modId: Int,
    val path: String,
    val isDirectory: Boolean,
    val permissions: Int,
    val owner: String,
    val group: String,
    val textContent: String? = null
)
