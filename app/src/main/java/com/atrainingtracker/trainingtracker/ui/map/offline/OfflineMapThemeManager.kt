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
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback
import org.mapsforge.map.rendertheme.XmlThemeResourceProvider
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.File
import java.io.InputStream

/**
 * Resolved Mapsforge render theme ready for [MapsforgeOfflineTileProvider.reload] (`REQ-MAP-073.1`,
 * `REQ-MAP-073.2`, `ATT-9865`).
 *
 * @property themeKey Deterministic cache/invalidation key that changes whenever the effective
 *   preset, Light/Dark mode, or custom theme file changes.
 * @property xmlRenderTheme Concrete Mapsforge [XmlRenderTheme] instance.
 * @property effectiveTheme Concrete resolved [OfflineMapRenderTheme] preset (or `CUSTOM`).
 * @property assetFileName Bundled asset filename inside `mapsforge_themes/` when rendered from
 *   APK assets, or `null` when using a classpath [MapsforgeThemes] theme or external [CUSTOM] file.
 */
data class ResolvedOfflineTheme(
    val themeKey: String,
    val xmlRenderTheme: XmlRenderTheme,
    val effectiveTheme: OfflineMapRenderTheme,
    val assetFileName: String? = null
)

/**
 * Outcome of importing a user-provided custom Mapsforge `.zip` or `.xml` render theme via SAF
 * (`REQ-MAP-073.2`, `ATT-9865`).
 */
sealed interface OfflineThemeImportResult {
    data class Success(val fileName: String, val displayName: String) : OfflineThemeImportResult
    data object InvalidXml : OfflineThemeImportResult
    data object FileTooLarge : OfflineThemeImportResult
    data class ReadError(val reason: String? = null) : OfflineThemeImportResult
}

/**
 * Non-mutating [XmlRenderTheme] wrapper that supplies a default [XmlRenderThemeMenuCallback] so
 * Mapsforge v5 `<stylemenu>` themes (`MapsforgeThemes.BIKER`, `MapsforgeThemes.MOTORIDER`) activate
 * their author-defined default style layer & enabled overlays without mutating shared enum
 * singletons (`ATT-9865`).
 */
internal class StyleMenuAwareRenderTheme(
    private val delegate: XmlRenderTheme,
    private var menuCallback: XmlRenderThemeMenuCallback? =
        OfflineMapThemeManager.DEFAULT_STYLE_MENU_CALLBACK
) : XmlRenderTheme {
    override fun getMenuCallback(): XmlRenderThemeMenuCallback? = menuCallback

    override fun getRelativePathPrefix(): String = delegate.relativePathPrefix

    override fun getRenderThemeAsStream(): InputStream = delegate.renderThemeAsStream

    override fun getResourceProvider(): XmlThemeResourceProvider? = delegate.resourceProvider

    override fun setMenuCallback(menuCallback: XmlRenderThemeMenuCallback?) {
        this.menuCallback = menuCallback
    }

    override fun setResourceProvider(resourceProvider: XmlThemeResourceProvider?) {
        delegate.resourceProvider = resourceProvider
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StyleMenuAwareRenderTheme) return false
        return delegate == other.delegate
    }

    override fun hashCode(): Int = delegate.hashCode()
}

/**
 * Resolves, validates, and manages all 6 built-in offline Mapsforge v5 presets (with automatic
 * Light <-> AMOLED Dark switching) and SAF-imported `.zip` / `.xml` external theme packages
 * (`REQ-MAP-073.1`, `REQ-MAP-073.2`, `ATT-9865`).
 */
object OfflineMapThemeManager {
    const val ASSETS_THEMES_PREFIX = "mapsforge_themes/"
    const val ASSET_OUTDOOR_CYCLING_TOPO = "outdoor_cycling_topo.xml"
    const val ASSET_AMOLED_OUTDOOR_DARK = "amoled_outdoor_dark.xml"
    const val ASSET_OUTDOOR_HIKING_TRAIL = "outdoor_hiking_trail.xml"
    const val ASSET_AMOLED_HIKING_TRAIL_DARK = "amoled_hiking_trail_dark.xml"
    const val ASSET_MINIMAL_COURSE_LIGHT = "minimal_course_light.xml"
    const val ASSET_MINIMAL_COURSE_AMOLED = "minimal_course_amoled.xml"
    const val ASSET_PERIOD_MUTED_LIGHT = "period_muted_light.xml"
    const val ASSET_PERIOD_MUTED_DARK = "period_muted_dark.xml"

    const val MAX_CUSTOM_THEME_BYTES: Long = 5L * 1024L * 1024L
    const val MAX_CUSTOM_ZIP_RAW_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_CUSTOM_ZIP_EXTRACTED_BYTES: Long = 50L * 1024L * 1024L
    const val MAX_CUSTOM_ZIP_ENTRIES: Int = 2_000
    internal const val MAX_ZIP_COMPRESSION_RATIO: Long = 100L
    internal const val ZIP_BOMB_RATIO_MIN_BYTES: Long = 1024L * 1024L

    private val THEME_SUFFIX_REGEX = Regex("\\.(xml|zip)$", RegexOption.IGNORE_CASE)

    /**
     * Default Mapsforge v5 `<stylemenu>` callback activating the theme's author-declared
     * `defaultvalue` base layer plus its enabled overlays (required by `MapsforgeThemes.BIKER`,
     * `MapsforgeThemes.MOTORIDER`, and *OpenAndroMaps Elevate 5*).
     */
    @JvmField
    val DEFAULT_STYLE_MENU_CALLBACK: XmlRenderThemeMenuCallback = XmlRenderThemeMenuCallback { style ->
        val baseLayer = style.getLayer(style.defaultValue)
            ?: style.layers.values.firstOrNull { it.isVisible }
            ?: return@XmlRenderThemeMenuCallback null
        val categories = LinkedHashSet<String>()
        categories.addAll(baseLayer.categories)
        for (overlay in baseLayer.overlays) {
            if (overlay.isEnabled) {
                categories.addAll(overlay.categories)
            }
        }
        if (categories.isEmpty() && baseLayer.categories.isEmpty() && baseLayer.overlays.isEmpty()) {
            null
        } else {
            categories
        }
    }

    /** Returns the default Cycling & Gravel bundled asset filename for the active [isDark] state. */
    @JvmStatic
    fun assetFileNameFor(isDark: Boolean): String =
        if (isDark) ASSET_AMOLED_OUTDOOR_DARK else ASSET_OUTDOOR_CYCLING_TOPO

    /**
     * Returns the bundled asset filename inside [ASSETS_THEMES_PREFIX] for ([preset], [isDark]),
     * or `null` when Light mode uses an upstream classpath [MapsforgeThemes] JAR theme or `CUSTOM`.
     */
    @JvmStatic
    fun assetFileNameFor(preset: OfflineMapRenderTheme, isDark: Boolean): String? = when (preset) {
        OfflineMapRenderTheme.CYCLING_GRAVEL ->
            if (isDark) ASSET_AMOLED_OUTDOOR_DARK else ASSET_OUTDOOR_CYCLING_TOPO
        OfflineMapRenderTheme.HIKING_TRAIL ->
            if (isDark) ASSET_AMOLED_HIKING_TRAIL_DARK else ASSET_OUTDOOR_HIKING_TRAIL
        OfflineMapRenderTheme.MINIMAL_COURSE ->
            if (isDark) ASSET_MINIMAL_COURSE_AMOLED else ASSET_MINIMAL_COURSE_LIGHT
        OfflineMapRenderTheme.STANDARD_STREET,
        OfflineMapRenderTheme.MAPSFORGE_BIKER,
        OfflineMapRenderTheme.ROAD_TOURING ->
            if (isDark) ASSET_AMOLED_OUTDOOR_DARK else null
        OfflineMapRenderTheme.CUSTOM -> null
    }

    /** Returns the dedicated muted Period/Heatmap asset filename for [isDark] (`REQ-MAP-073.5`, `ATT-10033`). */
    @JvmStatic
    fun periodMutedAssetFileNameFor(isDark: Boolean): String =
        if (isDark) ASSET_PERIOD_MUTED_DARK else ASSET_PERIOD_MUTED_LIGHT

    /**
     * Returns the deterministic cache/invalidation key for the dedicated muted Period/Heatmap
     * Mapsforge theme (`REQ-MAP-073.5`, `ATT-10033`), strictly disjoint from regular `"builtin:*"`
     * and `"custom:*"` keys.
     */
    @JvmStatic
    fun periodMutedThemeKeyFor(isDark: Boolean): String =
        if (isDark) "period_muted:DARK" else "period_muted:LIGHT"

    /**
     * Resolves the dedicated muted/minimalist Mapsforge XML render theme for Period & Heatmap maps
     * (`PeriodSummaryCard`, `InteractivePeriodMap` / `PeriodMapScreen`) (`REQ-MAP-073.5`, `ATT-10033`).
     *
     * Independent of the user's regular outdoor preset so Period/Heatmap views stay visually quiet
     * while regular navigation/route/workout detail maps preserve full outdoor detail.
     */
    @JvmStatic
    fun resolvePeriodMutedTheme(
        context: Context?,
        isDark: Boolean
    ): ResolvedOfflineTheme {
        val assetFileName = periodMutedAssetFileNameFor(isDark)
        val xmlTheme = openBundledAssetTheme(context, assetFileName) ?: MapsforgeThemes.DEFAULT
        return ResolvedOfflineTheme(
            themeKey = periodMutedThemeKeyFor(isDark),
            xmlRenderTheme = xmlTheme,
            effectiveTheme = OfflineMapRenderTheme.MINIMAL_COURSE,
            assetFileName = assetFileName
        )
    }

    /** Returns the deterministic cache key for the default Cycling & Gravel Light/Dark theme. */
    @JvmStatic
    fun builtInThemeKeyFor(isDark: Boolean): String =
        builtInThemeKeyFor(OfflineMapRenderTheme.CYCLING_GRAVEL, isDark)

    /** Returns the deterministic cache key for any built-in ([preset], [isDark]) pair. */
    @JvmStatic
    fun builtInThemeKeyFor(preset: OfflineMapRenderTheme, isDark: Boolean): String {
        val effectivePreset = if (preset == OfflineMapRenderTheme.CUSTOM) {
            OfflineMapRenderTheme.CYCLING_GRAVEL
        } else {
            preset
        }
        val mode = if (isDark) "DARK" else "LIGHT"
        return "builtin:${effectivePreset.name}:$mode"
    }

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
        val rawName = customThemeFileName?.takeIf { preference == OfflineMapRenderTheme.CUSTOM && it.isNotBlank() }
        val customFile = rawName?.let { resolveCustomThemeFile(context, it) }
            ?.takeIf { it.isFile && it.canRead() && it.length() > 0L }
        return if (rawName != null && customFile != null) {
            val normalizedPath = rawName.trim().replace('\\', '/')
            "custom:$normalizedPath:${customFile.lastModified()}"
        } else {
            builtInThemeKeyFor(preference, isDark)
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
        val resolvedCustom = if (preference == OfflineMapRenderTheme.CUSTOM && !customThemeFileName.isNullOrBlank()) {
            tryResolveCustomTheme(context, customThemeFileName)
        } else {
            null
        }
        return resolvedCustom ?: resolveBuiltInTheme(context, preference, isDark)
    }

    /**
     * Pure-JVM XXE-safe validator confirming [xmlBytes] is a well-formed Mapsforge `<rendertheme>`
     * XML document within [MAX_CUSTOM_THEME_BYTES].
     */
    @JvmStatic
    fun validateThemeXml(xmlBytes: ByteArray): Boolean =
        OfflineMapThemeArchiveImporter.validateThemeXml(xmlBytes)

    /** Validates an on-disk XML file as a Mapsforge `<rendertheme>` document. */
    @JvmStatic
    fun validateThemeXml(file: File): Boolean {
        val readable = file.isFile && file.canRead() && file.length() in 1L..MAX_CUSTOM_THEME_BYTES
        return readable && try {
            validateThemeXml(file.readBytes())
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Pure-JVM XXE-safe XML check confirming [xmlBytes] has no UTF-8 or UTF-16 `<!DOCTYPE` /
     * `<!ENTITY` declarations and parses cleanly with external entity resolution disabled.
     */
    @JvmStatic
    fun isXxeSafeXml(xmlBytes: ByteArray): Boolean =
        OfflineMapThemeArchiveImporter.isXxeSafeXml(xmlBytes)

    /**
     * Imports a custom Mapsforge `.zip` theme package (e.g. *Elevate* / *Freizeitkarte*) or
     * standalone `.xml` render theme into scoped `maps/themes/`, validates XXE & Zip-Slip safety,
     * persists it as active (`OfflineMapRenderTheme.CUSTOM`), and hot-swaps the tile provider.
     */
    fun importCustomThemeFile(
        context: Context?,
        displayNameHint: String?,
        openInputStream: () -> InputStream?,
        onActivated: () -> Unit = { OfflineMapTileProviderManager.syncRenderTheme(context) }
    ): OfflineThemeImportResult = importCustomThemeFileWithLimits(
        context = context,
        displayNameHint = displayNameHint,
        openInputStream = openInputStream,
        onActivated = onActivated
    )

    internal fun importCustomThemeFileWithLimits(
        context: Context?,
        displayNameHint: String?,
        openInputStream: () -> InputStream?,
        onActivated: () -> Unit = { OfflineMapTileProviderManager.syncRenderTheme(context) },
        maxZipRawBytes: Long = MAX_CUSTOM_ZIP_RAW_BYTES,
        maxZipExtractedBytes: Long = MAX_CUSTOM_ZIP_EXTRACTED_BYTES,
        maxZipEntries: Int = MAX_CUSTOM_ZIP_ENTRIES,
        zipBombRatioMinBytes: Long = ZIP_BOMB_RATIO_MIN_BYTES
    ): OfflineThemeImportResult = OfflineMapThemeArchiveImporter.importThemeStream(
        context = context,
        displayNameHint = displayNameHint,
        openInputStream = openInputStream,
        limits = ZipThemeImportLimits(
            maxRawBytes = maxZipRawBytes,
            maxExtractedBytes = maxZipExtractedBytes,
            maxEntries = maxZipEntries,
            bombRatioMinBytes = zipBombRatioMinBytes
        ),
        onActivated = onActivated
    )

    /** Convenience SAF wrapper importing a custom `.zip` or `.xml` render theme from a [Uri]. */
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

    /**
     * Removes the imported custom theme file or extracted package directory and reverts to
     * [OfflineMapRenderTheme.DEFAULT] (`CYCLING_GRAVEL`).
     */
    fun clearCustomTheme(
        context: Context?,
        onUpdated: () -> Unit = { OfflineMapTileProviderManager.syncRenderTheme(context) }
    ) {
        val existingPath = OfflineMapPreferences.getCustomThemeFileName(context)
        if (!existingPath.isNullOrBlank()) {
            deleteStoredCustomTheme(context, existingPath)
        }
        OfflineMapPreferences.setCustomThemeFileName(context, null)
        if (OfflineMapPreferences.getRenderTheme(context) == OfflineMapRenderTheme.CUSTOM) {
            OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.DEFAULT)
        }
        onUpdated()
    }

    /**
     * Formats a stored custom theme path (e.g. `elevate/Elevate.xml` or `Elevate_V5.XML`) for
     * concise UI display with case-insensitive `.xml`/`.zip` suffix stripping.
     */
    @JvmStatic
    fun formatCustomThemeDisplayName(fileName: String?): String {
        val leaf = fileName?.replace('\\', '/')?.substringAfterLast('/').orEmpty()
        val stripped = leaf.replace(THEME_SUFFIX_REGEX, "")
            .replace(Regex("[_-]+"), " ")
            .trim()
        return stripped.ifEmpty { leaf }
    }

    /**
     * Resolves an existing stored custom theme XML [File] strictly inside `maps/themes/`,
     * supporting both flat `.xml` files and extracted `.zip` package relative paths
     * (`<slug>/.../<theme>.xml`) while rejecting path traversal (`..`, `\`, leading `/`, NUL).
     */
    @JvmStatic
    fun resolveCustomThemeFile(context: Context?, fileName: String?): File? =
        fileName?.let(::normalizeStoredRelativePath)?.let { normalized ->
            OfflineMapStorage.getThemesDirectory(context, createIfMissing = false)?.let { themesDir ->
                File(themesDir, normalized).takeIf {
                    OfflineMapStorage.isInsideAnyDirectory(it, listOf(themesDir))
                }
            }
        }

    internal fun sanitizeZipEntryPath(rawEntryName: String?): String? =
        OfflineMapThemeArchiveImporter.sanitizeZipEntryPath(rawEntryName)

    internal fun activateImportedTheme(
        context: Context?,
        storedRelativePath: String,
        onActivated: () -> Unit
    ): OfflineThemeImportResult.Success {
        val previousPath = OfflineMapPreferences.getCustomThemeFileName(context)
        OfflineMapPreferences.setCustomThemeFileName(context, storedRelativePath)
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.CUSTOM)
        if (!previousPath.isNullOrBlank() && !previousPath.equals(storedRelativePath, ignoreCase = true)) {
            deleteStoredCustomTheme(context, previousPath)
        }
        onActivated()
        return OfflineThemeImportResult.Success(
            fileName = storedRelativePath,
            displayName = formatCustomThemeDisplayName(storedRelativePath)
        )
    }

    private fun tryResolveCustomTheme(
        context: Context?,
        customThemeFileName: String
    ): ResolvedOfflineTheme? {
        val customFile = resolveCustomThemeFile(context, customThemeFileName)
            ?.takeIf { it.isFile && it.canRead() && it.length() > 0L }
            ?: return null
        return try {
            val external = ExternalRenderTheme(customFile, DEFAULT_STYLE_MENU_CALLBACK)
            val normalizedPath = customThemeFileName.trim().replace('\\', '/')
            ResolvedOfflineTheme(
                themeKey = "custom:$normalizedPath:${customFile.lastModified()}",
                xmlRenderTheme = external,
                effectiveTheme = OfflineMapRenderTheme.CUSTOM,
                assetFileName = null
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveBuiltInTheme(
        context: Context?,
        preference: OfflineMapRenderTheme,
        isDark: Boolean
    ): ResolvedOfflineTheme {
        val effectivePreset = if (preference == OfflineMapRenderTheme.CUSTOM) {
            OfflineMapRenderTheme.CYCLING_GRAVEL
        } else {
            preference
        }
        val themeKey = builtInThemeKeyFor(effectivePreset, isDark)
        val assetFileName = assetFileNameFor(effectivePreset, isDark)
        val xmlTheme: XmlRenderTheme = if (assetFileName != null) {
            openBundledAssetTheme(context, assetFileName) ?: MapsforgeThemes.DEFAULT
        } else {
            when (effectivePreset) {
                OfflineMapRenderTheme.STANDARD_STREET ->
                    StyleMenuAwareRenderTheme(MapsforgeThemes.DEFAULT)
                OfflineMapRenderTheme.MAPSFORGE_BIKER ->
                    StyleMenuAwareRenderTheme(MapsforgeThemes.BIKER)
                OfflineMapRenderTheme.ROAD_TOURING ->
                    StyleMenuAwareRenderTheme(MapsforgeThemes.MOTORIDER)
                else -> MapsforgeThemes.DEFAULT
            }
        }
        return ResolvedOfflineTheme(
            themeKey = themeKey,
            xmlRenderTheme = xmlTheme,
            effectiveTheme = effectivePreset,
            assetFileName = assetFileName
        )
    }

    private fun deleteStoredCustomTheme(context: Context?, storedPath: String) {
        val normalized = normalizeStoredRelativePath(storedPath) ?: return
        val themesDir = OfflineMapStorage.getThemesDirectory(context, createIfMissing = false) ?: return
        val target = if ('/' in normalized) {
            File(themesDir, normalized.substringBefore('/'))
        } else {
            File(themesDir, normalized)
        }
        if (OfflineMapStorage.isInsideAnyDirectory(target, listOf(themesDir))) {
            if (target.isDirectory) target.deleteRecursively() else target.delete()
        }
    }

    private fun normalizeStoredRelativePath(rawPath: String): String? {
        val trimmed = rawPath.trim()
        val validSyntax = trimmed.isNotEmpty() &&
            !rawPath.contains('\u0000') &&
            !rawPath.contains('\\') &&
            !trimmed.startsWith('/')
        val segments = if (validSyntax) trimmed.split('/') else emptyList()
        val segmentsSafe = validSyntax && segments.none { it.isEmpty() || it == "." || it == ".." }
        return if (segmentsSafe) segments.joinToString("/") else null
    }

    private fun openBundledAssetTheme(context: Context?, assetFileName: String): XmlRenderTheme? {
        val assets = try {
            context?.assets
        } catch (_: Throwable) {
            null
        } ?: return null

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
