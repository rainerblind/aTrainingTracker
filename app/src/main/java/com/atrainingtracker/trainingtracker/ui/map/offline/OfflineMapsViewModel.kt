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
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.atrainingtracker.trainingtracker.elevation.InstalledDemTile
import com.atrainingtracker.trainingtracker.elevation.OfflineDemStorage
import com.atrainingtracker.trainingtracker.ui.map.MapInitialLocationResolver
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Localized feedback events surfaced as Snackbars in [OfflineMapsScreen] (`REQ-MAP-072.4`,
 * `ATT-10048`).
 */
sealed interface OfflineMapsFeedback {
    data class DeleteSucceeded(val mapName: String) : OfflineMapsFeedback
    data object DeleteFailed : OfflineMapsFeedback
    data class DownloadStarted(val regionName: String) : OfflineMapsFeedback
    data object DownloadUnavailable : OfflineMapsFeedback
    data class DemImportSucceeded(val importedCount: Int, val skippedCount: Int) : OfflineMapsFeedback
    data object DemImportInvalid : OfflineMapsFeedback
    data object DemImportInsufficientSpace : OfflineMapsFeedback
    data class DemDeleteSucceeded(val tileName: String) : OfflineMapsFeedback
    data class DemDeleteAllSucceeded(val deletedCount: Int) : OfflineMapsFeedback
    data object DemDeleteFailed : OfflineMapsFeedback
    data class DemDownloadStarted(val tileCount: Int) : OfflineMapsFeedback
    data class DemDownloadSucceeded(val downloadedCount: Int) : OfflineMapsFeedback
    data object DemDownloadAlreadyComplete : OfflineMapsFeedback
    data object DemDownloadInsufficientSpace : OfflineMapsFeedback
    data object DemDownloadFailed : OfflineMapsFeedback
}

/**
 * Immutable UI state for the Offline Maps Manager screen (`REQ-MAP-072.2`, `REQ-MAP-072.4`,
 * `REQ-MAP-073.2`, `REQ-MAP-080.5`, `REQ-MAP-081.6`, `ATT-9771`, `ATT-10046`, `ATT-10047`, `ATT-10048`).
 */
data class OfflineMapsUiState(
    val installedMaps: List<InstalledOfflineMap> = emptyList(),
    val installedDemTiles: List<InstalledDemTile> = emptyList(),
    val totalDemBytes: Long = 0L,
    val missingDemTileCount: Int = 0,
    val estimatedDemDownloadBytes: Long = 0L,
    val demDownloadState: OfflineDemDownloadState = OfflineDemDownloadState(),
    val isImportingDem: Boolean = false,
    val isDemTileListExpanded: Boolean = false,
    val pendingDeleteDemTile: InstalledDemTile? = null,
    val pendingDeleteAllDem: Boolean = false,
    val totalInstalledBytes: Long = 0L,
    val availableStorageBytes: Long = -1L,
    val recommendedRegions: List<OfflineMapRegion> = emptyList(),
    val recommendationSource: OfflineMapRecommendationSource = OfflineMapRecommendationSource.NONE,
    val prioritizedCountryIso: String? = null,
    val filteredCatalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS,
    val catalogRegionsById: Map<String, OfflineMapRegion> = emptyMap(),
    val catalogCountryGroups: List<OfflineMapCountryGroup> = emptyList(),
    val expandedCountryKeys: Set<String> = emptySet(),
    val collapsedCountryKeys: Set<String> = emptySet(),
    val loadingCountryKeys: Set<String> = emptySet(),
    val isRefreshingCatalog: Boolean = false,
    val catalogSource: OfflineMapCatalogSource = OfflineMapCatalogSource.BUNDLED_STATIC,
    val selectedContinent: OfflineMapContinent? = null,
    val searchQuery: String = "",
    val downloadsByRegionId: Map<String, OfflineMapDownloadState> = emptyMap(),
    val wifiOnlyDownloads: Boolean = OfflineMapPreferences.DEFAULT_DOWNLOAD_WIFI_ONLY,
    val baseSource: MapBaseSource = MapBaseSource.DEFAULT,
    val renderTheme: OfflineMapRenderTheme = OfflineMapRenderTheme.DEFAULT,
    val hillshadingEnabled: Boolean = OfflineMapPreferences.DEFAULT_HILLSHADING_ENABLED,
    val pendingDeleteMap: InstalledOfflineMap? = null,
    val feedback: OfflineMapsFeedback? = null
)

/**
 * ViewModel powering [OfflineMapsScreen] (`REQ-MAP-072.1`–`REQ-MAP-072.4`, `ATT-9771`).
 *
 * Uses `@JvmOverloads` constructor preserving standard `AndroidViewModel(application)` reflection
 * compatibility (`Coding Standards §3.5`).
 */
class OfflineMapsViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val observeWorkManager: Boolean = true,
    private val autoSyncRemoteCatalog: Boolean = true,
    private val localeProvider: () -> Locale = { Locale.getDefault() },
    private val authenticLocationProvider: (Application) -> LatLng? = { app ->
        MapInitialLocationResolver.resolveAuthenticLocationOrNull(app)
    }
) : AndroidViewModel(application) {

    @Volatile
    private var latestCatalogSnapshot: OfflineMapCatalogSnapshot =
        OfflineMapCatalogSnapshot(
            regions = OfflineMapCatalog.ALL_REGIONS,
            knownSubfolders = OfflineMapCatalog.KNOWN_COUNTRY_SUBFOLDERS,
            loadedSubfolderPaths = emptySet(),
            source = OfflineMapCatalogSource.BUNDLED_STATIC
        )

    @Volatile
    private var latestAuthenticLocation: LatLng? = null

    private val searchPrefetchInFlight = AtomicBoolean(false)
    private val activeRefreshCount = AtomicInteger(0)

    @Volatile
    private var lastSearchPrefetchAttemptMs: Long = 0L

    private fun beginCatalogRefresh() {
        activeRefreshCount.incrementAndGet()
        _uiState.update { it.copy(isRefreshingCatalog = true) }
    }

    private fun endCatalogRefresh() {
        val remaining = activeRefreshCount.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
        _uiState.update { it.copy(isRefreshingCatalog = remaining > 0) }
    }

    private val _uiState = MutableStateFlow(
        OfflineMapsUiState(
            wifiOnlyDownloads = OfflineMapPreferences.isWifiOnlyDownloads(application),
            baseSource = OfflineMapPreferences.getBaseSource(application),
            renderTheme = OfflineMapPreferences.getRenderTheme(application),
            hillshadingEnabled = OfflineMapPreferences.isHillshadingEnabled(application)
        )
    )
    val uiState: StateFlow<OfflineMapsUiState> = _uiState.asStateFlow()

    private val seenSucceededWorkIds = HashSet<String>()
    private val seenDemTerminalWorkIds = HashSet<String>()
    private var hasObservedInitialDemSnapshot: Boolean = false

    init {
        observePreferences()
        if (observeWorkManager) {
            observeActiveDownloads()
            observeDemDownloads()
        }
        refresh()
        if (autoSyncRemoteCatalog) {
            syncRemoteCatalogInBackground(forceRefresh = false)
        }
    }

    private fun observePreferences() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            OfflineMapPreferences.observeBaseSource(app).collect { source ->
                _uiState.update { it.copy(baseSource = source) }
            }
        }
        viewModelScope.launch {
            OfflineMapPreferences.observeWifiOnlyDownloads(app).collect { wifiOnly ->
                _uiState.update { it.copy(wifiOnlyDownloads = wifiOnly) }
            }
        }
        viewModelScope.launch {
            OfflineMapPreferences.observeRenderTheme(app).collect { theme ->
                _uiState.update { it.copy(renderTheme = theme) }
            }
        }
        viewModelScope.launch {
            OfflineMapPreferences.observeHillshadingEnabled(app).collect { enabled ->
                _uiState.update { it.copy(hillshadingEnabled = enabled) }
            }
        }
    }

    private fun observeActiveDownloads() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            OfflineMapDownloadWorker.observeDownloads(app).collect { mapped ->
                val newlyCompleted = applyDownloadSnapshot(mapped)
                if (newlyCompleted) {
                    refresh()
                }
            }
        }
    }

    private fun observeDemDownloads() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            OfflineDemDownloadWorker.observeDownloadState(app).collect { demState ->
                val isInitial = !hasObservedInitialDemSnapshot
                hasObservedInitialDemSnapshot = true
                val newlyFinished = applyDemDownloadState(demState, isInitialSnapshot = isInitial)
                if (newlyFinished) {
                    refresh()
                }
            }
        }
    }

    internal fun applyDemDownloadState(
        demState: OfflineDemDownloadState,
        isInitialSnapshot: Boolean = false
    ): Boolean {
        val isTerminal = demState.status == OfflineDemDownloadStatus.SUCCEEDED ||
            demState.status == OfflineDemDownloadStatus.FAILED ||
            demState.status == OfflineDemDownloadStatus.CANCELLED
        val newlyTerminal = if (isTerminal && demState.workId.isNotBlank()) {
            val inserted = seenDemTerminalWorkIds.add(demState.workId)
            inserted && !isInitialSnapshot
        } else {
            false
        }
        val completionFeedback = if (newlyTerminal) {
            resolveDemTerminalFeedback(demState)
        } else {
            null
        }
        _uiState.update { state ->
            state.copy(
                demDownloadState = demState,
                feedback = completionFeedback ?: state.feedback
            )
        }
        return newlyTerminal
    }

    private fun resolveDemTerminalFeedback(
        demState: OfflineDemDownloadState
    ): OfflineMapsFeedback? = when (demState.status) {
        OfflineDemDownloadStatus.SUCCEEDED -> if (demState.downloadedTiles > 0) {
            OfflineMapsFeedback.DemDownloadSucceeded(demState.downloadedTiles)
        } else {
            OfflineMapsFeedback.DemDownloadAlreadyComplete
        }
        OfflineDemDownloadStatus.FAILED -> if (demState.errorCode == OfflineDemDownloadWorker.ERR_INSUFFICIENT_SPACE) {
            OfflineMapsFeedback.DemDownloadInsufficientSpace
        } else {
            OfflineMapsFeedback.DemDownloadFailed
        }
        else -> null
    }

    /**
     * Applies a parsed download snapshot keyed by region ID and tracks completed deliveries by
     * unique `WorkInfo.id` UUID so re-downloads of the same region always trigger a fresh
     * repository refresh.
     */
    internal fun applyDownloadSnapshot(mapped: Map<String, OfflineMapDownloadState>): Boolean {
        var newlyCompleted = false
        for ((regionId, state) in mapped) {
            if (state.status == OfflineMapDownloadStatus.SUCCEEDED) {
                val completionKey = state.workId.ifBlank { "${regionId}_${state.enqueuedAtMs}" }
                if (seenSucceededWorkIds.add(completionKey)) {
                    newlyCompleted = true
                }
            }
        }
        _uiState.update { it.copy(downloadsByRegionId = mapped) }
        return newlyCompleted
    }

    /** Reloads installed maps, storage headroom, merged cached catalog, and GPS -> Locale recommendations. */
    fun refresh() {
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            val snapshot = OfflineMapDirectoryBrowser.getMergedCatalogSnapshot(app)
            latestCatalogSnapshot = snapshot

            val installed = OfflineMapRepository.listInstalledMaps(app)
            val totalBytes = OfflineMapRepository.totalInstalledBytes(installed)
            val installedDem = OfflineDemStorage.listInstalledTiles(app)
            val totalDem = OfflineDemStorage.totalInstalledBytes(installedDem)
            val demPlan = OfflineDemDownloadWorker.planForMapsAndDem(
                installedMaps = installed,
                installedDemFileNames = installedDem.map { it.fileName }.toSet(),
                unavailableTileIds = OfflineMapPreferences.getUnavailableDemTiles(app)
            )
            val availableBytes = resolveAvailableStorageBytes(app)
            val authenticLocation = try {
                authenticLocationProvider(app)
            } catch (_: Throwable) {
                null
            }
            latestAuthenticLocation = authenticLocation

            val locale = localeProvider()
            val recommendation = OfflineMapCatalog.recommendRegions(
                latitude = authenticLocation?.latitude,
                longitude = authenticLocation?.longitude,
                locale = locale,
                catalogRegions = snapshot.regions
            )

            _uiState.update { state ->
                applyCatalogProjection(
                    state = state.copy(
                        installedMaps = installed,
                        installedDemTiles = installedDem,
                        totalDemBytes = totalDem,
                        missingDemTileCount = demPlan.tileIds.size,
                        estimatedDemDownloadBytes = demPlan.estimatedDownloadBytes,
                        totalInstalledBytes = totalBytes,
                        availableStorageBytes = availableBytes,
                        recommendedRegions = recommendation.regions,
                        recommendationSource = recommendation.source,
                        prioritizedCountryIso = recommendation.prioritizedCountryIso
                    ),
                    snapshot = snapshot,
                    locale = locale
                )
            }
        }
    }

    /** Manually refreshes the remote Mapsforge v5 directory index (`REQ-MAP-072.2`). */
    fun refreshRemoteCatalog() {
        lastSearchPrefetchAttemptMs = 0L
        syncRemoteCatalogInBackground(forceRefresh = true)
    }

    private fun syncRemoteCatalogInBackground(forceRefresh: Boolean) {
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            beginCatalogRefresh()
            try {
                var snapshot = OfflineMapDirectoryBrowser.syncTopLevelDirectories(
                    context = app,
                    forceRefresh = forceRefresh
                )
                val locale = localeProvider()
                val recommendation = OfflineMapCatalog.recommendRegions(
                    latitude = latestAuthenticLocation?.latitude,
                    longitude = latestAuthenticLocation?.longitude,
                    locale = locale,
                    catalogRegions = snapshot.regions
                )

                // Also preload the user's own prioritized country subfolder (e.g. China, France, US, Germany)
                val userIso = recommendation.prioritizedCountryIso
                if (!userIso.isNullOrBlank()) {
                    val userFolder = snapshot.knownSubfolders.firstOrNull {
                        it.countryIsoCode.equals(userIso, ignoreCase = true)
                    }
                    if (userFolder != null && (forceRefresh || userFolder.relativeDir !in snapshot.loadedSubfolderPaths)) {
                        snapshot = OfflineMapDirectoryBrowser.syncCountrySubfolder(
                            context = app,
                            relativeDir = userFolder.relativeDir,
                            forceRefresh = forceRefresh
                        )
                    }
                }

                // If user forced refresh while countries are expanded, refresh those expanded subfolders too
                if (forceRefresh) {
                    val stateSnapshot = _uiState.value
                    for (group in stateSnapshot.catalogCountryGroups) {
                        val subPath = group.remoteSubfolderPath
                        val isGroupExpanded = isCountryGroupExpanded(
                            group = group,
                            expandedCountryKeys = stateSnapshot.expandedCountryKeys,
                            collapsedCountryKeys = stateSnapshot.collapsedCountryKeys,
                            searchQuery = stateSnapshot.searchQuery,
                            downloadsByRegionId = stateSnapshot.downloadsByRegionId
                        )
                        if (isGroupExpanded && subPath != null) {
                            snapshot = OfflineMapDirectoryBrowser.syncCountrySubfolder(
                                context = app,
                                relativeDir = subPath,
                                forceRefresh = true
                            )
                        }
                    }
                }

                latestCatalogSnapshot = snapshot
                val updatedRecommendation = OfflineMapCatalog.recommendRegions(
                    latitude = latestAuthenticLocation?.latitude,
                    longitude = latestAuthenticLocation?.longitude,
                    locale = locale,
                    catalogRegions = snapshot.regions
                )

                _uiState.update { state ->
                    applyCatalogProjection(
                        state = state.copy(
                            recommendedRegions = updatedRecommendation.regions,
                            recommendationSource = updatedRecommendation.source,
                            prioritizedCountryIso = updatedRecommendation.prioritizedCountryIso
                        ),
                        snapshot = snapshot,
                        locale = locale
                    )
                }
            } catch (_: Throwable) {
                // Fall back gracefully to cached/static snapshot
            } finally {
                endCatalogRefresh()
            }
        }
    }

    /**
     * Expands or collapses a Country section in the catalog (`REQ-MAP-072.2`, `REQ-MAP-072.4`,
     * `ATT-9806`).
     *
     * Evaluates effective expanded state via [isCountryGroupExpanded] so tapping ANY expanded
     * country header — including the prioritized user country (`Deutschland`), countries with
     * active/queued downloads, installed/recommended regions, or search matches — reliably
     * collapses on the first tap and re-expands on the next tap. Expanding a country whose remote
     * Mapsforge v5 subfolder has not been cached yet triggers a lazy HTTPS fetch.
     */
    fun toggleCountryExpanded(countryKey: String) {
        val current = _uiState.value
        val targetGroup = current.catalogCountryGroups.firstOrNull { it.countryKey == countryKey }
        val wasExpanded = if (targetGroup != null) {
            isCountryGroupExpanded(
                group = targetGroup,
                expandedCountryKeys = current.expandedCountryKeys,
                collapsedCountryKeys = current.collapsedCountryKeys,
                searchQuery = current.searchQuery,
                downloadsByRegionId = current.downloadsByRegionId
            )
        } else {
            countryKey in current.expandedCountryKeys && countryKey !in current.collapsedCountryKeys
        }
        val nextExpanded = if (wasExpanded) {
            current.expandedCountryKeys - countryKey
        } else {
            current.expandedCountryKeys + countryKey
        }
        val nextCollapsed = if (wasExpanded) {
            current.collapsedCountryKeys + countryKey
        } else {
            current.collapsedCountryKeys - countryKey
        }
        _uiState.update {
            it.copy(
                expandedCountryKeys = nextExpanded,
                collapsedCountryKeys = nextCollapsed
            )
        }

        if (!wasExpanded && autoSyncRemoteCatalog) {
            val subPath = targetGroup?.remoteSubfolderPath
            if (subPath != null && !targetGroup.isSubfolderLoaded && countryKey !in current.loadingCountryKeys) {
                loadCountrySubfolder(countryKey, subPath, forceRefresh = false)
            }
        }
    }

    /** Retries loading a country subfolder (e.g., after expanding an uncached country while offline). */
    fun retryLoadCountrySubfolder(countryKey: String) {
        val current = _uiState.value
        val targetGroup = current.catalogCountryGroups.firstOrNull { it.countryKey == countryKey } ?: return
        val subPath = targetGroup.remoteSubfolderPath ?: return
        if (countryKey !in current.loadingCountryKeys) {
            loadCountrySubfolder(countryKey, subPath, forceRefresh = true)
        }
    }

    private fun loadCountrySubfolder(
        countryKey: String,
        relativeDir: String,
        forceRefresh: Boolean
    ) {
        val app = getApplication<Application>()
        _uiState.update { it.copy(loadingCountryKeys = it.loadingCountryKeys + countryKey) }
        viewModelScope.launch(ioDispatcher) {
            try {
                val snapshot = OfflineMapDirectoryBrowser.syncCountrySubfolder(
                    context = app,
                    relativeDir = relativeDir,
                    forceRefresh = forceRefresh
                )
                latestCatalogSnapshot = snapshot
                val locale = localeProvider()
                val recommendation = OfflineMapCatalog.recommendRegions(
                    latitude = latestAuthenticLocation?.latitude,
                    longitude = latestAuthenticLocation?.longitude,
                    locale = locale,
                    catalogRegions = snapshot.regions
                )
                _uiState.update { state ->
                    applyCatalogProjection(
                        state = state.copy(
                            recommendedRegions = recommendation.regions,
                            recommendationSource = recommendation.source,
                            prioritizedCountryIso = recommendation.prioritizedCountryIso,
                            loadingCountryKeys = state.loadingCountryKeys - countryKey
                        ),
                        snapshot = snapshot,
                        locale = locale
                    )
                }
            } catch (_: Throwable) {
                _uiState.update { it.copy(loadingCountryKeys = it.loadingCountryKeys - countryKey) }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        val locale = localeProvider()
        val snapshot = latestCatalogSnapshot
        _uiState.update { state ->
            val nextCollapsed = if (state.searchQuery != query) {
                emptySet()
            } else {
                state.collapsedCountryKeys
            }
            applyCatalogProjection(
                state = state.copy(
                    searchQuery = query,
                    collapsedCountryKeys = nextCollapsed
                ),
                snapshot = snapshot,
                locale = locale
            )
        }
        val nowMs = System.currentTimeMillis()
        val cooldownElapsed = (nowMs - lastSearchPrefetchAttemptMs) >= SEARCH_PREFETCH_RETRY_COOLDOWN_MS
        if (autoSyncRemoteCatalog &&
            query.trim().length >= 2 &&
            snapshot.loadedSubfolderPaths.size < snapshot.knownSubfolders.size &&
            cooldownElapsed &&
            searchPrefetchInFlight.compareAndSet(false, true)
        ) {
            lastSearchPrefetchAttemptMs = nowMs
            prefetchSubfoldersForSearch()
        }
    }

    private fun prefetchSubfoldersForSearch() {
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            beginCatalogRefresh()
            try {
                val snapshot = OfflineMapDirectoryBrowser.syncUncachedSubfolders(context = app)
                latestCatalogSnapshot = snapshot
                val locale = localeProvider()
                _uiState.update { state ->
                    applyCatalogProjection(
                        state = state,
                        snapshot = snapshot,
                        locale = locale
                    )
                }
            } catch (_: Throwable) {
                // Retryable after cooldown or manual refresh
            } finally {
                searchPrefetchInFlight.set(false)
                endCatalogRefresh()
            }
        }
    }

    fun selectContinent(continent: OfflineMapContinent?) {
        val locale = localeProvider()
        val snapshot = latestCatalogSnapshot
        _uiState.update { state ->
            applyCatalogProjection(
                state = state.copy(selectedContinent = continent),
                snapshot = snapshot,
                locale = locale
            )
        }
    }

    private fun applyCatalogProjection(
        state: OfflineMapsUiState,
        snapshot: OfflineMapCatalogSnapshot,
        locale: Locale
    ): OfflineMapsUiState {
        val filtered = OfflineMapCatalog.filterRegions(
            query = state.searchQuery,
            continent = state.selectedContinent,
            locale = locale,
            catalogRegions = snapshot.regions
        )
        val groups = OfflineMapCatalog.groupRegionsByCountry(
            catalogRegions = snapshot.regions,
            query = state.searchQuery,
            continent = state.selectedContinent,
            locale = locale,
            prioritizedCountryIso = state.prioritizedCountryIso,
            knownSubfolders = snapshot.knownSubfolders,
            loadedSubfolderPaths = snapshot.loadedSubfolderPaths
        )
        return state.copy(
            filteredCatalogRegions = filtered,
            catalogRegionsById = snapshot.regions.associateBy { it.id },
            catalogCountryGroups = groups,
            catalogSource = snapshot.source
        )
    }

    companion object {
        private const val SEARCH_PREFETCH_RETRY_COOLDOWN_MS = 10_000L
    }

    fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        OfflineMapPreferences.setWifiOnlyDownloads(getApplication(), wifiOnly)
    }

    fun setBaseSource(source: MapBaseSource) {
        OfflineMapPreferences.setBaseSource(getApplication(), source)
    }

    fun setRenderTheme(theme: OfflineMapRenderTheme) {
        val app = getApplication<Application>()
        OfflineMapPreferences.setRenderTheme(app, theme)
        viewModelScope.launch(ioDispatcher) {
            OfflineMapTileProviderManager.syncRenderTheme(app)
        }
    }

    /**
     * Persists the 3D hillshading toggle, invalidates mounted offline tile caches (`REQ-MAP-081.3`),
     * and auto-enqueues missing Skadi SRTM1 tiles when toggled ON with installed maps (`REQ-MAP-081.6`).
     */
    fun setHillshadingEnabled(enabled: Boolean) {
        val app = getApplication<Application>()
        OfflineMapPreferences.setHillshadingEnabled(app, enabled)
        viewModelScope.launch(ioDispatcher) {
            OfflineMapTileProviderManager.syncRenderTheme(app)
            if (enabled && !_uiState.value.demDownloadState.isActive) {
                val wifiOnly = _uiState.value.wifiOnlyDownloads
                val count = OfflineDemDownloadWorker.enqueueForInstalledMaps(
                    context = app,
                    wifiOnly = wifiOnly,
                    replaceExisting = false
                )
                if (count > 0) {
                    _uiState.update { it.copy(feedback = OfflineMapsFeedback.DemDownloadStarted(count)) }
                }
            }
        }
    }

    /** 1-tap online Skadi SRTM1 DEM tile download matching installed offline `.map` regions (`REQ-MAP-081.6`). */
    fun downloadMissingDemTiles() {
        val app = getApplication<Application>()
        val wifiOnly = _uiState.value.wifiOnlyDownloads
        viewModelScope.launch(ioDispatcher) {
            val plan = OfflineDemDownloadWorker.planForInstalledMaps(app)
            val feedback = if (plan.isEmpty) {
                OfflineMapsFeedback.DemDownloadAlreadyComplete
            } else {
                val enqueued = OfflineDemDownloadWorker.enqueueForTileIds(
                    context = app,
                    tileIds = plan.tileIds,
                    wifiOnly = wifiOnly,
                    replaceExisting = true
                )
                if (enqueued) {
                    OfflineMapsFeedback.DemDownloadStarted(plan.tileIds.size)
                } else {
                    OfflineMapsFeedback.DownloadUnavailable
                }
            }
            _uiState.update {
                it.copy(
                    missingDemTileCount = plan.tileIds.size,
                    estimatedDemDownloadBytes = plan.estimatedDownloadBytes,
                    feedback = feedback
                )
            }
        }
    }

    /** Cancels an active or queued Skadi SRTM1 DEM tile batch download (`REQ-MAP-081.6`). */
    fun cancelDemDownload() {
        OfflineDemDownloadWorker.cancelDownload(getApplication())
    }

    fun downloadRegion(region: OfflineMapRegion) {
        val app = getApplication<Application>()
        val wifiOnly = _uiState.value.wifiOnlyDownloads
        val enqueued = OfflineMapDownloadWorker.enqueueDownload(app, region, wifiOnly)
        _uiState.update { state ->
            val existing = state.downloadsByRegionId[region.id]
            val updatedDownloads = if (enqueued && existing != null &&
                existing.status != OfflineMapDownloadStatus.RUNNING &&
                existing.status != OfflineMapDownloadStatus.ENQUEUED
            ) {
                state.downloadsByRegionId - region.id
            } else {
                state.downloadsByRegionId
            }
            state.copy(
                downloadsByRegionId = updatedDownloads,
                feedback = if (enqueued) {
                    OfflineMapsFeedback.DownloadStarted(region.displayName)
                } else {
                    OfflineMapsFeedback.DownloadUnavailable
                }
            )
        }
    }

    fun cancelDownload(regionId: String) {
        OfflineMapDownloadWorker.cancelDownload(getApplication(), regionId)
    }

    fun requestDelete(map: InstalledOfflineMap) {
        _uiState.update { it.copy(pendingDeleteMap = map) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(pendingDeleteMap = null) }
    }

    fun confirmDelete() {
        val target = _uiState.value.pendingDeleteMap ?: return
        _uiState.update { it.copy(pendingDeleteMap = null) }
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            val deleted = OfflineMapRepository.deleteInstalledMap(app, target.fileName)
            _uiState.update { state ->
                state.copy(
                    feedback = if (deleted) {
                        OfflineMapsFeedback.DeleteSucceeded(target.displayName)
                    } else {
                        OfflineMapsFeedback.DeleteFailed
                    }
                )
            }
            refresh()
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedback = null) }
    }

    /** Toggles expanded visibility of the installed `.hgt` tile list when `> 5` tiles exist. */
    fun toggleDemTileListExpanded() {
        _uiState.update { it.copy(isDemTileListExpanded = !it.isDemTileListExpanded) }
    }

    /** Imports one or more `.hgt` or `.hgt.zip`/`.zip` DEM documents on [ioDispatcher]. */
    fun importDemUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        _uiState.update { it.copy(isImportingDem = true) }
        viewModelScope.launch(ioDispatcher) {
            try {
                val result = OfflineDemStorage.importFromUris(app, uris)
                val feedback = when {
                    result.insufficientSpace && result.importedCount == 0 ->
                        OfflineMapsFeedback.DemImportInsufficientSpace
                    result.importedCount > 0 ->
                        OfflineMapsFeedback.DemImportSucceeded(result.importedCount, result.skippedCount)
                    else -> OfflineMapsFeedback.DemImportInvalid
                }
                val updatedTiles = OfflineDemStorage.listInstalledTiles(app)
                val demPlan = computeDemPlan(app, updatedTiles)
                if (result.importedCount > 0) {
                    OfflineMapTileProviderManager.syncRenderTheme(app)
                }
                _uiState.update { state ->
                    state.copy(
                        isImportingDem = false,
                        installedDemTiles = updatedTiles,
                        totalDemBytes = OfflineDemStorage.totalInstalledBytes(updatedTiles),
                        missingDemTileCount = demPlan.tileIds.size,
                        estimatedDemDownloadBytes = demPlan.estimatedDownloadBytes,
                        availableStorageBytes = resolveAvailableStorageBytes(app),
                        feedback = feedback
                    )
                }
            } finally {
                _uiState.update { if (it.isImportingDem) it.copy(isImportingDem = false) else it }
            }
        }
    }

    fun requestDeleteDemTile(tile: InstalledDemTile) { _uiState.update { it.copy(pendingDeleteDemTile = tile) } }
    fun dismissDeleteDemTileDialog() { _uiState.update { it.copy(pendingDeleteDemTile = null) } }

    fun confirmDeleteDemTile() {
        val target = _uiState.value.pendingDeleteDemTile ?: return
        _uiState.update { it.copy(pendingDeleteDemTile = null) }
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            val deleted = OfflineDemStorage.deleteTile(app, target.fileName)
            if (deleted) {
                OfflineMapTileProviderManager.syncRenderTheme(app)
            }
            val updatedTiles = OfflineDemStorage.listInstalledTiles(app)
            val demPlan = computeDemPlan(app, updatedTiles)
            val fb = if (deleted) OfflineMapsFeedback.DemDeleteSucceeded(target.fileName)
            else OfflineMapsFeedback.DemDeleteFailed
            _uiState.update { state ->
                state.copy(
                    installedDemTiles = updatedTiles,
                    totalDemBytes = OfflineDemStorage.totalInstalledBytes(updatedTiles),
                    missingDemTileCount = demPlan.tileIds.size,
                    estimatedDemDownloadBytes = demPlan.estimatedDownloadBytes,
                    availableStorageBytes = resolveAvailableStorageBytes(app),
                    feedback = fb
                )
            }
        }
    }

    fun requestDeleteAllDemTiles() {
        if (_uiState.value.installedDemTiles.isNotEmpty()) _uiState.update { it.copy(pendingDeleteAllDem = true) }
    }

    fun dismissDeleteAllDemDialog() { _uiState.update { it.copy(pendingDeleteAllDem = false) } }

    fun confirmDeleteAllDemTiles() {
        _uiState.update { it.copy(pendingDeleteAllDem = false) }
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            val count = OfflineDemStorage.deleteAllTiles(app)
            OfflineMapPreferences.clearUnavailableDemTiles(app)
            if (count > 0) {
                OfflineMapTileProviderManager.syncRenderTheme(app)
            }
            val updatedTiles = OfflineDemStorage.listInstalledTiles(app)
            val demPlan = computeDemPlan(app, updatedTiles)
            val fb = if (count > 0) OfflineMapsFeedback.DemDeleteAllSucceeded(count)
            else OfflineMapsFeedback.DemDeleteFailed
            _uiState.update { state ->
                state.copy(
                    installedDemTiles = updatedTiles,
                    totalDemBytes = OfflineDemStorage.totalInstalledBytes(updatedTiles),
                    missingDemTileCount = demPlan.tileIds.size,
                    estimatedDemDownloadBytes = demPlan.estimatedDownloadBytes,
                    availableStorageBytes = resolveAvailableStorageBytes(app),
                    isDemTileListExpanded = false,
                    feedback = fb
                )
            }
        }
    }

    private fun computeDemPlan(
        app: Application,
        installedDemTiles: List<InstalledDemTile>
    ) = OfflineDemDownloadWorker.planForMapsAndDem(
        installedMaps = _uiState.value.installedMaps,
        installedDemFileNames = installedDemTiles.map { it.fileName }.toSet(),
        unavailableTileIds = OfflineMapPreferences.getUnavailableDemTiles(app)
    )

    private fun resolveAvailableStorageBytes(app: Application): Long = OfflineMapStorage.getAvailableBytes(
        OfflineMapStorage.getMapsDirectory(app, createIfMissing = false) ?: app.filesDir
    )
}

/**
 * Resolves whether a collapsible country group is currently expanded (`REQ-MAP-072.4`, `ATT-9806`).
 *
 * Explicit user collapse overrides ([collapsedCountryKeys]) ALWAYS take precedence over implicit
 * auto-expansion (`searchQuery.isNotBlank()` or active/queued downloads), guaranteeing that the
 * prioritized user region (`Deutschland`) and any other country group can be collapsed reliably
 * on a single header tap and re-expanded cleanly on the next tap.
 */
internal fun isCountryGroupExpanded(
    group: OfflineMapCountryGroup,
    expandedCountryKeys: Set<String>,
    collapsedCountryKeys: Set<String>,
    searchQuery: String,
    downloadsByRegionId: Map<String, OfflineMapDownloadState>
): Boolean {
    if (group.countryKey in collapsedCountryKeys) return false
    if (group.countryKey in expandedCountryKeys) return true
    if (searchQuery.isNotBlank()) return true
    return group.regions.any { region ->
        val st = downloadsByRegionId[region.id]?.status
        st == OfflineMapDownloadStatus.RUNNING ||
            st == OfflineMapDownloadStatus.ENQUEUED
    }
}
