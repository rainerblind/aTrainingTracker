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
import org.mapsforge.core.graphics.Bitmap
import org.mapsforge.core.graphics.Curve
import org.mapsforge.core.graphics.Display
import org.mapsforge.core.graphics.Paint
import org.mapsforge.core.graphics.Position
import org.mapsforge.core.graphics.SymbolOrientation
import org.mapsforge.core.graphics.TextOrientation
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rectangle
import org.mapsforge.core.model.Tag
import org.mapsforge.core.model.Tile
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MultiMapDataStore
import org.mapsforge.map.datastore.PointOfInterest
import org.mapsforge.map.layer.renderer.PolylineContainer
import org.mapsforge.map.layer.renderer.RendererJob
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.rendertheme.RenderCallback
import org.mapsforge.map.rendertheme.RenderContext
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.rule.RenderThemeFuture
import org.mapsforge.map.rendertheme.rule.RenderThemeHandler
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilder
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
        OfflineMapThemeManager.documentBuilderFactoryProvider = { DocumentBuilderFactory.newInstance() }
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapThemeManager.documentBuilderFactoryProvider = { DocumentBuilderFactory.newInstance() }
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
            expectedMinZoom: Int?,
            maxStrokeWidth: Float
        ) {
            if (expectedMinZoom != null) {
                val zoomMin = rule.getAttribute("zoom-min").toIntOrNull()
                assertNotNull("$asset $tier must specify zoom-min", zoomMin)
                assertTrue(
                    "$asset $tier zoom-min=$zoomMin must be >= $expectedMinZoom",
                    zoomMin!! >= expectedMinZoom
                )
            }
            val lines = directChildElements(rule, "line")
            assertEquals("$asset $tier must declare exactly one <line>", 1, lines.size)
            val line = lines.single()
            assertEquals(
                "$asset $tier contour <line> must set scale=\"none\" to avoid zoom stroke bloat",
                "none",
                line.getAttribute("scale")
            )
            assertEquals(
                "$asset $tier contour <line> must set curve=\"cubic\" to smooth DEM staircases",
                "cubic",
                line.getAttribute("curve")
            )
            assertEquals(
                "$asset $tier contour <line> must set stroke-linejoin=\"round\"",
                "round",
                line.getAttribute("stroke-linejoin")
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

            val genericZoomMin = generic.getAttribute("zoom-min").toIntOrNull()
            assertNotNull("${budget.asset} contour=elevation must specify zoom-min", genericZoomMin)
            assertTrue(
                "${budget.asset} contour=elevation zoom-min=$genericZoomMin must be >= ${budget.minZoomGeneric}",
                genericZoomMin!! >= budget.minZoomGeneric
            )
            assertTrue(
                "${budget.asset} contour=elevation must guard fallback behind k=\"contour_ext\" v=\"~\" (no direct <line>)",
                directChildElements(generic, "line").isEmpty()
            )
            val guardRules = directChildElements(generic, "rule")
            assertEquals("${budget.asset} contour=elevation must wrap fallback in one contour_ext=~ guard rule", 1, guardRules.size)
            val guardRule = guardRules.single()
            assertEquals("contour_ext", guardRule.getAttribute("k"))
            assertEquals("~", guardRule.getAttribute("v"))
            assertContourLine(budget.asset, "contour=elevation[contour_ext=~]", guardRule, expectedMinZoom = null, maxStrokeWidth = budget.maxStrokeGeneric)
            assertSparseZoomGatedLabels(budget.asset, "contour=elevation[contour_ext=~]", guardRule, 15, budget.minRepeatGap, budget.minRepeatStart)
        }

        // Minimal Course Light/AMOLED major contour lines must also smooth DEM staircases
        for (minimalAsset in listOf(
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED
        )) {
            val bytes = context.assets
                .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$minimalAsset")
                .use { it.readBytes() }
            val doc = dbf.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
            val rules = doc.getElementsByTagName("rule")
            var foundMajor = false
            for (i in 0 until rules.length) {
                val el = rules.item(i) as Element
                if (el.getAttribute("k") == "contour_ext" && el.getAttribute("v") == "elevation_major") {
                    foundMajor = true
                    val line = directChildElements(el, "line").single()
                    assertEquals("$minimalAsset major contour must use curve=\"cubic\"", "cubic", line.getAttribute("curve"))
                    assertEquals("$minimalAsset major contour must use stroke-linejoin=\"round\"", "round", line.getAttribute("stroke-linejoin"))
                }
            }
            assertTrue("$minimalAsset must declare contour_ext=elevation_major", foundMajor)
        }
    }

    @Tst("TST-MAP-076.1")
    @Test
    fun trailAndTrackThemes_coverFreizeitkarteAndOsmTagsWithCrispNonBloatingDashes() {
        val dbf = DocumentBuilderFactory.newInstance()
        val allBundledThemes = listOf(
            OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL,
            OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK,
            OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO,
            OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT,
            OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED
        )
        val trailWayValues = setOf(
            "track", "feldweg1", "feldweg023", "feldweg45",
            "path", "footway", "bridleway", "fussweg", "reitweg",
            "bergweg1", "bergweg2", "bergweg3", "bergweg4", "bergweg5", "bergweg6",
            "via_ferrata", "steps", "radweg", "radfussweg"
        )
        val hikingThemes = setOf(
            OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL,
            OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK
        )
        val cyclingThemes = setOf(
            OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO,
            OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK
        )

        fun collectRuleValueTokens(doc: org.w3c.dom.Document, key: String): Set<String> {
            val tokens = mutableSetOf<String>()
            val rules = doc.getElementsByTagName("rule")
            for (i in 0 until rules.length) {
                val el = rules.item(i) as Element
                val keys = el.getAttribute("k").split("|")
                if (key in keys) {
                    tokens.addAll(el.getAttribute("v").split("|"))
                }
            }
            return tokens
        }

        fun hasExclusiveFallbackRule(doc: org.w3c.dom.Document, key: String): Boolean {
            val rules = doc.getElementsByTagName("rule")
            for (i in 0 until rules.length) {
                val el = rules.item(i) as Element
                if (el.getAttribute("k") == key && el.getAttribute("v").startsWith("-|")) {
                    return true
                }
            }
            return false
        }

        for (asset in allBundledThemes) {
            val bytes = context.assets
                .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}$asset")
                .use { it.readBytes() }
            val doc = dbf.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
            val highwayTokens = collectRuleValueTokens(doc, "highway")

            // 1. Every bundled theme must cover both OSM and Freizeitkarte track/path/trail/cycleway tags
            for (required in listOf(
                "track", "feldweg1", "feldweg023", "feldweg45",
                "path", "footway", "bridleway", "fussweg", "reitweg",
                "bergweg1", "bergweg2", "bergweg3", "bergweg4", "bergweg5", "bergweg6",
                "via_ferrata", "cycleway", "radweg", "radfussweg", "service_small"
            )) {
                assertTrue(
                    "$asset must match highway=$required for OSM/Freizeitkarte parity",
                    required in highwayTokens
                )
            }

            // 2. Hiking and Cycling themes must use exclusive-negation catch-all fallbacks so untyped or
            // unexpected tracktype / sac_scale / bicycle values never drop tracks or paths
            if (asset in hikingThemes) {
                assertTrue("$asset must declare tracktype exclusive fallback (-|...)", hasExclusiveFallbackRule(doc, "tracktype"))
                assertTrue("$asset must declare sac_scale exclusive fallback (-|...)", hasExclusiveFallbackRule(doc, "sac_scale"))
                assertTrue("$asset must style Freizeitkarte highway=routehiking", "routehiking" in highwayTokens)
                val mtbTokens = collectRuleValueTokens(doc, "mtb:scale")
                assertTrue("$asset must match Freizeitkarte mtb:scale=mtbs_0..mtbs_5", "mtbs_0" in mtbTokens && "mtbs_5" in mtbTokens)
            }
            if (asset in cyclingThemes) {
                assertTrue("$asset must declare tracktype exclusive fallback (-|...)", hasExclusiveFallbackRule(doc, "tracktype"))
                assertTrue("$asset must declare bicycle exclusive fallback (-|...)", hasExclusiveFallbackRule(doc, "bicycle"))
                assertTrue("$asset must style Freizeitkarte highway=routebicycle", "routebicycle" in highwayTokens)
                val bicycleTokens = collectRuleValueTokens(doc, "bicycle")
                assertTrue(
                    "$asset must match Freizeitkarte bicycle_designated/bicycle_yes",
                    "bicycle_designated" in bicycleTokens && "bicycle_yes" in bicycleTokens
                )
            }

            // 3. Every dashed trail/track/route <line> must declare scale="none", restrained width <= 1.25,
            // and proportional dash length (preventing thick square blocks at z15-z18)
            val lines = doc.getElementsByTagName("line")
            var checkedDashedTrailLines = 0
            for (i in 0 until lines.length) {
                val line = lines.item(i) as Element
                val dashArray = line.getAttribute("stroke-dasharray")
                if (dashArray.isBlank()) continue
                var parent = line.parentNode
                var isTrailOrRouteRule = false
                var isStepsRule = false
                while (parent is Element && parent.tagName == "rule") {
                    val k = parent.getAttribute("k")
                    val vTokens = parent.getAttribute("v").split("|").toSet()
                    if (k == "highway" && (vTokens.any { it in trailWayValues } || "routehiking" in vTokens || "routebicycle" in vTokens || "routemtb" in vTokens)) {
                        isTrailOrRouteRule = true
                        if ("steps" in vTokens) isStepsRule = true
                    }
                    if (k in setOf("tracktype", "sac_scale", "mtb:scale", "network", "route", "surface")) {
                        isTrailOrRouteRule = true
                    }
                    parent = parent.parentNode
                }
                if (!isTrailOrRouteRule) continue
                checkedDashedTrailLines++

                assertEquals(
                    "$asset dashed trail line (dasharray=$dashArray) must set scale=\"none\" to prevent zoom bloat",
                    "none",
                    line.getAttribute("scale")
                )
                val strokeWidth = line.getAttribute("stroke-width").toFloatOrNull()
                assertNotNull("$asset dashed trail line must declare numeric stroke-width", strokeWidth)
                assertTrue(
                    "$asset dashed trail stroke-width=$strokeWidth must stay refined (<= 1.25)",
                    strokeWidth!! in 0.7f..1.25f
                )
                if (!isStepsRule) {
                    val firstDash = dashArray.split(",").first().trim().toFloatOrNull()
                    assertNotNull("$asset dashed trail dasharray must start with a numeric dash length", firstDash)
                    assertTrue(
                        "$asset dashed trail dash ($firstDash) must be >= 1.5x stroke-width ($strokeWidth) to stay sleek, not blocky",
                        firstDash!! >= strokeWidth * 1.5f
                    )
                }
            }
            assertTrue("$asset must validate dashed trail lines", checkedDashedTrailLines >= 2)
        }
    }

    @Tst("TST-MAP-076.1")
    @Test
    fun mapsforgeRenderTheme_matchesFreizeitkarteAndOsmTrailsWithBoundedStrokeWidthAtHighZoom() {
        val app = context.applicationContext as Application
        AndroidGraphicFactory.createInstance(app)

        val tile16 = Tile(33045, 24189, 16.toByte(), 256)
        val dummyCoords = arrayOf(Point(10.0, 10.0), Point(200.0, 200.0))
        val emptyStore = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
        val displayModel = DisplayModel().apply {
            setUserScaleFactor(1.0f)
            setFixedTileSize(256)
        }

        val commonCases = listOf(
            "Freizeitkarte feldweg1" to listOf(Tag("highway", "feldweg1")),
            "Freizeitkarte feldweg023" to listOf(Tag("highway", "feldweg023")),
            "Freizeitkarte feldweg023_bridge" to listOf(Tag("highway", "feldweg023_bridge")),
            "Freizeitkarte feldweg45" to listOf(Tag("highway", "feldweg45")),
            "Freizeitkarte fussweg" to listOf(Tag("highway", "fussweg")),
            "Freizeitkarte reitweg" to listOf(Tag("highway", "reitweg")),
            "Freizeitkarte bergweg1" to listOf(Tag("highway", "bergweg1")),
            "Freizeitkarte bergweg4" to listOf(Tag("highway", "bergweg4")),
            "Freizeitkarte bergweg6" to listOf(Tag("highway", "bergweg6")),
            "Freizeitkarte via_ferrata" to listOf(Tag("highway", "via_ferrata")),
            "Freizeitkarte radweg" to listOf(Tag("highway", "radweg")),
            "Freizeitkarte radfussweg" to listOf(Tag("highway", "radfussweg")),
            "OSM untyped track" to listOf(Tag("highway", "track")),
            "OSM unexpected tracktype" to listOf(Tag("highway", "track"), Tag("tracktype", "custom_grade")),
            "OSM plain path" to listOf(Tag("highway", "path")),
            "OSM path with bicycle=bicycle_permissive" to listOf(Tag("highway", "path"), Tag("bicycle", "bicycle_permissive")),
            "OSM path with bicycle=permissive" to listOf(Tag("highway", "path"), Tag("bicycle", "permissive")),
            "OSM path with unexpected sac_scale" to listOf(Tag("highway", "path"), Tag("sac_scale", "custom_t0"))
        )

        val presetsToAudit = listOf(
            OfflineMapRenderTheme.HIKING_TRAIL to false,
            OfflineMapRenderTheme.HIKING_TRAIL to true,
            OfflineMapRenderTheme.CYCLING_GRAVEL to false,
            OfflineMapRenderTheme.CYCLING_GRAVEL to true,
            OfflineMapRenderTheme.MINIMAL_COURSE to false,
            OfflineMapRenderTheme.MINIMAL_COURSE to true
        )

        val scale = displayModel.scaleFactor
        for ((preset, isDark) in presetsToAudit) {
            val resolved = OfflineMapThemeManager.resolveTheme(context, preset, isDark)
            val themeFuture = RenderThemeFuture(AndroidGraphicFactory.INSTANCE, resolved.xmlRenderTheme, displayModel)
            themeFuture.run()
            val job = RendererJob(tile16, emptyStore, themeFuture, displayModel, 1.0f, false, false)
            val renderContext = RenderContext(job, AndroidGraphicFactory.INSTANCE)

            try {
                val cases = buildList {
                    addAll(commonCases)
                    if (preset == OfflineMapRenderTheme.HIKING_TRAIL) {
                        add("Freizeitkarte routehiking" to listOf(Tag("highway", "routehiking")))
                        add("Freizeitkarte mtbs_2" to listOf(Tag("highway", "path"), Tag("mtb:scale", "mtbs_2")))
                    }
                    if (preset == OfflineMapRenderTheme.CYCLING_GRAVEL) {
                        add("Freizeitkarte routebicycle" to listOf(Tag("highway", "routebicycle")))
                        add("Freizeitkarte routemtb" to listOf(Tag("highway", "routemtb")))
                    }
                }

                for ((label, tags) in cases) {
                    val emittedStrokeWidths = mutableListOf<Float>()
                    val callback = object : RenderCallback {
                        override fun renderArea(rc: RenderContext, fill: Paint?, stroke: Paint?, level: Int, way: PolylineContainer) = Unit
                        override fun renderAreaCaption(rc: RenderContext, display: Display, priority: Int, caption: String, horizontalOffset: Float, verticalOffset: Float, fill: Paint, stroke: Paint, position: Position, maxTextWidth: Int, way: PolylineContainer) = Unit
                        override fun renderAreaSymbol(rc: RenderContext, display: Display, priority: Int, symbol: Bitmap, way: PolylineContainer) = Unit
                        override fun renderPointOfInterestCaption(rc: RenderContext, display: Display, priority: Int, caption: String, horizontalOffset: Float, verticalOffset: Float, fill: Paint, stroke: Paint, position: Position, maxTextWidth: Int, poi: PointOfInterest) = Unit
                        override fun renderPointOfInterestCircle(rc: RenderContext, radius: Float, fill: Paint?, stroke: Paint?, level: Int, poi: PointOfInterest) = Unit
                        override fun renderPointOfInterestSymbol(rc: RenderContext, display: Display, priority: Int, boundary: Rectangle, symbol: Bitmap, poi: PointOfInterest) = Unit
                        override fun renderWay(rc: RenderContext, stroke: Paint, dy: Float, curveStyle: Curve, level: Int, way: PolylineContainer) {
                            emittedStrokeWidths.add(stroke.strokeWidth)
                        }
                        override fun renderWaySymbol(rc: RenderContext, display: Display, priority: Int, symbol: Bitmap, dy: Float, boundary: Rectangle, repeat: Boolean, repeatGap: Float, repeatStart: Float, symbolOrientation: SymbolOrientation, way: PolylineContainer) = Unit
                        override fun renderWayText(rc: RenderContext, display: Display, priority: Int, text: String, dy: Float, fill: Paint, stroke: Paint, repeat: Boolean, repeatGap: Float, repeatStart: Float, textOrientation: TextOrientation, way: PolylineContainer) = Unit
                    }

                    val polyline = PolylineContainer(dummyCoords, tile16, tile16, tags)
                    renderContext.renderTheme.matchLinearWay(callback, renderContext, polyline)

                    assertTrue(
                        "$preset (isDark=$isDark) MUST render $label ($tags) at z16 without dropping it",
                        emittedStrokeWidths.isNotEmpty()
                    )

                    // Solid paved tracks (feldweg1) and cycleways (radweg/radfussweg in Cycling/Minimal) may use casing/road scaling;
                    // all dashed trails & forest tracks must stay strictly bounded at z16 (no 5.06x zoom-stroke bloat!)
                    val isSolidCasedOrCycleway = label.contains("feldweg1") ||
                        (preset != OfflineMapRenderTheme.HIKING_TRAIL && (label.contains("radweg") || label.contains("radfussweg")))
                    if (!isSolidCasedOrCycleway) {
                        val maxAllowedPx = 2.1f * scale // includes optional 1.9 halo on SAC bergweg1-6/via_ferrata
                        val coreWidthPx = emittedStrokeWidths.last()
                        assertTrue(
                            "$preset (isDark=$isDark) $label z16 core strokeWidth=${coreWidthPx}px must stay refined (<= ${1.3f * scale}px, no zoom bloat)",
                            coreWidthPx <= 1.3f * scale
                        )
                        assertTrue(
                            "$preset (isDark=$isDark) $label z16 max strokeWidth=${emittedStrokeWidths.max()}px must be <= ${maxAllowedPx}px",
                            emittedStrokeWidths.max() <= maxAllowedPx
                        )
                    }
                }
            } finally {
                renderContext.destroy()
                themeFuture.decrementRefCount()
            }
        }
        emptyStore.close()
    }

    @Tst("TST-MAP-076.1")
    @Test
    fun mapsforgeRenderTheme_rendersContoursOnceWithCubicCurveAndNoDoubleDraw() {
        val app = context.applicationContext as Application
        AndroidGraphicFactory.createInstance(app)

        val tile14 = Tile(8261, 6047, 14.toByte(), 256)
        val tile16 = Tile(33045, 24189, 16.toByte(), 256)
        val staircaseCoords = arrayOf(
            Point(20.0, 220.0),
            Point(50.0, 220.0),
            Point(50.0, 190.0),
            Point(80.0, 190.0),
            Point(80.0, 160.0),
            Point(110.0, 160.0),
            Point(110.0, 130.0),
            Point(140.0, 130.0)
        )
        val emptyStore = MultiMapDataStore(MultiMapDataStore.DataPolicy.RETURN_ALL)
        val displayModel = DisplayModel().apply {
            setUserScaleFactor(1.0f)
            setFixedTileSize(256)
        }

        data class RenderCapture(
            val curves: MutableList<Curve> = mutableListOf(),
            val strokeWidths: MutableList<Float> = mutableListOf(),
            val texts: MutableList<String> = mutableListOf()
        )

        fun captureContourMatch(
            preset: OfflineMapRenderTheme,
            isDark: Boolean,
            tile: Tile,
            tags: List<Tag>
        ): RenderCapture {
            val resolved = OfflineMapThemeManager.resolveTheme(context, preset, isDark)
            val themeFuture = RenderThemeFuture(AndroidGraphicFactory.INSTANCE, resolved.xmlRenderTheme, displayModel)
            themeFuture.run()
            val job = RendererJob(tile, emptyStore, themeFuture, displayModel, 1.0f, false, false)
            val renderContext = RenderContext(job, AndroidGraphicFactory.INSTANCE)
            val capture = RenderCapture()
            try {
                val callback = object : RenderCallback {
                    override fun renderArea(rc: RenderContext, fill: Paint?, stroke: Paint?, level: Int, way: PolylineContainer) = Unit
                    override fun renderAreaCaption(rc: RenderContext, display: Display, priority: Int, caption: String, horizontalOffset: Float, verticalOffset: Float, fill: Paint, stroke: Paint, position: Position, maxTextWidth: Int, way: PolylineContainer) = Unit
                    override fun renderAreaSymbol(rc: RenderContext, display: Display, priority: Int, symbol: Bitmap, way: PolylineContainer) = Unit
                    override fun renderPointOfInterestCaption(rc: RenderContext, display: Display, priority: Int, caption: String, horizontalOffset: Float, verticalOffset: Float, fill: Paint, stroke: Paint, position: Position, maxTextWidth: Int, poi: PointOfInterest) = Unit
                    override fun renderPointOfInterestCircle(rc: RenderContext, radius: Float, fill: Paint?, stroke: Paint?, level: Int, poi: PointOfInterest) = Unit
                    override fun renderPointOfInterestSymbol(rc: RenderContext, display: Display, priority: Int, boundary: Rectangle, symbol: Bitmap, poi: PointOfInterest) = Unit
                    override fun renderWay(rc: RenderContext, stroke: Paint, dy: Float, curveStyle: Curve, level: Int, way: PolylineContainer) {
                        capture.curves.add(curveStyle)
                        capture.strokeWidths.add(stroke.strokeWidth)
                    }
                    override fun renderWaySymbol(rc: RenderContext, display: Display, priority: Int, symbol: Bitmap, dy: Float, boundary: Rectangle, repeat: Boolean, repeatGap: Float, repeatStart: Float, symbolOrientation: SymbolOrientation, way: PolylineContainer) = Unit
                    override fun renderWayText(rc: RenderContext, display: Display, priority: Int, text: String, dy: Float, fill: Paint, stroke: Paint, repeat: Boolean, repeatGap: Float, repeatStart: Float, textOrientation: TextOrientation, way: PolylineContainer) {
                        capture.texts.add(text)
                    }
                }
                val polyline = PolylineContainer(staircaseCoords, tile, tile, tags)
                renderContext.renderTheme.matchLinearWay(callback, renderContext, polyline)
            } finally {
                renderContext.destroy()
                themeFuture.decrementRefCount()
            }
            return capture
        }

        val topoPresets = listOf(
            OfflineMapRenderTheme.HIKING_TRAIL to false,
            OfflineMapRenderTheme.HIKING_TRAIL to true,
            OfflineMapRenderTheme.CYCLING_GRAVEL to false,
            OfflineMapRenderTheme.CYCLING_GRAVEL to true
        )

        for ((preset, isDark) in topoPresets) {
            // 1. Freizeitkarte major contour carries BOTH contour=elevation and contour_ext=elevation_major -> strictly 1 stroke & 1 label
            val fzkMajor = captureContourMatch(
                preset, isDark, tile16,
                listOf(Tag("contour", "elevation"), Tag("contour_ext", "elevation_major"), Tag("name", "500"))
            )
            assertEquals("$preset (isDark=$isDark) Freizeitkarte major contour must stroke exactly once (no double-draw)", 1, fzkMajor.curves.size)
            assertEquals("$preset (isDark=$isDark) Freizeitkarte major contour must use Curve.CUBIC", Curve.CUBIC, fzkMajor.curves.single())
            assertEquals("$preset (isDark=$isDark) Freizeitkarte major contour must emit exactly one '500' pathText", listOf("500"), fzkMajor.texts)

            // 2. Freizeitkarte medium contour -> strictly 1 cubic stroke; labeled in Hiking at z16, unlabeled in Cycling
            val fzkMedium = captureContourMatch(
                preset, isDark, tile16,
                listOf(Tag("contour", "elevation"), Tag("contour_ext", "elevation_medium"), Tag("name", "450"))
            )
            assertEquals("$preset (isDark=$isDark) Freizeitkarte medium contour must stroke exactly once", 1, fzkMedium.curves.size)
            assertEquals(Curve.CUBIC, fzkMedium.curves.single())
            val expectedMediumTexts = if (preset == OfflineMapRenderTheme.HIKING_TRAIL) listOf("450") else emptyList()
            assertEquals("$preset (isDark=$isDark) Freizeitkarte medium contour label count mismatch", expectedMediumTexts, fzkMedium.texts)

            // 3. Freizeitkarte minor contour at z16 -> strictly 1 cubic stroke and ZERO labels (never leaked from contour=elevation)
            val fzkMinorZ16 = captureContourMatch(
                preset, isDark, tile16,
                listOf(Tag("contour", "elevation"), Tag("contour_ext", "elevation_minor"), Tag("name", "410"))
            )
            assertEquals("$preset (isDark=$isDark) Freizeitkarte minor contour must stroke exactly once at z16", 1, fzkMinorZ16.curves.size)
            assertEquals(Curve.CUBIC, fzkMinorZ16.curves.single())
            assertTrue("$preset (isDark=$isDark) Freizeitkarte minor contour must stay unlabeled", fzkMinorZ16.texts.isEmpty())

            // 4. Cycling minor contour has zoom-min=15 -> must NOT draw prematurely at z14 via contour=elevation fallback
            if (preset == OfflineMapRenderTheme.CYCLING_GRAVEL) {
                val fzkMinorZ14 = captureContourMatch(
                    preset, isDark, tile14,
                    listOf(Tag("contour", "elevation"), Tag("contour_ext", "elevation_minor"), Tag("name", "410"))
                )
                assertTrue("$preset (isDark=$isDark) minor contour must stay hidden at z14", fzkMinorZ14.curves.isEmpty())
                assertTrue("$preset (isDark=$isDark) minor contour must emit no labels at z14", fzkMinorZ14.texts.isEmpty())
            }

            // 5. OpenAndroMaps major contour without contour=elevation -> strictly 1 cubic stroke & 1 ele label
            val oamMajor = captureContourMatch(
                preset, isDark, tile16,
                listOf(Tag("contour_ext", "elevation_major"), Tag("ele", "500"))
            )
            assertEquals("$preset (isDark=$isDark) OAM major contour must stroke exactly once", 1, oamMajor.curves.size)
            assertEquals(Curve.CUBIC, oamMajor.curves.single())
            assertEquals(listOf("500"), oamMajor.texts)

            // 6. Generic OSM fallback contour without contour_ext -> strictly 1 cubic stroke & 1 ele label
            val osmFallback = captureContourMatch(
                preset, isDark, tile16,
                listOf(Tag("contour", "elevation"), Tag("ele", "500"))
            )
            assertEquals("$preset (isDark=$isDark) generic contour=elevation fallback must stroke once", 1, osmFallback.curves.size)
            assertEquals(Curve.CUBIC, osmFallback.curves.single())
            assertEquals(listOf("500"), osmFallback.texts)
        }

        // 7. Minimal Course Light & AMOLED major contour uses Curve.CUBIC with single stroke
        for (isDark in listOf(false, true)) {
            val minimalMajor = captureContourMatch(
                OfflineMapRenderTheme.MINIMAL_COURSE, isDark, tile16,
                listOf(Tag("contour", "elevation"), Tag("contour_ext", "elevation_major"), Tag("name", "500"))
            )
            assertEquals("MINIMAL_COURSE (isDark=$isDark) major contour must stroke exactly once", 1, minimalMajor.curves.size)
            assertEquals(Curve.CUBIC, minimalMajor.curves.single())
        }

        emptyStore.close()
    }

    @Tst("TST-MAP-076.6")
    @Test
    fun validateThemeXml_toleratesLibcoreUnsupportedXInclude_andPreservesXxeProtection() {
        val xIncludeCalls = mutableListOf<Boolean>()
        val appliedFeatures = mutableListOf<Pair<String, Boolean>>()
        val delegateRef = arrayOfNulls<DocumentBuilderFactory>(1)
        var throwOnXInclude = true

        fun createSimulatedFactory(): DocumentBuilderFactory {
            val delegate = DocumentBuilderFactory.newInstance()
            delegateRef[0] = delegate
            return object : DocumentBuilderFactory() {
                override fun setNamespaceAware(awareness: Boolean) {
                    delegate.isNamespaceAware = awareness
                }
                override fun isNamespaceAware(): Boolean = delegate.isNamespaceAware
                override fun setExpandEntityReferences(expandEntityRef: Boolean) {
                    delegate.isExpandEntityReferences = expandEntityRef
                }
                override fun isExpandEntityReferences(): Boolean = delegate.isExpandEntityReferences
                override fun setXIncludeAware(state: Boolean) {
                    xIncludeCalls.add(state)
                    if (throwOnXInclude) {
                        throw UnsupportedOperationException(
                            "This parser does not support specification \"Unknown\" version \"0.0\""
                        )
                    }
                    delegate.isXIncludeAware = state
                }
                override fun isXIncludeAware(): Boolean = delegate.isXIncludeAware
                override fun newDocumentBuilder(): DocumentBuilder = delegate.newDocumentBuilder()
                override fun setAttribute(name: String, value: Any?) = delegate.setAttribute(name, value)
                override fun getAttribute(name: String): Any? = delegate.getAttribute(name)
                override fun setFeature(name: String, value: Boolean) {
                    appliedFeatures.add(name to value)
                    delegate.setFeature(name, value)
                }
                override fun getFeature(name: String): Boolean = delegate.getFeature(name)
            }
        }

        val validThemeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5" map-background="#ffffff">
                <rule e="way" k="highway" v="*"/>
            </rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val xxeThemeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE rendertheme [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <rendertheme version="5"><rule e="way" k="highway" v="&xxe;"/></rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        OfflineMapThemeManager.documentBuilderFactoryProvider = { createSimulatedFactory() }
        try {
            // 1. Simulated Android libcore: setXIncludeAware(false) throws UnsupportedOperationException
            assertTrue(
                "Valid <rendertheme> XML must validate true even when setXIncludeAware throws",
                OfflineMapThemeManager.validateThemeXml(validThemeXml)
            )
            assertEquals("setXIncludeAware(false) must be attempted", listOf(false), xIncludeCalls)
            assertTrue(
                "All 4 XXE setFeature flags must still be applied after setXIncludeAware throws",
                appliedFeatures.containsAll(
                    listOf(
                        "http://apache.org/xml/features/disallow-doctype-decl" to true,
                        "http://xml.org/sax/features/external-general-entities" to false,
                        "http://xml.org/sax/features/external-parameter-entities" to false,
                        "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false
                    )
                )
            )
            assertFalse(
                "XXE DOCTYPE/ENTITY theme XML must still be rejected as false",
                OfflineMapThemeManager.validateThemeXml(xxeThemeXml)
            )

            // 2. Supporting parser (Xerces) still receives isXIncludeAware = false
            xIncludeCalls.clear()
            throwOnXInclude = false
            assertTrue(
                "Valid <rendertheme> XML must validate true on supporting parser",
                OfflineMapThemeManager.validateThemeXml(validThemeXml)
            )
            assertEquals("Supporting parser must receive setXIncludeAware(false)", listOf(false), xIncludeCalls)
            assertFalse("Delegate factory must have isXIncludeAware == false", delegateRef[0]!!.isXIncludeAware)
        } finally {
            OfflineMapThemeManager.documentBuilderFactoryProvider = { DocumentBuilderFactory.newInstance() }
        }
    }
}
