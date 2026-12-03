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
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.routes.RouteCard
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Behavioral Robolectric Jetpack Compose UI verification suite for pre-ride offline route coverage
 * banners, chips, 1-tap missing-region downloads, dismissal, and zero-nagging invariants
 * (`REQ-MAP-074.3`, `TST-MAP-077.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class OfflineRouteCoverageUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OfflineMapPreferences.resetForTesting(initialSource = MapBaseSource.GOOGLE)
        OfflineMapTileProviderManager.resetForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapPreferences.resetForTesting()
        OfflineMapTileProviderManager.resetForTesting()
    }

    @Test
    fun partialCoverageBanner_triggersOneTapDownloadShowsQueuedStateAndDismissesNonBlockingly() {
        val alsace = OfflineMapCatalog.findById("eu_france_alsace")!!
        val partialCoverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
            coveragePercent = 60,
            totalSampledPoints = 50,
            coveredPointCount = 30,
            missingRegions = listOf(alsace)
        )

        var downloadedRegions by mutableStateOf<List<OfflineMapRegion>>(emptyList())
        var enqueuedIds by mutableStateOf<Set<String>>(emptySet())
        var manageClicked = false
        var dismissed by mutableStateOf(false)

        composeRule.setContent {
            ATrainingTrackerTheme {
                if (!dismissed) {
                    OfflineRouteCoverageBanner(
                        coverage = partialCoverage,
                        enqueuedRegionIds = enqueuedIds,
                        onDownloadRegions = { regions ->
                            downloadedRegions = regions
                            enqueuedIds = regions.map { it.id }.toSet()
                        },
                        onOpenOfflineMaps = { manageClicked = true },
                        onDismiss = { dismissed = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
        composeRule.onNodeWithText("Offline map incomplete (60%)").assertIsDisplayed()
        composeRule.onNodeWithText("Missing: France — Alsace (~140 MB)").assertIsDisplayed()

        // 1-tap download triggers callback with exact missing catalog region
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).performClick()
        assertEquals(listOf("eu_france_alsace"), downloadedRegions.map { it.id })

        // Banner transitions inline to queued status without blocking UI
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.QUEUED_STATUS).assertIsDisplayed()
        composeRule.onNodeWithText("Download queued").assertIsDisplayed()

        // Manage shortcut remains accessible
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON).performClick()
        assertTrue(manageClicked)

        // Dismiss closes banner cleanly
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DISMISS_BUTTON).performClick()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertDoesNotExist()
    }

    @Test
    fun multiRegionMissingBanner_displaysRegionCountAndPassesAllRegionsOnTap() {
        val switzerland = OfflineMapCatalog.findById("eu_switzerland")!!
        val italy = OfflineMapCatalog.findById("eu_italy_nord_est")!!
        val coverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
            coveragePercent = 25,
            totalSampledPoints = 40,
            coveredPointCount = 10,
            missingRegions = listOf(switzerland, italy)
        )

        var requestedIds = emptyList<String>()

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineRouteCoverageBanner(
                    coverage = coverage,
                    onDownloadRegions = { regions -> requestedIds = regions.map { it.id } },
                    onOpenOfflineMaps = {}
                )
            }
        }

        composeRule.onNodeWithText("Download 2 regions").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).performClick()
        assertEquals(listOf("eu_switzerland", "eu_italy_nord_est"), requestedIds)
    }

    @Test
    fun uncataloguedGapBanner_offersOfflineMapsShortcutWithoutCrashing() {
        val coverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.NO_MAPS_INSTALLED,
            coveragePercent = 0,
            totalSampledPoints = 10,
            coveredPointCount = 0,
            missingRegions = emptyList(),
            hasUnmatchedGap = true
        )

        var openedManager = false

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineRouteCoverageBanner(
                    coverage = coverage,
                    onDownloadRegions = {},
                    onOpenOfflineMaps = { openedManager = true }
                )
            }
        }

        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON).performClick()
        assertTrue(openedManager)
    }

    @Test
    fun fullyCoveredRoute_rendersNoWarningBannerAndShowsSubtleOfflineReadyChip() {
        val fullCoverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.FULLY_COVERED,
            coveragePercent = 100,
            totalSampledPoints = 25,
            coveredPointCount = 25
        )

        composeRule.setContent {
            ATrainingTrackerTheme {
                OfflineRouteCoverageBanner(
                    coverage = fullCoverage,
                    onDownloadRegions = {}
                )
                OfflineRouteCoverageChip(coverage = fullCoverage)
            }
        }

        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertIsDisplayed()
        composeRule.onNodeWithText("Offline ready").assertIsDisplayed()
    }

    @Test
    fun routeCard_showsMissingChipAndAllowsNonBlockingRouteSelectionAndChipDownload() {
        val alsace = OfflineMapCatalog.findById("eu_france_alsace")!!
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 42L,
                externalId = "r42",
                name = "Black Forest to Colmar",
                description = "",
                isSelected = true,
                distance = 120_000.0,
                elevationGain = 1_600.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(47.999, 7.842), 280.0),
                PathPoint(60_000.0, LatLng(48.079, 7.358), 200.0)
            )
        )
        val coverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
            coveragePercent = 50,
            totalSampledPoints = 2,
            coveredPointCount = 1,
            missingRegions = listOf(alsace)
        )

        var routeSelected = false
        var downloadTapped = false

        composeRule.setContent {
            ATrainingTrackerTheme {
                RouteCard(
                    route = route,
                    isActive = false,
                    onClick = { routeSelected = true },
                    offlineCoverage = coverage,
                    onDownloadMissingMaps = { downloadTapped = true }
                )
            }
        }

        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).assertIsDisplayed()
        composeRule.onNodeWithText("Missing: France — Alsace").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).performClick()
        assertTrue("Tapping missing chip must trigger download", downloadTapped)

        // Selecting the route itself remains completely unblocked
        composeRule.onNodeWithText("Black Forest to Colmar").performClick()
        assertTrue("Route selection must remain non-blocking", routeSelected)
    }

    @Test
    fun activeRoutePrompt_staysSilentInOnlineGoogleModeAndWhileTrackingActive() {
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 99L,
                externalId = "r99",
                name = "Rhine Border Ride",
                description = "",
                isSelected = true,
                distance = 90_000.0,
                elevationGain = 900.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(47.999, 7.842), 280.0),
                PathPoint(90_000.0, LatLng(48.079, 7.358), 200.0)
            )
        )

        // Configure active internet-capable network (online Google Maps mode -> zero nagging)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork
        val capabilities = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(activeNetwork, capabilities)
        assertTrue("Configured test network must report online", isDeviceNetworkAvailable(context))

        // Online Google Maps mode -> silent
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.GOOGLE)
        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalOpenOfflineMaps provides {}) {
                    ActiveRouteOfflineCoveragePrompt(
                        activeRoute = route,
                        isTrackingActive = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertDoesNotExist()
    }

    @Test
    fun activeRoutePrompt_showsWhenDeviceOfflineEvenInGoogleMode() {
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 101L,
                externalId = "r101",
                name = "Offline SIM-less Border Ride",
                description = "",
                isSelected = true,
                distance = 90_000.0,
                elevationGain = 900.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(47.999, 7.842), 280.0),
                PathPoint(90_000.0, LatLng(48.079, 7.358), 200.0)
            )
        )

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        Shadows.shadowOf(cm).setDefaultNetworkActive(false)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, ShadowNetworkCapabilities.newInstance())

        OfflineMapPreferences.setBaseSource(context, MapBaseSource.GOOGLE)
        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalOpenOfflineMaps provides {}) {
                    ActiveRouteOfflineCoveragePrompt(
                        activeRoute = route,
                        isTrackingActive = false
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
    }

    @Test
    fun activeRoutePrompt_showsWhenOfflineOsmEnabledAndHidesWhenTrackingStarts() {
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 100L,
                externalId = "r100",
                name = "Black Forest Border",
                description = "",
                isSelected = true,
                distance = 90_000.0,
                elevationGain = 900.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(47.999, 7.842), 280.0),
                PathPoint(90_000.0, LatLng(48.079, 7.358), 200.0)
            )
        )

        var isTracking by mutableStateOf(false)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalOpenOfflineMaps provides {}) {
                    ActiveRouteOfflineCoveragePrompt(
                        activeRoute = route,
                        isTrackingActive = isTracking
                    )
                }
            }
        }

        composeRule.waitUntil(timeoutMillis = 3_000L) {
            runCatching {
                composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()

        // Starting workout immediately hides pre-ride prompt without blocking
        isTracking = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertDoesNotExist()
    }

    @Test
    fun activeRoutePrompt_withPolygonClippedBayernMap_showsSachsenWarningForErz50() {
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val bayernFile = java.io.File(mapsDir, "bayern.map")
        try {
            val bayernBounds = OfflineMapBounds(47.16543, 8.875186, 50.66623, 13.94947)
            OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
                bounds = bayernBounds,
                fileVersion = 5,
                wayTags = listOf("natural=sea", "area=yes", "highway=secondary")
            )
                .addSubFile(
                    baseZoom = 14,
                    zoomMin = 12,
                    zoomMax = 21,
                    populatedBlocks = mapOf(
                        OfflineRouteGeoPoint(48.137154, 11.576124) to
                            OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(2))),
                        OfflineRouteGeoPoint(50.2230, 12.3100) to
                            OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0, 1)))
                    )
                )
                .writeTo(bayernFile)

            val erz50Route = RouteWithPath(
                summary = RouteSummary(
                    id = 505L,
                    externalId = "erz50",
                    name = "Erz_50_Zum_Kapellenberg",
                    description = "",
                    isSelected = true,
                    distance = 12_920.0,
                    elevationGain = 249.0,
                    bSportType = BSportType.RUN,
                    source = RouteSource.LOCAL_GPX
                ),
                path = listOf(
                    PathPoint(0.0, LatLng(50.2230, 12.3100), 580.0),
                    PathPoint(6_000.0, LatLng(50.2050, 12.3180), 766.0)
                )
            )

            OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
            composeRule.setContent {
                ATrainingTrackerTheme {
                    CompositionLocalProvider(LocalOpenOfflineMaps provides {}) {
                        ActiveRouteOfflineCoveragePrompt(
                            activeRoute = erz50Route,
                            isTrackingActive = false
                        )
                    }
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
            composeRule.onNodeWithText("Download Sachsen").assertIsDisplayed()
        } finally {
            bayernFile.delete()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun rememberOfflineRouteCoverage_switchingRouteOrMaps_clearsStaleCoverageImmediatelyWithoutFlash() {
        val bwRegion = OfflineMapCatalog.findById("de_baden_wuerttemberg")!!
        val installedBw = InstalledOfflineMap(
            fileName = bwRegion.fileName,
            absolutePath = "/maps/${bwRegion.fileName}",
            displayName = bwRegion.displayName,
            catalogRegionId = bwRegion.id,
            fileSizeBytes = bwRegion.approxSizeBytes,
            creationDateMs = 1_764_028_800_000L,
            boundingBox = bwRegion.boundingBox
        )
        val bwRoute = RouteWithPath(
            summary = RouteSummary(
                id = 701L,
                externalId = "bw701",
                name = "Stuttgart Loop",
                description = "",
                isSelected = true,
                distance = 25_000.0,
                elevationGain = 350.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(48.7758, 9.1829), 250.0),
                PathPoint(25_000.0, LatLng(48.5216, 9.0576), 340.0)
            )
        )
        val alsaceRoute = RouteWithPath(
            summary = RouteSummary(
                id = 702L,
                externalId = "fr702",
                name = "Colmar Loop",
                description = "",
                isSelected = false,
                distance = 30_000.0,
                elevationGain = 200.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(48.0793, 7.3585), 195.0),
                PathPoint(30_000.0, LatLng(48.5830, 7.7480), 140.0)
            )
        )

        val ioDispatcher = StandardTestDispatcher()
        var currentRoute by mutableStateOf(bwRoute)
        var currentMaps by mutableStateOf(listOf(installedBw))

        composeRule.setContent {
            ATrainingTrackerTheme {
                val coverage = rememberOfflineRouteCoverage(
                    route = currentRoute,
                    coverageEnv = OfflineCoverageEnvironment(
                        shouldCheck = true,
                        installedMaps = currentMaps
                    ),
                    ioDispatcher = ioDispatcher
                )
                if (coverage != null) {
                    OfflineRouteCoverageChip(coverage = coverage)
                }
            }
        }

        // Before IO executes on cold route 1 -> nothing flashes prematurely
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).assertDoesNotExist()

        // Complete IO for route 1 -> Offline ready chip displayed
        ioDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertIsDisplayed()

        // Switch to uncached route 2 WITHOUT running IO yet -> stale READY_CHIP MUST vanish immediately
        currentRoute = alsaceRoute
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertDoesNotExist()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).assertDoesNotExist()

        // Run IO for route 2 -> accurate missing Alsace chip displayed
        ioDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).assertIsDisplayed()
        composeRule.onNodeWithText("Missing: France — Alsace").assertIsDisplayed()

        // Switch back to memoized route 1 -> Frame-0 cache hit without needing IO advance
        currentRoute = bwRoute
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertIsDisplayed()

        // Update installedMaps to empty WITHOUT running IO yet -> stale READY_CHIP MUST vanish immediately
        currentMaps = emptyList()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertDoesNotExist()

        // Run IO with empty maps -> missing BW chip displayed
        ioDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).assertIsDisplayed()
        composeRule.onNodeWithText("Missing: Baden-Württemberg").assertIsDisplayed()
    }
}
