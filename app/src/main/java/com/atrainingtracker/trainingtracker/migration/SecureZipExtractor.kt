package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Secure zip extraction utility hardened against Zip-Slip path traversal (CWE-22),
 * Windows backslash traversal, root-path entry escapes, symbolic link TOCTOU traversal,
 * unauthorized top-level sandbox escapes, and Zip Bomb resource exhaustion
 * (`REQ-MIG-040`, `REQ-MIG-056`, `REQ-MIG-061.3`, `REQ-MIG-066.5`, `REQ-MIG-072`,
 * `ATT-3982`, `ATT-6174`, `ATT-8135`, `ATT-10199`, `ATT-10677`).
 */
object SecureZipExtractor {

    private const val TAG = "SecureZipExtractor"

    const val MAX_ENTRY_COUNT = 10_000
    const val MAX_SINGLE_FILE_BYTES = 512L * 1024L * 1024L // 512 MiB (workout .zip)
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 1024L * 1024L * 1024L // 1 GiB (workout .zip)
    const val MAX_BACKUP_SINGLE_FILE_BYTES = 4L * 1024L * 1024L * 1024L // 4 GiB (.attbackup, REQ-MIG-072.1)
    const val MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES = 8L * 1024L * 1024L * 1024L // 8 GiB (.attbackup, REQ-MIG-072.1)
    const val STORAGE_SAFETY_HEADROOM_BYTES = 64L * 1024L * 1024L // 64 MiB reserve (REQ-MIG-072.2)
    const val MAX_COMPRESSION_RATIO = 100.0
    const val MIN_BYTES_FOR_RATIO_CHECK = 10L * 1024L * 1024L // 10 MiB floor avoids sparse SQLite false positives
    private const val STORAGE_HEADROOM_FRACTION_DIVISOR = 10L
    private const val STREAMING_COMPRESSED_BUFFER_TOLERANCE_BYTES = 512L
    private const val ASCII_CONTROL_MAX = 0x1F
    private const val ASCII_DEL = 0x7F

    val DEFAULT_ALLOWED_TOP_LEVEL_DIRS = setOf("databases", "shared_prefs", "datastore")

    @VisibleForTesting
    @Volatile
    internal var usableSpaceProvider: (File) -> Long = { it.usableSpace }

    private class CountingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int = super.read().also { if (it != -1) bytesRead++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) bytesRead += it }

        override fun skip(n: Long): Long = super.skip(n).also { if (it > 0) bytesRead += it }
    }

    /**
     * Purges stale temporary extraction directories left behind by terminated or crashed processes.
     *
     * @param preserveRollback When true, keeps `backup_rollback` intact for a future recovery retry (REQ-MIG-066.4).
     */
    @JvmStatic
    @JvmOverloads
    fun purgeStaleStagingDirs(context: Context, preserveRollback: Boolean = false) {
        try {
            val cacheDir = context.cacheDir
            val dataDir = context.applicationInfo?.dataDir?.let { File(it) } ?: context.filesDir.parentFile ?: context.filesDir
            val staleNames = buildList {
                add("restore_temp")
                add("restore_staging")
                add("import_temp")
                add("import_analysis")
                if (!preserveRollback) {
                    add("backup_rollback")
                }
                add("databases_staging_trash")
                add("shared_prefs_staging_trash")
                add("datastore_staging_trash")
            }
            val baseDirs = listOfNotNull(cacheDir, dataDir, context.filesDir)
            baseDirs.flatMap { baseDir -> staleNames.map { File(baseDir, it) } }
                .filter { it.exists() }
                .forEach { it.deleteRecursively() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to purge stale staging directories", e)
        }
    }

    internal data class ExtractionLimits(
        val allowedTopLevelDirs: Set<String>?,
        val maxEntryCount: Int,
        val maxSingleFileBytes: Long,
        val maxTotalUncompressedBytes: Long,
        val maxCompressionRatio: Double,
        val minBytesForRatioCheck: Long,
        val singleFileStorageBounded: Boolean = false,
        val totalStorageBounded: Boolean = false
    )

    private class ExtractionContext(
        val realDestPath: Path,
        val limits: ExtractionLimits,
        val archiveCompressedLength: Long
    ) {
        var entryCount: Int = 0
        var totalBytesRead: Long = 0L
        val seenFilePaths: HashSet<Path> = HashSet()
        val extractedFiles: MutableList<File> = mutableListOf()
    }

    /** Bounds [configuredMaxTotalBytes] by usable space minus `min(64 MiB, usableSpace / 10)` (`REQ-MIG-072.2`). */
    internal fun computeEffectiveTotalLimit(configuredMaxTotalBytes: Long, availableUsableBytes: Long): Long {
        if (availableUsableBytes <= 0L) return configuredMaxTotalBytes
        val headroom = minOf(STORAGE_SAFETY_HEADROOM_BYTES, availableUsableBytes / STORAGE_HEADROOM_FRACTION_DIVISOR)
        return minOf(configuredMaxTotalBytes, (availableUsableBytes - headroom).coerceAtLeast(0L))
    }

    /** Resolves `.attbackup` limits bounded by destination usable storage headroom (`REQ-MIG-072.1`/`.2`). */
    internal fun resolveBackupLimits(
        destDir: File,
        allowedTopLevelDirs: Set<String> = DEFAULT_ALLOWED_TOP_LEVEL_DIRS,
        maxCompressionRatio: Double = MAX_COMPRESSION_RATIO,
        minBytesForRatioCheck: Long = MIN_BYTES_FOR_RATIO_CHECK,
        maxEntryCount: Int = MAX_ENTRY_COUNT,
        maxSingleFileBytes: Long = MAX_BACKUP_SINGLE_FILE_BYTES,
        maxTotalUncompressedBytes: Long = MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES
    ): ExtractionLimits {
        val effectiveTotal = computeEffectiveTotalLimit(maxTotalUncompressedBytes, usableSpaceProvider(destDir))
        val effectiveSingle = minOf(maxSingleFileBytes, effectiveTotal)
        val totalBounded = effectiveTotal < maxTotalUncompressedBytes
        val singleBounded = totalBounded && effectiveSingle < maxSingleFileBytes
        return ExtractionLimits(
            allowedTopLevelDirs, maxEntryCount, effectiveSingle, effectiveTotal,
            maxCompressionRatio, minBytesForRatioCheck, singleBounded, totalBounded
        )
    }

    /** Resolves tight workout `.zip` extraction limits (`512 MiB` / `1 GiB`, `REQ-MIG-040.4`, `REQ-MIG-072.1`). */
    internal fun resolveWorkoutLimits(
        maxEntryCount: Int = MAX_ENTRY_COUNT,
        maxSingleFileBytes: Long = MAX_SINGLE_FILE_BYTES,
        maxTotalUncompressedBytes: Long = MAX_TOTAL_UNCOMPRESSED_BYTES,
        maxCompressionRatio: Double = MAX_COMPRESSION_RATIO,
        minBytesForRatioCheck: Long = MIN_BYTES_FOR_RATIO_CHECK
    ): ExtractionLimits = ExtractionLimits(
        null, maxEntryCount, maxSingleFileBytes, maxTotalUncompressedBytes,
        maxCompressionRatio, minBytesForRatioCheck
    )

    /**
     * Safely unpacks a `.attbackup` archive into [destDir] with strict boundary assertions,
     * symlink/duplicate rejection, top-level whitelisting, multi-GB backup ceilings dynamically
     * bounded by usable storage headroom, and zip-bomb ratio protection (`REQ-MIG-066.5`, `REQ-MIG-072`).
     */
    @JvmOverloads
    fun extractBackupArchive(
        backupFile: File,
        destDir: File,
        allowedTopLevelDirs: Set<String> = DEFAULT_ALLOWED_TOP_LEVEL_DIRS,
        maxCompressionRatio: Double = MAX_COMPRESSION_RATIO,
        minBytesForRatioCheck: Long = MIN_BYTES_FOR_RATIO_CHECK,
        maxEntryCount: Int = MAX_ENTRY_COUNT,
        maxSingleFileBytes: Long = MAX_BACKUP_SINGLE_FILE_BYTES,
        maxTotalUncompressedBytes: Long = MAX_BACKUP_TOTAL_UNCOMPRESSED_BYTES
    ) {
        extractArchiveInternal(backupFile, destDir) { resolvedDestDir ->
            resolveBackupLimits(
                resolvedDestDir, allowedTopLevelDirs, maxCompressionRatio, minBytesForRatioCheck,
                maxEntryCount, maxSingleFileBytes, maxTotalUncompressedBytes
            )
        }
    }

    /**
     * Safely unpacks a workout `.zip` archive into [destDir], enforcing Zip-Slip bounds,
     * duplicate regular-file rejection, symlink rejection, atomic writes, tight `512 MiB` / `1 GiB`
     * ceilings, and ratio caps (`REQ-MIG-040.4`, `REQ-MIG-061.3`, `REQ-MIG-072.1`).
     */
    @JvmOverloads
    fun extractWorkoutArchive(
        zipFile: File,
        destDir: File,
        maxEntryCount: Int = MAX_ENTRY_COUNT,
        maxSingleFileBytes: Long = MAX_SINGLE_FILE_BYTES,
        maxTotalUncompressedBytes: Long = MAX_TOTAL_UNCOMPRESSED_BYTES,
        maxCompressionRatio: Double = MAX_COMPRESSION_RATIO,
        minBytesForRatioCheck: Long = MIN_BYTES_FOR_RATIO_CHECK
    ): List<File> {
        val limits = resolveWorkoutLimits(
            maxEntryCount, maxSingleFileBytes, maxTotalUncompressedBytes,
            maxCompressionRatio, minBytesForRatioCheck
        )
        return extractArchiveInternal(zipFile, destDir) { limits }
    }

    private fun extractArchiveInternal(
        archiveFile: File,
        destDir: File,
        limitsProvider: (File) -> ExtractionLimits
    ): List<File> {
        val destPath = destDir.toPath().toAbsolutePath().normalize()
        Files.createDirectories(destPath)
        val realDestPath = destPath.toRealPath()
        try {
            val limits = limitsProvider(realDestPath.toFile())
            val ctx = ExtractionContext(realDestPath, limits, maxOf(1L, archiveFile.length()))
            readArchiveEntries(archiveFile, ctx)
            return ctx.extractedFiles.sortedWith { a, b -> String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name) }
        } catch (e: Exception) {
            Log.e(TAG, "Secure extraction failed, purging destination: ${destDir.absolutePath}", e)
            destDir.deleteRecursively()
            runCatching { realDestPath.toFile().deleteRecursively() }
            throw e
        }
    }

    private fun readArchiveEntries(archiveFile: File, ctx: ExtractionContext) {
        FileInputStream(archiveFile).use { fis ->
            val countingStream = CountingInputStream(BufferedInputStream(fis))
            ZipInputStream(countingStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    processArchiveEntry(zis, countingStream, entry, ctx)
                    entry = zis.nextEntry
                }
            }
        }
    }

    private fun processArchiveEntry(
        zis: ZipInputStream,
        countingStream: CountingInputStream,
        entry: java.util.zip.ZipEntry,
        ctx: ExtractionContext
    ) {
        ctx.entryCount++
        requireSecure(ctx.entryCount <= ctx.limits.maxEntryCount) {
            "Archive entry limit exceeded (max ${ctx.limits.maxEntryCount}): ${ctx.entryCount}"
        }
        val entryPath = resolveValidatedEntryPath(entry.name, ctx.realDestPath, ctx.limits.allowedTopLevelDirs)
        if (entry.isDirectory) {
            extractDirectoryEntry(entryPath, ctx.realDestPath, entry.name)
        } else {
            ctx.extractedFiles.add(extractRegularFileEntry(zis, countingStream, entry, entryPath, ctx))
        }
    }

    private fun resolveValidatedEntryPath(
        rawEntryName: String,
        realDestPath: Path,
        allowedTopLevelDirs: Set<String>?
    ): Path {
        requireSecure(!rawEntryName.contains('\u0000')) { "Null byte in archive entry name: $rawEntryName" }
        val normalized = rawEntryName.replace('\\', '/')
        val isAbsolute = normalized.startsWith("/") || (normalized.length >= 2 && normalized[1] == ':')
        requireSecure(!isAbsolute) { "Zip-slip absolute path attempt detected: $rawEntryName" }
        val entryPath = realDestPath.resolve(normalized).normalize()
        requireSecure(entryPath.startsWith(realDestPath)) { "Zip-slip path traversal attempt detected: $rawEntryName" }
        rejectSymlinkAncestors(entryPath, realDestPath, rawEntryName)
        validateTopLevelWhitelist(entryPath, realDestPath, allowedTopLevelDirs, rawEntryName)
        return entryPath
    }

    private fun rejectSymlinkAncestors(entryPath: Path, realDestPath: Path, rawEntryName: String) {
        var ancestor: Path? = entryPath
        while (ancestor != null && ancestor != realDestPath) {
            val isSymlink = Files.exists(ancestor, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(ancestor)
            requireSecure(!isSymlink) { "Symbolic links are strictly prohibited in backup archives: $rawEntryName" }
            ancestor = ancestor.parent
        }
    }

    private fun validateTopLevelWhitelist(
        entryPath: Path,
        realDestPath: Path,
        allowedTopLevelDirs: Set<String>?,
        rawEntryName: String
    ) {
        if (allowedTopLevelDirs == null) return
        val relativePath = realDestPath.relativize(entryPath).toString().replace('\\', '/')
        if (relativePath.isNotEmpty() && relativePath != ".") {
            val topLevelDir = relativePath.substringBefore('/')
            requireSecure(topLevelDir in allowedTopLevelDirs) {
                "Invalid backup entry outside whitelisted directories: $rawEntryName"
            }
        }
    }

    private fun extractDirectoryEntry(entryPath: Path, realDestPath: Path, rawEntryName: String) {
        Files.createDirectories(entryPath)
        val realDirPath = entryPath.toRealPath(LinkOption.NOFOLLOW_LINKS)
        requireSecure(realDirPath.startsWith(realDestPath)) {
            "Directory real path escapes destination boundary: $rawEntryName"
        }
    }

    private fun extractRegularFileEntry(
        zis: ZipInputStream,
        countingStream: CountingInputStream,
        entry: java.util.zip.ZipEntry,
        entryPath: Path,
        ctx: ExtractionContext
    ): File {
        val rawName = entry.name
        val parent = entryPath.parent
        requireSecure(entryPath != ctx.realDestPath && parent != null && parent.startsWith(ctx.realDestPath)) {
            "Invalid archive file entry resolving to destination root: $rawName"
        }
        requireSecure(ctx.seenFilePaths.add(entryPath)) { "Duplicate archive file entry detected: $rawName" }
        Files.createDirectories(parent!!)
        requireSecure(parent.toRealPath(LinkOption.NOFOLLOW_LINKS).startsWith(ctx.realDestPath)) {
            "Parent real path escapes destination boundary: $rawName"
        }

        val tempFile = Files.createTempFile(parent, ".extract_", ".tmp")
        try {
            val singleFileBytes = streamEntryToTempFile(zis, countingStream, tempFile, rawName, ctx)
            zis.closeEntry()
            val exactCompressed = entry.compressedSize
            if (singleFileBytes >= ctx.limits.minBytesForRatioCheck && exactCompressed > 0L) {
                enforceCompressionRatio(
                    singleFileBytes, exactCompressed, ctx.limits.maxCompressionRatio,
                    "Excessive entry compression ratio detected", rawName
                )
            }
            moveAndVerifyExtractedFile(tempFile, entryPath, ctx.realDestPath, rawName)
            return entryPath.toFile()
        } finally {
            Files.deleteIfExists(tempFile)
        }
    }

    private fun streamEntryToTempFile(
        zis: ZipInputStream,
        countingStream: CountingInputStream,
        tempFile: Path,
        rawName: String,
        ctx: ExtractionContext
    ): Long {
        var singleFileBytes = 0L
        val entryCompressedStart = countingStream.bytesRead
        Files.newOutputStream(
            tempFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS
        ).use { outStream ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (zis.read(buffer).also { bytesRead = it } != -1) {
                singleFileBytes += bytesRead
                ctx.totalBytesRead += bytesRead
                enforceStreamingLimits(singleFileBytes, entryCompressedStart, countingStream.bytesRead, rawName, ctx)
                outStream.write(buffer, 0, bytesRead)
            }
        }
        return singleFileBytes
    }

    private fun enforceStreamingLimits(
        singleFileBytes: Long,
        entryCompressedStart: Long,
        currentCompressedBytes: Long,
        rawName: String,
        ctx: ExtractionContext
    ) = validateStreamingLimits(
        singleFileBytes, ctx.totalBytesRead, currentCompressedBytes - entryCompressedStart,
        ctx.archiveCompressedLength, rawName, ctx.limits
    )

    /** Evaluates streaming per-file, total-byte, and compression-ratio limits (`REQ-MIG-072`). */
    internal fun validateStreamingLimits(
        singleFileBytes: Long,
        totalBytesRead: Long,
        entryCompressedDelta: Long,
        archiveCompressedLength: Long,
        rawName: String,
        limits: ExtractionLimits
    ) {
        val singleSuffix = if (limits.singleFileStorageBounded) " [bounded by available storage]" else ""
        requireSecure(singleFileBytes <= limits.maxSingleFileBytes) {
            "Single file size limit exceeded ($singleFileBytes > ${limits.maxSingleFileBytes}): $rawName$singleSuffix"
        }
        val totalSuffix = if (limits.totalStorageBounded) " [bounded by available storage]" else ""
        requireSecure(totalBytesRead <= limits.maxTotalUncompressedBytes) {
            "Total uncompressed archive size limit exceeded " +
                "($totalBytesRead > ${limits.maxTotalUncompressedBytes})$totalSuffix"
        }
        if (singleFileBytes >= limits.minBytesForRatioCheck) {
            val streamedCompressed = maxOf(1L, entryCompressedDelta) + STREAMING_COMPRESSED_BUFFER_TOLERANCE_BYTES
            enforceCompressionRatio(
                singleFileBytes, streamedCompressed, limits.maxCompressionRatio,
                "Excessive compression ratio detected during extraction", rawName
            )
        }
        if (totalBytesRead >= limits.minBytesForRatioCheck) {
            enforceCompressionRatio(
                totalBytesRead, maxOf(1L, archiveCompressedLength), limits.maxCompressionRatio,
                "Total archive compression ratio exceeded", null
            )
        }
    }

    private fun enforceCompressionRatio(
        uncompressedBytes: Long,
        compressedBytes: Long,
        maxCompressionRatio: Double,
        prefix: String,
        entryName: String?
    ) {
        val ratio = uncompressedBytes.toDouble() / compressedBytes.toDouble()
        requireSecure(ratio <= maxCompressionRatio) {
            val formatted = String.format(Locale.US, "%.1f", ratio)
            val suffix = if (entryName != null) ": $entryName" else ""
            "$prefix ($formatted:1 > $maxCompressionRatio:1)$suffix"
        }
    }

    private fun moveAndVerifyExtractedFile(tempFile: Path, entryPath: Path, realDestPath: Path, rawName: String) {
        val targetIsSymlink = Files.exists(entryPath, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(entryPath)
        requireSecure(!targetIsSymlink) { "Target file is a symbolic link: $rawName" }
        try {
            Files.move(tempFile, entryPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tempFile, entryPath, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: IOException) {
            Files.copy(tempFile, entryPath, StandardCopyOption.REPLACE_EXISTING)
            Files.deleteIfExists(tempFile)
        }
        if (!entryPath.toRealPath(LinkOption.NOFOLLOW_LINKS).startsWith(realDestPath)) {
            Files.deleteIfExists(entryPath)
            throw SecurityException("File real path escapes destination boundary: $rawName")
        }
        if (Files.isSymbolicLink(entryPath)) {
            Files.deleteIfExists(entryPath)
            throw SecurityException("Symbolic links are strictly prohibited in backup archives: $rawName")
        }
    }

    private inline fun requireSecure(condition: Boolean, message: () -> String) {
        if (!condition) throw SecurityException(message())
    }

    /**
     * Sanitizes a remote cloud or SAF filename, rejecting control characters (`0x00..0x1F`, `0x7F`),
     * path separators, relative traversal (`..`), Windows drive prefixes (`^[A-Za-z]:`), and
     * existing/dangling symlinks, and guarantees the lexical and canonical [File] resides strictly
     * within [workerDir] (`REQ-MIG-040`, `REQ-MIG-056`, `REQ-MIG-061.3`, `REQ-MIG-067.1`).
     */
    fun sanitizeDriveFileName(fileName: String, workerDir: File): File {
        if (hasUnsafeFileNamePattern(fileName)) {
            throw SecurityException("Invalid remote file name containing path traversal characters: $fileName")
        }
        val safeName = File(fileName).name
        if (safeName.isBlank() || safeName == ".") {
            throw SecurityException("Invalid empty remote file name: $fileName")
        }
        val workerPath = workerDir.toPath().toAbsolutePath().normalize()
        val targetPath = workerPath.resolve(safeName).normalize()
        if (!targetPath.startsWith(workerPath) || targetPath == workerPath) {
            throw SecurityException("Path traversal attempt in Drive filename: $fileName")
        }
        if (Files.isSymbolicLink(targetPath)) {
            throw SecurityException("Symbolic link target rejected for filename: $fileName")
        }
        val canonicalWorker = workerDir.canonicalFile.toPath()
        val canonicalTarget = targetPath.toFile().canonicalFile.toPath()
        if (!canonicalTarget.startsWith(canonicalWorker) || canonicalTarget == canonicalWorker) {
            throw SecurityException("Canonical path traversal attempt in filename: $fileName")
        }
        return targetPath.toFile()
    }

    private fun hasUnsafeFileNamePattern(fileName: String): Boolean {
        val hasControlChar = fileName.any { it.code <= ASCII_CONTROL_MAX || it.code == ASCII_DEL }
        val hasWindowsDrivePrefix = fileName.length >= 2 && fileName[0].isLetter() && fileName[1] == ':'
        return hasControlChar ||
            hasWindowsDrivePrefix ||
            fileName.contains('/') ||
            fileName.contains('\\') ||
            fileName.contains("..")
    }
}
