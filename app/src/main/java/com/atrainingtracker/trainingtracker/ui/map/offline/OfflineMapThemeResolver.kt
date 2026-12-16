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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Authoritative resolution tier that produced an effective [OfflineMapRenderTheme]
 * (`REQ-MAP-082.2`).
 */
enum class OfflineRenderThemeResolutionTier {
    SESSION_OVERRIDE,
    SPORT_TYPE,
    BSPORT_TYPE,
    GLOBAL
}

/**
 * Detailed 3-tier resolution result exposing both the winning [effectiveTheme] and the upstream
 * override/fallback values for diagnostics and future settings tables (`REQ-MAP-082.2`, `ATT-10054`).
 */
data class ResolvedSportRenderTheme(
    val effectiveTheme: OfflineMapRenderTheme,
    val tier: OfflineRenderThemeResolutionTier,
    val sportTypeOverride: OfflineMapRenderTheme?,
    val bSportTypeFallback: OfflineMapRenderTheme?,
    val globalFallback: OfflineMapRenderTheme
)

/**
 * Cached Tier-1 metadata loaded off the main thread from [SportTypesRepository] (`REQ-MAP-082.2`).
 */
internal data class CachedSportThemeEntry(
    val osmRenderTheme: OfflineMapRenderTheme?,
    val bSportType: BSportType,
    val epoch: Long
)

/**
 * 3-tier Offline OSM render theme resolver (`SportType -> BSportType -> Global`) with cached
 * off-main-thread `SportTypesRepository` lookup (`REQ-MAP-082.2`).
 *
 * Strictly accesses `SportType.db` through [SportTypesRepository] (never referencing
 * `*DatabaseManager` directly inside `ui/` per `ArchitectureConformanceContractTest`).
 */
object OfflineMapThemeResolver {
    private val sportCache = ConcurrentHashMap<Long, CachedSportThemeEntry>()
    private val cacheEpoch = AtomicLong(0L)

    /**
     * Pure-JVM 3-tier theme resolution (`SportType -> BSportType -> Global`) (`REQ-MAP-082.2`).
     *
     * [BSportType.CONFLICT] has no Tier-2 override and falls through cleanly to [globalFallback].
     */
    @JvmStatic
    fun resolveRenderTheme(
        sportTypeOverride: OfflineMapRenderTheme?,
        bSportType: BSportType?,
        bSportOverrides: Map<BSportType, OfflineMapRenderTheme?>,
        globalFallback: OfflineMapRenderTheme
    ): OfflineMapRenderTheme = resolveRenderThemeWithSource(
        sportTypeOverride = sportTypeOverride,
        bSportType = bSportType,
        bSportOverrides = bSportOverrides,
        globalFallback = globalFallback
    ).effectiveTheme

    /**
     * Pure-JVM 3-tier resolution returning both [ResolvedSportRenderTheme.effectiveTheme] and the
     * winning [OfflineRenderThemeResolutionTier] (`REQ-MAP-082.2`).
     */
    @JvmStatic
    fun resolveRenderThemeWithSource(
        sportTypeOverride: OfflineMapRenderTheme?,
        bSportType: BSportType?,
        bSportOverrides: Map<BSportType, OfflineMapRenderTheme?>,
        globalFallback: OfflineMapRenderTheme
    ): ResolvedSportRenderTheme {
        val tier2 = if (bSportType != null && bSportType != BSportType.CONFLICT) {
            bSportOverrides[bSportType]
        } else {
            null
        }
        return when {
            sportTypeOverride != null -> ResolvedSportRenderTheme(
                effectiveTheme = sportTypeOverride,
                tier = OfflineRenderThemeResolutionTier.SPORT_TYPE,
                sportTypeOverride = sportTypeOverride,
                bSportTypeFallback = tier2,
                globalFallback = globalFallback
            )
            tier2 != null -> ResolvedSportRenderTheme(
                effectiveTheme = tier2,
                tier = OfflineRenderThemeResolutionTier.BSPORT_TYPE,
                sportTypeOverride = null,
                bSportTypeFallback = tier2,
                globalFallback = globalFallback
            )
            else -> ResolvedSportRenderTheme(
                effectiveTheme = globalFallback,
                tier = OfflineRenderThemeResolutionTier.GLOBAL,
                sportTypeOverride = null,
                bSportTypeFallback = null,
                globalFallback = globalFallback
            )
        }
    }

    /**
     * Resolves the effective [OfflineMapRenderTheme] for ([sportTypeId], [bSportType]) against
     * persisted [SportTypesRepository] (Tier 1) and [OfflineMapPreferences] (Tier 2 & Tier 3)
     * (`REQ-MAP-082.2`).
     *
     * Must be invoked off the main thread when [sportTypeId] is positive.
     */
    @JvmStatic
    fun resolveRenderTheme(
        context: Context?,
        sportTypeId: Long? = null,
        bSportType: BSportType? = null
    ): OfflineMapRenderTheme = resolveRenderThemeWithSource(
        context = context,
        sportTypeId = sportTypeId,
        bSportType = bSportType
    ).effectiveTheme

    /**
     * Resolves [ResolvedSportRenderTheme] for ([sportTypeId], [bSportType]) against persisted
     * [SportTypesRepository] (Tier 1) and [OfflineMapPreferences] (Tier 2 & Tier 3) (`REQ-MAP-082.2`).
     */
    @JvmStatic
    fun resolveRenderThemeWithSource(
        context: Context?,
        sportTypeId: Long? = null,
        bSportType: BSportType? = null
    ): ResolvedSportRenderTheme {
        val sportEntry = if (context != null && sportTypeId != null && sportTypeId > 0L) {
            loadAndCacheSportEntry(context, sportTypeId)
        } else {
            null
        }
        val effectiveBSport = when {
            bSportType != null && bSportType != BSportType.UNKNOWN -> bSportType
            sportEntry != null -> sportEntry.bSportType
            else -> bSportType
        }
        val tier2Map = OfflineMapPreferences.observeBSportRenderThemes(context).value
        val globalFallback = OfflineMapPreferences.getRenderTheme(context)
        return resolveRenderThemeWithSource(
            sportTypeOverride = sportEntry?.osmRenderTheme,
            bSportType = effectiveBSport,
            bSportOverrides = tier2Map,
            globalFallback = globalFallback
        )
    }

    internal fun invalidateSportCache(): Long {
        val next = cacheEpoch.incrementAndGet()
        sportCache.clear()
        return next
    }

    internal fun getCachedSportEntry(sportTypeId: Long): CachedSportThemeEntry? {
        val currentEpoch = cacheEpoch.get()
        return sportCache[sportTypeId]?.takeIf { it.epoch == currentEpoch }
    }

    internal fun loadAndCacheSportEntry(
        context: Context,
        sportTypeId: Long,
        repositoryProvider: (Context) -> SportTypesRepository = { SportTypesRepository.getInstance(it) }
    ): CachedSportThemeEntry {
        val currentEpoch = cacheEpoch.get()
        sportCache[sportTypeId]?.takeIf { it.epoch == currentEpoch }?.let { return it }
        var lookupSucceeded = false
        var rawTheme: String? = null
        var dbBSport: BSportType = BSportType.UNKNOWN
        try {
            val repo = repositoryProvider(context)
            rawTheme = repo.getOsmRenderTheme(sportTypeId)
            dbBSport = repo.getBSportType(sportTypeId)
            lookupSucceeded = true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Do not cache transient repository failures; return fallback for this call only
        }
        val entry = CachedSportThemeEntry(
            osmRenderTheme = OfflineMapRenderTheme.safeValueOfOrNull(rawTheme),
            bSportType = dbBSport,
            epoch = currentEpoch
        )
        if (lookupSucceeded && cacheEpoch.get() == currentEpoch) {
            sportCache[sportTypeId] = entry
        }
        return entry
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        cacheEpoch.set(0L)
        sportCache.clear()
    }
}

/**
 * Reactively resolves the effective [OfflineMapRenderTheme] for a Compose map surface across all
 * tiers (`Session Override -> SportType -> BSportType -> Global`) without main-thread SQLite I/O
 * (`REQ-MAP-082.2`, `Rule 82`).
 *
 * Returns `null` while an initial cold `Dispatchers.IO` lookup for a positive [sportTypeId] is in
 * flight so callers (`OfflineBaseMapHelper`) keep `isThemeReady = false` and never render Frame-0
 * tiles with a stale provisional fallback theme (`Rule 82`).
 */
@Composable
fun rememberResolvedOfflineRenderTheme(
    sportTypeId: Long? = null,
    bSportType: BSportType? = null,
    useMutedStyle: Boolean = false,
    sessionOverride: OfflineMapRenderTheme? = null
): OfflineMapRenderTheme? {
    val context = LocalContext.current
    val bSportThemes by remember(context) {
        OfflineMapPreferences.observeBSportRenderThemes(context)
    }.collectAsStateWithLifecycle()
    val globalTheme by remember(context) {
        OfflineMapPreferences.observeRenderTheme(context)
    }.collectAsStateWithLifecycle()

    var sportMutationTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        SportTypesRepository.sportTypesChanged.collect {
            OfflineMapThemeResolver.invalidateSportCache()
            sportMutationTick++
        }
    }

    val validSportId = if (!useMutedStyle && sessionOverride == null) {
        sportTypeId?.takeIf { it > 0L }
    } else {
        null
    }
    val sportEntry = rememberCachedSportThemeEntry(
        context = context,
        validSportId = validSportId,
        sportMutationTick = sportMutationTick
    )

    return when {
        useMutedStyle -> OfflineMapRenderTheme.MINIMAL_COURSE
        sessionOverride != null -> sessionOverride
        validSportId != null && sportEntry == null -> null
        else -> {
            val effectiveBSport = if (bSportType != null && bSportType != BSportType.UNKNOWN) {
                bSportType
            } else {
                sportEntry?.bSportType ?: bSportType
            }
            remember(sportEntry, effectiveBSport, bSportThemes, globalTheme) {
                OfflineMapThemeResolver.resolveRenderTheme(
                    sportTypeOverride = sportEntry?.osmRenderTheme,
                    bSportType = effectiveBSport,
                    bSportOverrides = bSportThemes,
                    globalFallback = globalTheme
                )
            }
        }
    }
}

@Composable
private fun rememberCachedSportThemeEntry(
    context: Context,
    validSportId: Long?,
    sportMutationTick: Long
): CachedSportThemeEntry? {
    val initialCached = remember(validSportId, sportMutationTick) {
        validSportId?.let { OfflineMapThemeResolver.getCachedSportEntry(it) }
    }
    val sportEntry by produceState<CachedSportThemeEntry?>(
        initialValue = initialCached,
        key1 = context,
        key2 = validSportId,
        key3 = sportMutationTick
    ) {
        value = if (validSportId == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                OfflineMapThemeResolver.loadAndCacheSportEntry(context, validSportId)
            }
        }
    }
    return sportEntry
}
