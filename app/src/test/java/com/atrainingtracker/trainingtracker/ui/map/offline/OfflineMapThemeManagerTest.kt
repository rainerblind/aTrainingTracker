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
import org.mapsforge.map.rendertheme.ExternalRenderTheme
import org.mapsforge.map.rendertheme.XmlRenderTheme
import org.mapsforge.map.rendertheme.rule.RenderThemeHandler
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Robolectric verification suite for all 6 built-in offline Mapsforge v5 render presets (Light &
 * AMOLED Dark), automatic Light/Dark & tracking-tab dark mode resolution, legacy preference upgrade
 * mapping, hardened `.zip` / `.xml` theme package import (Zip-Slip, zip-bomb, entry-cap, XXE,
 * relative SVG resolution, recursive cleanup), and cache-invalidating hot-swapping
 * (`REQ-MAP-073.1`, `REQ-MAP-073.2`, `TST-MAP-076.1`, `TST-MAP-076.2`, `ATT-9865`).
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
            assertTrue("$asset must style contour lines", xml.contains("contour_ext"))
        }
        for (asset in listOf(OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL, OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK)) {
            val xml = xmlByAsset.getValue(asset)
            assertTrue("$asset must style sac_scale T1-T6", xml.contains("k=\"sac_scale\"") && xml.contains("alpine_hiking"))
            assertTrue("$asset must style mtb:scale", xml.contains("k=\"mtb:scale\""))
            assertTrue("$asset must style mountain huts & springs", xml.contains("alpine_hut") && xml.contains("spring"))
            assertTrue("$asset must style contour lines", xml.contains("contour_ext"))
        }
        for (asset in listOf(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT, OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED)) {
            val xml = xmlByAsset.getValue(asset)
            assertFalse("$asset must omit building clutter for cockpit route legibility", xml.contains("k=\"building\""))
            assertTrue("$asset must render road skeleton", xml.contains("k=\"highway\""))
        }

        // Parse EVERY built-in preset (all 6) in BOTH Light and Dark mode through Mapsforge 0.25.0 RenderThemeHandler
        val displayModel = DisplayModel()
        val seenKeys = mutableSetOf<String>()
        for (preset in OfflineMapRenderTheme.BUILT_IN_PRESETS) {
            for (isDark in listOf(false, true)) {
                val resolved = OfflineMapThemeManager.resolveTheme(
                    context = context,
                    preference = preset,
                    isDark = isDark,
                    customThemeFileName = null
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
        // Legacy preference tokens upgrade safely to CYCLING_GRAVEL without crashing
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf(null))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf(""))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapRenderTheme.safeValueOf("AUTO"))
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
        assertEquals(OfflineMapRenderTheme.CUSTOM, OfflineMapRenderTheme.safeValueOf("custom"))

        // Global Light vs. Dark follows isDark automatically for every built-in preset
        val cyclingLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.CYCLING_GRAVEL, isDark = false, customThemeFileName = null)
        val cyclingDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.CYCLING_GRAVEL, isDark = true, customThemeFileName = null)
        assertEquals(OfflineMapThemeManager.ASSET_OUTDOOR_CYCLING_TOPO, cyclingLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK, cyclingDark.assetFileName)
        assertEquals("builtin:CYCLING_GRAVEL:LIGHT", cyclingLight.themeKey)
        assertEquals("builtin:CYCLING_GRAVEL:DARK", cyclingDark.themeKey)

        val hikingLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.HIKING_TRAIL, isDark = false, customThemeFileName = null)
        val hikingDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.HIKING_TRAIL, isDark = true, customThemeFileName = null)
        assertEquals(OfflineMapThemeManager.ASSET_OUTDOOR_HIKING_TRAIL, hikingLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK, hikingDark.assetFileName)

        val minimalLight = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.MINIMAL_COURSE, isDark = false, customThemeFileName = null)
        val minimalDark = OfflineMapThemeManager.resolveTheme(context, OfflineMapRenderTheme.MINIMAL_COURSE, isDark = true, customThemeFileName = null)
        assertEquals(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_LIGHT, minimalLight.assetFileName)
        assertEquals(OfflineMapThemeManager.ASSET_MINIMAL_COURSE_AMOLED, minimalDark.assetFileName)

        // Upstream MapsforgeThemes presets use classpath JAR in Light mode and AMOLED Dark in Dark mode
        for (jarPreset in listOf(
            OfflineMapRenderTheme.STANDARD_STREET,
            OfflineMapRenderTheme.MAPSFORGE_BIKER,
            OfflineMapRenderTheme.ROAD_TOURING
        )) {
            val light = OfflineMapThemeManager.resolveTheme(context, jarPreset, isDark = false, customThemeFileName = null)
            val dark = OfflineMapThemeManager.resolveTheme(context, jarPreset, isDark = true, customThemeFileName = null)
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

        // Missing custom XML file falls back gracefully to CYCLING_GRAVEL Light/Dark
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.CUSTOM)
        val missingCustomFallback = OfflineMapThemeManager.resolveActiveTheme(context, isDark = true)
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, missingCustomFallback.effectiveTheme)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_OUTDOOR_DARK, missingCustomFallback.assetFileName)
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun customZipThemePackageImport_extractsRelativeSvgAssetsParsesViaMapsforgeAndCleansUpRecursively() {
        val app = context.applicationContext as Application
        AndroidGraphicFactory.createInstance(app)

        val svgIcon = """
            <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="0 0 16 16">
                <circle cx="8" cy="8" r="6" fill="#0288D1" />
            </svg>
        """.trimIndent()
        val elevateXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5" map-background="#F4F4EE">
                <stylemenu defaultlang="en" defaultvalue="elv-cycling" id="elevate">
                    <layer id="elv-cycling" visible="true">
                        <name lang="en" value="Cycling" />
                        <cat id="cycling" />
                    </layer>
                </stylemenu>
                <rule e="node" k="amenity" v="drinking_water" cat="cycling">
                    <symbol src="file:ele_res/s_water.svg" symbol-width="16" symbol-height="16" />
                </rule>
                <rule e="way" k="highway" v="cycleway" cat="cycling">
                    <line stroke="#1565C0" stroke-width="2.0" />
                </rule>
            </rendertheme>
        """.trimIndent()

        val zipBytes = buildZipBytes(
            mapOf(
                "__MACOSX/._Elevate.xml" to "macos junk".toByteArray(),
                "Elevate.xml" to elevateXml.toByteArray(StandardCharsets.UTF_8),
                "ele_res/s_water.svg" to svgIcon.toByteArray(StandardCharsets.UTF_8)
            )
        )

        var activations = 0
        val result = OfflineMapThemeManager.importCustomThemeFile(
            context = context,
            displayNameHint = "Elevate.zip",
            openInputStream = { ByteArrayInputStream(zipBytes) },
            onActivated = { activations++ }
        )
        assertTrue("Valid .zip theme package must import successfully, got $result", result is OfflineThemeImportResult.Success)
        val success = result as OfflineThemeImportResult.Success
        assertEquals("elevate/Elevate.xml", success.fileName)
        assertEquals("Elevate", success.displayName)
        assertEquals(1, activations)
        assertEquals(OfflineMapRenderTheme.CUSTOM, OfflineMapPreferences.getRenderTheme(context))
        assertEquals("elevate/Elevate.xml", OfflineMapPreferences.getCustomThemeFileName(context))

        val extractedXml = requireNotNull(OfflineMapThemeManager.resolveCustomThemeFile(context, success.fileName))
        assertTrue(extractedXml.isFile)
        val extractedSvg = File(extractedXml.parentFile, "ele_res/s_water.svg")
        assertTrue("Companion relative SVG resource must be extracted next to XML", extractedSvg.isFile)

        // Parse via real Mapsforge RenderThemeHandler to verify relative file:ele_res/s_water.svg resolves natively!
        val resolved = OfflineMapThemeManager.resolveActiveTheme(context, isDark = false)
        assertEquals(OfflineMapRenderTheme.CUSTOM, resolved.effectiveTheme)
        assertTrue(resolved.xmlRenderTheme is ExternalRenderTheme)
        val parsed = RenderThemeHandler.getRenderTheme(
            AndroidGraphicFactory.INSTANCE,
            DisplayModel(),
            resolved.xmlRenderTheme
        )
        assertNotNull("Extracted .zip ExternalRenderTheme with relative SVG must parse cleanly", parsed)
        parsed.destroy()

        // Clear custom theme -> recursively deletes entire maps/themes/elevate/ package directory and reverts to default
        val packageDir = extractedXml.parentFile!!
        OfflineMapThemeManager.clearCustomTheme(context, onUpdated = { activations++ })
        assertEquals(2, activations)
        assertFalse("Extracted theme package directory must be deleted recursively", packageDir.exists())
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapPreferences.getRenderTheme(context))
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun customZipImport_blocksZipSlipXxeZipBombAndEntryCountCapWithZeroLeakedTempFiles() {
        val validXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5">
                <rule e="way" k="highway" v="track"><line stroke="#888888" stroke-width="1.0" /></rule>
            </rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        // 1. Zip-Slip traversal entry must be rejected cleanly
        val zipSlipBytes = buildZipBytes(
            mapOf(
                "../evil.xml" to validXml,
                "theme.xml" to validXml
            )
        )
        assertEquals(
            OfflineThemeImportResult.InvalidXml,
            OfflineMapThemeManager.importCustomThemeFile(
                context = context,
                displayNameHint = "evil.zip",
                openInputStream = { ByteArrayInputStream(zipSlipBytes) },
                onActivated = {}
            )
        )
        val themesDir = OfflineMapStorage.getThemesDirectory(context, createIfMissing = false)!!
        assertFalse("Zip-Slip must never write outside themes dir", File(themesDir.parentFile, "evil.xml").exists())
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))

        // 2. XXE payload inside ANY .xml entry in a .zip must be rejected atomically
        val xxeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5">&xxe;</rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val xxeZipBytes = buildZipBytes(
            mapOf(
                "good_theme.xml" to validXml,
                "helper_xxe.xml" to xxeXml
            )
        )
        assertEquals(
            OfflineThemeImportResult.InvalidXml,
            OfflineMapThemeManager.importCustomThemeFile(
                context = context,
                displayNameHint = "xxe_pack.zip",
                openInputStream = { ByteArrayInputStream(xxeZipBytes) },
                onActivated = {}
            )
        )
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))

        // 3. Extracted byte cap / zip-bomb guard rejects oversized extraction atomically
        val repetitivePayload = ByteArray(128 * 1024) { 'A'.code.toByte() }
        val bombZipBytes = buildZipBytes(
            mapOf(
                "theme.xml" to validXml,
                "ele_res/huge.bin" to repetitivePayload
            )
        )
        assertEquals(
            OfflineThemeImportResult.FileTooLarge,
            OfflineMapThemeManager.importCustomThemeFileWithLimits(
                context = context,
                displayNameHint = "bomb.zip",
                openInputStream = { ByteArrayInputStream(bombZipBytes) },
                onActivated = {},
                maxZipExtractedBytes = 64 * 1024L
            )
        )

        // 4. Entry count cap rejects archives exceeding maxZipEntries
        val manyEntries = LinkedHashMap<String, ByteArray>().apply {
            put("theme.xml", validXml)
            for (i in 1..15) {
                put("ele_res/icon_$i.svg", "<svg/>".toByteArray())
            }
        }
        val tooManyZipBytes = buildZipBytes(manyEntries)
        assertEquals(
            OfflineThemeImportResult.FileTooLarge,
            OfflineMapThemeManager.importCustomThemeFileWithLimits(
                context = context,
                displayNameHint = "many.zip",
                openInputStream = { ByteArrayInputStream(tooManyZipBytes) },
                onActivated = {},
                maxZipEntries = 10
            )
        )

        // Verify zero leaked staging or .part files remain in maps/themes/
        val leftoverFiles = themesDir.listFiles().orEmpty()
        assertTrue("All failed zip imports must clean up staging/temp files, found: ${leftoverFiles.map { it.name }}", leftoverFiles.isEmpty())
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun customZipImport_blocksStreamingCompressionRatioBombBelowMaxExtractedBytes() {
        val validXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5">
                <rule e="way" k="highway" v="track"><line stroke="#888888" stroke-width="1.0" /></rule>
            </rendertheme>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        // 2 MiB of identical zero bytes compresses to ~2 KiB (> 500:1 ratio) while staying well below
        // the 50 MiB maxZipExtractedBytes cap; ZipInputStream reports entry.compressedSize == -1L
        // for standard DEFLATED ZipOutputStream entries, exercising the aggregate ratio guard!
        val twoMegZeros = ByteArray(2 * 1024 * 1024)
        val streamingBombZip = buildZipBytes(
            mapOf(
                "theme.xml" to validXml,
                "ele_res/bomb.bin" to twoMegZeros
            )
        )
        assertTrue(
            "Streaming bomb archive should be compact (< 10 KiB) so ratio >> 100x",
            streamingBombZip.size < 10 * 1024
        )

        val result = OfflineMapThemeManager.importCustomThemeFile(
            context = context,
            displayNameHint = "ratio_bomb.zip",
            openInputStream = { ByteArrayInputStream(streamingBombZip) },
            onActivated = {}
        )
        assertEquals(OfflineThemeImportResult.FileTooLarge, result)
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))
        val themesDir = OfflineMapStorage.getThemesDirectory(context, createIfMissing = false)!!
        assertTrue(
            "Failed streaming ratio-bomb import must leave zero temp files",
            themesDir.listFiles().orEmpty().isEmpty()
        )
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun customXmlAndZipImport_blocksUtf16LeAndBeXxePayloadsAndStripsUppercaseSuffixes() {
        val xxeSource = """
            <?xml version="1.0" encoding="UTF-16"?>
            <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <rendertheme xmlns="http://mapsforge.org/renderTheme" version="5">&xxe;</rendertheme>
        """.trimIndent()

        val bomLe = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val bomBe = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        val utf16Payloads = listOf(
            "UTF-16LE with BOM" to (bomLe + xxeSource.toByteArray(StandardCharsets.UTF_16LE)),
            "UTF-16BE with BOM" to (bomBe + xxeSource.toByteArray(StandardCharsets.UTF_16BE)),
            "BOM-less UTF-16LE" to xxeSource.toByteArray(StandardCharsets.UTF_16LE),
            "BOM-less UTF-16BE" to xxeSource.toByteArray(StandardCharsets.UTF_16BE)
        )

        for ((label, bytes) in utf16Payloads) {
            assertFalse("$label XXE payload must be rejected by validateThemeXml", OfflineMapThemeManager.validateThemeXml(bytes))
            assertFalse("$label XXE payload must be rejected by isXxeSafeXml", OfflineMapThemeManager.isXxeSafeXml(bytes))

            val standaloneResult = OfflineMapThemeManager.importCustomThemeFile(
                context = context,
                displayNameHint = "utf16_xxe.XML",
                openInputStream = { ByteArrayInputStream(bytes) },
                onActivated = {}
            )
            assertEquals("$label standalone import must fail with InvalidXml", OfflineThemeImportResult.InvalidXml, standaloneResult)

            val zipBytes = buildZipBytes(mapOf("theme.xml" to bytes))
            val zipResult = OfflineMapThemeManager.importCustomThemeFile(
                context = context,
                displayNameHint = "utf16_xxe.ZIP",
                openInputStream = { ByteArrayInputStream(zipBytes) },
                onActivated = {}
            )
            assertEquals("$label zip import must fail with InvalidXml", OfflineThemeImportResult.InvalidXml, zipResult)
        }

        // Case-insensitive .XML and .ZIP suffix stripping in formatCustomThemeDisplayName
        assertEquals("Elevate V5", OfflineMapThemeManager.formatCustomThemeDisplayName("elevate/Elevate_V5.XML"))
        assertEquals("Freizeitkarte", OfflineMapThemeManager.formatCustomThemeDisplayName("Freizeitkarte.ZIP"))
        assertEquals("Trail Pack", OfflineMapThemeManager.formatCustomThemeDisplayName("Trail-Pack.Xml"))
    }

    @Tst("TST-MAP-076.2")
    @Test
    fun customStandaloneXmlImport_validatesXxeSafetyImportsActivatesAndClearsCleanly() {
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

        val resolvedCustom = OfflineMapThemeManager.resolveActiveTheme(context, isDark = false)
        assertEquals(OfflineMapRenderTheme.CUSTOM, resolvedCustom.effectiveTheme)
        assertTrue(resolvedCustom.xmlRenderTheme is ExternalRenderTheme)

        // Switching to a built-in preset keeps custom file available for re-selection
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.HIKING_TRAIL)
        val hikingDark = OfflineMapThemeManager.resolveActiveTheme(context, isDark = true)
        assertEquals(OfflineMapRenderTheme.HIKING_TRAIL, hikingDark.effectiveTheme)
        assertEquals(OfflineMapThemeManager.ASSET_AMOLED_HIKING_TRAIL_DARK, hikingDark.assetFileName)
        assertEquals("Elevate_V5.xml", OfflineMapPreferences.getCustomThemeFileName(context))

        // Clearing removes file and reverts to CYCLING_GRAVEL
        OfflineMapPreferences.setRenderTheme(context, OfflineMapRenderTheme.CUSTOM)
        OfflineMapThemeManager.clearCustomTheme(context, onUpdated = { activationCount++ })
        assertEquals(2, activationCount)
        assertNull(OfflineMapPreferences.getCustomThemeFileName(context))
        assertEquals(OfflineMapRenderTheme.CYCLING_GRAVEL, OfflineMapPreferences.getRenderTheme(context))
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
    fun expectedThemeKey_handlesAllBuiltInPresetsAndCustomFallback() {
        assertEquals(
            "builtin:CYCLING_GRAVEL:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.CYCLING_GRAVEL, isDark = false, customThemeFileName = null)
        )
        assertEquals(
            "builtin:HIKING_TRAIL:DARK",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.HIKING_TRAIL, isDark = true, customThemeFileName = null)
        )
        assertEquals(
            "builtin:MINIMAL_COURSE:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.MINIMAL_COURSE, isDark = false, customThemeFileName = null)
        )
        assertEquals(
            "builtin:STANDARD_STREET:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.STANDARD_STREET, isDark = false, customThemeFileName = null)
        )
        assertEquals(
            "builtin:MAPSFORGE_BIKER:LIGHT",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.MAPSFORGE_BIKER, isDark = false, customThemeFileName = null)
        )
        assertEquals(
            "builtin:ROAD_TOURING:DARK",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.ROAD_TOURING, isDark = true, customThemeFileName = null)
        )

        // Missing custom file falls back cleanly to CYCLING_GRAVEL Light/Dark
        assertEquals(
            "builtin:CYCLING_GRAVEL:DARK",
            OfflineMapThemeManager.expectedThemeKey(context, OfflineMapRenderTheme.CUSTOM, isDark = true, customThemeFileName = "missing/theme.xml")
        )
        // Traversal custom path rejected cleanly
        assertNull(OfflineMapThemeManager.resolveCustomThemeFile(context, "../escape.xml"))
        assertNull(OfflineMapThemeManager.resolveCustomThemeFile(context, "/etc/passwd"))
        assertNull(OfflineMapThemeManager.resolveCustomThemeFile(context, "a/../../escape.xml"))
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
