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
import android.os.StatFs
import java.io.File
import java.util.Locale

/**
 * Play-Store-compliant scoped directory & file-discovery helper for offline Mapsforge `.map` files
 * (`REQ-MAP-071.2`, `REQ-MAP-072.1`).
 *
 * Stores catalog downloads strictly in app-specific external storage
 * (`context.getExternalFilesDir("maps")`, falling back to internal `filesDir/maps`), requiring
 * **zero** runtime storage permissions on Android 10–15+, while seamlessly continuing to read any
 * pre-existing legacy `offline_maps/` files.
 */
object OfflineMapStorage {
    const val MAPS_DIR_NAME = "maps"
    const val OFFLINE_MAPS_DIR_NAME = "offline_maps"
    const val MAP_FILE_EXTENSION = ".map"
    const val PART_FILE_EXTENSION = ".part"
    const val PART_META_FILE_EXTENSION = ".part.meta"
    private const val FALLBACK_MAP_NAME = "offline_map.map"
    private const val MAX_SANITIZED_FILENAME_LEN = 128
    private const val MAX_SANITIZED_BASE_LEN = MAX_SANITIZED_FILENAME_LEN - MAP_FILE_EXTENSION.length
    private val INVALID_FILENAME_CHARS = Regex("[^A-Za-z0-9._-]")

    /**
     * Resolves the canonical Play-Store-compliant offline maps directory
     * (`getExternalFilesDir("maps")`, falling back to `filesDir/maps`).
     * Returns `null` on unmocked/empty JVM test contexts per `Coding Standards §5.5`.
     */
    @JvmStatic
    fun getMapsDirectory(context: Context?, createIfMissing: Boolean = false): File? {
        val mapsDir = context?.let(::resolveMapsDirInternal)
        if (mapsDir != null && createIfMissing && !mapsDir.exists()) {
            runCatching { mapsDir.mkdirs() }
        }
        return mapsDir
    }

    private fun resolveMapsDirInternal(context: Context): File? = runCatching {
        val appCtx = context.applicationContext ?: context
        val externalMaps = appCtx.getExternalFilesDir(MAPS_DIR_NAME)
        if (externalMaps != null && externalMaps.path.isNotBlank()) {
            externalMaps
        } else {
            appCtx.filesDir?.takeIf { it.path.isNotBlank() }?.let { File(it, MAPS_DIR_NAME) }
        }
    }.getOrNull()

    /**
     * Resolves the legacy `offline_maps/` directory (from `ATT-8175`) for read-only backward
     * compatibility during discovery and deletion.
     */
    @JvmStatic
    fun getLegacyMapsDirectory(context: Context?): File? = context?.let { ctx ->
        runCatching {
            val appCtx = ctx.applicationContext ?: ctx
            appCtx.getExternalFilesDir(null) ?: appCtx.filesDir
        }.getOrNull()
            ?.takeIf { it.path.isNotBlank() }
            ?.let { File(it, OFFLINE_MAPS_DIR_NAME) }
    }

    /**
     * Lists all readable, non-empty `*.map` files in [directory], deterministically sorted by
     * case-insensitive filename while ignoring partial downloads (`.tmp`, `.part`), hidden files,
     * subdirectories, and zero-byte placeholders.
     */
    @JvmStatic
    fun listInstalledMapFiles(directory: File?): List<File> {
        val children = if (directory != null && directory.exists() && directory.isDirectory) {
            runCatching { directory.listFiles() }.getOrNull()
        } else {
            null
        }
        return children
            ?.asSequence()
            ?.filter { file ->
                file.isFile &&
                    !file.name.startsWith(".") &&
                    file.name.endsWith(MAP_FILE_EXTENSION, ignoreCase = true) &&
                    file.canRead() &&
                    file.length() > 0L
            }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            ?.toList()
            .orEmpty()
    }

    /**
     * Lists all installed valid `*.map` files across the canonical `maps/` directory and any
     * legacy `offline_maps/` directory, deduplicated by lowercase filename (preferring `maps/`).
     */
    @JvmStatic
    fun listInstalledMapFiles(context: Context?): List<File> {
        val primary = listInstalledMapFiles(getMapsDirectory(context, createIfMissing = false))
        val legacy = listInstalledMapFiles(getLegacyMapsDirectory(context))
        if (legacy.isEmpty()) return primary
        val seen = LinkedHashMap<String, File>()
        for (file in primary) {
            seen[file.name.lowercase(Locale.ROOT)] = file
        }
        for (file in legacy) {
            val key = file.name.lowercase(Locale.ROOT)
            if (key !in seen) {
                seen[key] = file
            }
        }
        return seen.values.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    /**
     * Sanitizes an untrusted filename (from catalog or URL) against path traversal
     * (`../`, `/`, `\`, NUL) and enforces a `.map` extension.
     */
    @JvmStatic
    fun sanitizeMapFileName(rawName: String?): String {
        val cleaned = rawName
            ?.takeIf { it.isNotBlank() }
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.replace("\u0000", "")
            ?.trim()
            ?.trimStart('.')
            ?.let { INVALID_FILENAME_CHARS.replace(it, "_") }
            ?.replace(Regex("_+"), "_")
            ?.trim('_')
            .orEmpty()
        return if (cleaned.isBlank() || cleaned == MAP_FILE_EXTENSION) {
            FALLBACK_MAP_NAME
        } else {
            val withExt = if (cleaned.endsWith(MAP_FILE_EXTENSION, ignoreCase = true)) {
                cleaned.substring(0, cleaned.length - MAP_FILE_EXTENSION.length) + MAP_FILE_EXTENSION
            } else {
                "$cleaned$MAP_FILE_EXTENSION"
            }
            if (withExt.length > MAX_SANITIZED_FILENAME_LEN) {
                withExt.take(MAX_SANITIZED_BASE_LEN) + MAP_FILE_EXTENSION
            } else {
                withExt
            }
        }
    }

    /**
     * Verifies [target] resolves canonically inside one of the app-owned offline maps directories
     * to prevent path-traversal deletion outside scoped storage.
     */
    @JvmStatic
    fun isInsideAllowedMapsDirectory(context: Context?, target: File): Boolean {
        val allowedRoots = listOfNotNull(
            getMapsDirectory(context, createIfMissing = false),
            getLegacyMapsDirectory(context)
        )
        return isInsideAnyDirectory(target, allowedRoots)
    }

    /** Pure-JVM canonical containment check against [allowedDirectories]. */
    @JvmStatic
    fun isInsideAnyDirectory(target: File, allowedDirectories: List<File>): Boolean {
        val canonicalTarget = runCatching { target.canonicalPath }.getOrNull() ?: return false
        return allowedDirectories.any { root ->
            val canonicalRoot = runCatching { root.canonicalPath }.getOrNull()
            if (canonicalRoot == null) {
                false
            } else {
                val prefix = if (canonicalRoot.endsWith(File.separator)) {
                    canonicalRoot
                } else {
                    "$canonicalRoot${File.separator}"
                }
                canonicalTarget.startsWith(prefix)
            }
        }
    }

    /**
     * Returns available free bytes on the storage volume backing [directory], or `-1L` if
     * unavailable (e.g., plain JVM test without Android `StatFs`).
     */
    @JvmStatic
    fun getAvailableBytes(directory: File?): Long {
        val probe = when {
            directory == null -> null
            directory.exists() -> directory
            else -> directory.parentFile
        }
        return if (probe == null) {
            -1L
        } else {
            runCatching { StatFs(probe.absolutePath).availableBytes }.getOrElse {
                runCatching { probe.usableSpace.takeIf { it > 0L } ?: -1L }.getOrDefault(-1L)
            }
        }
    }
}
