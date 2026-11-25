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
import com.atrainingtracker.trainingtracker.ui.map.WorkoutBaseMapType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.rendertheme.ExternalRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.rule.RenderThemeHandler
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Robolectric verification suite for bundled cycling/topo & AMOLED dark Mapsforge v5 render
 * themes, XXE-safe custom XML theme import, preference persistence, and cache-invalidating
 * Light <-> Dark hot-swapping (`REQ-MAP-073.1`, `REQ-MAP-073.2`, `TST-MAP-076.1`, `TST-MAP-076.2`).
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
        OfflineMapStorage.getThemesDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
        OfflineMapStorage.getThemesDirectory(context, createIfMissing = false)?.deleteRecursively()
        OfflineMapStorage.getMapsDirectory(context, createIfMissing = false)?.deleteRecursively()
    }

    @Test
    fun bundledThemes_parseCleanlyViaMapsforgeRenderThemeHandlerAndCoverOutdoorFeatures() {
        val app = context.applicationContext as Application
        AndroidGraphicFactory.createInstance(app)

        val lightBytes = context.assets
            .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}${OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO}")
            .use { it.readBytes() }
        val darkBytes = context.assets
            .open("${OfflineMapThemeManager.ASSETS_THEMES_PREFIX}${OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK}")
            .use { it.readBytes() }

        assertTrue("Light cycling/topo XML must pass schema validator", OfflineMapThemeManager.validateThemeXml(lightBytes))
        assertTrue("AMOLED dark XML must pass schema validator", OfflineMapThemeManager.validateThemeXml(darkBytes))

        val lightXml = String(lightBytes, StandardCharsets.UTF_8)
        val darkXml = String(darkBytes, StandardCharsets.UTF_8)

        // Verify outdoor cycling, gravel/tracktype, contour & POI rules exist in both themes
        for ((name, xml) in listOf("light" to lightXml, "dark" to darkXml)) {
            assertTrue("$name theme must style cycleways", xml.contains("v=\"cycleway\""))
            assertTrue("$name theme must style cycle networks", xml.contains("v=\"icn|ncn|rcn|lcn\""))
            assertTrue("$name theme must style tracktype grade1-grade5", xml.contains("grade1") && xml.contains("grade5"))
            assertTrue("$name theme must style contour lines", xml.contains("contour_ext"))
            assertTrue("$name theme must style drinking water & shelters", xml.contains("drinking_water") && xml.contains("shelter"))
        }
        assertTrue(
            "AMOLED dark theme must align with TTColor.DarkMapCanvas (#121212)",
            darkXml.contains("map-background=\"#121212\"") && darkXml.contains("map-background-outside=\"#000000\"")
        )

        // Parse both themes through Mapsforge 0.25.0's real RenderThemeHandler
        val displayModel = DisplayModel()
        val resolvedLight = OfflineMapThemeManager.resolveTheme(
            context = context,
            preference = OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO,
            isDark = false,
            customThemeFileName = null
        )
        val resolvedDark = OfflineMapThemeManager.resolveTheme(
            context = context,
            preference = OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK,
            isDark = true,
            customThemeFileName = null
        )

        val parsedLight = RenderThemeHandler.getRenderTheme(
            AndroidGraphicFactory.INSTANCE,
            displayModel,
            resolvedLight.xmlRenderTheme
        )
        val parsedDark = RenderThemeHandler.getRenderTheme(
            AndroidGraphicFactory.INSTANCE,
            displayModel,
            resolvedDark.xmlRenderTheme
        )
        assertNotNull("Mapsforge RenderThemeHandler must parse outdoor_cycling_topo.xml", parsedLight)
        assertNotNull("Mapsforge RenderThemeHandler must parse amoled_outdoor_dark.xml", parsedDark)
        // Android Color.parseColor("#121212") == 0xFF121212.toInt()
        assertEquals(
            "Parsed AMOLED dark theme background must match #121212 (REQ-MAP-021)",
            0xFF121212.toInt(),
            parsedDark.mapBackground
        )
        parsedLight.destroy()
        parsedDark.destroy()
    }

    @Test
    fun renderThemeResolution_followsAutoLightDarkAndPersistsOrthogonally() = runTest {
        assertEquals(OfflineMapRenderTheme.AUTO, OfflineMapRenderTheme.safeValueOf(null))
        assertEquals(OfflineMapRenderTheme.AUTO, OfflineMapRenderTheme.safeValueOf("UNKNOWN_FUTURE_THEME"))
        assertEquals(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, OfflineMapRenderTheme.safeValueOf("amoled_outdoor_dark"))

        // AUTO follows isDark dynamically
        val autoLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.AUTO, isDark = false, customThemeFileName = null)
        val autoDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.AUTO, isDark = true, customThemeFileName = null)
        assertEquals(OfflineMapRenderTheme.OUTDOOR_CYCLING_TOPO, autoLight.effectiveTheme)
        assertEquals(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, autoDark.effectiveTheme)
        assertTrue(autoLight.themeKey != autoDark.themeKey)

        // Explicit overrides ignore isDark
        val forcedDarkInLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, isDark = false, customThemeFileName = null)
        assertEquals(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, forcedDarkInLight.effectiveTheme)

        // Persistence across simulated restart while preserving WorkoutBaseMapType
        val prefManager = MyPreferenceManager.createForTesting(context, InMemoryPreferencesDataStore())
        prefManager.setWorkoutMapBaseType(WorkoutBaseMapType.HYBRID)

        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK)
        OfflineMapPreferences.resetForTesting()
        assertEquals(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, OfflineMapPreferences.getRenderTheme(context))
        assertEquals(WorkoutBaseMapType.HYBRID, prefManager.workoutMapLayerConfigFlow.first().baseMapType)
    }

    @Test
    fun customXmlThemeImport_validatesXxeSafetyImportsActivatesAndClearsCleanly() {
        val xxePayload = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5">&xxe;</rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        assertFalse("DOCTYPE/ENTITY XXE payload must be rejected", OfflineMapThemeManager.validateThemeXml(xxePayload))

        val wrongRoot = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".toByteArray(StandardCharsets.UTF_8)
        assertFalse("Non-rendertheme XML root must be rejected", OfflineMapThemeManager.validateThemeXml(wrongRoot))

        val invalidResult = OfflineMapThemeManager.importCustomThemeFile(
            context = context,
            displayNameHint = "../../evil.xml",
            openInputStream = { ByteArrayInputStream(xxePayload) },
            onActivated = {}
        )
        assertEquals(OfflineThemeImportResult.InvalidXml, invalidResult)
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))

        val validCustomXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5" map-background="#101010">
                <rule e="way" k="highway" v="cycleway">
                    <line stroke="#00E5FF" stroke-width="2.0" />
                </rule>
            </rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        var activationCount = 0
        val okResult = OfflineMapThemeManager.importCustomThemeFile(
            context = context,
            displayNameHint = "../Elevate_V5.xml",
            openInputStream = { ByteArrayInputStream(validCustomXml) },
            onActivated = { activationCount++ }
        )
        assertTrue("Valid XML theme must import successfully", okResult is OfflineThemeImportResult.Success)
        val success = okResult as OfflineThemeImportResult.Success
        assertEquals("Elevate_V5.xml", success.fileName)
        assertEquals(1, activationCount)
        assertEquals(OfflineMapRenderTheme.CUSTOM, OfflineMapPreferences.getRenderTheme(context))
        assertEquals("Elevate_V5.xml", OfflineMapPreferences.getCustomThemeFileName(context))

        val resolvedCustom = OfflineMapThemeManager.resolveActiveTheme(context, isDark = false)
        assertEquals(OfflineMapRenderTheme.CUSTOM, resolvedCustom.effectiveTheme)
        assertTrue(resolvedCustom.xmlRenderTheme is ExternalRenderTheme)

        // Clearing custom theme deletes file and reverts cleanly to AUTO
        OfflineMapThemeManager.clearCustomTheme(context, onUpdated = { activationCount++ })
        assertEquals(2, activationCount)
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))
        assertEquals(OfflineMapRenderTheme.AUTO, OfflineMapPreferences.getRenderTheme(context))
        val reverted = OfflineMapThemeManager.resolveActiveTheme(context, isDark = true)
        assertEquals(OfflineMapRenderTheme.AMOLED_OUTDOOR_DARK, reverted.effectiveTheme)
    }

    @Test
    fun syncRenderTheme_invalidatesTileCacheOnLightDarkToggleAndNoOpsWhenUnchanged() {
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

        // Initial Light theme sync loads engine & bumps revision
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertEquals("builtin:OUTDOOR_CYCLING_TOPO", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(1L, fakeProvider.revision)
        assertEquals(1, appliedThemes.size)

        // Render and cache a tile
        val lightTile = fakeProvider.getTile(10, 10, 12)
        assertNotNull(lightTile.data)
        assertEquals(1, fakeProvider.cacheEntryCount())

        // Repeated 1-Hz sync with unchanged theme must be a zero-cost no-op keeping LRU cache warm
        assertFalse(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = false, sdkInt = 0))
        assertEquals(1L, fakeProvider.revision)
        assertEquals(1, fakeProvider.cacheEntryCount())

        // Flip to Dark Mode -> hot-swaps to AMOLED_OUTDOOR_DARK, evicts stale light PNG tiles, bumps revision
        assertTrue(OfflineMapTileProviderManager.syncRenderTheme(context, isDark = true, sdkInt = 0))
        assertEquals("builtin:AMOLED_OUTDOOR_DARK", OfflineMapTileProviderManager.getActiveThemeKey())
        assertEquals(2L, fakeProvider.revision)
        assertEquals("Stale light tiles must be evicted on theme switch", 0, fakeProvider.cacheEntryCount())
        assertEquals(2, appliedThemes.size)

        // Newly rendered tile uses fresh dark engine
        val darkTile = fakeProvider.getTile(10, 10, 12)
        assertEquals(2.toByte(), darkTile.data!!.last())
    }
}
