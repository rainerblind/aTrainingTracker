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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.MapsInitializer
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Thread-safe, process-cached readiness probe and startup initializer guard for Google Maps SDK
 * (`REQ-STB-029`, `ATT-9880`). Guards against GrapheneOS Sandboxed Google Play (`gmscompat`)
 * `NullPointerException`s inside `GmsCoreFileServerClientHooks` when loading GmsCore resources.
 */
object GoogleMapsAvailabilityGuard {
    internal const val GMS_PACKAGE_NAME = "com.google.android.gms"
    private const val TAG = "GoogleMapsAvailabilityGuard"
    private val probeLock = Any()

    @Volatile private var cachedReady: Boolean? = null
    @Volatile private var mapsInitialized: Boolean = false

    internal var playServicesStatusProvider: (Context) -> Int = ::defaultPlayServicesStatus
    internal var gmsResourcesProber: (Context) -> Unit = ::defaultGmsResourcesProbe
    internal var mapsInitializerInvoker: (Context, (MapsInitializer.Renderer) -> Unit) -> Int =
        ::defaultMapsInitializer
    internal var nonFatalReporter: (String, Throwable) -> Unit = ::defaultNonFatalReporter
    internal var mainThreadChecker: () -> Boolean = ::defaultMainThreadChecker
    internal var sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }

    /** Returns `true` when Play Services and GmsCore Maps resources pass the probe. */
    @JvmStatic
    fun isGoogleMapsReady(context: Context): Boolean {
        cachedReady?.let { return it }
        return synchronized(probeLock) {
            cachedReady ?: probeGoogleMapsLocked(context)?.also { cachedReady = it } ?: false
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
            synchronized(probeLock) { safeInitializeLocked(context) }
        }

    /** Records a runtime Google Maps failure (e.g. `CleanupMapView.onStart`) and marks unavailable. */
    @JvmStatic
    fun recordFailureAndMarkUnavailable(stage: String, throwable: Throwable) {
        synchronized(probeLock) { cachedReady = false; mapsInitialized = false }
        nonFatalReporter(stage, throwable)
    }

    /** Clears cached readiness/initialization state so a subsequent call re-probes Play Services. */
    @JvmStatic
    fun invalidateCache() = synchronized(probeLock) { cachedReady = null; mapsInitialized = false }

    /** Resets process cache and injectable delegates for zero cross-test contamination. */
    @VisibleForTesting
    @JvmStatic
    fun resetForTesting() = synchronized(probeLock) {
        cachedReady = null
        mapsInitialized = false
        playServicesStatusProvider = ::defaultPlayServicesStatus
        gmsResourcesProber = ::defaultGmsResourcesProbe
        mapsInitializerInvoker = ::defaultMapsInitializer
        nonFatalReporter = ::defaultNonFatalReporter
        mainThreadChecker = ::defaultMainThreadChecker
        sdkIntProvider = { Build.VERSION.SDK_INT }
    }

    /** Seeds a deterministic readiness value for Compose UI fallback tests. */
    @VisibleForTesting
    internal fun setReadyForTesting(ready: Boolean?) = synchronized(probeLock) {
        cachedReady = ready
        mapsInitialized = ready == true
    }

    @Suppress("TooGenericExceptionCaught")
    private fun probeGoogleMapsLocked(context: Context): Boolean? {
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
        gmsResourcesProber(appContext)
        true
    } catch (t: Throwable) {
        nonFatalReporter("GMS resources probe failed (possible gmscompat/broken GmsCore)", t)
        false
    }

    private fun safeInitializeLocked(context: Context): Boolean = when {
        cachedReady == false -> false
        mapsInitialized -> cachedReady == true
        else -> runMapsInitializerLocked(context)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun runMapsInitializerLocked(context: Context): Boolean {
        val probeOk = cachedReady ?: probeGoogleMapsLocked(context)?.also { if (!it) cachedReady = false }
        if (probeOk != true) return false
        val appContext = context.applicationContext ?: context
        return try {
            val status = mapsInitializerInvoker(appContext) { runCatching { Log.d(TAG, "Maps renderer: $it") } }
            val succeeded = status == ConnectionResult.SUCCESS
            if (!succeeded) runCatching { Log.w(TAG, "MapsInitializer.initialize returned status=$status") }
            mapsInitialized = succeeded
            cachedReady = if (succeeded) true else null
            succeeded
        } catch (t: Throwable) {
            mapsInitialized = false
            cachedReady = false
            nonFatalReporter("MapsInitializer.initialize failed", t)
            false
        }
    }

    private fun defaultPlayServicesStatus(context: Context): Int =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)

    private fun defaultGmsResourcesProbe(context: Context) {
        context.packageManager.getResourcesForApplication(GMS_PACKAGE_NAME)
    }

    private fun defaultMapsInitializer(
        context: Context,
        onReady: (MapsInitializer.Renderer) -> Unit
    ): Int = MapsInitializer.initialize(context, MapsInitializer.Renderer.LATEST) { onReady(it) }

    private fun defaultMainThreadChecker(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    private fun defaultNonFatalReporter(stage: String, throwable: Throwable) {
        runCatching { Log.w(TAG, "$stage: ${throwable.javaClass.simpleName}: ${throwable.message}", throwable) }
        runCatching {
            FirebaseCrashlytics.getInstance().apply {
                log("$TAG: $stage")
                recordException(throwable)
            }
        }
    }
}

private const val DARK_SURFACE_LUMINANCE_THRESHOLD = 0.5f
private const val PLACEHOLDER_ICON_SIZE_DP = 28
private const val PLACEHOLDER_PADDING_DP = 16
private const val PLACEHOLDER_SPACING_DP = 8
private const val PREVIEW_PLACEHOLDER_HEIGHT_DP = 200

/** Theme-aware fallback surface shown when Google Maps fails readiness probing (`REQ-STB-029`). */
@Composable
fun GoogleMapsUnavailablePlaceholder(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < DARK_SURFACE_LUMINANCE_THRESHOLD
    val bgColor = if (isDark) TTColor.DarkMapCanvas else MaterialTheme.colorScheme.surfaceVariant
    val clickModifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Box(
        modifier = modifier.background(bgColor).then(clickModifier).padding(PLACEHOLDER_PADDING_DP.dp),
        contentAlignment = Alignment.Center
    ) {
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

@Preview(name = "Maps Unavailable (Light)", showBackground = true)
@Composable
private fun PreviewGoogleMapsUnavailableLight() = ATrainingTrackerTheme(darkTheme = false) {
    GoogleMapsUnavailablePlaceholder(Modifier.fillMaxWidth().height(PREVIEW_PLACEHOLDER_HEIGHT_DP.dp))
}

@Preview(name = "Maps Unavailable (Dark)", showBackground = true)
@Composable
private fun PreviewGoogleMapsUnavailableDark() = ATrainingTrackerTheme(darkTheme = true) {
    GoogleMapsUnavailablePlaceholder(Modifier.fillMaxWidth().height(PREVIEW_PLACEHOLDER_HEIGHT_DP.dp))
}
