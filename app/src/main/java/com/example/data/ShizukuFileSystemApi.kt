package com.example.data

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.File

enum class FsExecutionBackend(val labelAr: String, val labelEn: String) {
    SHIZUKU("صلاحيات Shizuku", "Shizuku API"),
    ROOT_SU("صلاحيات Root (su)", "Root (su)"),
    STANDARD_IO("الوضع القياسي (بدون صلاحيات مرتفعة)", "Standard I/O")
}

data class ShizukuFsCommandResult(
    val success: Boolean,
    val backend: FsExecutionBackend,
    val output: String = "",
    val error: String = "",
    val exitCode: Int = -1
)

data class ShizukuDirectoryListing(
    val path: String,
    val entries: List<RomFile>,
    val backend: FsExecutionBackend,
    val errorMessage: String? = null
)

data class ShizukuTextReadResult(
    val success: Boolean,
    val content: String,
    val backend: FsExecutionBackend,
    val errorMessage: String? = null
)

/**
 * Programmatic File System & Chmod API backed by the integrated Shizuku permission,
 * with graceful fallback to Root (su) or standard Android I/O when Shizuku is inactive.
 */
interface ShizukuFileSystemApi {
    fun currentBackend(): FsExecutionBackend
    fun isShizukuAuthorized(): Boolean
    fun listDirectory(path: String): ShizukuDirectoryListing
    fun readTextFile(path: String, maxBytes: Int = 512 * 1024): ShizukuTextReadResult
    fun writeTextFile(path: String, content: String): ShizukuFsCommandResult
    fun chmod(path: String, octalPermissions: Int, recursive: Boolean = false): ShizukuFsCommandResult
    fun chmodWithProgress(
        path: String,
        octalPermissions: Int,
        recursive: Boolean = false,
        onProgress: (completed: Int, total: Int, currentPath: String) -> Unit = { _, _, _ -> }
    ): ShizukuFsCommandResult
    fun chown(path: String, owner: String, group: String, recursive: Boolean = false): ShizukuFsCommandResult
    fun createEntry(path: String, isDirectory: Boolean): ShizukuFsCommandResult
    fun deleteEntry(path: String): ShizukuFsCommandResult
    fun readFileBytes(path: String, maxBytes: Int = 8 * 1024 * 1024): ByteArray?
    fun writeFileBytes(
        path: String,
        bytes: ByteArray,
        cleanTargetBeforeWrite: Boolean = true
    ): ShizukuFsCommandResult = writeTextFile(path, String(bytes, Charsets.UTF_8))
    fun isSuBinaryPresent(): Boolean = false
    fun runShellCommand(command: String): ShizukuFsCommandResult
    fun runShellCommand(
        command: String,
        executionPath: String,
        sourceModule: String = "System FS"
    ): ShizukuFsCommandResult = runShellCommand(command)
}

class DefaultShizukuFileSystemApi(private val context: Context) : ShizukuFileSystemApi {

    private val ownerGroupRegex = Regex("^[a-zA-Z0-9_.-]+$")

    init {
        runCatching { CommandAuditLogger.init(context) }
    }

    override fun isShizukuAuthorized(): Boolean {
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    override fun currentBackend(): FsExecutionBackend {
        if (isShizukuAuthorized()) return FsExecutionBackend.SHIZUKU
        if (isSuBinaryPresent()) return FsExecutionBackend.ROOT_SU
        return FsExecutionBackend.STANDARD_IO
    }

    override fun listDirectory(path: String): ShizukuDirectoryListing {
        val normalized = normalizePath(path)
        val merged = linkedMapOf<String, RomFile>()
        val richPaths = hashSetOf<String>()
        var activeBackend = currentBackend()
        var lastError: String? = null
        var shellHadFullSuccess = false

        fun mergeCandidate(entry: RomFile, isRich: Boolean) {
            val existing = merged[entry.path]
            if (existing == null) {
                merged[entry.path] = entry
                if (isRich) richPaths.add(entry.path)
            } else {
                val shouldUpgrade = (isRich && !richPaths.contains(entry.path)) ||
                    (!existing.isDirectory && entry.isDirectory)
                if (shouldUpgrade) {
                    val resolvedOwner = if (entry.owner == "?" || entry.owner.isBlank()) existing.owner else entry.owner
                    val resolvedGroup = if (entry.group == "?" || entry.group.isBlank()) existing.group else entry.group
                    merged[entry.path] = entry.copy(
                        isDirectory = existing.isDirectory || entry.isDirectory,
                        owner = resolvedOwner,
                        group = resolvedGroup
                    )
                    if (isRich) richPaths.add(entry.path)
                }
            }
        }

        // 1. If Shizuku is granted, browse through Shizuku shell first (accept partial stdout even if exit != 0)
        if (isShizukuAuthorized()) {
            val shizukuListing = queryDirectoryViaShell(::execViaShizuku, normalized)
            if (shizukuListing.entries.isNotEmpty()) {
                activeBackend = FsExecutionBackend.SHIZUKU
                shizukuListing.entries.forEach { (entry, isRich) -> mergeCandidate(entry, isRich) }
                shellHadFullSuccess = shizukuListing.cleanExit && !shizukuListing.hasUnknownEntries
            } else if (!shizukuListing.error.isNullOrBlank()) {
                lastError = shizukuListing.error
            }
        }

        // 2. If su is available and Shizuku didn't already give a complete listing, run via su BEFORE unprivileged I/O
        if (isSuBinaryPresent() && (!shellHadFullSuccess || merged.isEmpty())) {
            val suListing = queryDirectoryViaShell(::execViaSu, normalized)
            if (suListing.entries.isNotEmpty()) {
                if (!isShizukuAuthorized() || merged.isEmpty()) {
                    activeBackend = FsExecutionBackend.ROOT_SU
                }
                suListing.entries.forEach { (entry, isRich) -> mergeCandidate(entry, isRich) }
                shellHadFullSuccess = suListing.cleanExit && !suListing.hasUnknownEntries
            } else if (!suListing.error.isNullOrBlank() && lastError.isNullOrBlank()) {
                lastError = suListing.error
            }
        }

        // 3. Merge direct Java File listing (listFiles + list) so readable entries are never missed
        try {
            val dir = File(normalized)
            val children = dir.listFiles()
            if (children != null) {
                children.forEach { f ->
                    val name = f.name
                    if (name.isNotBlank() && name != "." && name != "..") {
                        val isDir = safeIsDirectory(f) || (normalized == "/" && KNOWN_ROOT_DIR_NAMES.contains(name))
                        mergeCandidate(
                            RomFile(
                                name = name,
                                path = if (normalized == "/") "/$name" else "$normalized/$name",
                                size = if (isDir) 0L else runCatching { f.length() }.getOrDefault(0L),
                                isDirectory = isDir,
                                permissions = if (isDir) 755 else 644,
                                owner = "root",
                                group = "root"
                            ),
                            isRich = false
                        )
                    }
                }
            }
            val rawNames = dir.list()
            if (rawNames != null) {
                rawNames.forEach { name ->
                    if (name.isNotBlank() && name != "." && name != "..") {
                        val childPath = if (normalized == "/") "/$name" else "$normalized/$name"
                        if (!merged.containsKey(childPath)) {
                            val f = File(childPath)
                            val isDir = safeIsDirectory(f) || (normalized == "/" && KNOWN_ROOT_DIR_NAMES.contains(name))
                            mergeCandidate(
                                RomFile(
                                    name = name,
                                    path = childPath,
                                    size = if (isDir) 0L else runCatching { f.length() }.getOrDefault(0L),
                                    isDirectory = isDir,
                                    permissions = if (isDir) 755 else 644,
                                    owner = "root",
                                    group = "root"
                                ),
                                isRich = false
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        // 4. Fallback / supplement via unprivileged shell (handles SELinux lstat '?' entries like proc on root '/')
        if (!shellHadFullSuccess && (!isShizukuAuthorized() || merged.isEmpty() || normalized == "/")) {
            val unprivListing = queryDirectoryViaShell(::execUnprivileged, normalized)
            if (unprivListing.entries.isNotEmpty()) {
                unprivListing.entries.forEach { (entry, isRich) -> mergeCandidate(entry, isRich) }
            } else if (!unprivListing.error.isNullOrBlank() && lastError.isNullOrBlank()) {
                lastError = unprivListing.error
            }
        }

        // 5. On '/', verify mounted real Android root nodes that SELinux hides from opendir("/")
        if (normalized == "/") {
            for (candidate in ROOT_ENTRY_CANDIDATES) {
                if (!merged.containsKey(candidate.path) && probePathExists(candidate.path, candidate.probes)) {
                    val isDir = candidate.isDirectory || safeIsDirectory(File(candidate.path))
                    mergeCandidate(
                        RomFile(
                            name = candidate.path.removePrefix("/"),
                            path = candidate.path,
                            size = 0L,
                            isDirectory = isDir,
                            permissions = if (isDir) 755 else 644,
                            owner = "root",
                            group = "root"
                        ),
                        isRich = false
                    )
                }
            }
        }

        val sorted = merged.values.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        return ShizukuDirectoryListing(
            path = normalized,
            entries = sorted,
            backend = activeBackend,
            errorMessage = if (sorted.isEmpty()) {
                lastError?.ifBlank { null } ?: "لا توجد صلاحية كافية لقراءة هذا المسار؛ فعّل Shizuku أو Root."
            } else {
                null
            }
        )
    }

    private data class ShellListingOutcome(
        val entries: List<Pair<RomFile, Boolean>>,
        val cleanExit: Boolean,
        val hasUnknownEntries: Boolean,
        val error: String?
    )

    private fun queryDirectoryViaShell(
        executor: (String, String, String) -> ShizukuFsCommandResult,
        normalized: String
    ): ShellListingOutcome {
        val escaped = posixQuote(normalized)
        val dirWithSlash = if (normalized == "/") "/" else "${normalized.trimEnd('/')}/"
        val escapedSlash = posixQuote(dirWithSlash)
        val cmd = "(ls -la $escapedSlash 2>/dev/null || ls -la $escaped 2>/dev/null); echo '$LS_RAW_NAMES_MARKER'; (ls -1a $escapedSlash 2>/dev/null || ls -1a $escaped 2>/dev/null)"
        val res = executor(cmd, normalized, "المستكشف (Explorer FS)")
        val output = res.output
        if (output.isBlank()) {
            return ShellListingOutcome(
                entries = emptyList(),
                cleanExit = false,
                hasUnknownEntries = false,
                error = res.error.ifBlank { null }
            )
        }

        val markerIdx = output.indexOf(LS_RAW_NAMES_MARKER)
        val lsLongPart = if (markerIdx >= 0) output.substring(0, markerIdx) else output
        val lsNamesPart = if (markerIdx >= 0) output.substring(markerIdx + LS_RAW_NAMES_MARKER.length) else ""

        val byPath = linkedMapOf<String, Pair<RomFile, Boolean>>()
        val parsedDetailed = parseLsDetailedEntries(lsLongPart, normalized)
        var hasUnknown = false
        for (item in parsedDetailed) {
            if (item.hasUnknownStat) hasUnknown = true
            byPath[item.file.path] = item.file to !item.hasUnknownStat
        }

        if (lsNamesPart.isNotBlank()) {
            val plainNames = parsePlainLsNames(lsNamesPart, normalized)
            for (plain in plainNames) {
                if (!byPath.containsKey(plain.path)) {
                    byPath[plain.path] = plain to false
                    hasUnknown = true
                }
            }
        }

        return ShellListingOutcome(
            entries = byPath.values.toList(),
            cleanExit = res.success,
            hasUnknownEntries = hasUnknown,
            error = if (byPath.isEmpty()) res.error.ifBlank { null } else null
        )
    }

    override fun readTextFile(path: String, maxBytes: Int): ShizukuTextReadResult {
        val normalized = normalizePath(path)
        val file = File(normalized)
        if (file.exists() && file.isFile && file.canRead()) {
            return try {
                val text = file.inputStream().use { inp ->
                    val buf = ByteArray(maxBytes)
                    val n = inp.read(buf)
                    if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
                }
                ShizukuTextReadResult(true, text, currentBackend())
            } catch (e: Exception) {
                ShizukuTextReadResult(false, "", currentBackend(), e.localizedMessage)
            }
        }

        val qPath = posixQuote(normalized)
        val cmd = "head -c $maxBytes $qPath 2>/dev/null || cat $qPath 2>/dev/null"
        val res = runShellCommand(cmd, normalized, "قراءة نص (FS)")
        return if (res.success || res.output.isNotEmpty()) {
            val content = if (res.output.length > maxBytes) res.output.substring(0, maxBytes) else res.output
            ShizukuTextReadResult(true, content, res.backend)
        } else {
            ShizukuTextReadResult(false, "", res.backend, res.error.ifBlank { "Read permission denied" })
        }
    }

    override fun writeTextFile(path: String, content: String): ShizukuFsCommandResult {
        return writeFileBytes(
            path = path,
            bytes = content.toByteArray(Charsets.UTF_8),
            cleanTargetBeforeWrite = true
        )
    }

    override fun writeFileBytes(
        path: String,
        bytes: ByteArray,
        cleanTargetBeforeWrite: Boolean
    ): ShizukuFsCommandResult {
        val normalized = normalizePath(path)
        val destFile = File(normalized)
        val parentDir = destFile.parentFile

        val canWriteDirect = try {
            if (destFile.exists()) {
                destFile.canWrite()
            } else {
                parentDir != null && ((parentDir.exists() && parentDir.canWrite()) || parentDir.mkdirs())
            }
        } catch (_: Exception) {
            false
        }

        if (canWriteDirect) {
            return try {
                parentDir?.mkdirs()
                if (cleanTargetBeforeWrite && destFile.exists()) {
                    destFile.delete()
                }
                destFile.writeBytes(bytes)
                ShizukuFsCommandResult(true, FsExecutionBackend.STANDARD_IO, "Saved directly (${bytes.size} bytes)")
            } catch (e: Exception) {
                ShizukuFsCommandResult(false, FsExecutionBackend.STANDARD_IO, error = e.localizedMessage ?: "Direct write failed")
            }
        }

        val qParent = posixQuote(parentDir?.absolutePath ?: "/")
        val qDest = posixQuote(normalized)
        val mountPrefix = buildRemountPrefix(normalized)
        val cleanPrefix = if (cleanTargetBeforeWrite) "rm -f $qDest 2>/dev/null; " else ""
        val writeCmd = "$mountPrefix mkdir -p $qParent && $cleanPrefix cat > $qDest && chmod 644 $qDest 2>/dev/null; (restorecon $qDest 2>/dev/null || true)"

        if (isShizukuAuthorized()) {
            val shizukuRes = execWriteBytesViaProcess(
                procBuilder = { invokeShizukuNewProcess(writeCmd) },
                bytes = bytes,
                backend = FsExecutionBackend.SHIZUKU,
                privilege = ExecutionPrivilege.SHIZUKU,
                executorBinary = "shizuku:stdin->cat",
                commandLabel = "cat > $qDest (${bytes.size} B)",
                executionPath = normalized,
                sourceModule = "كتابة/استبدال ملف (Shizuku)"
            )
            if (shizukuRes.success || !isSuBinaryPresent()) {
                return shizukuRes
            }
        }

        if (isSuBinaryPresent()) {
            return execWriteBytesViaProcess(
                procBuilder = { Runtime.getRuntime().exec(arrayOf("su", "-c", writeCmd)) },
                bytes = bytes,
                backend = FsExecutionBackend.ROOT_SU,
                privilege = ExecutionPrivilege.ROOT_SU,
                executorBinary = "su -c:stdin->cat",
                commandLabel = "su -c cat > $qDest (${bytes.size} B)",
                executionPath = normalized,
                sourceModule = "كتابة/استبدال ملف (Root su)"
            )
        }

        return ShizukuFsCommandResult(
            success = false,
            backend = FsExecutionBackend.STANDARD_IO,
            error = "لا توجد صلاحية Shizuku أو Root للكتابة في $normalized"
        )
    }

    override fun chmod(path: String, octalPermissions: Int, recursive: Boolean): ShizukuFsCommandResult {
        val normalized = normalizePath(path)
        val octalString = formatValidOctalMode(octalPermissions)
            ?: return ShizukuFsCommandResult(
                success = false,
                backend = currentBackend(),
                error = "صلاحيات chmod غير صالحة: $octalPermissions (استخدم قيماً ثمانية مثل 644 أو 755 أو 4755)"
            )

        // Fast path: POSIX Os.chmod when current UID owns the file/folder and non-recursive
        if (!recursive) {
            val directApplied = runCatching {
                val target = File(normalized)
                if (target.exists()) {
                    android.system.Os.chmod(normalized, Integer.parseInt(octalString, 8))
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
            if (directApplied) {
                CommandAuditLogger.record(
                    command = "chmod $octalString $normalized",
                    executionPath = normalized,
                    privilege = if (isShizukuAuthorized()) ExecutionPrivilege.SHIZUKU else ExecutionPrivilege.STANDARD_USER,
                    executorBinary = "Os.chmod",
                    sourceModule = "تعديل الصلاحيات (chmod)",
                    exitCode = 0,
                    success = true,
                    durationMs = 1L,
                    stdout = "Applied chmod $octalString directly"
                )
                return ShizukuFsCommandResult(true, currentBackend(), "Applied chmod $octalString", exitCode = 0)
            }
        }

        val flag = if (recursive) "-R " else ""
        val qPath = posixQuote(normalized)
        val mountPrefix = buildRemountPrefix(normalized)
        val cmd = "$mountPrefix (chmod $flag$octalString $qPath 2>/dev/null || toybox chmod $flag$octalString $qPath 2>/dev/null || busybox chmod $flag$octalString $qPath)"
        val res = runShellCommand(cmd, normalized, "تعديل الصلاحيات (chmod)")
        if (res.success) return res

        // If Shizuku (UID 2000) couldn't chmod a root-owned path and su exists inside shell, escalate via su
        if (isShizukuAuthorized()) {
            val suInsideShizuku = execViaShizuku(
                command = "if command -v su >/dev/null 2>&1; then su -c ${posixQuote("$mountPrefix chmod $flag$octalString $qPath")}; else exit 127; fi",
                executionPath = normalized,
                sourceModule = "تعديل الصلاحيات (chmod -> su)"
            )
            if (suInsideShizuku.success) return suInsideShizuku
        }
        return res
    }

    override fun chmodWithProgress(
        path: String,
        octalPermissions: Int,
        recursive: Boolean,
        onProgress: (completed: Int, total: Int, currentPath: String) -> Unit
    ): ShizukuFsCommandResult {
        val normalized = normalizePath(path)
        val octalString = formatValidOctalMode(octalPermissions)
            ?: return ShizukuFsCommandResult(
                success = false,
                backend = currentBackend(),
                error = "صلاحيات chmod غير صالحة: $octalPermissions (استخدم قيماً ثمانية مثل 644 أو 755 أو 4755)"
            )

        if (!recursive) {
            onProgress(0, 1, normalized)
            val res = chmod(normalized, octalPermissions, false)
            onProgress(1, 1, normalized)
            return res
        }

        val mountPrefix = buildRemountPrefix(normalized)
        val qRoot = posixQuote(normalized)
        val discovered = linkedSetOf<String>()
        discovered.add(normalized)
        val findRes = runShellCommand(
            "find $qRoot -maxdepth 6 -not -type l 2>/dev/null | head -n 400",
            normalized,
            "تعديل الصلاحيات (chmod -R)"
        )
        // Accept non-blank stdout even if `find` exited non-zero on a single protected subdir or SIGPIPE from `head`
        if (findRes.output.isNotBlank()) {
            findRes.output.lines().map { it.trim() }.filter { it.startsWith("/") }.forEach { discovered.add(it) }
        } else {
            val rootFile = File(normalized)
            if (rootFile.exists()) {
                rootFile.walkTopDown().maxDepth(6).take(400).forEach { f ->
                    discovered.add(f.absolutePath)
                }
            }
        }

        val targetList = discovered.toList()
        if (targetList.size <= 1) {
            onProgress(0, 1, normalized)
            val res = chmod(normalized, octalPermissions, true)
            onProgress(1, 1, normalized)
            return res
        }

        val total = targetList.size
        var done = 0
        var succeededItems = 0
        var failedItems = 0
        var lastBackend = currentBackend()
        var lastError = ""
        val chunkSize = 15
        for (chunk in targetList.chunked(chunkSize)) {
            val quotedTargets = chunk.joinToString(" ") { posixQuote(it) }
            val chunkRes = runShellCommand(
                "$mountPrefix chmod $octalString $quotedTargets",
                chunk.firstOrNull() ?: normalized,
                "تعديل الصلاحيات (chmod -R)"
            )
            lastBackend = chunkRes.backend
            if (chunkRes.success) {
                succeededItems += chunk.size
            } else {
                // Retry item-by-item so 1 immutable symlink/SELinux file doesn't fail the entire folder
                for (itemPath in chunk) {
                    val singleRes = chmod(itemPath, octalPermissions, recursive = false)
                    lastBackend = singleRes.backend
                    if (singleRes.success) {
                        succeededItems++
                    } else {
                        failedItems++
                        if (singleRes.error.isNotBlank()) lastError = singleRes.error
                    }
                }
            }
            done += chunk.size
            onProgress(done.coerceAtMost(total), total, chunk.last())
        }

        return if (succeededItems > 0) {
            val summary = if (failedItems > 0) {
                "تم تطبيق chmod $octalString على $succeededItems عنصر (تخطي $failedItems عنصر محمي)"
            } else {
                "تم تطبيق chmod $octalString على $succeededItems عنصر بنجاح"
            }
            ShizukuFsCommandResult(true, lastBackend, output = summary, exitCode = 0)
        } else {
            ShizukuFsCommandResult(
                false,
                lastBackend,
                error = lastError.ifBlank { "تعذر تغيير صلاحيات المجلد (تأكد من تفعيل Shizuku أو قابلية الكتابة في القسم)." },
                exitCode = 1
            )
        }
    }

    override fun chown(path: String, owner: String, group: String, recursive: Boolean): ShizukuFsCommandResult {
        val normalized = normalizePath(path)
        val cleanOwner = owner.trim()
        val cleanGroup = group.trim()
        if (cleanOwner == "?" || cleanGroup == "?" ||
            !ownerGroupRegex.matches(cleanOwner) || !ownerGroupRegex.matches(cleanGroup)
        ) {
            return ShizukuFsCommandResult(
                success = false,
                backend = currentBackend(),
                error = "اسم المالك أو المجموعة غير صالح ($cleanOwner:$cleanGroup)."
            )
        }
        val flag = if (recursive) "-R " else ""
        val qPath = posixQuote(normalized)
        val mountPrefix = buildRemountPrefix(normalized)
        val res = runShellCommand("$mountPrefix chown $flag$cleanOwner:$cleanGroup $qPath", normalized, "تغيير الملكية (chown)")
        if (res.success) return res

        if (isShizukuAuthorized()) {
            val suInsideShizuku = execViaShizuku(
                command = "if command -v su >/dev/null 2>&1; then su -c ${posixQuote("$mountPrefix chown $flag$cleanOwner:$cleanGroup $qPath")}; else exit 127; fi",
                executionPath = normalized,
                sourceModule = "تغيير الملكية (chown -> su)"
            )
            if (suInsideShizuku.success) return suInsideShizuku
        }
        return res
    }

    override fun createEntry(path: String, isDirectory: Boolean): ShizukuFsCommandResult {
        val normalized = normalizePath(path)
        val target = File(normalized)
        val parent = target.parentFile
        val canDirect = runCatching {
            parent != null && ((parent.exists() && parent.canWrite()) || (!parent.exists() && parent.mkdirs()))
        }.getOrDefault(false)
        if (canDirect) {
            val ok = runCatching {
                if (isDirectory) target.exists() || target.mkdirs() else target.createNewFile() || target.exists()
            }.getOrDefault(false)
            if (ok) {
                return ShizukuFsCommandResult(true, FsExecutionBackend.STANDARD_IO, "Created directly", exitCode = 0)
            }
        }

        val qPath = posixQuote(normalized)
        val qParent = posixQuote(parent?.absolutePath ?: "/")
        val mountPrefix = buildRemountPrefix(normalized)
        val action = if (isDirectory) {
            "mkdir -p $qPath && chmod 755 $qPath"
        } else {
            "mkdir -p $qParent && touch $qPath && chmod 644 $qPath"
        }
        return runShellCommand("$mountPrefix $action", normalized, "إنشاء عنصر (FS)")
    }

    override fun deleteEntry(path: String): ShizukuFsCommandResult {
        val normalized = normalizePath(path)
        if (normalized == "/") {
            return ShizukuFsCommandResult(false, currentBackend(), error = "حذف المجلد الجذري / محظور.")
        }
        val target = File(normalized)
        if (target.exists() && target.parentFile?.canWrite() == true) {
            val deleted = runCatching {
                if (target.isDirectory) target.deleteRecursively() else target.delete()
            }.getOrDefault(false)
            if (deleted) {
                return ShizukuFsCommandResult(true, FsExecutionBackend.STANDARD_IO, "Deleted directly", exitCode = 0)
            }
        }

        val qPath = posixQuote(normalized)
        val mountPrefix = buildRemountPrefix(normalized)
        return runShellCommand("$mountPrefix rm -rf $qPath", normalized, "حذف عنصر (FS)")
    }

    override fun readFileBytes(path: String, maxBytes: Int): ByteArray? {
        val normalized = normalizePath(path)
        val direct = File(normalized)
        if (direct.exists() && direct.isFile && direct.canRead()) {
            return try {
                direct.inputStream().use { inp ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (total < maxBytes) {
                        val n = inp.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                    out.toByteArray()
                }
            } catch (_: Exception) {
                null
            }
        }
        if (isShizukuAuthorized()) {
            val bytes = execReadBytesViaProcess(
                procBuilder = { invokeShizukuNewProcess("cat ${posixQuote(normalized)}") },
                maxBytes = maxBytes,
                privilege = ExecutionPrivilege.SHIZUKU,
                executorBinary = "shizuku:cat",
                commandLabel = "cat ${posixQuote(normalized)}",
                executionPath = normalized
            )
            if (bytes != null) return bytes
        }
        if (isSuBinaryPresent()) {
            val bytes = execReadBytesViaProcess(
                procBuilder = { Runtime.getRuntime().exec(arrayOf("su", "-c", "cat ${posixQuote(normalized)}")) },
                maxBytes = maxBytes,
                privilege = ExecutionPrivilege.ROOT_SU,
                executorBinary = "su -c cat",
                commandLabel = "su -c cat ${posixQuote(normalized)}",
                executionPath = normalized
            )
            if (bytes != null) return bytes
        }
        return null
    }

    private fun invokeShizukuNewProcess(command: String): Process {
        val newProcMethod = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        newProcMethod.isAccessible = true
        return newProcMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
    }

    private fun execReadBytesViaProcess(
        procBuilder: () -> Process,
        maxBytes: Int,
        privilege: ExecutionPrivilege,
        executorBinary: String,
        commandLabel: String,
        executionPath: String
    ): ByteArray? {
        val startMs = System.currentTimeMillis()
        var proc: Process? = null
        return try {
            proc = procBuilder()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var total = 0
            proc.inputStream.use { inp ->
                while (total < maxBytes) {
                    val toRead = minOf(buf.size, maxBytes - total)
                    val n = inp.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
            }
            val errText = runCatching { proc.errorStream.bufferedReader().readText() }.getOrDefault("")
            val exitCode = if (total >= maxBytes) {
                runCatching { proc.destroy() }
                0
            } else {
                runCatching { proc.waitFor() }.getOrDefault(-1)
            }
            val ok = exitCode == 0 || out.size() > 0
            CommandAuditLogger.record(
                command = commandLabel,
                executionPath = executionPath,
                privilege = privilege,
                executorBinary = executorBinary,
                sourceModule = "قراءة وسحب باينري (FS)",
                exitCode = exitCode,
                success = ok,
                durationMs = System.currentTimeMillis() - startMs,
                stdout = if (ok) "Streamed ${out.size()} bytes" else "",
                stderr = errText,
                timestampMillis = startMs
            )
            if (ok) out.toByteArray() else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { proc?.destroy() }
        }
    }

    private fun execWriteBytesViaProcess(
        procBuilder: () -> Process,
        bytes: ByteArray,
        backend: FsExecutionBackend,
        privilege: ExecutionPrivilege,
        executorBinary: String,
        commandLabel: String,
        executionPath: String,
        sourceModule: String
    ): ShizukuFsCommandResult {
        val startMs = System.currentTimeMillis()
        var proc: Process? = null
        val result = try {
            proc = procBuilder()
            proc.outputStream.use { out ->
                out.write(bytes)
                out.flush()
            }
            val outText = runCatching { proc.inputStream.bufferedReader().readText() }.getOrDefault("")
            val errText = runCatching { proc.errorStream.bufferedReader().readText() }.getOrDefault("")
            val exitCode = proc.waitFor()
            ShizukuFsCommandResult(
                success = exitCode == 0,
                backend = backend,
                output = outText,
                error = errText,
                exitCode = exitCode
            )
        } catch (t: Throwable) {
            ShizukuFsCommandResult(
                success = false,
                backend = backend,
                error = t.localizedMessage ?: "Write stream error",
                exitCode = -1
            )
        } finally {
            runCatching { proc?.destroy() }
        }
        CommandAuditLogger.record(
            command = commandLabel,
            executionPath = executionPath,
            privilege = privilege,
            executorBinary = executorBinary,
            sourceModule = sourceModule,
            exitCode = result.exitCode,
            success = result.success,
            durationMs = System.currentTimeMillis() - startMs,
            stdout = result.output,
            stderr = result.error,
            timestampMillis = startMs
        )
        return result
    }

    override fun runShellCommand(command: String): ShizukuFsCommandResult {
        val inferredPath = CommandAuditLogger.extractTargetPaths(command, "/").firstOrNull() ?: "/"
        return runShellCommand(command, inferredPath, "System Shell")
    }

    override fun runShellCommand(
        command: String,
        executionPath: String,
        sourceModule: String
    ): ShizukuFsCommandResult {
        val normalizedPath = normalizePath(executionPath)
        if (isShizukuAuthorized()) {
            val shizukuRes = execViaShizuku(command, normalizedPath, sourceModule)
            if (shizukuRes.success) return shizukuRes
            // If Shizuku lacked permission for a root-only path and su is present, try su next
            if (!isSuBinaryPresent()) return shizukuRes
        }
        if (isSuBinaryPresent()) {
            return execViaSu(command, normalizedPath, sourceModule)
        }
        return execUnprivileged(command, normalizedPath, sourceModule)
    }

    private fun execViaShizuku(
        command: String,
        executionPath: String = "/",
        sourceModule: String = "System FS"
    ): ShizukuFsCommandResult {
        val startMs = System.currentTimeMillis()
        val result = try {
            val newProcMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            newProcMethod.isAccessible = true
            val proc = newProcMethod.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val exit = proc.waitFor()
            ShizukuFsCommandResult(
                success = exit == 0,
                backend = FsExecutionBackend.SHIZUKU,
                output = out,
                error = err,
                exitCode = exit
            )
        } catch (t: Throwable) {
            ShizukuFsCommandResult(
                success = false,
                backend = FsExecutionBackend.SHIZUKU,
                error = t.localizedMessage ?: "Shizuku shell execution unavailable",
                exitCode = -1
            )
        }
        val duration = System.currentTimeMillis() - startMs
        CommandAuditLogger.record(
            command = command,
            executionPath = executionPath,
            privilege = ExecutionPrivilege.SHIZUKU,
            executorBinary = "shizuku:newProcess(sh -c)",
            sourceModule = sourceModule,
            exitCode = result.exitCode,
            success = result.success,
            durationMs = duration,
            stdout = result.output,
            stderr = result.error,
            timestampMillis = startMs
        )
        return result
    }

    private fun execViaSu(
        command: String,
        executionPath: String = "/",
        sourceModule: String = "System FS"
    ): ShizukuFsCommandResult {
        val startMs = System.currentTimeMillis()
        val result = try {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val exit = proc.waitFor()
            ShizukuFsCommandResult(
                success = exit == 0,
                backend = FsExecutionBackend.ROOT_SU,
                output = out,
                error = err,
                exitCode = exit
            )
        } catch (e: Exception) {
            ShizukuFsCommandResult(
                success = false,
                backend = FsExecutionBackend.ROOT_SU,
                error = e.localizedMessage ?: "su execution failed"
            )
        }
        val duration = System.currentTimeMillis() - startMs
        CommandAuditLogger.record(
            command = command,
            executionPath = executionPath,
            privilege = ExecutionPrivilege.ROOT_SU,
            executorBinary = "su -c",
            sourceModule = sourceModule,
            exitCode = result.exitCode,
            success = result.success,
            durationMs = duration,
            stdout = result.output,
            stderr = result.error,
            timestampMillis = startMs
        )
        return result
    }

    private fun execUnprivileged(
        command: String,
        executionPath: String = "/",
        sourceModule: String = "System FS"
    ): ShizukuFsCommandResult {
        val startMs = System.currentTimeMillis()
        val result = try {
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val out = proc.inputStream.bufferedReader().readText()
            val err = proc.errorStream.bufferedReader().readText()
            val exit = proc.waitFor()
            ShizukuFsCommandResult(
                success = exit == 0,
                backend = FsExecutionBackend.STANDARD_IO,
                output = out,
                error = err,
                exitCode = exit
            )
        } catch (e: Exception) {
            ShizukuFsCommandResult(
                success = false,
                backend = FsExecutionBackend.STANDARD_IO,
                error = e.localizedMessage ?: "Shell error"
            )
        }
        val duration = System.currentTimeMillis() - startMs
        CommandAuditLogger.record(
            command = command,
            executionPath = executionPath,
            privilege = ExecutionPrivilege.STANDARD_USER,
            executorBinary = "sh -c",
            sourceModule = sourceModule,
            exitCode = result.exitCode,
            success = result.success,
            durationMs = duration,
            stdout = result.output,
            stderr = result.error,
            timestampMillis = startMs
        )
        return result
    }

    private fun buildRemountPrefix(path: String): String {
        return when {
            path.startsWith("/system_ext") -> "mount -o remount,rw /system_ext 2>/dev/null; mount -o remount,rw / 2>/dev/null; "
            path.startsWith("/system") || path.startsWith("/etc") || path.startsWith("/bin") || path.startsWith("/lib") ->
                "mount -o remount,rw /system 2>/dev/null; mount -o remount,rw / 2>/dev/null; "
            path.startsWith("/vendor") -> "mount -o remount,rw /vendor 2>/dev/null; mount -o remount,rw / 2>/dev/null; "
            path.startsWith("/product") -> "mount -o remount,rw /product 2>/dev/null; mount -o remount,rw / 2>/dev/null; "
            path.startsWith("/odm") -> "mount -o remount,rw /odm 2>/dev/null; mount -o remount,rw / 2>/dev/null; "
            path.startsWith("/apex") -> "mount -o remount,rw /apex 2>/dev/null; "
            else -> ""
        }
    }

    override fun isSuBinaryPresent(): Boolean {
        return listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/apex/com.android.runtime/bin/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su",
            "/debug_ramdisk/su",
            "/system_ext/bin/su"
        ).any { File(it).exists() }
    }

    companion object {
        private const val LS_RAW_NAMES_MARKER = "__MT_LS_RAW_NAMES__"

        private val KNOWN_ROOT_DIR_NAMES = setOf(
            "proc", "sys", "dev", "system", "vendor", "product", "system_ext",
            "odm", "oem", "data", "data_mirror", "mnt", "storage", "apex",
            "linkerconfig", "config", "acct", "debug_ramdisk", "metadata",
            "cache", "sdcard", "bin", "etc", "sbin", "d", "lib", "lib64",
            "bootstrap-apex", "postinstall", "second_stage_resources"
        )

        private data class RootEntryProbe(
            val path: String,
            val isDirectory: Boolean,
            val probes: List<String> = emptyList()
        )

        private val ROOT_ENTRY_CANDIDATES = listOf(
            RootEntryProbe("/proc", true, listOf("/proc", "/proc/self", "/proc/version", "/proc/cpuinfo", "/proc/meminfo")),
            RootEntryProbe("/sys", true, listOf("/sys", "/sys/class", "/sys/kernel", "/sys/devices")),
            RootEntryProbe("/dev", true, listOf("/dev", "/dev/null", "/dev/zero")),
            RootEntryProbe("/system", true, listOf("/system", "/system/bin", "/system/build.prop")),
            RootEntryProbe("/vendor", true, listOf("/vendor", "/vendor/etc", "/vendor/lib64")),
            RootEntryProbe("/product", true, listOf("/product", "/product/etc")),
            RootEntryProbe("/system_ext", true, listOf("/system_ext", "/system_ext/etc")),
            RootEntryProbe("/odm", true, listOf("/odm", "/odm/etc")),
            RootEntryProbe("/oem", true, listOf("/oem")),
            RootEntryProbe("/data", true, listOf("/data", "/data/local/tmp")),
            RootEntryProbe("/data_mirror", true, listOf("/data_mirror")),
            RootEntryProbe("/mnt", true, listOf("/mnt", "/mnt/sdcard")),
            RootEntryProbe("/storage", true, listOf("/storage", "/storage/emulated")),
            RootEntryProbe("/apex", true, listOf("/apex", "/apex/com.android.runtime")),
            RootEntryProbe("/linkerconfig", true, listOf("/linkerconfig")),
            RootEntryProbe("/config", true, listOf("/config")),
            RootEntryProbe("/acct", true, listOf("/acct")),
            RootEntryProbe("/debug_ramdisk", true, listOf("/debug_ramdisk")),
            RootEntryProbe("/metadata", true, listOf("/metadata")),
            RootEntryProbe("/cache", true, listOf("/cache")),
            RootEntryProbe("/sdcard", true, listOf("/sdcard")),
            RootEntryProbe("/bin", true, listOf("/bin", "/bin/sh")),
            RootEntryProbe("/etc", true, listOf("/etc", "/etc/hosts")),
            RootEntryProbe("/sbin", true, listOf("/sbin")),
            RootEntryProbe("/d", true, listOf("/d")),
            RootEntryProbe("/lib", true, listOf("/lib")),
            RootEntryProbe("/lib64", true, listOf("/lib64")),
            RootEntryProbe("/bootstrap-apex", true, listOf("/bootstrap-apex")),
            RootEntryProbe("/postinstall", true, listOf("/postinstall")),
            RootEntryProbe("/second_stage_resources", true, listOf("/second_stage_resources")),
            RootEntryProbe("/init", false, listOf("/init")),
            RootEntryProbe("/init.rc", false, listOf("/init.rc")),
            RootEntryProbe("/init.environ.rc", false, listOf("/init.environ.rc")),
            RootEntryProbe("/default.prop", false, listOf("/default.prop"))
        )

        private fun safeIsDirectory(file: File): Boolean = try {
            file.isDirectory
        } catch (_: Exception) {
            false
        }

        private fun safeExists(file: File): Boolean = try {
            file.exists() || file.isDirectory || file.isFile || file.canRead()
        } catch (_: Exception) {
            false
        }

        private fun probePathExists(path: String, extraProbes: List<String> = emptyList()): Boolean {
            if (safeExists(File(path))) return true
            return extraProbes.any { probe -> safeExists(File(probe)) }
        }

        fun normalizePath(path: String): String {
            val trimmed = path.trim()
            return if (trimmed.isEmpty() || trimmed == "/") "/" else trimmed.trimEnd('/')
        }

        fun posixQuote(value: String): String {
            return "'" + value.replace("'", "'\\''") + "'"
        }

        fun formatValidOctalMode(mode: Int): String? {
            if (mode < 0 || mode > 7777) return null
            val raw = mode.toString()
            if (raw.length > 4 || raw.any { it !in '0'..'7' }) return null
            return raw.padStart(if (raw.length <= 3) 3 else 4, '0')
        }

        fun symbolicToOctal(permStr: String): Int {
            if (permStr.length < 10 || permStr.contains('?')) {
                return if (permStr.firstOrNull() == 'd') 755 else 644
            }
            val u = ((if (permStr[1] == 'r') 4 else 0) + (if (permStr[2] == 'w') 2 else 0) + (if (permStr[3] == 'x' || permStr[3] == 's') 1 else 0))
            val g = ((if (permStr[4] == 'r') 4 else 0) + (if (permStr[5] == 'w') 2 else 0) + (if (permStr[6] == 'x' || permStr[6] == 's') 1 else 0))
            val o = ((if (permStr[7] == 'r') 4 else 0) + (if (permStr[8] == 'w') 2 else 0) + (if (permStr[9] == 'x' || permStr[9] == 't') 1 else 0))
            return "$u$g$o".toIntOrNull() ?: 644
        }

        private data class ParsedLsEntry(
            val file: RomFile,
            val hasUnknownStat: Boolean
        )

        private fun parsePlainLsNames(rawOutput: String, parentPath: String): List<RomFile> {
            val cleanParent = normalizePath(parentPath)
            val result = mutableListOf<RomFile>()
            for (rawLine in rawOutput.lines()) {
                val name = rawLine.trim()
                if (name.isEmpty() || name == "." || name == "..") continue
                if (name.startsWith("total ") || name.startsWith("ls:") || name.contains("Permission denied")) continue
                val fullPath = if (cleanParent == "/") "/$name" else "$cleanParent/$name"
                val isDir = safeIsDirectory(File(fullPath)) ||
                    (cleanParent == "/" && KNOWN_ROOT_DIR_NAMES.contains(name))
                result.add(
                    RomFile(
                        name = name,
                        path = fullPath,
                        size = 0L,
                        isDirectory = isDir,
                        permissions = if (isDir) 755 else 644,
                        owner = "root",
                        group = "root"
                    )
                )
            }
            return result
        }

        private fun parseLsDetailedEntries(rawOutput: String, parentPath: String): List<ParsedLsEntry> {
            val list = linkedMapOf<String, ParsedLsEntry>()
            val cleanParent = normalizePath(parentPath)
            val validTypeChars = charArrayOf('d', '-', 'l', '?', 'c', 'b', 'p', 's')
            val validPermChars = charArrayOf('r', 'w', 'x', '-', 's', 'S', 't', 'T', '?')

            for (rawLine in rawOutput.lines()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("total ") || line.startsWith("ls:")) continue
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 3) continue
                val permToken = parts[0]
                if (permToken.length < 10) continue

                val typeChar = permToken[0]
                if (typeChar !in validTypeChars) continue
                if ((1 until 10).any { permToken[it] !in validPermChars }) continue

                val rawOwner = parts.getOrNull(2) ?: "root"
                val rawGroup = parts.getOrNull(3) ?: "root"
                val owner = if (rawOwner == "?") "root" else rawOwner
                val group = if (rawGroup == "?") "root" else rawGroup
                val hasUnknownStat = permToken.contains('?') || parts.drop(1).take(5).any { it == "?" }

                var size = 0L
                var nameStartIdx = -1

                if (parts.size >= 8) {
                    for (idx in 4 until parts.size - 1) {
                        val token = parts[idx]
                        if (token.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
                            size = parts.getOrNull(idx - 1)?.toLongOrNull() ?: 0L
                            nameStartIdx = idx + 2
                            break
                        }
                        if (token.matches(Regex("[A-Za-z]{3}")) &&
                            parts.getOrNull(idx + 1)?.matches(Regex("\\d{1,2}")) == true
                        ) {
                            size = parts.getOrNull(idx - 1)?.toLongOrNull() ?: 0L
                            nameStartIdx = idx + 3
                            break
                        }
                    }
                }

                // Android toybox `ls -la` prints `d????????? ? ? ? ? ? proc` when lstat() is denied by SELinux
                if (nameStartIdx == -1 && hasUnknownStat) {
                    var idx = 1
                    if (idx < parts.size && parts[idx].all { it.isDigit() } && parts.getOrNull(idx + 1) == "?") {
                        idx++
                    }
                    while (idx < parts.size && parts[idx] == "?") {
                        idx++
                    }
                    if (idx < parts.size) {
                        nameStartIdx = idx
                    }
                }

                if (nameStartIdx == -1 || nameStartIdx >= parts.size) continue

                var rawName = parts.subList(nameStartIdx, parts.size).joinToString(" ")
                var isSymlinkToDir = false
                if ((typeChar == 'l' || typeChar == '?') && rawName.contains(" -> ")) {
                    val target = rawName.substringAfter(" -> ").trim()
                    rawName = rawName.substringBefore(" -> ").trim()
                    val resolvedTarget = if (target.startsWith("/")) {
                        target
                    } else {
                        if (cleanParent == "/") "/$target" else "$cleanParent/$target"
                    }
                    val resolvedFile = File(resolvedTarget)
                    isSymlinkToDir = try {
                        if (resolvedFile.exists()) {
                            resolvedFile.isDirectory
                        } else {
                            !target.substringAfterLast('/').contains('.')
                        }
                    } catch (_: Exception) {
                        !target.substringAfterLast('/').contains('.')
                    }
                }
                if (rawName == "." || rawName == ".." || rawName.isBlank()) continue

                val fullPath = if (cleanParent == "/") "/$rawName" else "$cleanParent/$rawName"
                val isDir = when (typeChar) {
                    'd' -> true
                    'l' -> isSymlinkToDir || safeIsDirectory(File(fullPath)) || (cleanParent == "/" && KNOWN_ROOT_DIR_NAMES.contains(rawName))
                    '?' -> safeIsDirectory(File(fullPath)) || isSymlinkToDir || (cleanParent == "/" && KNOWN_ROOT_DIR_NAMES.contains(rawName))
                    else -> false
                }
                val parsed = ParsedLsEntry(
                    file = RomFile(
                        name = rawName,
                        path = fullPath,
                        size = if (isDir) 0L else size,
                        isDirectory = isDir,
                        permissions = symbolicToOctal(permToken),
                        owner = owner,
                        group = group
                    ),
                    hasUnknownStat = hasUnknownStat
                )
                val prev = list[fullPath]
                if (prev == null || (prev.hasUnknownStat && !parsed.hasUnknownStat)) {
                    list[fullPath] = parsed
                }
            }
            return list.values.toList()
        }

        fun parseLsOutput(rawOutput: String, parentPath: String): List<RomFile> {
            return parseLsDetailedEntries(rawOutput, parentPath)
                .map { it.file }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        }
    }
}
