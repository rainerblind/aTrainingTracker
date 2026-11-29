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

package com.atrainingtracker.trainingtracker.ui.map

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapStorage
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.MapsInitializer
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Reactive readiness lifecycle for Google Maps SDK startup & Compose gating (`REQ-STB-031`). */
enum class MapsReadinessState { WARMING_UP, READY, UNAVAILABLE }

/**
 * Thread-safe, process-cached readiness probe, off-main-thread storage pre-warmer, and deferred
 * `@MainThread` initializer guard for Google Maps SDK (`REQ-STB-029`, `REQ-STB-031`).
 */
object GoogleMapsAvailabilityGuard {
    internal const val GMS_PACKAGE_NAME = "com.google.android.gms"
    internal const val WARMING_UP_PLACEHOLDER_TAG = "google_maps_warming_up_placeholder"
    private const val TAG = "GoogleMapsAvailabilityGuard"
    private val probeLock = Any()

    @Volatile private var cachedReady: Boolean? = null
    @Volatile private var mapsInitialized: Boolean = false
    @Volatile private var prewarmInFlight: Boolean = false
    private var stateGeneration: Long = 0L

    private val _readinessState = MutableStateFlow(MapsReadinessState.WARMING_UP)
    @JvmStatic val readinessState: StateFlow<MapsReadinessState> = _readinessState.asStateFlow()

    private val defaultPrewarmExecutor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "att-maps-prewarm").apply { isDaemon = true } }
    }

    internal var playServicesStatusProvider: (Context) -> Int = ::defaultPlayServicesStatus
    internal var gmsResourcesProber: (Context) -> Unit = ::defaultGmsResourcesProbe
    internal var mapsInitializerInvoker: (Context, (MapsInitializer.Renderer) -> Unit) -> Int =
        ::defaultMapsInitializer
    internal var nonFatalReporter: (String, Throwable) -> Unit = ::defaultNonFatalReporter
    internal var mainThreadChecker: () -> Boolean = ::defaultMainThreadChecker
    internal var sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }
    internal var fingerprintProvider: () -> String = { Build.FINGERPRINT ?: "" }
    internal var storagePrewarmer: (Context) -> Unit = ::defaultStoragePrewarm
    internal var backgroundExecutor: (Runnable) -> Unit = ::defaultBackgroundExecutor
    internal var mainThreadPoster: (Runnable) -> Unit = ::defaultMainThreadPoster

    /** Returns `true` when Play Services and GmsCore Maps resources pass the probe. */
    @JvmStatic
    fun isGoogleMapsReady(context: Context): Boolean {
        cachedReady?.let { return it }
        return synchronized(probeLock) {
            cachedReady ?: probeGoogleMapsUnlocked(context)?.also { result ->
                cachedReady = result
                if (!result) _readinessState.value = MapsReadinessState.UNAVAILABLE
            } ?: false
        }
    }

    /**
     * Pre-warms app external/cache directories and probes GMS off-main-thread before posting
     * `@MainThread` [safeInitialize] (`REQ-STB-031.1`, `ATT-9903`). Safe to call repeatedly.
     */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun prewarmAndInitializeAsync(context: Context) {
        if (canSkipPrewarmFastPath()) return
        val appContext = context.applicationContext ?: context
        val capturedGen = tryStartPrewarmLocked() ?: return
        try {
            backgroundExecutor(Runnable { runPrewarmPipeline(appContext, capturedGen) })
        } catch (t: Throwable) {
            failPrewarmIfCurrent(capturedGen, "Failed to schedule Maps pre-warm", t)
        }
    }

    private fun canSkipPrewarmFastPath(): Boolean {
        val alreadyReady = mapsInitialized && cachedReady == true
        return cachedReady == false || prewarmInFlight || alreadyReady
    }

    private fun tryStartPrewarmLocked(): Long? = synchronized(probeLock) {
        when {
            cachedReady == false -> { _readinessState.value = MapsReadinessState.UNAVAILABLE; null }
            mapsInitialized && cachedReady == true -> { _readinessState.value = MapsReadinessState.READY; null }
            prewarmInFlight -> null
            else -> {
                prewarmInFlight = true
                if (_readinessState.value != MapsReadinessState.UNAVAILABLE) {
                    _readinessState.value = MapsReadinessState.WARMING_UP
                }
                stateGeneration
            }
        }
    }

    /** Crash-safe `@MainThread` replacement for raw `MapsInitializer.initialize(...)` calls. */
    @MainThread
    @JvmStatic
    fun safeInitialize(context: Context): Boolean =
        if (sdkIntProvider() != 0 && !mainThreadChecker()) {
            runCatching { Log.w(TAG, "safeInitialize off main thread; skipping without poisoning cache") }
            cachedReady ?: false
        } else {
            synchronized(probeLock) {
                safeInitializeLocked(context).also { ok ->
                    _readinessState.value = if (ok) MapsReadinessState.READY else MapsReadinessState.UNAVAILABLE
                }
            }
        }

    /** Records a runtime Google Maps failure (e.g. `CleanupMapView.onStart`) and marks unavailable. */
    @JvmStatic
    fun recordFailureAndMarkUnavailable(stage: String, throwable: Throwable) {
        synchronized(probeLock) { resetStateLocked(ready = false, state = MapsReadinessState.UNAVAILABLE) }
        nonFatalReporter(stage, throwable)
    }

    /** Clears cached readiness/initialization state so a subsequent call re-probes Play Services. */
    @JvmStatic
    fun invalidateCache() = synchronized(probeLock) {
        resetStateLocked(ready = null, state = MapsReadinessState.WARMING_UP)
    }

    /** Resets process cache and injectable delegates for zero cross-test contamination. */
    @VisibleForTesting
    @JvmStatic
    fun resetForTesting() = synchronized(probeLock) {
        resetStateLocked(ready = null, state = MapsReadinessState.WARMING_UP)
        playServicesStatusProvider = ::defaultPlayServicesStatus
        gmsResourcesProber = ::defaultGmsResourcesProbe
        mapsInitializerInvoker = ::defaultMapsInitializer
        nonFatalReporter = ::defaultNonFatalReporter
        mainThreadChecker = ::defaultMainThreadChecker
        sdkIntProvider = { Build.VERSION.SDK_INT }
        fingerprintProvider = { Build.FINGERPRINT ?: "" }
        storagePrewarmer = ::defaultStoragePrewarm
        backgroundExecutor = ::defaultBackgroundExecutor
        mainThreadPoster = ::defaultMainThreadPoster
    }

    /** Seeds a deterministic readiness value for Compose UI fallback tests. */
    @VisibleForTesting
    internal fun setReadyForTesting(ready: Boolean?) = synchronized(probeLock) {
        val state = when (ready) {
            true -> MapsReadinessState.READY
            false -> MapsReadinessState.UNAVAILABLE
            null -> MapsReadinessState.WARMING_UP
        }
        resetStateLocked(ready = ready, state = state)
    }

    private fun resetStateLocked(ready: Boolean?, state: MapsReadinessState) {
        stateGeneration++; prewarmInFlight = false; cachedReady = ready; mapsInitialized = ready == true
        _readinessState.value = state
    }

    @Suppress("TooGenericExceptionCaught")
    private fun runPrewarmPipeline(appContext: Context, capturedGen: Long) {
        runCatching { storagePrewarmer(appContext) }
            .onFailure { t -> runCatching { Log.w(TAG, "Storage pre-warm failed; continuing Maps init", t) } }
        val probeResult = cachedReady ?: probeGoogleMapsUnlocked(appContext)
        val shouldPostMain = synchronized(probeLock) {
            if (stateGeneration != capturedGen) return
            when (probeResult) {
                false -> {
                    cachedReady = false; prewarmInFlight = false
                    _readinessState.value = MapsReadinessState.UNAVAILABLE; false
                }
                null -> { prewarmInFlight = false; _readinessState.value = MapsReadinessState.UNAVAILABLE; false }
                true -> true
            }
        }
        if (!shouldPostMain) return
        try {
            mainThreadPoster(Runnable { finalizeDeferredInitOnMain(appContext, capturedGen) })
        } catch (t: Throwable) {
            failPrewarmIfCurrent(capturedGen, "Failed to post deferred Maps init to main thread", t)
        }
    }

    private fun finalizeDeferredInitOnMain(appContext: Context, capturedGen: Long) = synchronized(probeLock) {
        if (stateGeneration != capturedGen) return@synchronized
        try {
            val ok = runMapsInitializerLocked(appContext, probeAlreadyPassed = true)
            _readinessState.value = if (ok) MapsReadinessState.READY else MapsReadinessState.UNAVAILABLE
        } finally {
            if (stateGeneration == capturedGen) prewarmInFlight = false
        }
    }

    private fun failPrewarmIfCurrent(capturedGen: Long, message: String, throwable: Throwable) {
        runCatching { Log.w(TAG, message, throwable) }
        synchronized(probeLock) {
            if (stateGeneration == capturedGen) {
                prewarmInFlight = false; _readinessState.value = MapsReadinessState.UNAVAILABLE
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun probeGoogleMapsUnlocked(context: Context): Boolean? {
        val appContext = context.applicationContext ?: context
        val playStatus = try {
            playServicesStatusProvider(appContext)
        } catch (t: Throwable) {
            nonFatalReporter("GoogleApiAvailability check failed", t)
            return false
        }
        return if (playStatus != ConnectionResult.SUCCESS) null else probeGmsResources(appContext)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun probeGmsResources(appContext: Context): Boolean = try {
        gmsResourcesProber(appContext); true
    } catch (t: Throwable) {
        nonFatalReporter("GMS resources probe failed (possible gmscompat/broken GmsCore)", t); false
    }

    private fun safeInitializeLocked(context: Context): Boolean = when {
        cachedReady == false -> false
        mapsInitialized -> cachedReady == true
        else -> runMapsInitializerLocked(context, probeAlreadyPassed = false)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun runMapsInitializerLocked(context: Context, probeAlreadyPassed: Boolean): Boolean {
        if (!probeAlreadyPassed) {
            val probeOk = cachedReady ?: probeGoogleMapsUnlocked(context)?.also { if (!it) cachedReady = false }
            if (probeOk != true) return false
        }
        val appContext = context.applicationContext ?: context
        return try {
            val status = mapsInitializerInvoker(appContext) { runCatching { Log.d(TAG, "Maps renderer: $it") } }
            val succeeded = status == ConnectionResult.SUCCESS
            if (!succeeded) runCatching { Log.w(TAG, "MapsInitializer.initialize returned status=$status") }
            mapsInitialized = succeeded
            cachedReady = if (succeeded) true else null
            succeeded
        } catch (t: Throwable) {
            mapsInitialized = false; cachedReady = false
            nonFatalReporter("MapsInitializer.initialize failed", t); false
        }
    }

    private fun defaultPlayServicesStatus(context: Context): Int =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
    private fun defaultGmsResourcesProbe(c: Context) { c.packageManager.getResourcesForApplication(GMS_PACKAGE_NAME) }
    private fun defaultMapsInitializer(context: Context, onReady: (MapsInitializer.Renderer) -> Unit): Int =
        MapsInitializer.initialize(context, MapsInitializer.Renderer.LATEST) { onReady(it) }
    private fun defaultMainThreadChecker(): Boolean = Looper.myLooper() == Looper.getMainLooper()
    private fun defaultStoragePrewarm(appContext: Context) {
        runCatching { appContext.getExternalFilesDirs(null) }
        runCatching { appContext.getExternalFilesDir(OfflineMapStorage.MAPS_DIR_NAME) }
        runCatching { appContext.getExternalCacheDirs() }
        runCatching { appContext.cacheDir }; runCatching { appContext.filesDir }
    }
    private fun defaultBackgroundExecutor(runnable: Runnable) =
        if (sdkIntProvider() == 0 || fingerprintProvider().equals("robolectric", ignoreCase = true)) {
            runnable.run()
        } else {
            defaultPrewarmExecutor.execute(runnable)
        }
    private fun defaultMainThreadPoster(runnable: Runnable) {
        if (sdkIntProvider() == 0) runnable.run() else Handler(Looper.getMainLooper()).post(runnable)
    }
    private fun defaultNonFatalReporter(stage: String, throwable: Throwable) {
        runCatching { Log.w(TAG, "$stage: ${throwable.javaClass.simpleName}: ${throwable.message}", throwable) }
        runCatching { FirebaseCrashlytics.getInstance().apply { log("$TAG: $stage"); recordException(throwable) } }
    }
}

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private const val PLACEHOLDER_ICON_SIZE_DP = 28
private const val PLACEHOLDER_PADDING_DP = 16
private const val PLACEHOLDER_SPACING_DP = 8
private const val PREVIEW_PLACEHOLDER_HEIGHT_DP = 200
private const val WARMING_UP_ICON_ALPHA = 0.35f

/**
 * Observes reactive [GoogleMapsAvailabilityGuard.readinessState] and triggers idempotent
 * [GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync] (`REQ-STB-031.3`).
 */
@Composable
fun rememberGoogleMapsReadinessState(): MapsReadinessState {
    if (LocalInspectionMode.current) return MapsReadinessState.UNAVAILABLE
    val context = LocalContext.current
    val state by GoogleMapsAvailabilityGuard.readinessState.collectAsState()
    LaunchedEffect(context) { GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(context) }
    return state
}

/** Static, non-animating theme-aware placeholder shown while Google Maps warms up (`REQ-STB-031.3`). */
@Composable
fun GoogleMapsWarmingUpPlaceholder(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    GoogleMapsPlaceholderBox(
        modifier = modifier.testTag(GoogleMapsAvailabilityGuard.WARMING_UP_PLACEHOLDER_TAG),
        onClick = onClick
    ) {
        Icon(
            imageVector = Icons.Default.Map,
            contentDescription = null,
            modifier = Modifier.size(PLACEHOLDER_ICON_SIZE_DP.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = WARMING_UP_ICON_ALPHA)
        )
    }
}

/** Theme-aware fallback surface shown when Google Maps fails readiness probing (`REQ-STB-029`). */
@Composable
fun GoogleMapsUnavailablePlaceholder(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    GoogleMapsPlaceholderBox(modifier = modifier, contentPaddingDp = PLACEHOLDER_PADDING_DP, onClick = onClick) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PLACEHOLDER_SPACING_DP.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Map,
                contentDescription = null,
                modifier = Modifier.size(PLACEHOLDER_ICON_SIZE_DP.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.google_maps_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun GoogleMapsPlaceholderBox(
    modifier: Modifier,
    onClick: (() -> Unit)?,
    contentPaddingDp: Int = 0,
    content: @Composable () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val bg = if (isDark) TTColor.DarkMapCanvas else MaterialTheme.colorScheme.surfaceVariant
    val m = modifier.background(bg).let { if (onClick != null) it.clickable(onClick = onClick) else it }
    Box(modifier = m.padding(contentPaddingDp.dp), contentAlignment = Alignment.Center) { content() }
}

@Preview(name = "Maps Warming Up (Light)", showBackground = true)
@Composable private fun PreviewGoogleMapsWarmingUpLight() = ATrainingTrackerTheme(darkTheme = false) {
    GoogleMapsWarmingUpPlaceholder(Modifier.fillMaxWidth().height(PREVIEW_PLACEHOLDER_HEIGHT_DP.dp))
}
@Preview(name = "Maps Warming Up (Dark)", showBackground = true)
@Composable private fun PreviewGoogleMapsWarmingUpDark() = ATrainingTrackerTheme(darkTheme = true) {
    GoogleMapsWarmingUpPlaceholder(Modifier.fillMaxWidth().height(PREVIEW_PLACEHOLDER_HEIGHT_DP.dp))
}
@Preview(name = "Maps Unavailable (Light)", showBackground = true)
@Composable private fun PreviewGoogleMapsUnavailableLight() = ATrainingTrackerTheme(darkTheme = false) {
    GoogleMapsUnavailablePlaceholder(Modifier.fillMaxWidth().height(PREVIEW_PLACEHOLDER_HEIGHT_DP.dp))
}
@Preview(name = "Maps Unavailable (Dark)", showBackground = true)
@Composable private fun PreviewGoogleMapsUnavailableDark() = ATrainingTrackerTheme(darkTheme = true) {
    GoogleMapsUnavailablePlaceholder(Modifier.fillMaxWidth().height(PREVIEW_PLACEHOLDER_HEIGHT_DP.dp))
}
