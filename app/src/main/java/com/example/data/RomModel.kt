package com.example.data

import java.io.Serializable

data class RomFile(
    val name: String,
    val path: String, // relative to ZIP root, e.g., "system/build.prop"
    val size: Long,
    val isDirectory: Boolean,
    var permissions: Int = if (isDirectory) 755 else 644, // e.g., 644, 755 as integers
    var owner: String = "root",
    var group: String = "root",
    var textContent: String? = null,
    var binaryContent: ByteArray? = null
) : Serializable {

    // Get permissions representation like "rwxr-xr-x"
    fun getPermissionsString(): String {
        return permissionsToSymbolic(permissions)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RomFile) return false
        return path == other.path
    }

    override fun hashCode(): Int {
        return path.hashCode()
    }
}

data class RomInfo(
    val name: String = "روم افتراضي معدل",
    val androidVersion: String = "14.0",
    val apiLevel: Int = 34,
    val securityPatch: String = "2026-06-01",
    val buildType: String = "userdebug",
    val isRooted: Boolean = false,
    val totalFilesCount: Int = 0,
    val sizeBytes: Long = 0L,
    val sourcePath: String? = null // if loaded from a real file
)

// Helper functions for octal conversions
fun permissionsToSymbolic(octal: Int): String {
    val o = octal.toString().padStart(3, '0')
    if (o.length != 3) return "rw-r--r--"
    
    val u = o[0].toString().toIntOrNull() ?: 6
    val g = o[1].toString().toIntOrNull() ?: 4
    val w = o[2].toString().toIntOrNull() ?: 4

    return buildString {
        append(toSym(u))
        append(toSym(g))
        append(toSym(w))
    }
}

private fun toSym(digit: Int): String {
    val r = if (digit and 4 != 0) 'r' else '-'
    val w = if (digit and 2 != 0) 'w' else '-'
    val x = if (digit and 1 != 0) 'x' else '-'
    return "$r$w$x"
}

fun permissionsFromSymbolic(symbolic: String): Int {
    if (symbolic.length != 9) return 644
    val u = fromSym(symbolic.substring(0, 3))
    val g = fromSym(symbolic.substring(3, 6))
    val w = fromSym(symbolic.substring(6, 9))
    return "$u$g$w".toIntOrNull() ?: 644
}

private fun fromSym(sym: String): Int {
    var res = 0
    if (sym[0] == 'r') res += 4
    if (sym[1] == 'w') res += 2
    if (sym[2] == 'x') res += 1
    return res
}
