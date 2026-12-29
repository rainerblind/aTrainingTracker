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
import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.Dispatchers
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Verification suite for [OfflineMapDirectoryBrowser] and [OfflineMapsViewModel] dynamic catalog
 * browsing, HTTPS mirror validation, disk/memory caching, country grouping, and GPS -> Locale
 * fallback (`REQ-MAP-072.2`, `TST-MAP-075.1`, `ATT-9771`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineMapDirectoryBrowserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OfflineMapDirectoryBrowser.resetForTesting()
    }

    @After
    fun tearDown() {
        OfflineMapDirectoryBrowser.resetForTesting()
    }

    @Test
    fun parseDirectoryIndexHtml_parsesApacheTableAndRejectsOldArchiveTraversalAndExternalLinks() {
        val sampleHtml = """
            <!DOCTYPE HTML PUBLIC "-//W3C//DTD HTML 3.2 Final//EN">
            <html><body><table>
            <tr><th><a href="?C=N;O=D">Name</a></th><th><a href="?C=M;O=A">Last modified</a></th><th><a href="?C=S;O=A">Size</a></th></tr>
            <tr><td><img alt="[PARENTDIR]"></td><td><a href="/maps/v5/">Parent Directory</a></td><td>&nbsp;</td><td align="right"> - </td></tr>
            <tr><td><img alt="[DIR]"></td><td><a href="china/">china/</a></td><td align="right">2026-11-18 19:00</td><td align="right"> - </td></tr>
            <tr><td><img alt="[DIR]"></td><td><a href="../escape/">escape/</a></td><td align="right">2026-11-18 19:00</td><td align="right"> - </td></tr>
            <tr><td><img alt="[   ]"></td><td><a href="thailand.map">thailand.map</a></td><td align="right">2026-10-01 10:00</td><td align="right">312M</td></tr>
            <tr><td><img alt="[   ]"></td><td><a href="japan.map">japan.map</a></td><td align="right">2026-10-01 10:00</td><td align="right">1.6G</td></tr>
            <tr><td><img alt="[   ]"></td><td><a href="tiny-island.map">tiny-island.map</a></td><td align="right">2026-10-01 10:00</td><td align="right">433K</td></tr>
            <tr><td><img alt="[   ]"></td><td><a href="old-archive.map.old">old-archive.map.old</a></td><td align="right">2025-01-01 00:00</td><td align="right">90M</td></tr>
            <tr><td><img alt="[   ]"></td><td><a href="https://evil.example.com/fake.map">fake.map</a></td><td align="right">2026-10-01 10:00</td><td align="right">5M</td></tr>
            <tr><td><img alt="[   ]"></td><td><a href="checksum.sha256">checksum.sha256</a></td><td align="right">2026-10-01 10:00</td><td align="right">1K</td></tr>
            </table></body></html>
        """.trimIndent()

        val parsed = OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(sampleHtml, "asia/", fetchedAtMs = 1_000L)

        assertEquals("asia/", parsed.relativeDir)
        assertEquals(listOf("china/"), parsed.subdirectories)
        assertEquals(listOf("japan.map", "thailand.map", "tiny-island.map"), parsed.files.map { it.fileName })
        assertEquals(1638, parsed.files.first { it.fileName == "japan.map" }.approxSizeMb)
        assertEquals(312, parsed.files.first { it.fileName == "thailand.map" }.approxSizeMb)
        assertEquals(1, parsed.files.first { it.fileName == "tiny-island.map" }.approxSizeMb)
    }

    @Test
    fun buildRegionsFromDirectory_reusesStaticMetadataAndCreatesCollisionSafeWorldwideRegions() {
        val chinaHtml = """
            <table>
            <tr><td><a href="beijing.map">beijing.map</a></td><td>2026-11-18 19:48</td><td>35M</td></tr>
            <tr><td><a href="zhejiang.map">zhejiang.map</a></td><td>2026-11-18 20:10</td><td>118M</td></tr>
            </table>
        """.trimIndent()
        val chinaDir = OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(chinaHtml, "asia/china/")
        val chinaRegions = OfflineMapDirectoryBrowser.buildRegionsFromDirectory(chinaDir)

        val beijing = chinaRegions.first { it.relativePath == "asia/china/beijing.map" }
        assertEquals("Static Beijing ID must be reused", "as_china_beijing", beijing.id)
        assertTrue("Static Beijing bounding box must be preserved", beijing.boundingBox.isValid())
        assertEquals("Live server size should refresh static estimate", 35, beijing.approxSizeMb)

        val zhejiang = chinaRegions.first { it.relativePath == "asia/china/zhejiang.map" }
        assertEquals("dyn_asia_china_zhejiang", zhejiang.id)
        assertEquals("CN", zhejiang.countryIsoCode)
        assertEquals("China", zhejiang.country)
        assertEquals("china-zhejiang.map", zhejiang.fileName)
        assertEquals(OfflineMapBounds.UNKNOWN, zhejiang.boundingBox)
        assertTrue(OfflineMapCatalog.isTrustedMapsforgeUrl(zhejiang.downloadUrl))

        // North America US macro-regions group cleanly under United States (US)
        val naHtml = """
            <table>
            <tr><td><a href="us-midwest.map">us-midwest.map</a></td><td>2026-06-28</td><td>1.6G</td></tr>
            <tr><td><a href="greenland.map">greenland.map</a></td><td>2026-06-28</td><td>1.5G</td></tr>
            </table>
        """.trimIndent()
        val naRegions = OfflineMapDirectoryBrowser.buildRegionsFromDirectory(
            OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(naHtml, "north-america/")
        )
        val usMidwest = naRegions.first { it.relativePath == "north-america/us-midwest.map" }
        assertEquals("US", usMidwest.countryIsoCode)
        assertEquals("United States", usMidwest.country)
        assertFalse(usMidwest.isFullCountryPack)

        // Russia top-level folder groups cleanly under Russia (RU) in EUROPE
        val ruHtml = """
            <table>
            <tr><td><a href="kaliningrad.map">kaliningrad.map</a></td><td>2026-07-03</td><td>27M</td></tr>
            </table>
        """.trimIndent()
        val ruRegions = OfflineMapDirectoryBrowser.buildRegionsFromDirectory(
            OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(ruHtml, "russia/")
        )
        assertEquals(1, ruRegions.size)
        assertEquals("RU", ruRegions.first().countryIsoCode)
        assertEquals("russia-kaliningrad.map", ruRegions.first().fileName)
    }

    @Test
    fun syncAndDiskCache_persistsAcrossRestartHonorsTtlAndFallsBackCleanlyOffline() {
        val cacheFile = File(tempFolder.root, "catalog_cache.json")
        val fetchCount = AtomicInteger(0)

        val fakeFetcher: (String) -> String? = { url ->
            fetchCount.incrementAndGet()
            when (url) {
                "https://download.mapsforge.org/maps/v5/asia/china/" -> """
                    <table>
                    <tr><td><a href="anhui.map">anhui.map</a></td><td>2026-11-18</td><td>52M</td></tr>
                    <tr><td><a href="beijing.map">beijing.map</a></td><td>2026-11-18</td><td>34M</td></tr>
                    </table>
                """.trimIndent()
                "https://download.mapsforge.org/maps/v5/europe/france/" -> """
                    <table>
                    <tr><td><a href="bretagne.map">bretagne.map</a></td><td>2026-10-19</td><td>142M</td></tr>
                    </table>
                """.trimIndent()
                else -> null
            }
        }

        val liveSnap = OfflineMapDirectoryBrowser.syncCountrySubfolder(
            context = context,
            relativeDir = "asia/china/",
            nowMs = 10_000L,
            cacheFileOverride = cacheFile,
            htmlFetcher = fakeFetcher
        )
        assertEquals(OfflineMapCatalogSource.LIVE_REMOTE, liveSnap.source)
        assertEquals(1, fetchCount.get())
        assertTrue(liveSnap.regions.any { it.relativePath == "asia/china/anhui.map" })
        assertTrue(cacheFile.isFile)

        // Simulate app restart: clear in-memory cache and reload from disk within TTL
        OfflineMapDirectoryBrowser.resetForTesting()
        val cachedSnap = OfflineMapDirectoryBrowser.syncCountrySubfolder(
            context = context,
            relativeDir = "asia/china/",
            nowMs = 20_000L,
            cacheFileOverride = cacheFile,
            htmlFetcher = fakeFetcher
        )
        assertEquals("Fresh disk cache must avoid redundant network fetch", 1, fetchCount.get())
        assertEquals(OfflineMapCatalogSource.CACHED_REMOTE, cachedSnap.source)
        assertTrue(cachedSnap.regions.any { it.relativePath == "asia/china/anhui.map" })
        assertNotNull(OfflineMapDirectoryBrowser.findKnownRegionByFileName("china-anhui.map"))

        // Offline error on force refresh must fall back cleanly to cached + static data
        val offlineSnap = OfflineMapDirectoryBrowser.syncCountrySubfolder(
            context = context,
            relativeDir = "asia/china/",
            forceRefresh = true,
            nowMs = 30_000L,
            cacheFileOverride = cacheFile,
            htmlFetcher = { throw IOException("No internet connection") }
        )
        assertTrue(offlineSnap.regions.any { it.relativePath == "asia/china/anhui.map" })
        assertTrue(offlineSnap.regions.any { it.id == "de_bayern" })
    }

    @Test
    fun httpClient_enforcesHttpsOnlyAndRejectsUntrustedDirectoryUrls() {
        assertTrue(OfflineMapDirectoryBrowser.sharedHttpClient.followRedirects)
        assertFalse(
            "Cross-scheme SSL redirects MUST stay disabled",
            OfflineMapDirectoryBrowser.sharedHttpClient.followSslRedirects
        )
        assertNull(OfflineMapDirectoryBrowser.fetchTrustedDirectoryHtml("http://download.mapsforge.org/maps/v5/europe/"))
        assertNull(OfflineMapDirectoryBrowser.fetchTrustedDirectoryHtml("https://evil.example.com/maps/v5/europe/"))
        assertNull(OfflineMapDirectoryBrowser.fetchTrustedDirectoryHtml("https://download.mapsforge.org/maps/v5/../secret/"))
    }

    @Test
    fun viewModel_fallsBackToLocaleWhenGpsMissingPinsUserCountryAndTogglesExpansion() {
        val vm = OfflineMapsViewModel(
            application = context.applicationContext as Application,
            ioDispatcher = Dispatchers.Unconfined,
            observeWorkManager = false,
            autoSyncRemoteCatalog = false,
            localeProvider = { Locale.FRANCE },
            authenticLocationProvider = { null }
        )

        val state = vm.uiState.value
        assertEquals(OfflineMapRecommendationSource.LOCALE, state.recommendationSource)
        assertEquals("FR", state.prioritizedCountryIso)
        assertTrue(state.recommendedRegions.isNotEmpty())
        assertTrue(state.recommendedRegions.all { it.countryIsoCode == "FR" })

        assertTrue(state.catalogCountryGroups.isNotEmpty())
        assertEquals("FR", state.catalogCountryGroups.first().countryIsoCode)
        assertTrue(state.catalogCountryGroups.first().isPrioritizedForUser)

        // Toggle expand/collapse on Germany
        assertFalse("iso_DE" in vm.uiState.value.expandedCountryKeys)
        vm.toggleCountryExpanded("iso_DE")
        assertTrue("iso_DE" in vm.uiState.value.expandedCountryKeys)
        vm.toggleCountryExpanded("iso_DE")
        assertFalse("iso_DE" in vm.uiState.value.expandedCountryKeys)

        // Filter by Asia -> China appears cleanly grouped
        vm.selectContinent(OfflineMapContinent.ASIA)
        assertTrue(vm.uiState.value.catalogCountryGroups.any { it.countryIsoCode == "CN" })
        assertFalse(vm.uiState.value.catalogCountryGroups.any { it.countryIsoCode == "DE" })
        assertTrue(vm.uiState.value.catalogRegionsById.containsKey("as_china_beijing"))
    }

    @Test
    fun viewModel_prioritizedUserRegionCollapsesAndReExpandsEvenWithActiveDownloadOrSearch() {
        val vm = OfflineMapsViewModel(
            application = context.applicationContext as Application,
            ioDispatcher = Dispatchers.Unconfined,
            observeWorkManager = false,
            autoSyncRemoteCatalog = false,
            localeProvider = { Locale.GERMANY },
            authenticLocationProvider = { null }
        )

        val germany = vm.uiState.value.catalogCountryGroups.first { it.countryKey == "iso_DE" }
        assertTrue("Germany must be prioritized user region", germany.isPrioritizedForUser)

        // Active download in Germany auto-expands Germany initially
        vm.applyDownloadSnapshot(
            mapOf(
                "de_bayern" to OfflineMapDownloadState(
                    regionId = "de_bayern",
                    status = OfflineMapDownloadStatus.RUNNING,
                    bytesDownloaded = 100_000L,
                    totalBytes = 1_000_000L,
                    progressFraction = 0.1f
                )
            )
        )
        fun isDeExpanded(): Boolean {
            val s = vm.uiState.value
            val g = s.catalogCountryGroups.first { it.countryKey == "iso_DE" }
            return isCountryGroupExpanded(
                group = g,
                expandedCountryKeys = s.expandedCountryKeys,
                collapsedCountryKeys = s.collapsedCountryKeys,
                searchQuery = s.searchQuery,
                downloadsByRegionId = s.downloadsByRegionId
            )
        }
        assertTrue("Active download should auto-expand Germany initially", isDeExpanded())

        // Single header tap MUST collapse Germany even while download is active
        vm.toggleCountryExpanded("iso_DE")
        assertFalse("Prioritized Germany must collapse on first tap despite active download", isDeExpanded())
        assertTrue("iso_DE" in vm.uiState.value.collapsedCountryKeys)
        assertFalse("iso_DE" in vm.uiState.value.expandedCountryKeys)

        // Next tap MUST re-expand Germany
        vm.toggleCountryExpanded("iso_DE")
        assertTrue("Prioritized Germany must re-expand on second tap", isDeExpanded())
        assertFalse("iso_DE" in vm.uiState.value.collapsedCountryKeys)
        assertTrue("iso_DE" in vm.uiState.value.expandedCountryKeys)

        // Search auto-expands matching group fresh, and user can still collapse it during search
        vm.toggleCountryExpanded("iso_DE")
        assertFalse(isDeExpanded())
        vm.updateSearchQuery("Bayern")
        assertTrue("New search query should auto-expand matching country", isDeExpanded())
        vm.toggleCountryExpanded("iso_DE")
        assertFalse("User must be able to collapse matched country even while search is active", isDeExpanded())
    }

    @Test
    fun territorialPacks_neverMarkedFullCountryPackAndBoundedUtf8RejectsOversizedChunkedStreams() {
        val euHtml = """
            <table>
            <tr><td><a href="portugal.map">portugal.map</a></td><td>2026-10-01</td><td>210M</td></tr>
            <tr><td><a href="azores.map">azores.map</a></td><td>2026-10-01</td><td>23M</td></tr>
            <tr><td><a href="great-britain.map">great-britain.map</a></td><td>2026-10-01</td><td>1.1G</td></tr>
            <tr><td><a href="guernsey-jersey.map">guernsey-jersey.map</a></td><td>2026-10-01</td><td>4M</td></tr>
            </table>
        """.trimIndent()
        val euRegions = OfflineMapDirectoryBrowser.buildRegionsFromDirectory(
            OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(euHtml, "europe/")
        )
        val portugal = euRegions.first { it.relativePath == "europe/portugal.map" }
        val azores = euRegions.first { it.relativePath == "europe/azores.map" }
        val guernsey = euRegions.first { it.relativePath == "europe/guernsey-jersey.map" }

        assertTrue("Mainland Portugal is a full-country pack", portugal.isFullCountryPack)
        assertFalse("Azores territorial pack must NOT be marked isFullCountryPack", azores.isFullCountryPack)
        assertEquals("Azores", azores.displayName)
        assertFalse("Guernsey-Jersey must NOT be marked isFullCountryPack", guernsey.isFullCountryPack)
        assertEquals("Guernsey Jersey", guernsey.displayName)

        val africaHtml = """
            <table>
            <tr><td><a href="canary-islands.map">canary-islands.map</a></td><td>2026-10-01</td><td>62M</td></tr>
            <tr><td><a href="comores.map">comores.map</a></td><td>2026-10-01</td><td>5M</td></tr>
            <tr><td><a href="congo-brazzaville.map">congo-brazzaville.map</a></td><td>2026-10-01</td><td>42M</td></tr>
            </table>
        """.trimIndent()
        val africaRegions = OfflineMapDirectoryBrowser.buildRegionsFromDirectory(
            OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(africaHtml, "africa/")
        )
        val canary = africaRegions.first { it.relativePath == "africa/canary-islands.map" }
        assertFalse("Canary Islands must NOT be marked isFullCountryPack", canary.isFullCountryPack)
        assertEquals("KM", africaRegions.first { it.relativePath == "africa/comores.map" }.countryIsoCode)
        assertEquals("CG", africaRegions.first { it.relativePath == "africa/congo-brazzaville.map" }.countryIsoCode)

        // Bounded UTF-8 reader accepts within-limit stream and aborts/returns null above limit
        val within = OfflineMapDirectoryBrowser.readBoundedUtf8(
            ByteArrayInputStream("hello world".toByteArray(Charsets.UTF_8)),
            maxBytes = 16
        )
        assertEquals("hello world", within)

        val oversized = OfflineMapDirectoryBrowser.readBoundedUtf8(
            ByteArrayInputStream(ByteArray(32) { 'A'.code.toByte() }),
            maxBytes = 16
        )
        assertNull("Chunked stream exceeding maxBytes must be rejected without unbounded buffering", oversized)
    }

    @Test
    fun directoryBrowser_preservesFreizeitkarteContourProviderAndParsesLiveSizes() {
        // 1. Dynamic Mapsforge europe/germany/ listing must NEVER downgrade Bayern from Freizeitkarte
        val germanyHtml = """
            <table>
            <tr><td><a href="bayern.map">bayern.map</a></td><td>2026-11-01</td><td>625M</td></tr>
            </table>
        """.trimIndent()
        val parsedDe = OfflineMapDirectoryBrowser.parseDirectoryIndexHtml(germanyHtml, "europe/germany/")
        val regionsDe = OfflineMapDirectoryBrowser.buildRegionsFromDirectory(parsedDe)
        val bayern = regionsDe.first { it.id == "de_bayern" }
        assertEquals(OfflineMapProvider.FREIZEITKARTE, bayern.provider)
        assertTrue(bayern.hasContourLines)
        assertEquals("https://download.freizeitkarte-osm.de/android/latest/freizeitkarte_bayern.map.zip", bayern.downloadUrl)
        assertEquals(489, bayern.approxSizeMb)

        // 2. Live Freizeitkarte Apache index updates .map.zip sizes while ignoring theme zips & traversal
        val fzkHtml = """
            <table>
            <tr><td><a href="freizeitkarte-v5.zip">freizeitkarte-v5.zip</a></td><td>2026-09-24</td><td>337K</td></tr>
            <tr><td><a href="freizeitkarte_bayern.map.zip">freizeitkarte_bayern.map.zip</a></td><td>2026-09-24</td><td>512M</td></tr>
            <tr><td><a href="freizeitkarte_aut+.map.zip">freizeitkarte_aut+.map.zip</a></td><td>2026-09-24</td><td>1.4G</td></tr>
            <tr><td><a href="../evil.map.zip">evil</a></td><td>2026-09-24</td><td>10M</td></tr>
            </table>
        """.trimIndent()
        val parsedSizes = OfflineMapDirectoryBrowser.parseFreizeitkarteIndexHtml(fzkHtml)
        assertEquals(mapOf("freizeitkarte_bayern.map.zip" to 512, "freizeitkarte_aut+.map.zip" to 1434), parsedSizes)

        val cacheFile = File(tempFolder.root, "fzk_sync_cache.json")
        val snapshot = OfflineMapDirectoryBrowser.syncTopLevelDirectories(
            context = null,
            forceRefresh = true,
            cacheFileOverride = cacheFile,
            htmlFetcher = { url -> if (url == OfflineMapCatalog.FREIZEITKARTE_LATEST_BASE_URL) fzkHtml else null }
        )
        assertEquals(512, snapshot.regions.first { it.id == "de_bayern" }.approxSizeMb)
        assertEquals(1434, snapshot.regions.first { it.id == "eu_austria" }.approxSizeMb)
    }

    @Tst("TST-MAP-087.4")
    @Test
    fun redirectHostAllowlist_acceptsTrustedMirrorsAndRejectsUnlistedOrDowngradedHops_tstMap087_4() {
        assertTrue(OfflineMapCatalog.isTrustedMapMirrorHost("download.mapsforge.org"))
        assertTrue(OfflineMapCatalog.isTrustedMapMirrorHost("DOWNLOAD.FREIZEITKARTE-OSM.DE"))
        assertFalse(OfflineMapCatalog.isTrustedMapMirrorHost("evil.example.com"))
        assertFalse(OfflineMapCatalog.isTrustedMapMirrorHost("elevation-tiles-prod.s3.amazonaws.com"))
        assertTrue(OfflineMapDirectoryBrowser.sharedHttpClient.followRedirects)
        assertFalse(OfflineMapDirectoryBrowser.sharedHttpClient.followSslRedirects)
        assertTrue(OfflineMapDirectoryBrowser.sharedHttpClient.networkInterceptors.isNotEmpty())

        fun buildHopChain(vararg urls: String): Response {
            var prior: Response? = null
            for (idx in urls.indices) {
                val isLast = idx == urls.lastIndex
                prior = Response.Builder()
                    .request(Request.Builder().url(urls[idx]).build())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (isLast) 200 else 302)
                    .message(if (isLast) "OK" else "Found")
                    .apply { if (prior != null) priorResponse(prior) }
                    .build()
            }
            return prior!!
        }

        val trustedChain = buildHopChain(
            "https://download.mapsforge.org/maps/v5/europe/",
            "https://download.freizeitkarte-osm.de/android/latest/"
        )
        assertTrue(
            OfflineMapDirectoryBrowser.isAllRedirectHopsTrusted(trustedChain) {
                OfflineMapCatalog.isTrustedMapRedirectUrl(it.scheme, it.host)
            }
        )

        val evilRedirectChain = buildHopChain(
            "https://download.mapsforge.org/maps/v5/europe/",
            "https://evil.example/index.html"
        )
        assertFalse(
            OfflineMapDirectoryBrowser.isAllRedirectHopsTrusted(evilRedirectChain) {
                OfflineMapCatalog.isTrustedMapRedirectUrl(it.scheme, it.host)
            }
        )

        val httpDowngradeChain = buildHopChain(
            "https://download.mapsforge.org/maps/v5/europe/",
            "http://download.mapsforge.org/maps/v5/europe/"
        )
        assertFalse(
            OfflineMapDirectoryBrowser.isAllRedirectHopsTrusted(httpDowngradeChain) {
                OfflineMapCatalog.isTrustedMapRedirectUrl(it.scheme, it.host)
            }
        )
    }
}
