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
import android.net.Uri
import android.provider.OpenableColumns
import org.mapsforge.map.android.rendertheme.AssetsRenderTheme
import org.mapsforge.map.rendertheme.ExternalRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Resolved Mapsforge render theme ready for [MapsforgeOfflineTileProvider.reload] (`REQ-MAP-073.1`,
 * `REQ-MAP-073.2`).
 *
 * @property themeKey Deterministic cache/invalidation key that changes whenever the effective
 *   built-in Light/Dark theme or custom XML file timestamp changes.
 * @property xmlRenderTheme Concrete Mapsforge [XmlRenderTheme] instance.
 * @property effectiveTheme Concrete resolved [OfflineMapRenderTheme] (`AUTO` or `CUSTOM`).
 * @property assetFileName Bundled asset filename (`outdoor_cycling_topo.xml` or
 *   `amoled_outdoor_dark.xml`) when [effectiveTheme] is [OfflineMapRenderTheme.AUTO], or `null`
 *   when using an external [OfflineMapRenderTheme.CUSTOM] file.
 */
data class ResolvedOfflineTheme(
    val themeKey: String,
    val xmlRenderTheme: XmlRenderTheme,
    val effectiveTheme: OfflineMapRenderTheme,
    val assetFileName: String? = null
)

/**
 * Outcome of importing a user-provided custom Mapsforge XML render theme via SAF (`REQ-MAP-073.2`).
 */
sealed interface OfflineThemeImportResult {
    data class Success(val fileName: String, val displayName: String) : OfflineThemeImportResult
    data object InvalidXml : OfflineThemeImportResult
    data object FileTooLarge : OfflineThemeImportResult
    data class ReadError(val reason: String? = null) : OfflineThemeImportResult
}

/**
 * Resolves, validates, and manages bundled outdoor/AMOLED Mapsforge v5 render themes and
 * SAF-imported custom external XML themes (`REQ-MAP-073.1`, `REQ-MAP-073.2`).
 *
 * Security & Resilience:
 * - Rejects `<!DOCTYPE` / `<!ENTITY` XML constructs before DOM parsing and disables external entity
 *   resolution to prevent XXE on both JVM and Android runtimes.
 * - Caps custom XML theme uploads to [MAX_CUSTOM_THEME_BYTES] (`5 MiB`) and enforces canonical
 *   scoped storage containment inside `maps/themes/`.
 * - Falls back cleanly to bundled `AUTO` theme if a custom XML file is missing or unreadable, and
 *   to [MapsforgeThemes.DEFAULT] if Android assets are unavailable in isolated JVM tests.
 */
object OfflineMapThemeManager {
    const val ASSETS_THEMES_PREFIX = "mapsforge_themes/"
    const val ASSET_OUTDOOR_CYCLING_TOPO = "outdoor_cycling_topo.xml"
    const val ASSET_AMOLED_OUTDOOR_DARK = "amoled_outdoor_dark.xml"
    const val MAX_CUSTOM_THEME_BYTES: Long = 5L * 1024L * 1024L
    private const val MAX_SUPPORTED_THEME_VERSION = 6
    private const val COPY_BUFFER_BYTES = 16 * 1024

    private val FORBIDDEN_XML_CONSTRUCTS = Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

    /** Returns the bundled asset filename inside [ASSETS_THEMES_PREFIX] for the active [isDark] state. */
    @JvmStatic
    fun assetFileNameFor(isDark: Boolean): String =
        if (isDark) ASSET_AMOLED_OUTDOOR_DARK else ASSET_OUTDOOR_CYCLING_TOPO

    /** Returns the deterministic cache key for the bundled Light/Dark theme. */
    @JvmStatic
    fun builtInThemeKeyFor(isDark: Boolean): String =
        if (isDark) "builtin:AMOLED_OUTDOOR_DARK" else "builtin:OUTDOOR_CYCLING_TOPO"

    /**
     * Computes the expected render theme cache key for ([preference], [isDark],
     * [customThemeFileName]) without opening Android asset streams or XML parsers (`REQ-MAP-078`).
     */
    @JvmStatic
    fun expectedThemeKey(
        context: Context?,
        preference: OfflineMapRenderTheme,
        isDark: Boolean,
        customThemeFileName: String?
    ): String {
        val customFile = if (preference == OfflineMapRenderTheme.CUSTOM && !customThemeFileName.isNullOrBlank()) {
            resolveCustomThemeFile(context, customThemeFileName)
        } else {
            null
        }
        val validCustom = customFile != null && customFile.isFile && customFile.canRead() && customFile.length() > 0L
        return if (validCustom) {
            "custom:${customFile.name}:${customFile.lastModified()}"
        } else {
            builtInThemeKeyFor(isDark)
        }
    }

    /**
     * Resolves the currently active theme based on persisted [OfflineMapPreferences] and [isDark].
     */
    @JvmStatic
    fun resolveActiveTheme(
        context: Context?,
        isDark: Boolean
    ): ResolvedOfflineTheme = resolveTheme(
        context = context,
        preference = OfflineMapPreferences.getRenderTheme(context),
        isDark = isDark,
        customThemeFileName = OfflineMapPreferences.getCustomThemeFileName(context)
    )

    /**
     * Resolves a concrete [ResolvedOfflineTheme] from [preference], [isDark], and optional
     * [customThemeFileName].
     */
    @JvmStatic
    fun resolveTheme(
        context: Context?,
        preference: OfflineMapRenderTheme,
        isDark: Boolean,
        customThemeFileName: String?
    ): ResolvedOfflineTheme {
        if (preference == OfflineMapRenderTheme.CUSTOM && !customThemeFileName.isNullOrBlank()) {
            val customFile = resolveCustomThemeFile(context, customThemeFileName)
            if (customFile != null && customFile.isFile && customFile.canRead() && customFile.length() > 0L) {
                try {
                    val external = ExternalRenderTheme(customFile)
                    return ResolvedOfflineTheme(
                        themeKey = "custom:${customFile.name}:${customFile.lastModified()}",
                        xmlRenderTheme = external,
                        effectiveTheme = OfflineMapRenderTheme.CUSTOM,
                        assetFileName = null
                    )
                } catch (_: Throwable) {
                    // Fall through cleanly to bundled AUTO theme
                }
            }
        }

        val assetFileName = assetFileNameFor(isDark)
        val xmlTheme = openBundledAssetTheme(context, assetFileName) ?: MapsforgeThemes.DEFAULT
        return ResolvedOfflineTheme(
            themeKey = builtInThemeKeyFor(isDark),
            xmlRenderTheme = xmlTheme,
            effectiveTheme = OfflineMapRenderTheme.AUTO,
            assetFileName = assetFileName
        )
    }

    /**
     * Pure-JVM XXE-safe validator confirming [xmlBytes] is a well-formed Mapsforge `<rendertheme>`
     * XML document within [MAX_CUSTOM_THEME_BYTES].
     */
    @JvmStatic
    fun validateThemeXml(xmlBytes: ByteArray): Boolean {
        if (xmlBytes.isEmpty() || xmlBytes.size.toLong() > MAX_CUSTOM_THEME_BYTES) {
            return false
        }
        val textPreview = String(xmlBytes, StandardCharsets.UTF_8)
        if (FORBIDDEN_XML_CONSTRUCTS.containsMatchIn(textPreview)) {
            return false
        }
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                isXIncludeAware = false
                setFeatureQuietly("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeatureQuietly("http://xml.org/sax/features/external-general-entities", false)
                setFeatureQuietly("http://xml.org/sax/features/external-parameter-entities", false)
                setFeatureQuietly("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
            val root = document.documentElement ?: return false
            val rootName = (root.localName ?: root.tagName).lowercase(Locale.ROOT)
            if (rootName != "rendertheme") {
                return false
            }
            val versionAttr = root.getAttribute("version")?.trim()
            if (!versionAttr.isNullOrEmpty()) {
                val version = versionAttr.toIntOrNull() ?: return false
                if (version !in 1..MAX_SUPPORTED_THEME_VERSION) {
                    return false
                }
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Validates an on-disk XML file as a Mapsforge `<rendertheme>` document. */
    @JvmStatic
    fun validateThemeXml(file: File): Boolean {
        if (!file.isFile || !file.canRead()) return false
        val length = file.length()
        if (length <= 0L || length > MAX_CUSTOM_THEME_BYTES) return false
        return try {
            validateThemeXml(file.readBytes())
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Imports a custom Mapsforge XML render theme stream into scoped `maps/themes/`, validates it,
     * persists it as active (`OfflineMapRenderTheme.CUSTOM`), and hot-swaps the tile provider.
     */
    fun importCustomThemeFile(
        context: Context?,
        displayNameHint: String?,
        openInputStream: () -> InputStream?,
        onActivated: () -> Unit = { OfflineMapTileProviderManager.syncRenderTheme(context) }
    ): OfflineThemeImportResult {
        val themesDir = OfflineMapStorage.getThemesDirectory(context, createIfMissing = true)
            ?: return OfflineThemeImportResult.ReadError("Themes storage unavailable")
        if (!themesDir.exists() && !themesDir.mkdirs()) {
            return OfflineThemeImportResult.ReadError("Unable to create themes directory")
        }

        val safeName = OfflineMapStorage.sanitizeThemeFileName(displayNameHint)
        val targetFile = File(themesDir, safeName)
        if (!OfflineMapStorage.isInsideAnyDirectory(targetFile, listOf(themesDir))) {
            return OfflineThemeImportResult.ReadError("Target path escaped themes directory")
        }

        val partFile = File(
            themesDir,
            "$safeName.${System.nanoTime()}${OfflineMapStorage.PART_FILE_EXTENSION}"
        )

        try {
            val input = openInputStream()
                ?: return OfflineThemeImportResult.ReadError("Unable to open theme input stream")

            var totalRead = 0L
            input.use { source ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    var read = source.read(buffer)
                    while (read >= 0) {
                        if (read > 0) {
                            totalRead += read
                            if (totalRead > MAX_CUSTOM_THEME_BYTES) {
                                partFile.delete()
                                return OfflineThemeImportResult.FileTooLarge
                            }
                            output.write(buffer, 0, read)
                        }
                        read = source.read(buffer)
                    }
                    output.fd.sync()
                }
            }

            if (totalRead <= 0L || !validateThemeXml(partFile)) {
                partFile.delete()
                return OfflineThemeImportResult.InvalidXml
            }

            if (!OfflineMapRepository.atomicReplaceFile(partFile, targetFile)) {
                partFile.delete()
                return OfflineThemeImportResult.ReadError("Unable to finalize custom theme file")
            }

            // Clean up previously imported custom theme if filename changed
            val previousFileName = OfflineMapPreferences.getCustomThemeFileName(context)
            if (!previousFileName.isNullOrBlank() && !previousFileName.equals(safeName, ignoreCase = true)) {
                resolveCustomThemeFile(context, previousFileName)?.let { old ->
                    if (OfflineMapStorage.isInsideThemesDirectory(context, old)) {
                        old.delete()
                    }
                }
            }

            OfflineMapPreferences.setCustomThemeFileName(context, safeName)
            OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.CUSTOM)
            onActivated()
            return OfflineThemeImportResult.Success(
                fileName = safeName,
                displayName = formatCustomThemeDisplayName(safeName)
            )
        } catch (t: Throwable) {
            partFile.delete()
            return OfflineThemeImportResult.ReadError(t.message)
        }
    }

    /** Convenience SAF wrapper importing a custom XML render theme from a document [Uri]. */
    fun importCustomThemeFromUri(context: Context, uri: Uri): OfflineThemeImportResult {
        val displayName = queryDisplayName(context, uri)
        return importCustomThemeFile(
            context = context,
            displayNameHint = displayName,
            openInputStream = {
                try {
                    context.contentResolver.openInputStream(uri)
                } catch (_: Throwable) {
                    null
                }
            }
        )
    }

    /** Removes the imported custom XML theme file and reverts to [OfflineMapRenderTheme.AUTO]. */
    fun clearCustomTheme(
        context: Context?,
        onUpdated: () -> Unit = { OfflineMapTileProviderManager.syncRenderTheme(context) }
    ) {
        val existingName = OfflineMapPreferences.getCustomThemeFileName(context)
        if (!existingName.isNullOrBlank()) {
            resolveCustomThemeFile(context, existingName)?.let { file ->
                if (OfflineMapStorage.isInsideThemesDirectory(context, file)) {
                    file.delete()
                }
            }
        }
        OfflineMapPreferences.setCustomThemeFileName(context, null)
        if (OfflineMapPreferences.getRenderTheme(context) == OfflineMapRenderTheme.CUSTOM) {
            OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.AUTO)
        }
        onUpdated()
    }

    /** Formats a stored custom XML filename (e.g., `elevate_v5.xml`) for concise UI display. */
    @JvmStatic
    fun formatCustomThemeDisplayName(fileName: String?): String {
        if (fileName.isNullOrBlank()) return ""
        val stripped = fileName.removeSuffix(OfflineMapStorage.THEME_FILE_EXTENSION)
            .replace(Regex("[_-]+"), " ")
            .trim()
        return stripped.ifEmpty { fileName }
    }

    /** Resolves an existing stored custom theme [File] strictly inside `maps/themes/`. */
    @JvmStatic
    fun resolveCustomThemeFile(context: Context?, fileName: String?): File? {
        if (context == null || fileName.isNullOrBlank()) return null
        if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) return null
        val themesDir = OfflineMapStorage.getThemesDirectory(context, createIfMissing = false) ?: return null
        val candidate = File(themesDir, fileName)
        return if (OfflineMapStorage.isInsideAnyDirectory(candidate, listOf(themesDir))) {
            candidate
        } else {
            null
        }
    }

    private fun openBundledAssetTheme(context: Context?, assetFileName: String): XmlRenderTheme? {
        val assets = try {
            context?.assets
        } catch (_: Throwable) {
            null
        } ?: return null

        // Probe asset existence before constructing AssetsRenderTheme so isolated unit tests
        // with empty AssetManagers fall back cleanly to MapsforgeThemes.DEFAULT.
        val exists = try {
            assets.open("$ASSETS_THEMES_PREFIX$assetFileName").use { true }
        } catch (_: Throwable) {
            false
        }
        if (!exists) return null

        return try {
            AssetsRenderTheme(assets, ASSETS_THEMES_PREFIX, assetFileName)
        } catch (_: Throwable) {
            null
        }
    }

    private fun DocumentBuilderFactory.setFeatureQuietly(feature: String, value: Boolean) {
        try {
            setFeature(feature, value)
        } catch (_: Throwable) {
            // Android Expat parser does not support all Apache Xerces feature flags;
            // pre-parse FORBIDDEN_XML_CONSTRUCTS check already blocks DOCTYPE/ENTITY.
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        var displayName: String? = null
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        displayName = cursor.getString(idx)
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall back to URI segment
        }
        return displayName?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment
    }
}
