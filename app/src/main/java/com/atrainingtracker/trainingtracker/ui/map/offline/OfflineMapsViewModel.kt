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
import androidx.work.WorkManager
import com.atrainingtracker.trainingtracker.ui.map.MapInitialLocationResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Localized feedback events surfaced as Snackbars in [OfflineMapsScreen] (`REQ-MAP-072.3`).
 */
sealed interface OfflineMapsFeedback {
    data class ImportSucceeded(val mapName: String) : OfflineMapsFeedback
    data object ImportInvalidHeader : OfflineMapsFeedback
    data object ImportInsufficientSpace : OfflineMapsFeedback
    data object ImportFailed : OfflineMapsFeedback
    data class DeleteSucceeded(val mapName: String) : OfflineMapsFeedback
    data object DeleteFailed : OfflineMapsFeedback
    data class DownloadStarted(val regionName: String) : OfflineMapsFeedback
    data object DownloadUnavailable : OfflineMapsFeedback
    data class ThemeImportSucceeded(val themeName: String) : OfflineMapsFeedback
    data object ThemeImportInvalid : OfflineMapsFeedback
    data object ThemeImportTooLarge : OfflineMapsFeedback
    data object ThemeImportFailed : OfflineMapsFeedback
    data object ThemeRemoved : OfflineMapsFeedback
}

/**
 * Immutable UI state for the Offline Maps Manager screen (`REQ-MAP-072.4`, `REQ-MAP-073.2`).
 */
data class OfflineMapsUiState(
    val installedMaps: List<InstalledOfflineMap> = emptyList(),
    val totalInstalledBytes: Long = 0L,
    val availableStorageBytes: Long = -1L,
    val recommendedRegions: List<OfflineMapRegion> = emptyList(),
    val filteredCatalogRegions: List<OfflineMapRegion> = OfflineMapCatalog.ALL_REGIONS,
    val selectedContinent: OfflineMapContinent? = null,
    val searchQuery: String = "",
    val downloadsByRegionId: Map<String, OfflineMapDownloadState> = emptyMap(),
    val wifiOnlyDownloads: Boolean = OfflineMapPreferences.DEFAULT_DOWNLOAD_WIFI_ONLY,
    val baseSource: MapBaseSource = MapBaseSource.DEFAULT,
    val renderTheme: OfflineMapRenderTheme = OfflineMapRenderTheme.DEFAULT,
    val customThemeFileName: String? = null,
    val pendingDeleteMap: InstalledOfflineMap? = null,
    val isImporting: Boolean = false,
    val isImportingTheme: Boolean = false,
    val feedback: OfflineMapsFeedback? = null
)

/**
 * ViewModel powering [OfflineMapsScreen] (`REQ-MAP-072.1`–`REQ-MAP-072.4`).
 *
 * Uses `@JvmOverloads` constructor preserving standard `AndroidViewModel(application)` reflection
 * compatibility (`Coding Standards §3.5`).
 */
class OfflineMapsViewModel @JvmOverloads constructor(
    application: Application,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val observeWorkManager: Boolean = true
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        OfflineMapsUiState(
            wifiOnlyDownloads = OfflineMapPreferences.isWifiOnlyDownloads(application),
            baseSource = OfflineMapPreferences.getBaseSource(application),
            renderTheme = OfflineMapPreferences.getRenderTheme(application),
            customThemeFileName = OfflineMapPreferences.getCustomThemeFileName(application)
        )
    )
    val uiState: StateFlow<OfflineMapsUiState> = _uiState.asStateFlow()

    private val seenSucceededWorkIds = HashSet<String>()

    init {
        observePreferences()
        if (observeWorkManager) {
            observeActiveDownloads()
        }
        refresh()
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
            OfflineMapPreferences.observeCustomThemeFileName(app).collect { customFile ->
                _uiState.update { it.copy(customThemeFileName = customFile) }
            }
        }
    }

    private fun observeActiveDownloads() {
        val app = getApplication<Application>()
        val workInfosFlow = try {
            WorkManager.getInstance(app)
                .getWorkInfosByTagFlow(OfflineMapDownloadWorker.TAG_OFFLINE_MAP_DOWNLOAD)
        } catch (_: Throwable) {
            null
        } ?: return
        val queueFlow = OfflineMapDownloadQueue.observeQueue(app)

        viewModelScope.launch {
            combine(workInfosFlow, queueFlow) { workInfos, queueSnapshot ->
                workInfos to queueSnapshot
            }.collect { (workInfos, queueSnapshot) ->
                val reconciled = OfflineMapDownloadWorker.reconcileQueueWithWorkInfos(app, workInfos)
                val effectiveSnapshot = if (reconciled) {
                    OfflineMapDownloadQueue.getSnapshot(app)
                } else {
                    queueSnapshot
                }
                val mapped = OfflineMapDownloadWorker.parseWorkInfos(workInfos, effectiveSnapshot)
                val newlyCompleted = applyDownloadSnapshot(mapped)
                if (newlyCompleted) {
                    refresh()
                }
            }
        }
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

    /** Reloads installed maps, storage headroom, and location-based catalog recommendations. */
    fun refresh() {
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            val installed = OfflineMapRepository.listInstalledMaps(app)
            val totalBytes = OfflineMapRepository.totalInstalledBytes(installed)
            val mapsDir = OfflineMapStorage.getMapsDirectory(app, createIfMissing = false)
            val availableBytes = OfflineMapStorage.getAvailableBytes(mapsDir ?: app.filesDir)
            val recommended = try {
                val loc = MapInitialLocationResolver.resolveInitialLocation(app)
                OfflineMapCatalog.recommendRegionsForLocation(loc.latitude, loc.longitude)
            } catch (_: Throwable) {
                emptyList()
            }

            _uiState.update { state ->
                state.copy(
                    installedMaps = installed,
                    totalInstalledBytes = totalBytes,
                    availableStorageBytes = availableBytes,
                    recommendedRegions = recommended
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                filteredCatalogRegions = OfflineMapCatalog.filterRegions(
                    query = query,
                    continent = state.selectedContinent
                )
            )
        }
    }

    fun selectContinent(continent: OfflineMapContinent?) {
        _uiState.update { state ->
            state.copy(
                selectedContinent = continent,
                filteredCatalogRegions = OfflineMapCatalog.filterRegions(
                    query = state.searchQuery,
                    continent = continent
                )
            )
        }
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

    fun importCustomThemeDocument(uri: Uri) {
        val app = getApplication<Application>()
        _uiState.update { it.copy(isImportingTheme = true) }
        viewModelScope.launch(ioDispatcher) {
            val result = OfflineMapThemeManager.importCustomThemeFromUri(app, uri)
            val feedback = when (result) {
                is OfflineThemeImportResult.Success ->
                    OfflineMapsFeedback.ThemeImportSucceeded(result.displayName)
                OfflineThemeImportResult.InvalidXml ->
                    OfflineMapsFeedback.ThemeImportInvalid
                OfflineThemeImportResult.FileTooLarge ->
                    OfflineMapsFeedback.ThemeImportTooLarge
                is OfflineThemeImportResult.ReadError ->
                    OfflineMapsFeedback.ThemeImportFailed
            }
            _uiState.update { it.copy(isImportingTheme = false, feedback = feedback) }
        }
    }

    fun clearCustomTheme() {
        val app = getApplication<Application>()
        viewModelScope.launch(ioDispatcher) {
            OfflineMapThemeManager.clearCustomTheme(app)
            _uiState.update { it.copy(feedback = OfflineMapsFeedback.ThemeRemoved) }
        }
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

    fun importLocalDocument(uri: Uri) {
        val app = getApplication<Application>()
        _uiState.update { it.copy(isImporting = true) }
        viewModelScope.launch(ioDispatcher) {
            val result = OfflineMapRepository.importFromDocumentUri(app, uri)
            val feedback = when (result) {
                is OfflineMapImportResult.Success ->
                    OfflineMapsFeedback.ImportSucceeded(result.map.displayName)
                OfflineMapImportResult.InvalidHeader ->
                    OfflineMapsFeedback.ImportInvalidHeader
                OfflineMapImportResult.InsufficientSpace ->
                    OfflineMapsFeedback.ImportInsufficientSpace
                is OfflineMapImportResult.ReadError ->
                    OfflineMapsFeedback.ImportFailed
            }
            _uiState.update { it.copy(isImporting = false, feedback = feedback) }
            if (result is OfflineMapImportResult.Success) {
                refresh()
            }
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedback = null) }
    }
}
