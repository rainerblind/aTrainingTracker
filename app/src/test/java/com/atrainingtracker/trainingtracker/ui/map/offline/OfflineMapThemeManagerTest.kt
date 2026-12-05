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

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.trainingtracker.MyPreferenceManager
import com.atrainingtracker.trainingtracker.settings.InMemoryPreferencesDataStore
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import com.atrainingtracker.trainingtracker.ui.theme.CockpitThemeMode
import com.atrainingtracker.trainingtracker.ui.theme.resolveEffectiveCockpitThemeState
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.rule.RenderThemeHandler
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Robolectric verification suite for all 6 built-in offline Mapsforge v5 render presets (Light &
 * AMOLED Dark), automatic Light/Dark & tracking-tab dark mode resolution, legacy preference upgrade
 * mapping (including legacy `"CUSTOM"` -> `CYCLING_GRAVEL` per `ATT-10048`), and cache-invalidating
 * hot-swapping (`REQ-MAP-073.1`, `REQ-MAP-073.2`, `TST-MAP-076.1`, `TST-MAP-076.2`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineMapThemeManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
    }

    @Tst("TST-MAP-076.1")
    @Test
    fun allSixBuiltInPresets_parseCleanlyInLightAndDarkViaMapsforgeRenderThemeHandler() {
        val app = context.applicationContext as Application
        AndroidGraphicFactory.createInstance(app)

        // Validate every bundled XML asset passes our XXE-safe schema validator
        val bundledAssets = listOf(
            OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO,
            OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK,
            OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL,
            OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED
        )
        val xmlByAsset = bundledAssets.associateWith { asset ->
            val bytes = context.assets
                .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$asset")
                .use { it.readBytes() }
            assertTrue("Bundled $asset must pass XML validator", OfflineMapThemeManager.validateThemeXml(bytes))
            String(bytes, StandardCharsets.UTF_8)
        }

        // Verify key cartographic semantics per bundled style
        for (asset in listOf(OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO, OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK)) {
            val xml = xmlByAsset.getValue(asset)
            assertTrue("$asset must style cycleways", xml.contains("v=\"cycleway\""))
            assertTrue("$asset must style cycle networks", xml.contains("v=\"icn|ncn|rcn|lcn\""))
            assertTrue("$asset must style tracktype grade1-grade5", xml.contains("grade1") && xml.contains("grade5"))
            assertTrue("$asset must style contour lines", xml.contains("contour_ext") && xml.contains("elevation_major"))
            assertTrue(
                "$asset must label contour elevations via both ele (OAM/OSM) and name (Freizeitkarte)",
                xml.contains("<pathText k=\"ele\"") && xml.contains("<pathText k=\"name\"")
            )
        }
        for (asset in listOf(OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL, OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK)) {
            val xml = xmlByAsset.getValue(asset)
            assertTrue("$asset must style sac_scale T1-T6", xml.contains("k=\"sac_scale\"") && xml.contains("alpine_hiking"))
            assertTrue("$asset must style mtb:scale", xml.contains("k=\"mtb:scale\""))
            assertTrue("$asset must style mountain huts & springs", xml.contains("alpine_hut") && xml.contains("spring"))
            assertTrue(
                "$asset must style all contour tiers",
                xml.contains("elevation_minor") && xml.contains("elevation_medium") && xml.contains("elevation_major")
            )
            assertTrue(
                "$asset must label contour elevations via both ele (OAM/OSM) and name (Freizeitkarte)",
                xml.contains("<pathText k=\"ele\"") && xml.contains("<pathText k=\"name\"")
            )
        }
        for (asset in listOf(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT, OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED)) {
            val xml = xmlByAsset.getValue(asset)
            assertFalse("$asset must omit building clutter for cockpit route legibility", xml.contains("k=\"building\""))
            assertTrue("$asset must render road skeleton", xml.contains("k=\"highway\""))
        }

        // Parse EVERY built-in preset (all 6) in BOTH Light and Dark mode through Mapsforge 0.25.0 RenderThemeHandler
        val displayModel = DisplayModel()
        val seenKeys = mutableSetOf<String>()
        assertEquals("Exactly 6 built-in presets must exist", 6, OfflineMapRenderTheme.entries.size)
        for (preset in OfflineMapRenderTheme.BUILT_IN_PRESETS) {
            for (isDark in listOf(false, true)) {
                val resolved = OfflineMapThemeManager.resolveTheme(
                    context = context,
                    preference = preset,
                    isDark = isDark
                )
                assertEquals(preset, resolved.effectiveTheme)
                assertTrue(
                    "Each (preset=$preset, isDark=$isDark) must have a unique themeKey: ${resolved.themeKey}",
                    seenKeys.add(resolved.themeKey)
                )
                val parsed = RenderThemeHandler.getRenderTheme(
                    AndroidGraphicFactory.INSTANCE,
                    displayModel,
                    resolved.xmlRenderTheme
                )
                assertNotNull("Mapsforge RenderThemeHandler must parse $preset (isDark=$isDark)", parsed)
                if (isDark) {
                    assertEquals(
                        "Dark mode for $preset must use AMOLED #121212 canvas (REQ-MAP-021)",
                        0xFF121212.toInt(),
                        parsed.mapBackground
                    )
                }
                parsed.destroy()
            }
        }
        assertEquals("Expected 12 unique (preset, mode) theme keys", 12, seenKeys.size)
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun renderThemeResolution_followsAutoLightDarkAndTrackingTabOverrideAndMigratesLegacyPrefs() = runTest {
        // Legacy preference tokens (including retired CUSTOM) upgrade safely to CYCLING_GRAVEL without crashing
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf(null))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf(""))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("AUTO"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("CUSTOM"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("custom"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("OUTDOOR_CYCLING_TOPO"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("AMOLED_OUTDOOR_DARK"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("CYCLING_TOPO"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("AMOLED_DARK"))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("UNKNOWN_FUTURE_THEME"))
        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, OfflineMapRenderTheme.safeValueOf("hiking_trail"))
        assertEquals(OfflineMapRenderTheme.MINIMAL_COURSE, OfflineMapRenderTheme.safeValueOf(" MINIMAL_COURSE "))
        assertEquals(OfflineMapRenderTheme.STANDARD_STREET, OfflineMapRenderTheme.safeValueOf("STANDARD_STREET"))
        assertEquals(OfflineMapRenderTheme.MAPSFORGE_BIKER, OfflineMapRenderTheme.safeValueOf("MAPSFORGE_BIKER"))
        assertEquals(OfflineMapRenderTheme.ROAD_TOURING, OfflineMapRenderTheme.safeValueOf("ROAD_TOURING"))

        // Global Light vs. Dark follows isDark automatically for every built-in preset
        val cyclingLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.CYCLING_GRAVEL, isDark = false)
        val cyclingDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.CYCLING_GRAVEL, isDark = true)
        assertEquals(OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO, cyclingLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK, cyclingDark.assetFileName)
        assertEquals("builtin:CYCLING_GRAVEL:LIGHT", cyclingLight.themeKey)
        assertEquals("builtin:CYCLING_GRAVEL:DARK", cyclingDark.themeKey)

        val hikingLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.HIKING_TRAIL, isDark = false)
        val hikingDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.HIKING_TRAIL, isDark = true)
        assertEquals(OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL, hikingLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK, hikingDark.assetFileName)

        val minimalLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.MINIMAL_COURSE, isDark = false)
        val minimalDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.MINIMAL_COURSE, isDark = true)
        assertEquals(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT, minimalLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED, minimalDark.assetFileName)

        // Upstream MapsforgeThemes presets use classpath JAR in Light mode and AMOLED Dark in Dark mode
        for (jarPreset in listOf(
            OfflineMapRenderTheme.STANDARD_STREET,
            OfflineMapRenderTheme.MAPSFORGE_BIKER,
            OfflineMapRenderTheme.ROAD_TOURING
        )) {
            val light = OfflineMapThemeManager.resolveTheme(context, jarPreset, isDark = false)
            val dark = OfflineMapThemeManager.resolveTheme(context, jarPreset, isDark = true)
            assertNull("$jarPreset Light must come from classpath JAR, not asset file", light.assetFileName)
            assertEquals(OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK, dark.assetFileName)
        }

        // Tracking-tab dark mode override (CockpitThemeMode.ALWAYS_DARK in Light system theme)
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.MINIMAL_COURSE)
        val trackingMapDark = resolveEffectiveCockpitThemeState(
            screenMode = ScreenMode.TRACKING,
            currentPage = 2,
            cockpitThemeMode = CockpitThemeMode.ALWAYS_DARK,
            isSystemDark = false
        ).darkTheme
        assertTrue("Tracking map tab with ALWAYS_DARK must resolve isDark == true", trackingMapDark)
        val cockpitResolved = OfflineMapThemeManager.resolveActiveTheme(context, isDark = trackingMapDark)
        assertEquals(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED, cockpitResolved.assetFileName)
        assertEquals("builtin:MINIMAL_COURSE:DARK", cockpitResolved.themeKey)

        // Persistence across simulated restart while preserving WorkoutBaseMapType orthogonally
        val prefManager = MyPreferenceManager.createForTesting(context, InMemoryPreferencesDataStore())
        prefManager.setWorkoutMapBaseType(WorkoutBaseMapType.HYBRID)

        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.HIKING_TRAIL)
        OfflineMapPreferences.resetForTesting()
        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, OfflineMapPreferences.getRenderTheme(context))
        assertEquals(WorkoutBaseMapType.HYBRID, prefManager.workoutMapLayerConfigFlow.first().baseMapType)

        // Legacy persisted CUSTOM preference hydrates cleanly to CYCLING_GRAVEL Light/Dark
        context.getSharedPreferences(OfflineMapPreferences.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(OfflineMapPreferences.KEY_RENDER_THEME, "CUSTOM")
            .commit()
        OfflineMapPreferences.resetForTesting()
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapPreferences.getRenderTheme(context))
        val migratedCustom = OfflineMapThemeManager.resolveActiveTheme(context, isDark = true)
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, migratedCustom.effectiveTheme)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK, migratedCustom.assetFileName)
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun syncRenderTheme_invalidatesTileCacheOnPresetAndLightDarkSwitchAndNoOpsWhenUnchanged() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        File(mapsDir, "sample.map").writeBytes(byteArrayOf(1, 2, 3, 4))

        val appliedThemes = mutableListOf<XmlRenderTheme>()
        val fakeProvider = MapsforgeOfflineTileProvider(
            engineFactory = { files, theme, _, _ ->
                if (files.isEmpty()) {
                    null
                } else {
                    appliedThemes.add(theme)
                    object : OfflineVectorTileEngine {
                        override val loadedMapCount: Int = files.size
                        override fun supportsTile(x: Int, y: Int, zoom: Int): Boolean = true
                        override fun renderTilePng(x: Int, y: Int, zoom: Int): ByteArray =
                            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, appliedThemes.size.toByte())
                        override fun close() = Unit
                    }
                }
            }
        )
        OfflineMapTileProviderManager.resetForTesting(fakeProvider)

        // Initial Light Cycling & Gravel sync loads engine & bumps revision
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertEquals("builtin:CYCLING_GRAVEL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(1L, fakeProvider.revision)

        val tile1 = fakeProvider.getTile(10, 10, 12)
        assertNotNull(tile1.data)
        assertEquals(1, fakeProvider.cacheEntryCount())

        // Repeated 1-Hz sync with unchanged theme must be a zero-cost no-op keeping LRU cache warm
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertEquals(1L, fakeProvider.revision)
        assertEquals(1, fakeProvider.cacheEntryCount())

        // Hot-swap to HIKING_TRAIL in Light mode -> evicts stale tiles & bumps revision
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.HIKING_TRAIL)
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertEquals("builtin:HIKING_TRAIL:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(2L, fakeProvider.revision)
        assertEquals("Stale tiles must be evicted on preset switch", 0, fakeProvider.cacheEntryCount())

        val tile2 = fakeProvider.getTile(10, 10, 12)
        assertNotEquals(tile1.data!!.last(), tile2.data!!.last())

        // Flip to Dark Mode -> hot-swaps to HIKING_TRAIL AMOLED Dark, evicts stale light PNG tiles
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = true, sdkInt = 0))
        assertEquals("builtin:HIKING_TRAIL:DARK", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(3L, fakeProvider.revision)
        assertEquals(0, fakeProvider.cacheEntryCount())

        // Hot-swap to MAPSFORGE_BIKER in Light mode
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.MAPSFORGE_BIKER)
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertEquals("builtin:MAPSFORGE_BIKER:LIGHT", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(4L, fakeProvider.revision)
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun expectedThemeKey_handlesAllBuiltInPresets() {
        assertEquals(
            "builtin:CYCLING_GRAVEL:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.CYCLING_GRAVEL, isDark = false)
        )
        assertEquals(
            "builtin:HIKING_TRAIL:DARK",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.HIKING_TRAIL, isDark = true)
        )
        assertEquals(
            "builtin:MINIMAL_COURSE:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.MINIMAL_COURSE, isDark = false)
        )
        assertEquals(
            "builtin:STANDARD_STREET:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.STANDARD_STREET, isDark = false)
        )
        assertEquals(
            "builtin:MAPSFORGE_BIKER:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.MAPSFORGE_BIKER, isDark = false)
        )
        assertEquals(
            "builtin:ROAD_TOURING:DARK",
            OfflineMapThemeManager.expectedThemeKey(OfflineMapRenderTheme.ROAD_TOURING, isDark = true)
        )
    }

    @Tst("TST-MAP-081.4")
    @Test
    fun bundledThemes_declareCalibratedHillshadingBeforeContoursAndKeepPeriodMutedClutterFree() {
        val lightAssets = listOf(
            OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO,
            OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT
        )
        val darkAssets = listOf(
            OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK,
            OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED
        )
        for (asset in lightAssets) {
            val xml = context.assets.open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$asset")
                .use { String(it.readBytes(), StandardCharsets.UTF_8) }
            val hillIdx = xml.indexOf("<hillshading ")
            val contourIdx = xml.indexOf("contour_ext")
            assertTrue("$asset must declare <hillshading>", hillIdx > 0)
            assertTrue("$asset must layer <hillshading> before contours", hillIdx < contourIdx)
            assertTrue("$asset must use dark shadow tint on light canvas", xml.contains("color=\"#FF1A1E24\""))
        }
        for (asset in darkAssets) {
            val xml = context.assets.open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$asset")
                .use { String(it.readBytes(), StandardCharsets.UTF_8) }
            val hillIdx = xml.indexOf("<hillshading ")
            val contourIdx = xml.indexOf("contour_ext")
            assertTrue("$asset must declare <hillshading>", hillIdx > 0)
            assertTrue("$asset must layer <hillshading> before contours", hillIdx < contourIdx)
            assertFalse("$asset AMOLED dark theme must not use invisible black hillshading tint", xml.contains("color=\"#FF000000\""))
        }
        for (mutedAsset in listOf(
            OfflineMapThemeManager.ASSET_PERIOD_MUTED_LIGHT,
            OfflineMapThemeManager.ASSET_PERIOD_MUTED_DARK
        )) {
            val xml = context.assets.open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$mutedAsset")
                .use { String(it.readBytes(), StandardCharsets.UTF_8) }
            assertFalse("$mutedAsset must remain clutter-free without <hillshading>", xml.contains("<hillshading"))
        }
    }

    @Tst("TST-MAP-076.1")
    @Test
    fun contourBearingThemes_toneDownContourStrokesAndGateSparseElevationLabels() {
        data class ContourBudget(
            val asset: String,
            val minZoomMinor: Int,
            val minZoomMedium: Int,
            val minZoomMajor: Int,
            val minZoomGeneric: Int,
            val maxStrokeMinor: Float,
            val maxStrokeMedium: Float,
            val maxStrokeMajor: Float,
            val maxStrokeGeneric: Float,
            val minLabelZoomMajor: Int,
            val expectMediumLabels: Boolean,
            val minRepeatGap: Float,
            val minRepeatStart: Float
        )

        val budgets = listOf(
            ContourBudget(
                asset = OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL,
                minZoomMinor = 14,
                minZoomMedium = 13,
                minZoomMajor = 11,
                minZoomGeneric = 13,
                maxStrokeMinor = 0.35f,
                maxStrokeMedium = 0.5f,
                maxStrokeMajor = 0.75f,
                maxStrokeGeneric = 0.4f,
                minLabelZoomMajor = 13,
                expectMediumLabels = true,
                minRepeatGap = 240f,
                minRepeatStart = 55f
            ),
            ContourBudget(
                asset = OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK,
                minZoomMinor = 14,
                minZoomMedium = 13,
                minZoomMajor = 11,
                minZoomGeneric = 13,
                maxStrokeMinor = 0.35f,
                maxStrokeMedium = 0.5f,
                maxStrokeMajor = 0.75f,
                maxStrokeGeneric = 0.4f,
                minLabelZoomMajor = 13,
                expectMediumLabels = true,
                minRepeatGap = 240f,
                minRepeatStart = 55f
            ),
            ContourBudget(
                asset = OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO,
                minZoomMinor = 15,
                minZoomMedium = 14,
                minZoomMajor = 12,
                minZoomGeneric = 14,
                maxStrokeMinor = 0.3f,
                maxStrokeMedium = 0.45f,
                maxStrokeMajor = 0.65f,
                maxStrokeGeneric = 0.35f,
                minLabelZoomMajor = 14,
                expectMediumLabels = false,
                minRepeatGap = 280f,
                minRepeatStart = 65f
            ),
            ContourBudget(
                asset = OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK,
                minZoomMinor = 15,
                minZoomMedium = 14,
                minZoomMajor = 12,
                minZoomGeneric = 14,
                maxStrokeMinor = 0.3f,
                maxStrokeMedium = 0.45f,
                maxStrokeMajor = 0.65f,
                maxStrokeGeneric = 0.35f,
                minLabelZoomMajor = 14,
                expectMediumLabels = false,
                minRepeatGap = 280f,
                minRepeatStart = 65f
            )
        )

        val dbf = DocumentBuilderFactory.newInstance()
        val argbRegex = Regex("^#([0-9A-Fa-f]{2})[0-9A-Fa-f]{6}$")

        fun directChildElements(parent: Element, tagName: String): List<Element> {
            val result = mutableListOf<Element>()
            val nodes = parent.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node is Element && node.tagName == tagName) {
                    result.add(node)
                }
            }
            return result
        }

        fun assertTranslucentColor(asset: String, label: String, color: String, maxAlpha: Int) {
            val match = argbRegex.matchEntire(color)
            assertNotNull("$asset $label must use translucent #AARRGGBB color, got '$color'", match)
            val alpha = match!!.groupValues[1].toInt(16)
            assertTrue(
                "$asset $label alpha 0x${alpha.toString(16)} must be muted (<= 0x${maxAlpha.toString(16)})",
                alpha in 0x30..maxAlpha
            )
        }

        fun assertContourLine(
            asset: String,
            tier: String,
            rule: Element,
            expectedMinZoom: Int,
            maxStrokeWidth: Float
        ) {
            val zoomMin = rule.getAttribute("zoom-min").toIntOrNull()
            assertNotNull("$asset $tier must specify zoom-min", zoomMin)
            assertTrue(
                "$asset $tier zoom-min=$zoomMin must be >= $expectedMinZoom",
                zoomMin!! >= expectedMinZoom
            )
            val lines = directChildElements(rule, "line")
            assertEquals("$asset $tier must declare exactly one <line>", 1, lines.size)
            val line = lines.single()
            assertEquals(
                "$asset $tier contour <line> must set scale=\"none\" to avoid zoom stroke bloat",
                "none",
                line.getAttribute("scale")
            )
            val width = line.getAttribute("stroke-width").toFloatOrNull()
            assertNotNull("$asset $tier must declare numeric stroke-width", width)
            assertTrue(
                "$asset $tier stroke-width=$width must be > 0 and <= $maxStrokeWidth",
                width!! > 0f && width <= maxStrokeWidth
            )
            assertTranslucentColor(asset, "$tier stroke", line.getAttribute("stroke"), maxAlpha = 0xA0)
        }

        fun assertSparseZoomGatedLabels(
            asset: String,
            tier: String,
            rule: Element,
            minLabelZoom: Int,
            minRepeatGap: Float,
            minRepeatStart: Float
        ) {
            assertTrue(
                "$asset $tier must not place un-gated <pathText> directly under contour <rule>",
                directChildElements(rule, "pathText").isEmpty()
            )
            val nestedRules = directChildElements(rule, "rule")
            assertEquals("$asset $tier must nest elevation labels in a zoom-gated <rule>", 1, nestedRules.size)
            val labelRule = nestedRules.single()
            val labelZoom = labelRule.getAttribute("zoom-min").toIntOrNull()
            assertNotNull("$asset $tier label <rule> must specify zoom-min", labelZoom)
            assertTrue(
                "$asset $tier label zoom-min=$labelZoom must be >= $minLabelZoom",
                labelZoom!! >= minLabelZoom
            )

            val pathTexts = directChildElements(labelRule, "pathText")
            val keys = pathTexts.map { it.getAttribute("k") }.toSet()
            assertEquals(
                "$asset $tier must preserve dual OAM (ele) + Freizeitkarte (name) contour labels",
                setOf("ele", "name"),
                keys
            )
            for (pt in pathTexts) {
                assertTrue(
                    "$asset $tier <pathText> must not carry invalid zoom-min/zoom-max attributes",
                    !pt.hasAttribute("zoom-min") && !pt.hasAttribute("zoom-max")
                )
                val fontStyle = pt.getAttribute("font-style")
                assertTrue(
                    "$asset $tier contour <pathText> must not use bold weight (got '$fontStyle')",
                    fontStyle.isEmpty() || fontStyle == "normal"
                )
                val fontSize = pt.getAttribute("font-size").toFloatOrNull()
                assertNotNull("$asset $tier <pathText> must specify font-size", fontSize)
                assertTrue(
                    "$asset $tier contour font-size=$fontSize must stay subtle (<= 7.5)",
                    fontSize!! in 6.0f..7.5f
                )
                val repeatGap = pt.getAttribute("repeat-gap").toFloatOrNull()
                assertNotNull("$asset $tier <pathText> must declare repeat-gap", repeatGap)
                assertTrue(
                    "$asset $tier repeat-gap=$repeatGap must be >= $minRepeatGap",
                    repeatGap!! >= minRepeatGap
                )
                val repeatStart = pt.getAttribute("repeat-start").toFloatOrNull()
                assertNotNull("$asset $tier <pathText> must declare repeat-start", repeatStart)
                assertTrue(
                    "$asset $tier repeat-start=$repeatStart must be >= $minRepeatStart",
                    repeatStart!! >= minRepeatStart
                )
                val priority = pt.getAttribute("priority").toIntOrNull()
                assertNotNull("$asset $tier <pathText> must declare negative priority", priority)
                assertTrue(
                    "$asset $tier priority=$priority must be < 0 so roads/trails/places win label space",
                    priority!! < 0
                )
                assertTranslucentColor(asset, "$tier label fill", pt.getAttribute("fill"), maxAlpha = 0xB8)
            }
        }

        for (budget in budgets) {
            val bytes = context.assets
                .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}${budget.asset}")
                .use { it.readBytes() }
            val doc = dbf.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
            val rules = doc.getElementsByTagName("rule")
            val contourRules = mutableMapOf<String, Element>()
            for (i in 0 until rules.length) {
                val el = rules.item(i) as Element
                val k = el.getAttribute("k")
                val v = el.getAttribute("v")
                if (k == "contour_ext" && v in setOf("elevation_minor", "elevation_medium", "elevation_major")) {
                    contourRules[v] = el
                } else if (k == "contour" && v == "elevation") {
                    contourRules["contour=elevation"] = el
                }
            }

            assertEquals(
                "${budget.asset} must define all 4 contour rules",
                setOf("elevation_minor", "elevation_medium", "elevation_major", "contour=elevation"),
                contourRules.keys
            )

            val minor = contourRules.getValue("elevation_minor")
            val medium = contourRules.getValue("elevation_medium")
            val major = contourRules.getValue("elevation_major")
            val generic = contourRules.getValue("contour=elevation")

            assertContourLine(budget.asset, "elevation_minor", minor, budget.minZoomMinor, budget.maxStrokeMinor)
            assertTrue("${budget.asset} elevation_minor must remain unlabeled", minor.getElementsByTagName("pathText").length == 0)

            assertContourLine(budget.asset, "elevation_medium", medium, budget.minZoomMedium, budget.maxStrokeMedium)
            if (budget.expectMediumLabels) {
                assertSparseZoomGatedLabels(budget.asset, "elevation_medium", medium, 16, budget.minRepeatGap, budget.minRepeatStart)
            } else {
                assertTrue("${budget.asset} elevation_medium must remain unlabeled", medium.getElementsByTagName("pathText").length == 0)
            }

            assertContourLine(budget.asset, "elevation_major", major, budget.minZoomMajor, budget.maxStrokeMajor)
            assertSparseZoomGatedLabels(budget.asset, "elevation_major", major, budget.minLabelZoomMajor, budget.minRepeatGap, budget.minRepeatStart)

            assertContourLine(budget.asset, "contour=elevation", generic, budget.minZoomGeneric, budget.maxStrokeGeneric)
            assertSparseZoomGatedLabels(budget.asset, "contour=elevation", generic, 15, budget.minRepeatGap, budget.minRepeatStart)
        }
    }
}
