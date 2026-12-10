package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class RootArchiveInfo(
    val fileName: String,
    val filePath: String,
    val sourceRootPath: String,
    val entryCount: Int,
    val sizeBytes: Long,
    val createdAt: Long,
    val sha256: String
)

data class RootArchiveEntry(
    val zipPath: String,
    val name: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

data class RootPullResult(
    val success: Boolean,
    val archive: RootArchiveInfo? = null,
    val copiedFiles: Int = 0,
    val skippedFiles: Int = 0,
    val message: String = ""
)

data class RootRestoreResult(
    val success: Boolean,
    val restoredFiles: Int = 0,
    val failedFiles: Int = 0,
    val message: String = ""
)

class RootArchiveManager(
    private val context: Context?,
    private val fsApi: ShizukuFileSystemApi,
    private val archivesDir: File,
    private val stagingDir: File
) {
    constructor(
        context: Context,
        fsApi: ShizukuFileSystemApi = DefaultShizukuFileSystemApi(context)
    ) : this(
        context = context,
        fsApi = fsApi,
        archivesDir = File(context.filesDir, "root_archives").apply { mkdirs() },
        stagingDir = File(context.cacheDir, "root_pull_staging").apply { mkdirs() }
    )

    init {
        archivesDir.mkdirs()
        stagingDir.mkdirs()
    }

    private val infiniteKernelVirtualDirs = setOf(
        "/proc", "/sys", "/dev", "/acct", "/debug_ramdisk"
    )

    private val unsafeSingleReadPaths = setOf(
        "/proc/kcore", "/proc/kmsg", "/dev/zero", "/dev/urandom", "/dev/random", "/dev/full"
    )

    fun listArchives(): List<RootArchiveInfo> {
        val files = archivesDir.listFiles { f -> f.isFile && f.name.endsWith(".zip", ignoreCase = true) }
            ?: return emptyList()
        return files.map { file ->
            val meta = readMetadata(file)
            RootArchiveInfo(
                fileName = file.name,
                filePath = file.absolutePath,
                sourceRootPath = meta["sourceRootPath"] ?: "/",
                entryCount = meta["entryCount"]?.toIntOrNull() ?: countZipEntries(file),
                sizeBytes = file.length(),
                createdAt = meta["createdAt"]?.toLongOrNull() ?: file.lastModified(),
                sha256 = meta["sha256"] ?: (BinaryIntegrityVerifier.computeSha256(file) ?: "")
            )
        }.sortedByDescending { it.createdAt }
    }

    /**
     * Pulls all readable files & folders from [sourcePath] (default `/`)
     * into a compressed ZIP archive inside app storage, using direct I/O and Shizuku/Root streaming.
     */
    fun pullDirectoryToCompressedZip(
        sourcePath: String = "/",
        maxFiles: Int = 6000,
        maxTotalBytes: Long = 256L * 1024L * 1024L,
        includeVirtualPseudoFs: Boolean = false,
        onProgress: (copied: Int, total: Int, currentPath: String) -> Unit = { _, _, _ -> }
    ): RootPullResult {
        val normalizedSource = DefaultShizukuFileSystemApi.normalizePath(sourcePath)
        val stamp = System.currentTimeMillis()
        val safeSuffix = normalizedSource.trim('/').replace('/', '_').ifBlank { "root" }
        val outZip = File(archivesDir, "pull_${safeSuffix}_$stamp.zip")
        val maxSingleFileBytes = 32 * 1024 * 1024

        var copiedCount = 0
        var skippedCount = 0
        var accumulatedBytes = 0L

        return try {
            val discovered = collectPullablePaths(
                rootPath = normalizedSource,
                maxEntries = maxFiles,
                includeVirtualPseudoFs = includeVirtualPseudoFs ||
                    infiniteKernelVirtualDirs.any { normalizedSource == it || normalizedSource.startsWith("$it/") }
            )
            val totalPlanned = (discovered.files.size + discovered.directories.size).coerceAtLeast(1)
            var processedSteps = 0
            val copiedFilePaths = HashSet<String>()

            ZipOutputStream(FileOutputStream(outZip)).use { zos ->
                for (absPath in discovered.files) {
                    if (copiedCount >= maxFiles || accumulatedBytes >= maxTotalBytes) break
                    if (unsafeSingleReadPaths.contains(absPath)) {
                        skippedCount++
                        processedSteps++
                        onProgress(processedSteps, totalPlanned, absPath)
                        continue
                    }

                    val relPath = absPath.removePrefix("/").ifBlank { absPath }
                    val directFile = File(absPath)
                    val isPseudoNode = infiniteKernelVirtualDirs.any { absPath.startsWith("$it/") }
                    val fileCapBytes = if (isPseudoNode) 512 * 1024 else maxSingleFileBytes

                    var wroteEntry = false
                    if (directFile.exists() && directFile.isFile && directFile.canRead()) {
                        val fLen = directFile.length()
                        if (fLen <= fileCapBytes && accumulatedBytes + fLen <= maxTotalBytes) {
                            try {
                                val bytes = directFile.inputStream().use { inp ->
                                    val buf = ByteArray(16384)
                                    val baos = ByteArrayOutputStream()
                                    var readTotal = 0
                                    while (readTotal < fileCapBytes) {
                                        val n = inp.read(buf, 0, minOf(buf.size, fileCapBytes - readTotal))
                                        if (n <= 0) break
                                        baos.write(buf, 0, n)
                                        readTotal += n
                                    }
                                    baos.toByteArray()
                                }
                                zos.putNextEntry(ZipEntry(relPath))
                                zos.write(bytes)
                                zos.closeEntry()
                                copiedCount++
                                accumulatedBytes += bytes.size
                                copiedFilePaths.add(absPath)
                                wroteEntry = true
                            } catch (_: Exception) {
                            }
                        }
                    }

                    // Stream unreadable root/system files directly via Shizuku or Root su (bypasses cacheDir DAC)
                    if (!wroteEntry && (fsApi.isShizukuAuthorized() || fsApi.currentBackend() != FsExecutionBackend.STANDARD_IO)) {
                        val elevatedBytes = fsApi.readFileBytes(absPath, fileCapBytes)
                        if (elevatedBytes != null && accumulatedBytes + elevatedBytes.size <= maxTotalBytes) {
                            zos.putNextEntry(ZipEntry(relPath))
                            zos.write(elevatedBytes)
                            zos.closeEntry()
                            copiedCount++
                            accumulatedBytes += elevatedBytes.size
                            copiedFilePaths.add(absPath)
                            wroteEntry = true
                        }
                    }

                    if (!wroteEntry) {
                        skippedCount++
                    }
                    processedSteps++
                    onProgress(processedSteps, totalPlanned, absPath)
                }

                // Preserve empty folders (or folders whose files were protected) as directory entries
                for (dirAbsPath in discovered.directories) {
                    val hasCopiedChild = copiedFilePaths.any { it.startsWith("$dirAbsPath/") }
                    if (!hasCopiedChild) {
                        val relDir = dirAbsPath.removePrefix("/").trimEnd('/')
                        if (relDir.isNotBlank()) {
                            runCatching {
                                zos.putNextEntry(ZipEntry("$relDir/"))
                                zos.closeEntry()
                            }
                        }
                    }
                    processedSteps++
                }
            }

            if (copiedCount == 0 && discovered.directories.isEmpty()) {
                outZip.delete()
                return RootPullResult(
                    success = false,
                    copiedFiles = 0,
                    skippedFiles = skippedCount,
                    message = "لم يتم العثور على ملفات قابلة للسحب في $normalizedSource (اربط Shizuku أو فعّل Root ثم أعد المحاولة)."
                )
            }

            val sha = BinaryIntegrityVerifier.computeSha256(outZip) ?: ""
            val archive = RootArchiveInfo(
                fileName = outZip.name,
                filePath = outZip.absolutePath,
                sourceRootPath = normalizedSource,
                entryCount = copiedCount,
                sizeBytes = outZip.length(),
                createdAt = stamp,
                sha256 = sha
            )
            writeMetadata(outZip, archive)

            RootPullResult(
                success = true,
                archive = archive,
                copiedFiles = copiedCount,
                skippedFiles = skippedCount,
                message = "تم سحب وضغط $copiedCount ملف و ${discovered.directories.size} مجلد من $normalizedSource بنجاح!" +
                    if (skippedCount > 0) " (تخطي $skippedCount عنصر محمي بـ SELinux)" else ""
            )
        } catch (e: Exception) {
            if (outZip.exists()) outZip.delete()
            RootPullResult(
                success = false,
                copiedFiles = copiedCount,
                skippedFiles = skippedCount,
                message = "فشل سحب وضغط ملفات الجذر: ${e.localizedMessage}"
            )
        }
    }

    fun exportArchiveToUri(archive: RootArchiveInfo, destinationUri: Uri): Boolean {
        val ctx = context ?: return false
        val src = File(archive.filePath)
        if (!src.exists()) return false
        return try {
            ctx.contentResolver.openOutputStream(destinationUri)?.use { out ->
                FileInputStream(src).use { inp -> inp.copyTo(out) }
            } != null
        } catch (_: Exception) {
            false
        }
    }

    fun shareArchive(archive: RootArchiveInfo): Boolean {
        val ctx = context ?: return false
        val file = File(archive.filePath)
        if (!file.exists()) return false
        return try {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "نقل ومشاركة ${archive.fileName}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun listArchiveEntries(archive: RootArchiveInfo): List<RootArchiveEntry> {
        val file = File(archive.filePath)
        if (!file.exists()) return emptyList()
        val entriesList = mutableListOf<RootArchiveEntry>()
        try {
            ZipFile(file).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    entriesList.add(
                        RootArchiveEntry(
                            zipPath = ze.name,
                            name = ze.name.trimEnd('/').substringAfterLast('/'),
                            sizeBytes = ze.size.coerceAtLeast(0L),
                            isDirectory = ze.isDirectory
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return entriesList.sortedBy { it.zipPath.lowercase(Locale.US) }
    }

    fun readEntryBytes(archive: RootArchiveInfo, zipPath: String, maxBytes: Int = 4 * 1024 * 1024): ByteArray? {
        val file = File(archive.filePath)
        if (!file.exists()) return null
        return try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry(zipPath) ?: return null
                zip.getInputStream(entry).use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (total < maxBytes) {
                        val n = input.read(buf, 0, minOf(buf.size, maxBytes - total))
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                    out.toByteArray()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun readEntryText(archive: RootArchiveInfo, zipPath: String): String? {
        val bytes = readEntryBytes(archive, zipPath, maxBytes = 1024 * 1024) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    fun updateEntryBytes(archive: RootArchiveInfo, zipPath: String, newBytes: ByteArray): RootArchiveInfo? {
        val file = File(archive.filePath)
        if (!file.exists()) return null
        val tempZip = File(archivesDir, "${file.name}.tmp_${System.currentTimeMillis()}")
        var replaced = false
        var newCount = 0

        return try {
            ZipInputStream(FileInputStream(file)).use { zin ->
                ZipOutputStream(FileOutputStream(tempZip)).use { zout ->
                    var entry = zin.nextEntry
                    while (entry != null) {
                        zout.putNextEntry(ZipEntry(entry.name))
                        if (entry.name == zipPath) {
                            zout.write(newBytes)
                            replaced = true
                        } else if (!entry.isDirectory) {
                            zin.copyTo(zout)
                        }
                        zout.closeEntry()
                        if (!entry.isDirectory) newCount++
                        zin.closeEntry()
                        entry = zin.nextEntry
                    }
                    if (!replaced) {
                        zout.putNextEntry(ZipEntry(zipPath))
                        zout.write(newBytes)
                        zout.closeEntry()
                        newCount++
                    }
                }
            }

            if (!file.delete()) {
                tempZip.delete()
                return null
            }
            if (!tempZip.renameTo(file)) {
                return null
            }

            val updatedSha = BinaryIntegrityVerifier.computeSha256(file) ?: ""
            val updated = archive.copy(
                entryCount = newCount,
                sizeBytes = file.length(),
                sha256 = updatedSha
            )
            writeMetadata(file, updated)
            updated
        } catch (_: Exception) {
            if (tempZip.exists()) tempZip.delete()
            null
        }
    }

    fun removeEntryFromArchive(archive: RootArchiveInfo, zipPath: String): RootArchiveInfo? {
        val file = File(archive.filePath)
        if (!file.exists()) return null
        val tempZip = File(archivesDir, "${file.name}.rm_${System.currentTimeMillis()}")
        var newCount = 0
        var removed = false

        return try {
            ZipInputStream(FileInputStream(file)).use { zin ->
                ZipOutputStream(FileOutputStream(tempZip)).use { zout ->
                    var entry = zin.nextEntry
                    while (entry != null) {
                        if (entry.name == zipPath) {
                            removed = true
                        } else {
                            zout.putNextEntry(ZipEntry(entry.name))
                            if (!entry.isDirectory) {
                                zin.copyTo(zout)
                                newCount++
                            }
                            zout.closeEntry()
                        }
                        zin.closeEntry()
                        entry = zin.nextEntry
                    }
                }
            }

            if (!removed) {
                tempZip.delete()
                return archive
            }

            if (!file.delete() || !tempZip.renameTo(file)) {
                tempZip.delete()
                return null
            }

            val updatedSha = BinaryIntegrityVerifier.computeSha256(file) ?: ""
            val updated = archive.copy(
                entryCount = newCount,
                sizeBytes = file.length(),
                sha256 = updatedSha
            )
            writeMetadata(file, updated)
            updated
        } catch (_: Exception) {
            if (tempZip.exists()) tempZip.delete()
            null
        }
    }

    /**
     * Restores entries from a compressed archive back to their original root/system locations
     * after cleaning/editing, supporting both direct writable I/O and elevated Shizuku/Root shell.
     */
    fun restoreArchiveToOriginalLocations(
        archive: RootArchiveInfo,
        cleanTargetBeforeWrite: Boolean = true,
        targetRootOverride: String = "/",
        onProgress: (restored: Int, total: Int, targetPath: String) -> Unit = { _, _, _ -> }
    ): RootRestoreResult {
        val zipFile = File(archive.filePath)
        if (!zipFile.exists()) {
            return RootRestoreResult(false, message = "ملف الأرشيف غير موجود.")
        }
        return restoreZipFileInternal(
            zipFile = zipFile,
            cleanTargetBeforeWrite = cleanTargetBeforeWrite,
            targetRootOverride = targetRootOverride,
            onProgress = onProgress
        )
    }

    fun restoreExternalZipUriToOriginalLocations(
        uri: Uri,
        cleanTargetBeforeWrite: Boolean = true,
        onProgress: (restored: Int, total: Int, targetPath: String) -> Unit = { _, _, _ -> }
    ): RootRestoreResult {
        val ctx = context ?: return RootRestoreResult(false, message = "السياق غير متاح.")
        val tempImport = File(stagingDir, "import_restore_${System.currentTimeMillis()}.zip")
        return try {
            val copied = ctx.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tempImport).use { out -> inp.copyTo(out) }
            }
            if (copied == null || !tempImport.exists() || tempImport.length() == 0L) {
                return RootRestoreResult(false, message = "تعذر قراءة ملف ZIP المحدد من الذاكرة.")
            }
            restoreZipFileInternal(
                zipFile = tempImport,
                cleanTargetBeforeWrite = cleanTargetBeforeWrite,
                targetRootOverride = "/",
                onProgress = onProgress
            )
        } catch (e: Exception) {
            RootRestoreResult(false, message = "فشل استعادة الأرشيف من الذاكرة: ${e.localizedMessage}")
        } finally {
            if (tempImport.exists()) tempImport.delete()
        }
    }

    private fun restoreZipFileInternal(
        zipFile: File,
        cleanTargetBeforeWrite: Boolean,
        targetRootOverride: String,
        onProgress: (restored: Int, total: Int, targetPath: String) -> Unit
    ): RootRestoreResult {
        var restored = 0
        var failed = 0

        return try {
            val dirEntries = mutableListOf<ZipEntry>()
            val fileEntries = mutableListOf<ZipEntry>()
            ZipFile(zipFile).use { zip ->
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val ze = en.nextElement()
                    if (ze.isDirectory) dirEntries.add(ze) else fileEntries.add(ze)
                }

                val totalCount = fileEntries.size.coerceAtLeast(1)
                val cleanPrefix = DefaultShizukuFileSystemApi.normalizePath(targetRootOverride)

                // Recreate archived folders first
                for (dirZe in dirEntries) {
                    val safeRelDir = dirZe.name.trimStart('/').trimEnd('/')
                    if (safeRelDir.isBlank() || safeRelDir.split('/').any { it == ".." }) continue
                    val targetDir = if (cleanPrefix == "/") "/$safeRelDir" else "$cleanPrefix/$safeRelDir"
                    if (infiniteKernelVirtualDirs.any { targetDir == it || targetDir.startsWith("$it/") }) continue
                    val dirObj = File(targetDir)
                    if (!dirObj.exists()) {
                        if (fsApi.isShizukuAuthorized() || fsApi.currentBackend() != FsExecutionBackend.STANDARD_IO) {
                            fsApi.createEntry(targetDir, isDirectory = true)
                        } else {
                            if (!dirObj.mkdirs()) {
                                fsApi.createEntry(targetDir, isDirectory = true)
                            }
                        }
                    }
                }

                // Restore & replace every file via direct I/O or Shizuku/Root stdin stream
                for ((index, ze) in fileEntries.withIndex()) {
                    val safeRel = ze.name.trimStart('/')
                    if (safeRel.isBlank() || safeRel.split('/').any { it == ".." }) {
                        failed++
                        onProgress(index + 1, totalCount, ze.name)
                        continue
                    }

                    val targetAbsPath = if (cleanPrefix == "/") "/$safeRel" else "$cleanPrefix/$safeRel"
                    if (targetAbsPath == "/" || infiniteKernelVirtualDirs.any { targetAbsPath == it || targetAbsPath.startsWith("$it/") }) {
                        failed++
                        onProgress(index + 1, totalCount, targetAbsPath)
                        continue
                    }

                    try {
                        val bytes = zip.getInputStream(ze).use { it.readBytes() }
                        val writeRes = fsApi.writeFileBytes(
                            path = targetAbsPath,
                            bytes = bytes,
                            cleanTargetBeforeWrite = cleanTargetBeforeWrite
                        )
                        if (writeRes.success) {
                            restored++
                        } else {
                            failed++
                        }
                    } catch (_: Exception) {
                        failed++
                    }
                    onProgress(index + 1, totalCount, targetAbsPath)
                }
            }

            val ok = restored > 0
            RootRestoreResult(
                success = ok,
                restoredFiles = restored,
                failedFiles = failed,
                message = if (ok) {
                    "تم إرجاع واستبدال $restored ملف في مكانه الأصلي بنجاح" +
                        if (failed > 0) " (تعذر استبدال $failed ملف محمي)" else "!"
                } else {
                    "تعذر إرجاع الملفات إلى مكانها (اربط Shizuku أو فعّل Root ثم أعد المحاولة)."
                }
            )
        } catch (e: Exception) {
            RootRestoreResult(false, restored, failed, "فشل إرجاع الملفات: ${e.localizedMessage}")
        }
    }

    fun deleteArchive(archive: RootArchiveInfo): Boolean {
        val file = File(archive.filePath)
        val meta = File("${archive.filePath}.meta")
        if (meta.exists()) meta.delete()
        return !file.exists() || file.delete()
    }

    private data class DiscoveredRootTree(
        val directories: List<String>,
        val files: List<String>
    )

    private fun collectPullablePaths(
        rootPath: String,
        maxEntries: Int,
        includeVirtualPseudoFs: Boolean
    ): DiscoveredRootTree {
        val dirSet = LinkedHashSet<String>()
        val fileSet = LinkedHashSet<String>()

        fun isPruned(path: String): Boolean {
            if (includeVirtualPseudoFs) return false
            return infiniteKernelVirtualDirs.any { path == it || path.startsWith("$it/") }
        }

        // 1. Elevated discovery via Shizuku or Root shell (collects directories + files)
        if (fsApi.isShizukuAuthorized() || fsApi.currentBackend() != FsExecutionBackend.STANDARD_IO) {
            val qRoot = DefaultShizukuFileSystemApi.posixQuote(rootPath)
            val pruneClause = if (!includeVirtualPseudoFs) {
                val pruneArgs = infiniteKernelVirtualDirs.joinToString(" -o ") { "-path ${DefaultShizukuFileSystemApi.posixQuote(it)}" }
                "\\( $pruneArgs \\) -prune -o"
            } else {
                ""
            }

            // Collect directories
            val findDirsCmd = if (pruneClause.isNotEmpty()) {
                "find $qRoot $pruneClause -type d -print 2>/dev/null | head -n ${maxEntries.coerceAtMost(2000)}"
            } else {
                "find $qRoot -maxdepth 4 -type d -print 2>/dev/null | head -n ${maxEntries.coerceAtMost(1500)}"
            }
            val dirRes = fsApi.runShellCommand(findDirsCmd, rootPath, "سحب مجلدات الجذر (Shizuku)")
            if (dirRes.output.isNotBlank()) {
                for (line in dirRes.output.lines()) {
                    val clean = line.trim()
                    if (clean.startsWith("/") && clean != "/" && !isPruned(clean)) {
                        dirSet.add(clean)
                    }
                }
            }

            // Collect regular files & symlinks to files
            val findFilesCmd = if (pruneClause.isNotEmpty()) {
                "find $qRoot $pruneClause \\( -type f -o -type l \\) -print 2>/dev/null | head -n $maxEntries"
            } else {
                "find $qRoot -maxdepth 4 -type f -print 2>/dev/null | head -n $maxEntries"
            }
            val fileRes = fsApi.runShellCommand(findFilesCmd, rootPath, "سحب ملفات الجذر (Shizuku)")
            if (fileRes.output.isNotBlank()) {
                for (line in fileRes.output.lines()) {
                    val clean = line.trim()
                    if (clean.startsWith("/") && !isPruned(clean) && !dirSet.contains(clean)) {
                        fileSet.add(clean)
                    }
                }
            }

            // 1b. If `find` missed top-level subdirectories on '/' or custom root, walk via fsApi.listDirectory
            if (fileSet.size < 25) {
                val queue = ArrayDeque<Pair<String, Int>>()
                queue.add(rootPath to 0)
                val visited = HashSet<String>()
                while (queue.isNotEmpty() && fileSet.size < maxEntries) {
                    val (curPath, depth) = queue.removeFirst()
                    if (!visited.add(curPath) || depth > 4 || isPruned(curPath)) continue
                    val listing = fsApi.listDirectory(curPath)
                    for (entry in listing.entries) {
                        if (isPruned(entry.path)) continue
                        if (entry.isDirectory) {
                            if (entry.path != "/") dirSet.add(entry.path)
                            if (depth < 4) queue.add(entry.path to depth + 1)
                        } else {
                            fileSet.add(entry.path)
                            if (fileSet.size >= maxEntries) break
                        }
                    }
                }
            }
        }

        // 2. Also walk locally accessible files & directories in Java File tree
        if (fileSet.size < maxEntries) {
            walkLocalTree(File(rootPath), dirSet, fileSet, maxEntries, includeVirtualPseudoFs, depth = 0)
        }

        return DiscoveredRootTree(
            directories = dirSet.toList(),
            files = fileSet.toList()
        )
    }

    private fun walkLocalTree(
        node: File,
        dirsOut: MutableSet<String>,
        filesOut: MutableSet<String>,
        maxFiles: Int,
        includeVirtualPseudoFs: Boolean,
        depth: Int
    ) {
        if (filesOut.size >= maxFiles || depth > 8) return
        val abs = node.absolutePath
        if (!includeVirtualPseudoFs && infiniteKernelVirtualDirs.any { abs == it || abs.startsWith("$it/") }) return

        if (node.isFile && node.canRead()) {
            filesOut.add(abs)
            return
        }
        if (node.isDirectory) {
            if (abs != "/") dirsOut.add(abs)
            val children = try { node.listFiles() } catch (_: Exception) { null } ?: return
            for (child in children) {
                if (filesOut.size >= maxFiles) break
                walkLocalTree(child, dirsOut, filesOut, maxFiles, includeVirtualPseudoFs, depth + 1)
            }
        }
    }

    private fun countZipEntries(zipFile: File): Int {
        return try {
            ZipFile(zipFile).use { zip ->
                var c = 0
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    if (!en.nextElement().isDirectory) c++
                }
                c
            }
        } catch (_: Exception) {
            0
        }
    }

    private fun writeMetadata(zipFile: File, info: RootArchiveInfo) {
        val props = java.util.Properties().apply {
            setProperty("sourceRootPath", info.sourceRootPath)
            setProperty("entryCount", info.entryCount.toString())
            setProperty("createdAt", info.createdAt.toString())
            setProperty("sha256", info.sha256)
        }
        FileOutputStream(File("${zipFile.absolutePath}.meta")).use { out ->
            props.store(out, "RootArchive Metadata")
        }
    }

    private fun readMetadata(zipFile: File): Map<String, String> {
        val meta = File("${zipFile.absolutePath}.meta")
        if (!meta.exists()) return emptyMap()
        return try {
            val props = java.util.Properties().apply {
                FileInputStream(meta).use { load(it) }
            }
            props.entries.associate { it.key.toString() to it.value.toString() }
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
