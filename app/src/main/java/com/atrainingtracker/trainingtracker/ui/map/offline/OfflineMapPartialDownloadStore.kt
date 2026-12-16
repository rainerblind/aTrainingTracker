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
        if (!OfflineMapStorage.isInsideAnyDirectory(partFile, listOf(mapsDir))) return
        if (!OfflineMapStorage.isInsideAnyDirectory(metaFile, listOf(mapsDir))) return
        deletePartialArtifacts(partFile, metaFile)
    }

    fun deletePartialArtifacts(partFile: File, metaFile: File) {
        try {
            if (partFile.exists()) partFile.delete()
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
        try {
            if (metaFile.exists()) metaFile.delete()
        } catch (_: Throwable) {
            // Best-effort cleanup
        }
    }

    /**
     * Selects a strong RFC 9110 §13.1.5 `If-Range` validator from [meta]:
     * prefers a strong `ETag` (strictly rejecting weak `W/"..."` / `w/"..."` tags),
     * falling back to a non-blank `Last-Modified` HTTP-date; returns `null` if neither is valid.
     */
    fun selectIfRangeValidator(meta: OfflineMapPartialMeta?): String? {
        if (meta == null) return null
        val strongEtag = normalizeStrongEtag(meta.etag)
        if (strongEtag != null) return strongEtag
        val lastModified = meta.lastModified?.trim()?.takeIf { it.isNotEmpty() }
        return lastModified
    }

    fun isWeakEtag(etag: String?): Boolean {
        val trimmed = etag?.trim() ?: return false
        return trimmed.startsWith("W/", ignoreCase = true)
    }

    fun normalizeStrongEtag(etag: String?): String? {
        val trimmed = etag?.trim() ?: return null
        if (trimmed.isEmpty() || isWeakEtag(trimmed)) return null
        return trimmed
    }

    /**
     * Parses `Content-Range: bytes <start>-<end>/<total>` for `206 Partial Content`.
     * Rejects wildcard totals (`*`), inverted ranges, or invalid bounds (`start < 0`, `end < start`, `total <= end`).
     */
    fun parseContentRange(header: String?): ParsedContentRange? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.matchEntire(header) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (start < 0L || end < start || total <= end) return null
        return ParsedContentRange(start = start, end = end, total = total)
    }

    /**
     * Parses `Content-Range` unsatisfiable-range header (`bytes <wildcard>/<total>`) from an HTTP
     * `416 Range Not Satisfiable` response. Returns `-1L` if absent or unparseable.
     */
    fun parseUnsatisfiableTotal(header: String?): Long {
        if (header.isNullOrBlank()) return -1L
        val match = UNSATISFIABLE_RANGE_REGEX.matchEntire(header) ?: return -1L
        val total = match.groupValues[1].toLongOrNull() ?: return -1L
        return if (total > 0L) total else -1L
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
        if (expectedStrongEtag != null) {
            val actualStrongEtag = normalizeStrongEtag(responseEtag)
            return actualStrongEtag != null && actualStrongEtag == expectedStrongEtag
        }
        val expectedLastModified = meta.lastModified?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val actualLastModified = responseLastModified?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return actualLastModified == expectedLastModified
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
        if (!metaFile.isFile || metaFile.length() <= 0L || metaFile.length() > 16 * 1024L) {
            return null
        }
        return try {
            parseMetaJson(metaFile.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            null
        }
    }

    internal fun serializeMetaJson(meta: OfflineMapPartialMeta): String {
        val sb = StringBuilder(192)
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
        if (!trimmed.startsWith('{') || !trimmed.endsWith('}')) return null
        val fields = LinkedHashMap<String, Any?>()
        var idx = 1
        val end = trimmed.length - 1
        while (idx < end) {
            idx = skipWhitespace(trimmed, idx, end)
            if (idx >= end) break
            if (trimmed[idx] == ',') {
                idx++
                continue
            }
            val keyResult = readJsonString(trimmed, idx, end) ?: return null
            val key = keyResult.first
            idx = skipWhitespace(trimmed, keyResult.second, end)
            if (idx >= end || trimmed[idx] != ':') return null
            idx = skipWhitespace(trimmed, idx + 1, end)
            if (idx >= end) return null
            when {
                trimmed[idx] == '"' -> {
                    val valueResult = readJsonString(trimmed, idx, end) ?: return null
                    fields[key] = valueResult.first
                    idx = valueResult.second
                }
                trimmed.startsWith("null", idx) -> {
                    fields[key] = null
                    idx += 4
                }
                trimmed[idx] == '-' || trimmed[idx].isDigit() -> {
                    val startNum = idx
                    if (trimmed[idx] == '-') idx++
                    while (idx < end && trimmed[idx].isDigit()) idx++
                    val num = trimmed.substring(startNum, idx).toLongOrNull() ?: return null
                    fields[key] = num
                }
                else -> return null
            }
        }
        val url = (fields["url"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val etag = fields["etag"] as? String
        val lastModified = fields["lastModified"] as? String
        val totalBytes = (fields["totalBytes"] as? Long) ?: -1L
        return OfflineMapPartialMeta(
            url = url,
            etag = etag,
            lastModified = lastModified,
            totalBytes = totalBytes
        )
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + 8)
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
        while (i < end) {
            val ch = s[i]
            if (ch == '"') {
                return sb.toString() to (i + 1)
            }
            if (ch == '\\') {
                i++
                if (i >= end) return null
                when (val esc = s[i]) {
                    '"', '\\', '/' -> sb.append(esc)
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(esc)
                }
            } else {
                sb.append(ch)
            }
            i++
        }
        return null
    }
}
