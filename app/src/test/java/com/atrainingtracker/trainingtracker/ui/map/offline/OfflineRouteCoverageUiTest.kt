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
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.testing.StressLocaleComposeTestHelper
import com.atrainingtracker.trainingtracker.database.RouteSource
import com.atrainingtracker.trainingtracker.database.RouteSummary
import com.atrainingtracker.trainingtracker.database.RouteWithPath
import com.atrainingtracker.trainingtracker.testing.Tst
import com.atrainingtracker.trainingtracker.ui.map.PathPoint
import com.atrainingtracker.trainingtracker.ui.routes.RouteCard
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File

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
        OfflineMapDownloadWorker.resetForTesting(context)
        OfflineMapRepository.resetDownloadReloadObserverForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapRepository.resetDownloadReloadObserverForTesting()
        OfflineMapDownloadWorker.resetForTesting(context)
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

    @Test
    fun liveDownloadLifecycle_enqueuedToRunningProgressNavigationRoundTripCancelAndFailedRetry() {
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        val coverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.NOT_COVERED,
            coveragePercent = 0,
            totalSampledPoints = 40,
            coveredPointCount = 0,
            missingRegions = listOf(sachsen)
        )
        val downloadsFlow = MutableStateFlow<Map<String, OfflineMapDownloadState>>(emptyMap())
        var showRouteDetail by mutableStateOf(true)
        var requestedDownloadIds = emptyList<String>()
        var cancelledIds = emptyList<String>()

        composeRule.setContent {
            ATrainingTrackerTheme {
                CompositionLocalProvider(LocalOfflineMapDownloadsFlow provides downloadsFlow) {
                    if (showRouteDetail) {
                        val liveDownloads = rememberOfflineMapDownloadStates()
                        OfflineRouteCoverageBanner(
                            coverage = coverage,
                            downloadStates = liveDownloads,
                            onDownloadRegions = { regions -> requestedDownloadIds = regions.map { it.id } },
                            onCancelDownload = { ids -> cancelledIds = ids },
                            onOpenOfflineMaps = {}
                        )
                    }
                }
            }
        }

        // Initial idle state -> Download Sachsen CTA visible
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithText("Download Sachsen").assertIsDisplayed()

        // 1. Transition to ENQUEUED -> queued spinner + label, CTA hidden
        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.ENQUEUED,
                workId = "work-1"
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.QUEUED_STATUS).assertIsDisplayed()
        composeRule.onNodeWithText("Download queued").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertDoesNotExist()

        // 2. Transition to RUNNING (2% -> 45%) -> live progress bar + percentage
        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.RUNNING,
                workId = "work-1",
                bytesDownloaded = 3_400_000L,
                totalBytes = 170_000_000L,
                progressFraction = 0.02f
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOADING_STATUS).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_PROGRESS_BAR).assertIsDisplayed()
        composeRule.onNodeWithText("Downloading Sachsen (2%)…").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertDoesNotExist()

        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.RUNNING,
                workId = "work-1",
                bytesDownloaded = 76_500_000L,
                totalBytes = 170_000_000L,
                progressFraction = 0.45f
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Downloading Sachsen (45%)…").assertIsDisplayed()

        // 3. Navigation round-trip: navigate to OfflineMapsScreen (dispose route detail) and return via Back
        showRouteDetail = false
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertDoesNotExist()

        showRouteDetail = true
        composeRule.waitForIdle()
        // Immediately reflects live 45% progress — NEVER reverts to "Download Sachsen"
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOADING_STATUS).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_PROGRESS_BAR).assertIsDisplayed()
        composeRule.onNodeWithText("Downloading Sachsen (45%)…").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertDoesNotExist()

        // Cancel button invokes cancel callback for active region
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.CANCEL_BUTTON).performClick()
        assertEquals(listOf("de_sachsen"), cancelledIds)

        // 4. Transition to CANCELLED -> cleanly re-enables Download CTA
        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.CANCELLED,
                workId = "work-1"
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithText("Download Sachsen").assertIsDisplayed()

        // 5. Transition to FAILED -> shows error status + Retry button triggering download
        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.FAILED,
                workId = "work-2",
                errorCode = OfflineMapDownloadWorker.ERR_HTTP_ERROR
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.FAILED_STATUS).assertIsDisplayed()
        composeRule.onNodeWithText("Download failed").assertIsDisplayed()
        composeRule.onNodeWithText("Retry download").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).performClick()
        assertEquals(listOf("de_sachsen"), requestedDownloadIds)

        // Insufficient space error surfaces specific message
        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.FAILED,
                workId = "work-3",
                errorCode = OfflineMapDownloadWorker.ERR_INSUFFICIENT_SPACE
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Not enough free storage").assertIsDisplayed()

        // 6. Stale SUCCEEDED while map still missing on disk (e.g. after manual deletion) never traps CTA
        downloadsFlow.value = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.SUCCEEDED,
                workId = "work-old"
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithText("Download Sachsen").assertIsDisplayed()
    }

    @Test
    fun liveDownloadSucceeded_autoRefreshesInstalledMapsHidesBannerAndShowsOfflineReadyChip() {
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val sachsenFile = File(mapsDir, "sachsen.map")
        sachsenFile.delete()

        val erz50Route = RouteWithPath(
            summary = RouteSummary(
                id = 808L,
                externalId = "erz50_dl",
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

        val downloadsFlow = MutableStateFlow<Map<String, OfflineMapDownloadState>>(emptyMap())
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)

        try {
            composeRule.setContent {
                ATrainingTrackerTheme {
                    CompositionLocalProvider(
                        LocalOpenOfflineMaps provides {},
                        LocalOfflineMapDownloadsFlow provides downloadsFlow
                    ) {
                        val env = rememberOfflineCoverageEnvironment()
                        val coverage = rememberOfflineRouteCoverage(route = erz50Route, coverageEnv = env)
                        Column {
                            if (coverage != null) {
                                OfflineRouteCoverageChip(
                                    coverage = coverage,
                                    downloadStates = env.downloadsByRegionId
                                )
                                OfflineRouteCoverageBanner(
                                    coverage = coverage,
                                    downloadStates = env.downloadsByRegionId,
                                    onDownloadRegions = {},
                                    onOpenOfflineMaps = {}
                                )
                            }
                        }
                    }
                }
            }

            // Initially missing Sachsen -> banner & missing chip visible
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("Download Sachsen").assertIsDisplayed()
            composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).assertIsDisplayed()

            // RUNNING 45% -> banner + chip both reflect live 45% progress
            downloadsFlow.value = mapOf(
                sachsen.id to OfflineMapDownloadState(
                    regionId = sachsen.id,
                    status = OfflineMapDownloadStatus.RUNNING,
                    workId = "work-sachsen-42",
                    bytesDownloaded = 76_500_000L,
                    totalBytes = 170_000_000L,
                    progressFraction = 0.45f
                )
            )
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Downloading Sachsen (45%)…").assertIsDisplayed()
            composeRule.onNodeWithText("Downloading Sachsen (45%)").assertIsDisplayed()

            // Simulate atomic install of sachsen.map covering Erz_50, then WorkManager emits SUCCEEDED
            OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
                bounds = sachsen.boundingBox,
                fileVersion = 5,
                wayTags = listOf("highway=secondary")
            )
                .addSubFile(
                    baseZoom = 14,
                    zoomMin = 12,
                    zoomMax = 21,
                    populatedBlocks = mapOf(
                        OfflineRouteGeoPoint(50.2230, 12.3100) to
                            OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                        OfflineRouteGeoPoint(50.2050, 12.3180) to
                            OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                    )
                )
                .writeTo(sachsenFile)

            downloadsFlow.value = mapOf(
                sachsen.id to OfflineMapDownloadState(
                    regionId = sachsen.id,
                    status = OfflineMapDownloadStatus.SUCCEEDED,
                    workId = "work-sachsen-42",
                    bytesDownloaded = sachsenFile.length(),
                    totalBytes = sachsenFile.length(),
                    progressFraction = 1f
                )
            )

            // Auto-refresh reloads OfflineMapTileProviderManager -> banner disappears & Offline ready appears
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.BANNER).assertDoesNotExist()
            composeRule.onNodeWithText("Offline ready").assertIsDisplayed()
        } finally {
            sachsenFile.delete()
        }
    }

    @Test
    fun routeCardChip_reflectsLiveStatesAndAllowsRetryOnFailure() {
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        val route = RouteWithPath(
            summary = RouteSummary(
                id = 809L,
                externalId = "r809",
                name = "Vogtland Loop",
                description = "",
                isSelected = false,
                distance = 45_000.0,
                elevationGain = 650.0,
                bSportType = BSportType.BIKE,
                source = RouteSource.LOCAL_GPX
            ),
            path = listOf(
                PathPoint(0.0, LatLng(50.2230, 12.3100), 580.0),
                PathPoint(45_000.0, LatLng(50.2050, 12.3180), 766.0)
            )
        )
        val coverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.NOT_COVERED,
            coveragePercent = 0,
            totalSampledPoints = 2,
            coveredPointCount = 0,
            missingRegions = listOf(sachsen)
        )
        var downloadStates by mutableStateOf<Map<String, OfflineMapDownloadState>>(emptyMap())
        var clickCount = 0

        composeRule.setContent {
            ATrainingTrackerTheme {
                RouteCard(
                    route = route,
                    isActive = false,
                    onClick = {},
                    offlineCoverage = coverage,
                    coverageDownloadStates = downloadStates,
                    onDownloadMissingMaps = { clickCount++ }
                )
            }
        }

        // RUNNING 2% -> chip displays live % and ignores duplicate download clicks
        downloadStates = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.RUNNING,
                bytesDownloaded = 3_400_000L,
                totalBytes = 170_000_000L,
                progressFraction = 0.02f
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Downloading Sachsen (2%)", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP, useUnmergedTree = true).performClick()
        assertEquals("Active download chip must not trigger duplicate enqueue", 0, clickCount)

        // FAILED -> chip shows failure text and re-enables click for retry
        downloadStates = mapOf(
            sachsen.id to OfflineMapDownloadState(
                regionId = sachsen.id,
                status = OfflineMapDownloadStatus.FAILED,
                errorCode = OfflineMapDownloadWorker.ERR_IO_ERROR
            )
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Download failed").assertIsDisplayed()
        composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MISSING_CHIP).performClick()
        assertEquals("Failed chip must re-enable retry tap", 1, clickCount)
    }

    @Test
    fun bannerStressLocales_deAndPlAt360dpAnd130PercentFontScale_zeroMidWordWrap() {
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        val coverage = OfflineRouteCoverageResult(
            status = OfflineRouteCoverageStatus.PARTIALLY_COVERED,
            coveragePercent = 60,
            totalSampledPoints = 50,
            coveredPointCount = 30,
            missingRegions = listOf(sachsen)
        )
        var activeState by mutableStateOf(
            mapOf(
                sachsen.id to OfflineMapDownloadState(
                    regionId = sachsen.id,
                    status = OfflineMapDownloadStatus.RUNNING,
                    bytesDownloaded = 3_400_000L,
                    totalBytes = 170_000_000L,
                    progressFraction = 0.02f
                )
            )
        )

        StressLocaleComposeTestHelper.runAcrossStressLocales(
            composeRule = composeRule,
            baseContext = context,
            locales = listOf("de", "pl"),
            widthDp = StressLocaleComposeTestHelper.COMPACT_WIDTH_DP,
            fontScale = StressLocaleComposeTestHelper.STRESS_FONT_SCALE,
            content = { _, _ ->
                ATrainingTrackerTheme {
                    OfflineRouteCoverageBanner(
                        coverage = coverage,
                        downloadStates = activeState,
                        onDownloadRegions = {},
                        onCancelDownload = {},
                        onOpenOfflineMaps = {},
                        onDismiss = {}
                    )
                }
            },
            verify = { localeTag, localizedCtx ->
                // 1. RUNNING (2%) state
                composeRule.runOnIdle {
                    activeState = mapOf(
                        sachsen.id to OfflineMapDownloadState(
                            regionId = sachsen.id,
                            status = OfflineMapDownloadStatus.RUNNING,
                            bytesDownloaded = 3_400_000L,
                            totalBytes = 170_000_000L,
                            progressFraction = 0.02f
                        )
                    )
                }
                composeRule.waitForIdle()
                val expectedRunning = localizedCtx.getString(
                    R.string.offline_route_coverage_downloading_region_percent,
                    sachsen.displayName,
                    2
                )
                if (localeTag == "de") {
                    assertEquals("Sachsen wird geladen (2 %)…", expectedRunning)
                }
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOADING_STATUS),
                    label = "$localeTag running status",
                    expectedText = expectedRunning
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.CANCEL_BUTTON),
                    label = "$localeTag running cancel"
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON),
                    label = "$localeTag running manage"
                )

                // 2. QUEUED state
                composeRule.runOnIdle {
                    activeState = mapOf(
                        sachsen.id to OfflineMapDownloadState(
                            regionId = sachsen.id,
                            status = OfflineMapDownloadStatus.ENQUEUED
                        )
                    )
                }
                composeRule.waitForIdle()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.QUEUED_STATUS),
                    label = "$localeTag queued status"
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.CANCEL_BUTTON),
                    label = "$localeTag queued cancel"
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON),
                    label = "$localeTag queued manage"
                )

                // 3. FAILED retry state
                composeRule.runOnIdle {
                    activeState = mapOf(
                        sachsen.id to OfflineMapDownloadState(
                            regionId = sachsen.id,
                            status = OfflineMapDownloadStatus.FAILED,
                            errorCode = OfflineMapDownloadWorker.ERR_HTTP_ERROR
                        )
                    )
                }
                composeRule.waitForIdle()
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.DOWNLOAD_BUTTON),
                    label = "$localeTag failed retry button"
                )
                StressLocaleComposeTestHelper.assertNodeSingleLineNoOverflow(
                    node = composeRule.onNodeWithTag(OfflineRouteCoverageTestTags.MANAGE_BUTTON),
                    label = "$localeTag failed manage button"
                )
            }
        )
    }

    @Test
    fun observeDownloads_gracefullyHandlesUninitializedWorkManagerInRobolectric() {
        // WorkManager is intentionally uninitialized in Robolectric unit tests; observeDownloads
        // and currentDownloadsSnapshot must never throw and must still reflect queue state cleanly.
        val initial = OfflineMapDownloadWorker.currentDownloadsSnapshot(context)
        assertTrue(initial.isEmpty())

        val firstEmission = runBlocking {
            OfflineMapDownloadWorker.observeDownloads(context).first()
        }
        assertTrue(firstEmission.isEmpty())

        // Queue fallback remains functional and never crashes
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        val uiState = resolveRouteCoverageDownloadUiState(
            missingRegions = listOf(sachsen),
            downloadStates = mapOf(
                sachsen.id to OfflineMapDownloadState(
                    regionId = sachsen.id,
                    status = OfflineMapDownloadStatus.CANCELLED
                )
            ),
            fallbackEnqueuedRegionIds = setOf(sachsen.id)
        )
        assertEquals(
            "Authoritative CANCELLED must override stale fallbackEnqueuedRegionIds",
            OfflineRouteCoverageDownloadUiState.Idle,
            uiState
        )
        assertFalse(uiState is OfflineRouteCoverageDownloadUiState.Queued)
    }

    @Test
    @Tst("TST-MAP-089.1")
    fun multipleMountedBanners_singleDownloadSucceeded_invokesReloadOnceAtRepositoryAndRefreshesAllBanners() {
        val sachsen = OfflineMapCatalog.findById("de_sachsen")!!
        val mapsDir = OfflineMapStorage.getMapsDirectory(context, createIfMissing = true)!!
        val sachsenFile = File(mapsDir, "sachsen.map")
        sachsenFile.delete()

        val erz50Route = RouteWithPath(
            summary = RouteSummary(
                id = 909L,
                externalId = "erz50_multi",
                name = "Erz_50_Multi_Banner",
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

        val downloadsFlow = MutableStateFlow<Map<String, OfflineMapDownloadState>>(emptyMap())
        val reloadInvocations = AtomicInteger(0)
        OfflineMapPreferences.setBaseSource(context, MapBaseSource.OFFLINE_OSM)
        OfflineMapRepository.setDownloadReloadExecutorForTesting(
            executor = { ctx ->
                reloadInvocations.incrementAndGet()
                OfflineMapTileProviderManager.reload(ctx)
            }
        )

        try {
            composeRule.setContent {
                ATrainingTrackerTheme {
                    CompositionLocalProvider(
                        LocalOpenOfflineMaps provides {},
                        LocalOfflineMapDownloadsFlow provides downloadsFlow
                    ) {
                        Column {
                            repeat(3) {
                                val env = rememberOfflineCoverageEnvironment()
                                val coverage = rememberOfflineRouteCoverage(route = erz50Route, coverageEnv = env)
                                if (coverage != null) {
                                    OfflineRouteCoverageChip(
                                        coverage = coverage,
                                        downloadStates = env.downloadsByRegionId
                                    )
                                    OfflineRouteCoverageBanner(
                                        coverage = coverage,
                                        downloadStates = env.downloadsByRegionId,
                                        onDownloadRegions = {},
                                        onOpenOfflineMaps = {}
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // All 3 mounted banners & missing chips are visible initially
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onAllNodesWithTag(OfflineRouteCoverageTestTags.BANNER).assertCountEquals(3)
                    true
                }.getOrDefault(false)
            }
            assertEquals(0, reloadInvocations.get())

            // RUNNING -> still 0 reloads
            downloadsFlow.value = mapOf(
                sachsen.id to OfflineMapDownloadState(
                    regionId = sachsen.id,
                    status = OfflineMapDownloadStatus.RUNNING,
                    workId = "work-multi-reload-1",
                    bytesDownloaded = 76_500_000L,
                    totalBytes = 170_000_000L,
                    progressFraction = 0.45f
                )
            )
            composeRule.waitForIdle()
            assertEquals(0, reloadInvocations.get())

            // Install synthetic sachsen.map and emit SUCCEEDED
            OfflineMapTileIndexReaderTest.SyntheticMapsforgeMapBuilder(
                bounds = sachsen.boundingBox,
                fileVersion = 5,
                wayTags = listOf("highway=secondary")
            )
                .addSubFile(
                    baseZoom = 14,
                    zoomMin = 12,
                    zoomMax = 21,
                    populatedBlocks = mapOf(
                        OfflineRouteGeoPoint(50.2230, 12.3100) to
                            OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0))),
                        OfflineRouteGeoPoint(50.2050, 12.3180) to
                            OfflineMapTileIndexReaderTest.SyntheticBlockContent.ways(listOf(listOf(0)))
                    )
                )
                .writeTo(sachsenFile)

            downloadsFlow.value = mapOf(
                sachsen.id to OfflineMapDownloadState(
                    regionId = sachsen.id,
                    status = OfflineMapDownloadStatus.SUCCEEDED,
                    workId = "work-multi-reload-1",
                    bytesDownloaded = sachsenFile.length(),
                    totalBytes = sachsenFile.length(),
                    progressFraction = 1f
                )
            )

            // All 3 mounted surfaces refresh to READY_CHIP and dismiss BANNER
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onAllNodesWithTag(OfflineRouteCoverageTestTags.READY_CHIP).assertCountEquals(3)
                    composeRule.onAllNodesWithTag(OfflineRouteCoverageTestTags.BANNER).assertCountEquals(0)
                    true
                }.getOrDefault(false)
            }
            assertEquals(
                "Repository-level observer must reload OfflineMapTileProviderManager strictly once across 3 mounted banners",
                1,
                reloadInvocations.get()
            )
        } finally {
            sachsenFile.delete()
        }
    }

    @Test
    @Tst("TST-MAP-089.1")
    fun repositoryReloadObserver_deduplicatesCompletionKeysAndIgnoresStaleOrCancelledTransitions() {
        val downloadsFlow = MutableSharedFlow<Map<String, OfflineMapDownloadState>>(extraBufferCapacity = 16)
        val reloadCount = AtomicInteger(0)
        OfflineMapRepository.setDownloadReloadExecutorForTesting(
            executor = { reloadCount.incrementAndGet() }
        )

        runBlocking {
            val collector1 = launch {
                OfflineMapRepository.observeDownloads(context, downloadsFlow).take(6).toList()
            }
            val collector2 = launch {
                OfflineMapRepository.observeDownloads(context, downloadsFlow).take(6).toList()
            }
            val epochFlow = OfflineMapRepository.observeDownloadCompletionEpoch(downloadsFlow)
            yield()

            // 1. Stale SUCCEEDED without prior active state -> 0 reloads
            downloadsFlow.emit(
                mapOf(
                    "de_sachsen" to OfflineMapDownloadState(
                        regionId = "de_sachsen",
                        status = OfflineMapDownloadStatus.SUCCEEDED,
                        workId = "work-stale"
                    )
                )
            )
            // 2. RUNNING -> CANCELLED -> 0 reloads
            downloadsFlow.emit(
                mapOf(
                    "de_sachsen" to OfflineMapDownloadState(
                        regionId = "de_sachsen",
                        status = OfflineMapDownloadStatus.RUNNING,
                        workId = "work-cancel"
                    )
                )
            )
            downloadsFlow.emit(
                mapOf(
                    "de_sachsen" to OfflineMapDownloadState(
                        regionId = "de_sachsen",
                        status = OfflineMapDownloadStatus.CANCELLED,
                        workId = "work-cancel"
                    )
                )
            )
            // 3. ENQUEUED -> SUCCEEDED (emitted twice) -> exactly 1 reload across 2 concurrent collectors
            downloadsFlow.emit(
                mapOf(
                    "de_sachsen" to OfflineMapDownloadState(
                        regionId = "de_sachsen",
                        status = OfflineMapDownloadStatus.ENQUEUED,
                        workId = "work-ok-1"
                    )
                )
            )
            downloadsFlow.emit(
                mapOf(
                    "de_sachsen" to OfflineMapDownloadState(
                        regionId = "de_sachsen",
                        status = OfflineMapDownloadStatus.SUCCEEDED,
                        workId = "work-ok-1"
                    )
                )
            )
            downloadsFlow.emit(
                mapOf(
                    "de_sachsen" to OfflineMapDownloadState(
                        regionId = "de_sachsen",
                        status = OfflineMapDownloadStatus.SUCCEEDED,
                        workId = "work-ok-1"
                    )
                )
            )

            collector1.join()
            collector2.join()
            assertEquals(1, reloadCount.get())
            assertEquals(1, epochFlow.value)
        }
    }
}
