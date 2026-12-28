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
import androidx.annotation.VisibleForTesting
import org.mapsforge.map.android.rendertheme.AssetsRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderThemeMenuCallback
import org.mapsforge.map.rendertheme.XmlThemeResourceProvider
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Resolved Mapsforge render theme ready for [MapsforgeOfflineTileProvider.reload] (`REQ-MAP-073.1`,
 * `REQ-MAP-073.2`, `ATT-9865`, `ATT-10048`).
 *
 * @property themeKey Deterministic cache/invalidation key that changes whenever the effective
 *   preset or Light/Dark mode changes.
 * @property xmlRenderTheme Concrete Mapsforge [XmlRenderTheme] instance.
 * @property effectiveTheme Concrete resolved [OfflineMapRenderTheme] preset.
 * @property assetFileName Bundled asset filename inside `mapsforge_themes/` when rendered from
 *   APK assets, or `null` when using a classpath [MapsforgeThemes] theme.
 */
data class ResolvedOfflineTheme(
    val themeKey: String,
    val xmlRenderTheme: XmlRenderTheme,
    val effectiveTheme: OfflineMapRenderTheme,
    val assetFileName: String? = null
)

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
 * Resolves and validates all 6 built-in offline Mapsforge v5 presets (with automatic
 * Light <-> AMOLED Dark switching) and the dedicated muted Period/Heatmap theme
 * (`REQ-MAP-073.1`, `REQ-MAP-073.2`, `REQ-MAP-073.5`, `ATT-9865`, `ATT-10033`, `ATT-10048`).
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

    private const val MAX_SUPPORTED_THEME_VERSION = 6
    private const val BUILTIN_KEY_PART_COUNT = 3
    private val FORBIDDEN_XML_CONSTRUCTS = Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE)

    @Volatile
    @VisibleForTesting
    internal var documentBuilderFactoryProvider: () -> DocumentBuilderFactory = {
        DocumentBuilderFactory.newInstance()
    }

    /**
     * Default Mapsforge v5 `<stylemenu>` callback activating the theme's author-declared
     * `defaultvalue` base layer plus its enabled overlays (required by `MapsforgeThemes.BIKER`
     * and `MapsforgeThemes.MOTORIDER`).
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
     * or `null` when Light mode uses an upstream classpath [MapsforgeThemes] JAR theme.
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
    }

    /** Returns the dedicated muted Period/Heatmap asset filename for [isDark] (`REQ-MAP-073.5`, `ATT-10033`). */
    @JvmStatic
    fun periodMutedAssetFileNameFor(isDark: Boolean): String =
        if (isDark) ASSET_PERIOD_MUTED_DARK else ASSET_PERIOD_MUTED_LIGHT

    /**
     * Returns the deterministic cache/invalidation key for the dedicated muted Period/Heatmap
     * Mapsforge theme (`REQ-MAP-073.5`, `ATT-10033`), strictly disjoint from regular `"builtin:*"`
     * keys.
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
        val mode = if (isDark) "DARK" else "LIGHT"
        return "builtin:${preset.name}:$mode"
    }

    /**
     * Computes the expected render theme cache key for ([preference], [isDark]) without opening
     * Android asset streams or XML parsers (`REQ-MAP-078`).
     */
    @JvmStatic
    fun expectedThemeKey(
        preference: OfflineMapRenderTheme,
        isDark: Boolean
    ): String = builtInThemeKeyFor(preference, isDark)

    /**
     * Parses a `"builtin:<PRESET>:<LIGHT|DARK>"` theme key back into its ([OfflineMapRenderTheme],
     * `isDark`) pair, or returns `null` when [themeKey] is null or not a built-in preset key
     * (`ATT-10055`).
     */
    @JvmStatic
    fun parseBuiltInThemeKey(themeKey: String?): Pair<OfflineMapRenderTheme, Boolean>? {
        val parts = themeKey?.takeIf { it.startsWith("builtin:") }?.split(':')
            ?.takeIf { it.size == BUILTIN_KEY_PART_COUNT }
        val preset = parts?.let { p -> OfflineMapRenderTheme.entries.firstOrNull { it.name == p[1] } }
        val dark = when (parts?.get(2)) {
            "DARK" -> true
            "LIGHT" -> false
            else -> null
        }
        return if (preset != null && dark != null) preset to dark else null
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
        isDark = isDark
    )

    /**
     * Resolves a concrete [ResolvedOfflineTheme] from [preference] and [isDark].
     */
    @JvmStatic
    fun resolveTheme(
        context: Context?,
        preference: OfflineMapRenderTheme,
        isDark: Boolean
    ): ResolvedOfflineTheme {
        val themeKey = builtInThemeKeyFor(preference, isDark)
        val assetFileName = assetFileNameFor(preference, isDark)
        val xmlTheme: XmlRenderTheme = if (assetFileName != null) {
            openBundledAssetTheme(context, assetFileName) ?: MapsforgeThemes.DEFAULT
        } else {
            when (preference) {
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
            effectiveTheme = preference,
            assetFileName = assetFileName
        )
    }

    /**
     * Pure-JVM XXE-safe validator confirming bundled [xmlBytes] is a well-formed Mapsforge
     * `<rendertheme>` XML document with no `<!DOCTYPE` / `<!ENTITY` declarations.
     */
    @JvmStatic
    fun validateThemeXml(xmlBytes: ByteArray): Boolean {
        if (xmlBytes.isEmpty()) return false
        val decoded = String(xmlBytes, StandardCharsets.UTF_8)
        if (FORBIDDEN_XML_CONSTRUCTS.containsMatchIn(decoded)) return false
        return try {
            val factory = documentBuilderFactoryProvider().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
                runCatching { isXIncludeAware = false }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
            val root = if (doc.doctype == null) doc.documentElement else null
            val rootName = root?.let { (it.localName ?: it.tagName).lowercase(Locale.ROOT) }
            val versionAttr = root?.getAttribute("version")?.trim()
            val versionValid = versionAttr.isNullOrEmpty() ||
                (versionAttr.toIntOrNull()?.let { it in 1..MAX_SUPPORTED_THEME_VERSION } == true)
            rootName == "rendertheme" && versionValid
        } catch (_: Throwable) {
            false
        }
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
}
