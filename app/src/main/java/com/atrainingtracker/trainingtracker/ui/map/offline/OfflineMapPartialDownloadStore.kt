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

import java.io.File
import java.io.FileOutputStream

/**
 * Sidecar metadata persisted alongside `<file>.part` to validate safe HTTP `Range` (`206`)
 * resume across transient interruptions and WorkManager retries (`REQ-MAP-072.5`, `ATT-9770`).
 */
internal data class OfflineMapPartialMeta(
    val url: String,
    val etag: String?,
    val lastModified: String?,
    val totalBytes: Long
)

/**
 * Parsed RFC 9110 `Content-Range: bytes <start>-<end>/<total>` response header for `206 Partial Content`.
 */
internal data class ParsedContentRange(
    val start: Long,
    val end: Long,
    val total: Long
)

/**
 * Pure-JVM persistence and RFC 9110 header validation helper for resumable offline-map `.part`
 * downloads (`REQ-MAP-072.5`, `ATT-9770`).
 */
internal object OfflineMapPartialDownloadStore {
    private const val MAX_META_FILE_BYTES = 16 * 1024L
    private const val SERIALIZE_BUFFER_INITIAL_CAPACITY = 192
    private const val ESCAPE_EXTRA_CAPACITY = 8
    private const val NULL_LITERAL_LENGTH = 4
    private const val CONTENT_RANGE_TOTAL_GROUP = 3
    private val CONTENT_RANGE_REGEX = Regex(
        pattern = """^\s*bytes\s+(\d+)-(\d+)/(\d+)\s*$""",
        option = RegexOption.IGNORE_CASE
    )
    private val UNSATISFIABLE_RANGE_REGEX = Regex(
        pattern = """^\s*bytes\s+\*/(\d+)\s*$""",
        option = RegexOption.IGNORE_CASE
    )

    fun partFileFor(mapsDir: File, safeFileName: String): File =
        File(mapsDir, "$safeFileName${OfflineMapStorage.PART_FILE_EXTENSION}")

    fun metaFileFor(mapsDir: File, safeFileName: String): File =
        File(mapsDir, "$safeFileName${OfflineMapStorage.PART_META_FILE_EXTENSION}")

    fun deletePartialArtifacts(mapsDir: File, safeFileName: String) {
        if (safeFileName.isBlank()) return
        val sanitized = OfflineMapStorage.sanitizeMapFileName(safeFileName)
        val partFile = partFileFor(mapsDir, sanitized)
        val metaFile = metaFileFor(mapsDir, sanitized)
        val contained = OfflineMapStorage.isInsideAnyDirectory(partFile, listOf(mapsDir)) &&
            OfflineMapStorage.isInsideAnyDirectory(metaFile, listOf(mapsDir))
        if (contained) {
            deletePartialArtifacts(partFile, metaFile)
        }
    }

    fun deletePartialArtifacts(partFile: File, metaFile: File) {
        runCatching { if (partFile.exists()) partFile.delete() }
        runCatching { if (metaFile.exists()) metaFile.delete() }
    }

    /**
     * Selects a strong RFC 9110 §13.1.5 `If-Range` validator from [meta]:
     * prefers a strong `ETag` (strictly rejecting weak `W/"..."` / `w/"..."` tags),
     * falling back to a non-blank `Last-Modified` HTTP-date; returns `null` if neither is valid.
     */
    fun selectIfRangeValidator(meta: OfflineMapPartialMeta?): String? =
        meta?.let { m ->
            normalizeStrongEtag(m.etag) ?: m.lastModified?.trim()?.takeIf { it.isNotEmpty() }
        }

    fun isWeakEtag(etag: String?): Boolean {
        val trimmed = etag?.trim() ?: return false
        return trimmed.startsWith("W/", ignoreCase = true)
    }

    fun normalizeStrongEtag(etag: String?): String? =
        etag?.trim()?.takeIf { it.isNotEmpty() && !isWeakEtag(it) }

    /**
     * Parses `Content-Range: bytes <start>-<end>/<total>` for `206 Partial Content`.
     * Rejects wildcard totals (`*`), inverted ranges, or invalid bounds (`start < 0`, `end < start`, `total <= end`).
     */
    fun parseContentRange(header: String?): ParsedContentRange? {
        val match = header?.takeIf { it.isNotBlank() }?.let { CONTENT_RANGE_REGEX.matchEntire(it) }
        val start = match?.groupValues?.get(1)?.toLongOrNull()
        val end = match?.groupValues?.get(2)?.toLongOrNull()
        val total = match?.groupValues?.get(CONTENT_RANGE_TOTAL_GROUP)?.toLongOrNull()
        val valid = start != null && end != null && total != null &&
            start >= 0L && end >= start && total > end
        return if (valid) ParsedContentRange(start = start, end = end, total = total) else null
    }

    /**
     * Parses `Content-Range` unsatisfiable-range header (`bytes <wildcard>/<total>`) from an HTTP
     * `416 Range Not Satisfiable` response. Returns `-1L` if absent or unparseable.
     */
    fun parseUnsatisfiableTotal(header: String?): Long {
        val total = header?.takeIf { it.isNotBlank() }
            ?.let { UNSATISFIABLE_RANGE_REGEX.matchEntire(it) }
            ?.groupValues?.get(1)
            ?.toLongOrNull()
        return if (total != null && total > 0L) total else -1L
    }

    /**
     * Verifies that a `206 Partial Content` response's validator matches the persisted [meta]
     * so bytes from two different upstream file revisions are never spliced together.
     */
    fun isMatchingValidator(
        meta: OfflineMapPartialMeta,
        responseEtag: String?,
        responseLastModified: String?
    ): Boolean {
        val expectedStrongEtag = normalizeStrongEtag(meta.etag)
        return if (expectedStrongEtag != null) {
            normalizeStrongEtag(responseEtag) == expectedStrongEtag
        } else {
            val expectedLastModified = meta.lastModified?.trim()?.takeIf { it.isNotEmpty() }
            val actualLastModified = responseLastModified?.trim()?.takeIf { it.isNotEmpty() }
            expectedLastModified != null && actualLastModified == expectedLastModified
        }
    }

    fun writeMeta(metaFile: File, meta: OfflineMapPartialMeta): Boolean =
        writeMetaInternal(metaFile, meta)

    internal fun writeMetaInternal(
        metaFile: File,
        meta: OfflineMapPartialMeta,
        renameOp: (File, File) -> Boolean = { src, dst -> src.renameTo(dst) }
    ): Boolean {
        val tmpFile = File(metaFile.parentFile, "${metaFile.name}.tmp")
        return try {
            val json = serializeMetaJson(meta)
            FileOutputStream(tmpFile).use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            renameOp(tmpFile, metaFile) || swapMetaWithBackup(tmpFile, metaFile, renameOp)
        } catch (_: Exception) {
            false
        } finally {
            if (tmpFile.exists()) tmpFile.delete()
        }
    }

    private fun swapMetaWithBackup(
        tmpFile: File,
        metaFile: File,
        renameOp: (File, File) -> Boolean
    ): Boolean = if (!metaFile.exists()) {
        false
    } else {
        val backupFile = File(metaFile.parentFile, "${metaFile.name}.bak")
        val clearedStale = !backupFile.exists() || backupFile.delete()
        if (!clearedStale || !renameOp(metaFile, backupFile)) {
            false
        } else if (renameOp(tmpFile, metaFile)) {
            backupFile.delete()
            true
        } else {
            renameOp(backupFile, metaFile)
            false
        }
    }

    fun readMeta(metaFile: File): OfflineMapPartialMeta? {
        val validSize = metaFile.isFile && metaFile.length() in 1L..MAX_META_FILE_BYTES
        return if (validSize) {
            runCatching { parseMetaJson(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else {
            null
        }
    }

    internal fun serializeMetaJson(meta: OfflineMapPartialMeta): String {
        val sb = StringBuilder(SERIALIZE_BUFFER_INITIAL_CAPACITY)
        sb.append('{')
        sb.append("\"url\":\"").append(escapeJson(meta.url)).append('"')
        if (meta.etag != null) {
            sb.append(",\"etag\":\"").append(escapeJson(meta.etag)).append('"')
        } else {
            sb.append(",\"etag\":null")
        }
        if (meta.lastModified != null) {
            sb.append(",\"lastModified\":\"").append(escapeJson(meta.lastModified)).append('"')
        } else {
            sb.append(",\"lastModified\":null")
        }
        sb.append(",\"totalBytes\":").append(meta.totalBytes)
        sb.append('}')
        return sb.toString()
    }

    internal fun parseMetaJson(raw: String): OfflineMapPartialMeta? {
        val trimmed = raw.trim()
        val fields = if (trimmed.startsWith('{') && trimmed.endsWith('}')) {
            parseJsonObjectFields(trimmed, start = 1, end = trimmed.length - 1)
        } else {
            null
        }
        val url = (fields?.get("url") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        return if (fields != null && url != null) {
            OfflineMapPartialMeta(
                url = url,
                etag = fields["etag"] as? String,
                lastModified = fields["lastModified"] as? String,
                totalBytes = (fields["totalBytes"] as? Long) ?: -1L
            )
        } else {
            null
        }
    }

    private fun parseJsonObjectFields(
        trimmed: String,
        start: Int,
        end: Int
    ): Map<String, Any?>? {
        val fields = LinkedHashMap<String, Any?>()
        var idx = start
        var valid = true
        while (idx < end && valid) {
            idx = skipWhitespace(trimmed, idx, end)
            if (idx >= end) {
                idx = end
            } else if (trimmed[idx] == ',') {
                idx++
            } else {
                val nextIdx = readJsonEntry(trimmed, idx, end, fields)
                if (nextIdx < 0) {
                    valid = false
                } else {
                    idx = nextIdx
                }
            }
        }
        return if (valid) fields else null
    }

    private fun readJsonEntry(
        trimmed: String,
        startIdx: Int,
        end: Int,
        fields: MutableMap<String, Any?>
    ): Int {
        val keyResult = readJsonString(trimmed, startIdx, end)
        val colonIdx = keyResult?.let { skipWhitespace(trimmed, it.second, end) } ?: -1
        val hasColon = keyResult != null && colonIdx in 0 until end && trimmed[colonIdx] == ':'
        val valueIdx = if (hasColon) skipWhitespace(trimmed, colonIdx + 1, end) else -1
        val valueResult = if (valueIdx in 0 until end) readJsonValue(trimmed, valueIdx, end) else null
        return if (keyResult != null && valueResult != null) {
            fields[keyResult.first] = valueResult.first
            valueResult.second
        } else {
            -1
        }
    }

    private fun readJsonValue(trimmed: String, idx: Int, end: Int): Pair<Any?, Int>? = when {
        trimmed[idx] == '"' -> readJsonString(trimmed, idx, end)
        trimmed.startsWith("null", idx) -> null to (idx + NULL_LITERAL_LENGTH)
        trimmed[idx] == '-' || trimmed[idx].isDigit() -> readJsonLong(trimmed, idx, end)
        else -> null
    }

    private fun readJsonLong(trimmed: String, startIdx: Int, end: Int): Pair<Long, Int>? {
        var idx = startIdx
        if (trimmed[idx] == '-') idx++
        while (idx < end && trimmed[idx].isDigit()) idx++
        val num = trimmed.substring(startIdx, idx).toLongOrNull()
        return num?.let { it to idx }
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + ESCAPE_EXTRA_CAPACITY)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun skipWhitespace(s: String, start: Int, end: Int): Int {
        var i = start
        while (i < end && s[i].isWhitespace()) i++
        return i
    }

    private fun readJsonString(s: String, start: Int, end: Int): Pair<String, Int>? {
        if (start >= end || s[start] != '"') return null
        val sb = StringBuilder()
        var i = start + 1
        var closingIdx = -1
        var invalid = false
        while (i < end && closingIdx < 0 && !invalid) {
            val ch = s[i]
            when {
                ch == '"' -> closingIdx = i + 1
                ch == '\\' -> {
                    i++
                    if (i >= end) {
                        invalid = true
                    } else {
                        sb.append(decodeJsonEscape(s[i]))
                        i++
                    }
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return if (closingIdx >= 0) sb.toString() to closingIdx else null
    }

    private fun decodeJsonEscape(esc: Char): Char = when (esc) {
        '"', '\\', '/' -> esc
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        else -> esc
    }
}
