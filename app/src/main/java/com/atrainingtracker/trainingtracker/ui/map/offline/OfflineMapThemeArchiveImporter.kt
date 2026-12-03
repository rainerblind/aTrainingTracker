/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see https://www.gnu.org/licenses/gpl-3.0
 */

package com.atrainingtracker.trainingtracker.ui.map.offline

import android.content.Context
import org.w3c.dom.Element
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Security caps for `.zip` Mapsforge theme package extraction (`REQ-MAP-073.2`, `ATT-9865`).
 */
internal data class ZipThemeImportLimits(
    val maxRawBytes: Long = OfflineMapThemeManager.MAX_CUSTOM_ZIP_RAW_BYTES,
    val maxExtractedBytes: Long = OfflineMapThemeManager.MAX_CUSTOM_ZIP_EXTRACTED_BYTES,
    val maxEntries: Int = OfflineMapThemeManager.MAX_CUSTOM_ZIP_ENTRIES,
    val bombRatioMinBytes: Long = OfflineMapThemeManager.ZIP_BOMB_RATIO_MIN_BYTES
)

private sealed interface StreamCopyOutcome {
    data class Copied(val bytes: Long) : StreamCopyOutcome
    data object TooLarge : StreamCopyOutcome
}

private sealed interface ZipStagingOutcome {
    data class Extracted(val xmlFiles: List<Pair<String, File>>) : ZipStagingOutcome
    data class Failed(val result: OfflineThemeImportResult) : ZipStagingOutcome
}

private sealed interface XmlAuditOutcome {
    data class Valid(val primaryRelPath: String) : XmlAuditOutcome
    data class Failed(val result: OfflineThemeImportResult) : XmlAuditOutcome
}

private class ZipStagingContext(
    val stagingDir: File,
    val stagingCanonical: String,
    val stagingPrefix: String,
    val rawArchiveBytes: Long,
    val limits: ZipThemeImportLimits,
    val buffer: ByteArray,
    val extractedXmlFiles: MutableList<Pair<String, File>> = mutableListOf(),
    var totalExtractedBytes: Long = 0L
) {
    fun recordBytes(added: Long): Boolean {
        totalExtractedBytes += added
        return totalExtractedBytes <= limits.maxExtractedBytes
    }
}

/**
 * Security-hardened `.zip` and `.xml` Mapsforge render theme importer & XXE validator
 * (`REQ-MAP-073.2`, `ATT-9865`).
 *
 * Enforces:
 * - UTF-8 and UTF-16LE/BE (BOM & BOM-less) `<!DOCTYPE`/`<!ENTITY` rejection plus post-parse
 *   `doc.doctype == null` enforcement on standalone `.xml` imports and every extracted `.xml` file.
 * - Strict Zip-Slip canonical containment (`canonicalPath.startsWith(rootCanonical + File.separator)`).
 * - Raw archive cap (`25 MiB`), extracted byte cap (`50 MiB`), entry count cap (`2,000`), and both
 *   per-entry and streaming aggregate compression-ratio zip-bomb guards.
 * - Atomic staging extraction with guaranteed cleanup on any error.
 */
internal object OfflineMapThemeArchiveImporter {
    private const val MAX_SUPPORTED_THEME_VERSION = 6
    private const val COPY_BUFFER_BYTES = 16 * 1024
    private const val HEADER_MARK_LIMIT = 8
    private const val ZIP_MAGIC_LEN = 4
    private const val MIN_ZIP_ARCHIVE_BYTES = 4L
    private const val ZIP_MAGIC_BYTE_0: Byte = 0x50
    private const val ZIP_MAGIC_BYTE_1: Byte = 0x4B
    private const val ZIP_MAGIC_BYTE_2_LOCAL: Byte = 0x03
    private const val ZIP_MAGIC_BYTE_2_EMPTY: Byte = 0x05
    private const val ZIP_MAGIC_BYTE_3_LOCAL: Byte = 0x04
    private const val ZIP_MAGIC_BYTE_3_EMPTY: Byte = 0x06
    private const val ZIP_MAGIC_IDX_2 = 2
    private const val ZIP_MAGIC_IDX_3 = 3
    private const val UTF16_BOM_FE: Byte = 0xFE.toByte()
    private const val UTF16_BOM_FF: Byte = 0xFF.toByte()
    private const val UTF16_DETECT_SAMPLE_BYTES = 64
    private const val ZERO_BYTE: Byte = 0

    private val FORBIDDEN_XML_CONSTRUCTS = Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

    fun validateThemeXml(xmlBytes: ByteArray): Boolean {
        val root = parseSafeXmlRoot(xmlBytes) ?: return false
        return isValidRenderThemeElement(root)
    }

    fun isXxeSafeXml(xmlBytes: ByteArray): Boolean = parseSafeXmlRoot(xmlBytes) != null

    fun importThemeStream(
        context: Context?,
        displayNameHint: String?,
        openInputStream: () -> InputStream?,
        limits: ZipThemeImportLimits,
        onActivated: () -> Unit
    ): OfflineThemeImportResult {
        val themesDir = ensureWritableThemesDirectory(context)
        val rawInput = if (themesDir != null) openInputStream() else null
        return when {
            themesDir == null -> OfflineThemeImportResult.ReadError("Themes storage unavailable")
            rawInput == null -> OfflineThemeImportResult.ReadError("Unable to open theme input stream")
            else -> {
                val buffered = BufferedInputStream(rawInput, COPY_BUFFER_BYTES)
                if (isZipThemeStream(buffered, displayNameHint)) {
                    importCustomZipArchive(context, themesDir, displayNameHint, buffered, limits, onActivated)
                } else {
                    importStandaloneXmlTheme(context, themesDir, displayNameHint, buffered, onActivated)
                }
            }
        }
    }

    fun sanitizeZipEntryPath(rawEntryName: String?): String? {
        val normalized = rawEntryName?.takeUnless { it.contains('\u0000') }?.replace('\\', '/')
        val validNormalized = normalized?.takeIf {
            !it.startsWith("/") && !(it.length >= 2 && it[1] == ':')
        }
        val segments = validNormalized?.split('/')
        return if (segments == null || segments.any { it == ".." }) {
            null
        } else {
            segments.filter { it.isNotEmpty() && it != "." }.joinToString("/")
        }
    }

    private fun ensureWritableThemesDirectory(context: Context?): File? {
        val dir = OfflineMapStorage.getThemesDirectory(context, createIfMissing = true)
        return dir?.takeIf { it.exists() || it.mkdirs() }
    }

    private fun isZipThemeStream(buffered: BufferedInputStream, displayNameHint: String?): Boolean {
        buffered.mark(HEADER_MARK_LIMIT)
        val header = ByteArray(ZIP_MAGIC_LEN)
        val headerRead = readUpTo(buffered, header)
        buffered.reset()
        val hasZipMagic = headerRead >= ZIP_MAGIC_LEN &&
            header[0] == ZIP_MAGIC_BYTE_0 &&
            header[1] == ZIP_MAGIC_BYTE_1 &&
            (header[ZIP_MAGIC_IDX_2] == ZIP_MAGIC_BYTE_2_LOCAL ||
                header[ZIP_MAGIC_IDX_2] == ZIP_MAGIC_BYTE_2_EMPTY) &&
            (header[ZIP_MAGIC_IDX_3] == ZIP_MAGIC_BYTE_3_LOCAL ||
                header[ZIP_MAGIC_IDX_3] == ZIP_MAGIC_BYTE_3_EMPTY)
        val isZipHint = displayNameHint?.trim()?.endsWith(
            OfflineMapStorage.THEME_ARCHIVE_EXTENSION,
            ignoreCase = true
        ) == true
        return hasZipMagic || isZipHint
    }

    private fun copyStreamWithByteCap(
        inputStream: InputStream,
        destFile: File,
        maxBytes: Long
    ): StreamCopyOutcome = inputStream.use { source ->
        FileOutputStream(destFile).use { output ->
            drainBounded(source, output, maxBytes)
        }
    }

    private fun drainBounded(
        source: InputStream,
        output: FileOutputStream,
        maxBytes: Long
    ): StreamCopyOutcome {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var totalRead = 0L
        var exceeded = false
        var read = source.read(buffer)
        while (read >= 0 && !exceeded) {
            if (read > 0) {
                totalRead += read
                exceeded = totalRead > maxBytes
                if (!exceeded) {
                    output.write(buffer, 0, read)
                }
            }
            read = if (exceeded) -1 else source.read(buffer)
        }
        if (!exceeded) {
            output.fd.sync()
        }
        return if (exceeded) StreamCopyOutcome.TooLarge else StreamCopyOutcome.Copied(totalRead)
    }

    private fun importStandaloneXmlTheme(
        context: Context?,
        themesDir: File,
        displayNameHint: String?,
        inputStream: InputStream,
        onActivated: () -> Unit
    ): OfflineThemeImportResult {
        val safeName = OfflineMapStorage.sanitizeThemeFileName(displayNameHint)
        val targetFile = File(themesDir, safeName)
        if (!OfflineMapStorage.isInsideAnyDirectory(targetFile, listOf(themesDir))) {
            runCatching { inputStream.close() }
            return OfflineThemeImportResult.ReadError("Target path escaped themes directory")
        }

        val partFile = File(
            themesDir,
            "$safeName.${System.nanoTime()}${OfflineMapStorage.PART_FILE_EXTENSION}"
        )
        return try {
            finalizeStandaloneXmlImport(context, safeName, partFile, targetFile, inputStream, onActivated)
        } catch (e: IOException) {
            OfflineThemeImportResult.ReadError(e.message)
        } catch (e: SecurityException) {
            OfflineThemeImportResult.ReadError(e.message)
        } catch (e: IllegalArgumentException) {
            OfflineThemeImportResult.ReadError(e.message)
        } finally {
            partFile.delete()
        }
    }

    private fun finalizeStandaloneXmlImport(
        context: Context?,
        safeName: String,
        partFile: File,
        targetFile: File,
        inputStream: InputStream,
        onActivated: () -> Unit
    ): OfflineThemeImportResult {
        val outcome = copyStreamWithByteCap(
            inputStream,
            partFile,
            OfflineMapThemeManager.MAX_CUSTOM_THEME_BYTES
        )
        return when {
            outcome is StreamCopyOutcome.TooLarge -> OfflineThemeImportResult.FileTooLarge
            outcome is StreamCopyOutcome.Copied &&
                (outcome.bytes <= 0L || !OfflineMapThemeManager.validateThemeXml(partFile)) ->
                OfflineThemeImportResult.InvalidXml
            !OfflineMapRepository.atomicReplaceFile(partFile, targetFile) ->
                OfflineThemeImportResult.ReadError("Unable to finalize custom theme file")
            else -> OfflineMapThemeManager.activateImportedTheme(context, safeName, onActivated)
        }
    }

    private fun importCustomZipArchive(
        context: Context?,
        themesDir: File,
        displayNameHint: String?,
        inputStream: InputStream,
        limits: ZipThemeImportLimits,
        onActivated: () -> Unit
    ): OfflineThemeImportResult {
        val slug = OfflineMapStorage.sanitizeThemePackageSlug(displayNameHint)
        val nonce = System.nanoTime()
        val zipPartFile = File(themesDir, ".import_${slug}_$nonce.zip${OfflineMapStorage.PART_FILE_EXTENSION}")
        val stagingDir = File(themesDir, ".staging_${slug}_$nonce")
        return try {
            val copyOutcome = copyStreamWithByteCap(inputStream, zipPartFile, limits.maxRawBytes)
            val stagingResult = when {
                copyOutcome is StreamCopyOutcome.TooLarge ->
                    ZipStagingOutcome.Failed(OfflineThemeImportResult.FileTooLarge)
                copyOutcome is StreamCopyOutcome.Copied && copyOutcome.bytes < MIN_ZIP_ARCHIVE_BYTES ->
                    ZipStagingOutcome.Failed(OfflineThemeImportResult.InvalidXml)
                !stagingDir.mkdirs() ->
                    ZipStagingOutcome.Failed(
                        OfflineThemeImportResult.ReadError("Unable to create theme staging directory")
                    )
                else -> extractZipToStaging(zipPartFile, stagingDir, limits)
            }
            finalizeZipStaging(context, themesDir, slug, stagingDir, stagingResult, onActivated)
        } catch (_: ZipException) {
            OfflineThemeImportResult.InvalidXml
        } catch (_: EOFException) {
            OfflineThemeImportResult.InvalidXml
        } catch (e: IOException) {
            OfflineThemeImportResult.ReadError(e.message)
        } catch (e: SecurityException) {
            OfflineThemeImportResult.ReadError(e.message)
        } catch (e: IllegalArgumentException) {
            OfflineThemeImportResult.ReadError(e.message)
        } finally {
            zipPartFile.delete()
            if (stagingDir.exists()) {
                stagingDir.deleteRecursively()
            }
        }
    }

    private fun finalizeZipStaging(
        context: Context?,
        themesDir: File,
        slug: String,
        stagingDir: File,
        stagingResult: ZipStagingOutcome,
        onActivated: () -> Unit
    ): OfflineThemeImportResult = when (stagingResult) {
        is ZipStagingOutcome.Failed -> stagingResult.result
        is ZipStagingOutcome.Extracted -> when (val audit = auditExtractedXmlFiles(stagingResult.xmlFiles, slug)) {
            is XmlAuditOutcome.Failed -> audit.result
            is XmlAuditOutcome.Valid ->
                commitExtractedThemePackage(context, themesDir, slug, stagingDir, audit.primaryRelPath, onActivated)
        }
    }

    private fun extractZipToStaging(
        zipPartFile: File,
        stagingDir: File,
        limits: ZipThemeImportLimits
    ): ZipStagingOutcome {
        val stagingCanonical = stagingDir.canonicalPath
        val stagingPrefix = if (stagingCanonical.endsWith(File.separator)) {
            stagingCanonical
        } else {
            "$stagingCanonical${File.separator}"
        }
        val ctx = ZipStagingContext(
            stagingDir = stagingDir,
            stagingCanonical = stagingCanonical,
            stagingPrefix = stagingPrefix,
            rawArchiveBytes = zipPartFile.length().coerceAtLeast(1L),
            limits = limits,
            buffer = ByteArray(COPY_BUFFER_BYTES)
        )
        var entryCount = 0
        var failure: OfflineThemeImportResult? = null

        ZipInputStream(BufferedInputStream(FileInputStream(zipPartFile), COPY_BUFFER_BYTES)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null && failure == null) {
                entryCount++
                failure = if (entryCount > limits.maxEntries) {
                    OfflineThemeImportResult.FileTooLarge
                } else {
                    processZipEntry(entry, zis, ctx)
                }
                zis.closeEntry()
                entry = if (failure == null) zis.nextEntry else null
            }
        }

        val finalFailure = failure
            ?: if (entryCount == 0 || ctx.extractedXmlFiles.isEmpty()) OfflineThemeImportResult.InvalidXml else null
        return if (finalFailure != null) {
            ZipStagingOutcome.Failed(finalFailure)
        } else {
            ZipStagingOutcome.Extracted(ctx.extractedXmlFiles)
        }
    }

    private fun processZipEntry(
        entry: ZipEntry,
        zis: ZipInputStream,
        ctx: ZipStagingContext
    ): OfflineThemeImportResult? {
        val cleanRelPath = sanitizeZipEntryPath(entry.name) ?: return OfflineThemeImportResult.InvalidXml
        val outFile = if (cleanRelPath.isEmpty() || isMacOsMetadataPath(cleanRelPath)) {
            null
        } else {
            File(ctx.stagingDir, cleanRelPath)
        }
        return when {
            outFile == null -> null
            !isWithinCanonicalPrefix(outFile, ctx.stagingCanonical, ctx.stagingPrefix) ->
                OfflineThemeImportResult.InvalidXml
            entry.isDirectory ->
                if (outFile.exists() || outFile.mkdirs()) {
                    null
                } else {
                    OfflineThemeImportResult.ReadError("Unable to create theme subdirectory")
                }
            else -> extractZipFileEntry(entry, zis, outFile, cleanRelPath, ctx)
        }
    }

    private fun extractZipFileEntry(
        entry: ZipEntry,
        zis: ZipInputStream,
        outFile: File,
        cleanRelPath: String,
        ctx: ZipStagingContext
    ): OfflineThemeImportResult? {
        val parent = outFile.parentFile
        val parentInvalid = parent != null && !isWithinCanonicalPrefix(parent, ctx.stagingCanonical, ctx.stagingPrefix)
        val parentCreateFailed = !parentInvalid && parent != null && !parent.exists() && !parent.mkdirs()
        return when {
            parentInvalid -> OfflineThemeImportResult.InvalidXml
            parentCreateFailed -> OfflineThemeImportResult.ReadError("Unable to create theme parent directory")
            else -> {
                val streamError = writeZipEntryContent(entry, zis, outFile, ctx)
                if (streamError == null &&
                    cleanRelPath.endsWith(OfflineMapStorage.THEME_FILE_EXTENSION, ignoreCase = true)
                ) {
                    ctx.extractedXmlFiles.add(cleanRelPath to outFile)
                }
                streamError
            }
        }
    }

    private fun writeZipEntryContent(
        entry: ZipEntry,
        zis: ZipInputStream,
        outFile: File,
        ctx: ZipStagingContext
    ): OfflineThemeImportResult? = FileOutputStream(outFile).use { out ->
        drainZipEntry(entry, zis, out, ctx)
    }

    private fun drainZipEntry(
        entry: ZipEntry,
        zis: ZipInputStream,
        out: FileOutputStream,
        ctx: ZipStagingContext
    ): OfflineThemeImportResult? {
        var entryBytes = 0L
        var tooLarge = false
        val compressedSize = entry.compressedSize
        var read = zis.read(ctx.buffer)
        while (read >= 0 && !tooLarge) {
            if (read > 0) {
                entryBytes += read
                tooLarge = !ctx.recordBytes(read.toLong()) ||
                    isZipBombRatio(entryBytes, compressedSize, ctx)
                if (!tooLarge) {
                    out.write(ctx.buffer, 0, read)
                }
            }
            read = if (tooLarge) -1 else zis.read(ctx.buffer)
        }
        return if (tooLarge) OfflineThemeImportResult.FileTooLarge else null
    }

    private fun isZipBombRatio(
        entryBytes: Long,
        compressedSize: Long,
        ctx: ZipStagingContext
    ): Boolean {
        val minBytes = ctx.limits.bombRatioMinBytes
        val perEntryBomb = compressedSize > 0L &&
            entryBytes > minBytes &&
            entryBytes > compressedSize * OfflineMapThemeManager.MAX_ZIP_COMPRESSION_RATIO
        val aggregateBomb = ctx.totalExtractedBytes > minBytes &&
            ctx.totalExtractedBytes > ctx.rawArchiveBytes * OfflineMapThemeManager.MAX_ZIP_COMPRESSION_RATIO
        return perEntryBomb || aggregateBomb
    }

    private fun auditExtractedXmlFiles(
        extractedXmlFiles: List<Pair<String, File>>,
        slug: String
    ): XmlAuditOutcome {
        val validRenderThemes = mutableListOf<String>()
        var failure: OfflineThemeImportResult? = null
        val iterator = extractedXmlFiles.iterator()
        while (iterator.hasNext() && failure == null) {
            val (relPath, xmlFile) = iterator.next()
            if (xmlFile.length() > OfflineMapThemeManager.MAX_CUSTOM_THEME_BYTES) {
                failure = OfflineThemeImportResult.FileTooLarge
            } else {
                val root = parseSafeXmlRoot(xmlFile.readBytes())
                if (root == null) {
                    failure = OfflineThemeImportResult.InvalidXml
                } else if (isValidRenderThemeElement(root)) {
                    validRenderThemes.add(relPath)
                }
            }
        }
        val finalFailure = failure ?: if (validRenderThemes.isEmpty()) OfflineThemeImportResult.InvalidXml else null
        return if (finalFailure != null) {
            XmlAuditOutcome.Failed(finalFailure)
        } else {
            XmlAuditOutcome.Valid(selectPrimaryThemeXml(validRenderThemes, slug))
        }
    }

    private fun commitExtractedThemePackage(
        context: Context?,
        themesDir: File,
        slug: String,
        stagingDir: File,
        selectedRelPath: String,
        onActivated: () -> Unit
    ): OfflineThemeImportResult {
        val packageDirName = if (!File(themesDir, slug).exists()) slug else "${slug}_${System.currentTimeMillis()}"
        val targetPackageDir = File(themesDir, packageDirName)
        return when {
            !OfflineMapStorage.isInsideAnyDirectory(targetPackageDir, listOf(themesDir)) ->
                OfflineThemeImportResult.ReadError("Target package path escaped themes directory")
            !stagingDir.renameTo(targetPackageDir) ->
                OfflineThemeImportResult.ReadError("Unable to finalize extracted theme package")
            else -> OfflineMapThemeManager.activateImportedTheme(
                context,
                "$packageDirName/$selectedRelPath",
                onActivated
            )
        }
    }

    private fun isWithinCanonicalPrefix(file: File, canonicalRoot: String, rootPrefix: String): Boolean {
        val canonical = file.canonicalPath
        return canonical == canonicalRoot || canonical.startsWith(rootPrefix)
    }

    private fun isValidRenderThemeElement(root: Element): Boolean {
        val rootName = (root.localName ?: root.tagName).lowercase(Locale.ROOT)
        val versionAttr = root.getAttribute("version")?.trim()
        val versionValid = versionAttr.isNullOrEmpty() ||
            (versionAttr.toIntOrNull()?.let { it in 1..MAX_SUPPORTED_THEME_VERSION } == true)
        return rootName == "rendertheme" && versionValid
    }

    private fun isMacOsMetadataPath(cleanRelPath: String): Boolean {
        val segments = cleanRelPath.split('/')
        val isMacOsRoot = segments.firstOrNull().equals("__MACOSX", ignoreCase = true)
        val leaf = segments.lastOrNull().orEmpty()
        return isMacOsRoot || leaf.startsWith("._") || leaf.equals(".DS_Store", ignoreCase = true)
    }

    private fun selectPrimaryThemeXml(candidates: List<String>, archiveSlug: String): String {
        return candidates.sortedWith(
            compareBy<String>(
                { path -> path.count { it == '/' } },
                { path ->
                    val stem = path.substringAfterLast('/')
                        .removeSuffix(OfflineMapStorage.THEME_FILE_EXTENSION)
                        .lowercase(Locale.ROOT)
                    if (stem == archiveSlug || stem.startsWith(archiveSlug) || archiveSlug.startsWith(stem)) 0 else 1
                },
                { it.lowercase(Locale.ROOT) }
            )
        ).first()
    }

    private fun parseSafeXmlRoot(xmlBytes: ByteArray): Element? {
        val sizeValid = xmlBytes.isNotEmpty() && xmlBytes.size.toLong() <= OfflineMapThemeManager.MAX_CUSTOM_THEME_BYTES
        val xxeSafe = sizeValid && !containsForbiddenXmlConstructs(xmlBytes)
        return if (!xxeSafe) {
            null
        } else {
            try {
                val factory = DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                    isExpandEntityReferences = false
                    isXIncludeAware = false
                    setFeatureQuietly("http://apache.org/xml/features/disallow-doctype-decl", true)
                    setFeatureQuietly("http://xml.org/sax/features/external-general-entities", false)
                    setFeatureQuietly("http://xml.org/sax/features/external-parameter-entities", false)
                    setFeatureQuietly("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                }
                val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
                if (doc.doctype != null) null else doc.documentElement
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun containsForbiddenXmlConstructs(xmlBytes: ByteArray): Boolean {
        val detectedCharset = detectXmlCharset(xmlBytes)
        val decoded = String(xmlBytes, detectedCharset)
        val utf8 = if (detectedCharset == StandardCharsets.UTF_8) {
            decoded
        } else {
            String(xmlBytes, StandardCharsets.UTF_8)
        }
        return FORBIDDEN_XML_CONSTRUCTS.containsMatchIn(decoded) ||
            FORBIDDEN_XML_CONSTRUCTS.containsMatchIn(utf8)
    }

    private fun detectXmlCharset(xmlBytes: ByteArray): Charset {
        val hasBeBom = xmlBytes.size >= 2 && xmlBytes[0] == UTF16_BOM_FE && xmlBytes[1] == UTF16_BOM_FF
        val hasLeBom = xmlBytes.size >= 2 && xmlBytes[0] == UTF16_BOM_FF && xmlBytes[1] == UTF16_BOM_FE
        return when {
            hasBeBom -> StandardCharsets.UTF_16BE
            hasLeBom -> StandardCharsets.UTF_16LE
            else -> detectBomlessUtf16Charset(xmlBytes) ?: StandardCharsets.UTF_8
        }
    }

    private fun detectBomlessUtf16Charset(xmlBytes: ByteArray): Charset? {
        val sampleLen = minOf(xmlBytes.size, UTF16_DETECT_SAMPLE_BYTES) and 1.inv()
        val pairs = sampleLen / 2
        var evenNulls = 0
        var oddNulls = 0
        var idx = 0
        while (idx < sampleLen) {
            if (xmlBytes[idx] == ZERO_BYTE) evenNulls++
            if (xmlBytes[idx + 1] == ZERO_BYTE) oddNulls++
            idx += 2
        }
        return when {
            pairs < 2 -> null
            evenNulls > oddNulls && evenNulls * 2 >= pairs -> StandardCharsets.UTF_16BE
            oddNulls > evenNulls && oddNulls * 2 >= pairs -> StandardCharsets.UTF_16LE
            else -> null
        }
    }

    private fun readUpTo(stream: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = stream.read(dest, total, dest.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun DocumentBuilderFactory.setFeatureQuietly(feature: String, value: Boolean) {
        try {
            setFeature(feature, value)
        } catch (_: Throwable) {
            // Android Expat parser does not support all Apache Xerces feature flags;
            // pre-parse UTF-8/UTF-16 FORBIDDEN_XML_CONSTRUCTS + post-parse doc.doctype == null block XXE.
        }
    }
}
