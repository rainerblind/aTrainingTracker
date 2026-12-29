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

package com.atrainingtracker.trainingtracker.repositories

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.ui.navigation.NavRoutes

/**
 * Coordinates idle `BANALService` teardown across app foreground/background state, active
 * Compose route, and tracking transitions (`REQ-STB-054`, `ATT-10622`).
 *
 * Holds private leaf [stateLock] strictly for state transitions and invokes [onIdleTeardown]
 * outside [stateLock]. Dispatches `ProcessLifecycleOwner` add/remove onto the Main Looper
 * (re-checking `@Volatile detached` before `addObserver`) so off-Main callers remain safe.
 */
class BanalServiceLifecycleCoordinator @VisibleForTesting internal constructor(
    private val isTrackingProvider: () -> Boolean = { TrainingApplication.isTracking() },
    private val onIdleTeardown: () -> Unit,
    private val processLifecycleProvider: (() -> Lifecycle?)? = null,
    private val mainThreadDispatcher: ((Runnable) -> Unit)? = null
) : DefaultLifecycleObserver {

    private val stateLock = Any()
    private var isAppInForeground: Boolean = true
    private var currentRoute: String? = NavRoutes.START_TRACKING
    private var isObserverRegistered: Boolean = false

    @Volatile
    private var detached: Boolean = false

    fun attach() {
        detached = false
        val provider = processLifecycleProvider
        if (provider == null && Build.VERSION.SDK_INT == 0) return
        dispatchToMainThread(Runnable {
            if (detached) return@Runnable
            val claimed = synchronized(stateLock) {
                if (isObserverRegistered) false else { isObserverRegistered = true; true }
            }
            if (!claimed) return@Runnable
            val lifecycle = resolveLifecycle(provider)
            if (lifecycle == null) {
                synchronized(stateLock) { isObserverRegistered = false }
                return@Runnable
            }
            runCatching { lifecycle.addObserver(this) }.onFailure { err ->
                synchronized(stateLock) { isObserverRegistered = false }
                runCatching { Log.w(TAG, "Failed to register ProcessLifecycleOwner observer", err) }
            }
        })
    }

    fun detach() {
        detached = true
        val provider = processLifecycleProvider
        if (provider == null && Build.VERSION.SDK_INT == 0) return
        dispatchToMainThread(Runnable {
            val shouldRemove = synchronized(stateLock) {
                if (isObserverRegistered) { isObserverRegistered = false; true } else false
            }
            if (!shouldRemove) return@Runnable
            val lifecycle = resolveLifecycle(provider) ?: return@Runnable
            runCatching { lifecycle.removeObserver(this) }.onFailure { err ->
                runCatching { Log.w(TAG, "Failed to unregister ProcessLifecycleOwner observer", err) }
            }
        })
    }

    override fun onStart(owner: LifecycleOwner) = onAppForegrounded()
    override fun onStop(owner: LifecycleOwner) = onAppBackgrounded()

    fun onAppForegrounded() { synchronized(stateLock) { isAppInForeground = true } }

    fun onAppBackgrounded() {
        val shouldTeardown = synchronized(stateLock) {
            isAppInForeground = false
            !shouldKeepBanalServiceAlive(isTrackingProvider(), false, currentRoute)
        }
        if (shouldTeardown) onIdleTeardown()
    }

    fun onRouteChanged(route: String?) {
        val shouldTeardown = synchronized(stateLock) {
            currentRoute = route
            !shouldKeepBanalServiceAlive(isTrackingProvider(), isAppInForeground, route)
        }
        if (shouldTeardown) onIdleTeardown()
    }

    fun onTrackingStopped() {
        val shouldTeardown = synchronized(stateLock) {
            !shouldKeepBanalServiceAlive(isTrackingProvider(), isAppInForeground, currentRoute)
        }
        if (shouldTeardown) onIdleTeardown()
    }

    @VisibleForTesting internal fun isForegroundSnapshot(): Boolean = synchronized(stateLock) { isAppInForeground }
    @VisibleForTesting internal fun currentRouteSnapshot(): String? = synchronized(stateLock) { currentRoute }

    private fun resolveLifecycle(overrideProvider: (() -> Lifecycle?)?): Lifecycle? =
        runCatching { overrideProvider?.invoke() ?: ProcessLifecycleOwner.get().lifecycle }.getOrNull()

    private fun dispatchToMainThread(task: Runnable) {
        val overrideDispatcher = mainThreadDispatcher
        if (overrideDispatcher != null) { overrideDispatcher.invoke(task); return }
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper == null || runCatching { Looper.myLooper() }.getOrNull() === mainLooper) {
            task.run()
        } else {
            Handler(mainLooper).post(task)
        }
    }

    companion object {
        private const val TAG = "BanalServiceLifecycle"

        private val LIVE_SENSOR_ROUTES: Set<String> = setOf(
            NavRoutes.START_TRACKING,
            NavRoutes.SENSORS,
            NavRoutes.MORNING_HRV,
            NavRoutes.HRV_TEST,
            NavRoutes.MAP,
            NavRoutes.START_LOCATIONS
        )

        @JvmStatic
        fun isLiveSensorRoute(route: String?): Boolean {
            if (route.isNullOrBlank()) return true
            val base = route.trim().substringBefore("?").substringBefore("/")
            return base in LIVE_SENSOR_ROUTES
        }

        @JvmStatic
        fun shouldKeepBanalServiceAlive(
            isTracking: Boolean,
            isAppInForeground: Boolean,
            currentRoute: String?
        ): Boolean = isTracking || (isAppInForeground && isLiveSensorRoute(currentRoute))
    }
}
