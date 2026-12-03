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
 * Stores new downloads and SAF imports strictly in app-specific external storage
 * (`context.getExternalFilesDir("maps")`, falling back to internal `filesDir/maps`), requiring
 * **zero** runtime storage permissions on Android 10–15+, while seamlessly continuing to read any
 * pre-existing legacy `offline_maps/` files.
 */
object OfflineMapStorage {
    const val MAPS_DIR_NAME = "maps"
    const val THEMES_DIR_NAME = "themes"
    const val OFFLINE_MAPS_DIR_NAME = "offline_maps"
    const val MAP_FILE_EXTENSION = ".map"
    const val THEME_FILE_EXTENSION = ".xml"
    const val THEME_ARCHIVE_EXTENSION = ".zip"
    const val PART_FILE_EXTENSION = ".part"
    const val PART_META_FILE_EXTENSION = ".part.meta"
    private const val FALLBACK_IMPORT_NAME = "imported_map.map"
    private const val FALLBACK_THEME_IMPORT_NAME = "custom_theme.xml"
    private const val FALLBACK_THEME_PACKAGE_SLUG = "custom_theme"
    private const val MAX_THEME_SLUG_LENGTH = 48
    private val INVALID_FILENAME_CHARS = Regex("[^A-Za-z0-9._-]")
    private val INVALID_SLUG_CHARS = Regex("[^a-z0-9_-]")

    /**
     * Resolves the canonical Play-Store-compliant offline maps directory
     * (`getExternalFilesDir("maps")`, falling back to `filesDir/maps`).
     * Returns `null` on unmocked/empty JVM test contexts per `Coding Standards §5.5`.
     */
    @JvmStatic
    fun getMapsDirectory(context: Context?, createIfMissing: Boolean = false): File? {
        if (context == null) return null
        val mapsDir = try {
            val appCtx = context.applicationContext ?: context
            val externalMaps = appCtx.getExternalFilesDir(MAPS_DIR_NAME)
            if (externalMaps != null && externalMaps.path.isNotBlank()) {
                externalMaps
            } else {
                val internalBase = appCtx.filesDir
                if (internalBase != null && internalBase.path.isNotBlank()) {
                    File(internalBase, MAPS_DIR_NAME)
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        } ?: return null

        if (createIfMissing && !mapsDir.exists()) {
            try {
                mapsDir.mkdirs()
            } catch (_: Throwable) {
                // Non-fatal; caller inspects existence/readability
            }
        }
        return mapsDir
    }

    /**
     * Resolves the legacy `offline_maps/` directory (from `ATT-8175`) for read-only backward
     * compatibility during discovery and deletion.
     */
    @JvmStatic
    fun getLegacyMapsDirectory(context: Context?): File? {
        if (context == null) return null
        val baseDir = try {
            val appCtx = context.applicationContext ?: context
            appCtx.getExternalFilesDir(null) ?: appCtx.filesDir
        } catch (_: Throwable) {
            null
        } ?: return null
        if (baseDir.path.isBlank()) return null
        return File(baseDir, OFFLINE_MAPS_DIR_NAME)
    }

    /**
     * Lists all readable, non-empty `*.map` files in [directory], deterministically sorted by
     * case-insensitive filename while ignoring partial downloads (`.tmp`, `.part`), hidden files,
     * subdirectories, and zero-byte placeholders.
     */
    @JvmStatic
    fun listInstalledMapFiles(directory: File?): List<File> {
        if (directory == null || !directory.exists() || !directory.isDirectory) {
            return emptyList()
        }
        val children = try {
            directory.listFiles()
        } catch (_: Throwable) {
            null
        } ?: return emptyList()

        return children
            .asSequence()
            .filter { file ->
                file.isFile &&
                    !file.name.startsWith(".") &&
                    file.name.endsWith(MAP_FILE_EXTENSION, ignoreCase = true) &&
                    file.canRead() &&
                    file.length() > 0L
            }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
            .toList()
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
     * Sanitizes an untrusted filename (from catalog, URL, or SAF `OpenDocument` display name)
     * against path traversal (`../`, `/`, `\`, NUL) and enforces a `.map` extension.
     */
    @JvmStatic
    fun sanitizeMapFileName(rawName: String?): String {
        if (rawName.isNullOrBlank()) return FALLBACK_IMPORT_NAME
        val base = rawName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("\u0000", "")
            .trim()
            .trimStart('.')
        val cleaned = INVALID_FILENAME_CHARS.replace(base, "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        if (cleaned.isBlank() || cleaned == MAP_FILE_EXTENSION) {
            return FALLBACK_IMPORT_NAME
        }
        val withExt = if (cleaned.endsWith(MAP_FILE_EXTENSION, ignoreCase = true)) {
            cleaned.substring(0, cleaned.length - MAP_FILE_EXTENSION.length) + MAP_FILE_EXTENSION
        } else {
            "$cleaned$MAP_FILE_EXTENSION"
        }
        return if (withExt.length > 128) {
            withExt.take(124) + MAP_FILE_EXTENSION
        } else {
            withExt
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
        val canonicalTarget = try {
            target.canonicalPath
        } catch (_: Throwable) {
            return false
        }
        return allowedDirectories.any { root ->
            val canonicalRoot = try {
                root.canonicalPath
            } catch (_: Throwable) {
                return@any false
            }
            val prefix = if (canonicalRoot.endsWith(File.separator)) canonicalRoot else "$canonicalRoot${File.separator}"
            canonicalTarget.startsWith(prefix)
        }
    }

    /**
     * Returns available free bytes on the storage volume backing [directory], or `-1L` if
     * unavailable (e.g., plain JVM test without Android `StatFs`).
     */
    @JvmStatic
    fun getAvailableBytes(directory: File?): Long {
        if (directory == null) return -1L
        val probe = if (directory.exists()) directory else directory.parentFile ?: return -1L
        return try {
            StatFs(probe.absolutePath).availableBytes
        } catch (_: Throwable) {
            try {
                probe.usableSpace.takeIf { it > 0L } ?: -1L
            } catch (_: Throwable) {
                -1L
            }
        }
    }

    /**
     * Resolves the scoped directory for SAF-imported custom Mapsforge XML render themes
     * (`<maps>/themes/`, zero runtime storage permissions, `REQ-MAP-073.2`).
     */
    @JvmStatic
    fun getThemesDirectory(context: Context?, createIfMissing: Boolean = false): File? {
        val mapsDir = getMapsDirectory(context, createIfMissing = createIfMissing) ?: return null
        val themesDir = File(mapsDir, THEMES_DIR_NAME)
        if (createIfMissing && !themesDir.exists()) {
            try {
                themesDir.mkdirs()
            } catch (_: Throwable) {
                // Non-fatal; caller inspects existence/readability
            }
        }
        return themesDir
    }

    /**
     * Sanitizes an untrusted SAF XML theme filename against path traversal (`../`, `/`, `\`, NUL)
     * and enforces a `.xml` extension (`REQ-MAP-073.2`).
     */
    @JvmStatic
    fun sanitizeThemeFileName(rawName: String?): String {
        if (rawName.isNullOrBlank()) return FALLBACK_THEME_IMPORT_NAME
        val base = rawName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("\u0000", "")
            .trim()
            .trimStart('.')
        val cleaned = INVALID_FILENAME_CHARS.replace(base, "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        if (cleaned.isBlank() || cleaned == THEME_FILE_EXTENSION) {
            return FALLBACK_THEME_IMPORT_NAME
        }
        val withExt = if (cleaned.endsWith(THEME_FILE_EXTENSION, ignoreCase = true)) {
            cleaned.substring(0, cleaned.length - THEME_FILE_EXTENSION.length) + THEME_FILE_EXTENSION
        } else {
            "$cleaned$THEME_FILE_EXTENSION"
        }
        return if (withExt.length > 128) {
            withExt.take(124) + THEME_FILE_EXTENSION
        } else {
            withExt
        }
    }

    /**
     * Sanitizes an untrusted SAF `.zip` theme archive name into a safe single-segment lowercase
     * directory slug for `maps/themes/<slug>/` (`REQ-MAP-073.2`, `ATT-9865`).
     */
    @JvmStatic
    fun sanitizeThemePackageSlug(rawName: String?): String {
        val base = rawName
            ?.replace('\\', '/')
            ?.substringAfterLast('/')
            ?.replace("\u0000", "")
            ?.trim()
            ?.trimStart('.')
            .orEmpty()
        val withoutExt = when {
            base.endsWith(THEME_ARCHIVE_EXTENSION, ignoreCase = true) ->
                base.substring(0, base.length - THEME_ARCHIVE_EXTENSION.length)
            base.endsWith(THEME_FILE_EXTENSION, ignoreCase = true) ->
                base.substring(0, base.length - THEME_FILE_EXTENSION.length)
            else -> base
        }
        val slug = INVALID_SLUG_CHARS.replace(withoutExt.lowercase(Locale.ROOT), "_")
            .replace(Regex("_+"), "_")
            .trim('_', '-')
        return slug
            .take(MAX_THEME_SLUG_LENGTH)
            .trimEnd('_', '-')
            .ifBlank { FALLBACK_THEME_PACKAGE_SLUG }
    }

    /**
     * Verifies [target] resolves canonically inside the app-owned offline map themes directory.
     */
    @JvmStatic
    fun isInsideThemesDirectory(context: Context?, target: File): Boolean {
        val themesDir = getThemesDirectory(context, createIfMissing = false) ?: return false
        return isInsideAnyDirectory(target, listOf(themesDir))
    }
}
