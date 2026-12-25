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

package com.atrainingtracker.trainingtracker.ui.branding

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Manages dynamic homescreen launcher icon switches via Android `<activity-alias>`
 * (REQ-UI-445 / ATT-1406, ATT-5397; hardened by REQ-STB-055 / ATT-10635).
 *
 * Defers [PackageManager.setComponentEnabledSetting] (`DONT_KILL_APP`) until [ProcessLifecycleOwner.onStop]
 * when not tracking, no external Activity detour is armed or stacked on `ActivityManager.appTasks`, and
 * the process remains backgrounded. Main-thread [onStop] executes lock-free guards only; task-stack &
 * PackageManager IPC run exclusively on [ioDispatcher] under [componentMutationLock], enabling the target
 * alias strictly BEFORE disabling other effectively enabled aliases.
 */
class LauncherIconManager @VisibleForTesting constructor(
    private val context: Context,
    private val proFeatureManager: ProFeatureManager = ProFeatureManager.getInstance(context),
    private val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isTrackingProvider: () -> Boolean = { TrainingApplication.isTracking() },
    private val hasExternalActivityOnTaskStack: () -> Boolean = { defaultHasExternalActivityOnTaskStack(context) },
    private val isProcessLifecycleStartedProvider: (() -> Boolean)? = null,
    private val defaultManifestVariantProvider: () -> LauncherIconVariant = { defaultManifestVariant() }
) : DefaultLifecycleObserver {

    @VisibleForTesting
    internal enum class ExternalNavState { IDLE, ARMED_IN_FOREGROUND, PENDING_STOP }

    @Volatile
    private var isObserverRegistered = false
    private val isAppInForeground = AtomicBoolean(false)
    private val externalNavState = AtomicReference(ExternalNavState.IDLE)
    private val componentMutationLock = Any()

    @Synchronized
    @Suppress("TooGenericExceptionCaught")
    fun init() {
        if (!isObserverRegistered) {
            try {
                ProcessLifecycleOwner.get().lifecycle.addObserver(this)
                isObserverRegistered = true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to register ProcessLifecycleOwner observer", e)
            }
        }
    }

    /** Suppresses alias mutation on the next stop while an external detour is active (REQ-STB-055.1). */
    fun suppressNextStopForExternalNavigation() {
        externalNavState.set(ExternalNavState.ARMED_IN_FOREGROUND)
    }

    /** Transitions `IDLE -> ARMED_IN_FOREGROUND`; returns `true` iff this call armed suppression. */
    internal fun armExternalNavigationIfIdle(): Boolean =
        externalNavState.compareAndSet(ExternalNavState.IDLE, ExternalNavState.ARMED_IN_FOREGROUND)

    /** Explicitly clears external-navigation suppression (rollback on failed external launch). */
    fun clearExternalNavigationSuppression() {
        externalNavState.set(ExternalNavState.IDLE)
    }

    /** Transitions `ARMED_IN_FOREGROUND -> PENDING_STOP` when host Activity pauses. */
    fun onHostActivityPaused() {
        externalNavState.compareAndSet(ExternalNavState.ARMED_IN_FOREGROUND, ExternalNavState.PENDING_STOP)
    }

    /**
     * Clears `PENDING_STOP -> IDLE` on host Activity resume (strictly before `checkPreferences()`),
     * preserving `ARMED_IN_FOREGROUND` from chained `deliverResults()`/`onActivityResult()` callbacks.
     */
    fun onHostActivityResumed() {
        externalNavState.compareAndSet(ExternalNavState.PENDING_STOP, ExternalNavState.IDLE)
    }

    @VisibleForTesting
    internal fun isExternalNavigationSuppressed(): Boolean = externalNavState.get() != ExternalNavState.IDLE

    override fun onStart(owner: LifecycleOwner) {
        isAppInForeground.set(true)
        externalNavState.compareAndSet(ExternalNavState.PENDING_STOP, ExternalNavState.IDLE)
    }

    override fun onStop(owner: LifecycleOwner) {
        isAppInForeground.set(false)
        externalNavState.compareAndSet(ExternalNavState.ARMED_IN_FOREGROUND, ExternalNavState.PENDING_STOP)
        if (isTrackingProvider.invoke() || externalNavState.get() != ExternalNavState.IDLE) return
        coroutineScope.launch(ioDispatcher) { applyDesiredLauncherIconForBackgroundStop() }
    }

    /** Off-main serialized re-check & alias update invoked from [onStop] on [ioDispatcher]. */
    internal fun applyDesiredLauncherIconForBackgroundStop(): Boolean = synchronized(componentMutationLock) {
        if (shouldDeferIconSwap()) return@synchronized false
        val targetVariant = LauncherIconVariant.fromTier(proFeatureManager.effectiveTier.value)
        applyLauncherIconLocked(targetVariant)
    }

    private fun shouldDeferIconSwap(): Boolean {
        val foreground = isAppInForeground.get() || isProcessCurrentlyStarted()
        val busy = isTrackingProvider.invoke() || externalNavState.get() != ExternalNavState.IDLE
        return foreground || busy || hasExternalActivityOnTaskStack.invoke()
    }

    /** Resolves effective supporter tier from [ProFeatureManager] and applies the matching alias. */
    suspend fun applyDesiredLauncherIcon(): Boolean =
        applyLauncherIcon(LauncherIconVariant.fromTier(proFeatureManager.effectiveTier.value))

    /** Synchronized swap enabling [targetVariant] strictly before disabling other enabled aliases. */
    fun applyLauncherIcon(targetVariant: LauncherIconVariant): Boolean =
        synchronized(componentMutationLock) { applyLauncherIconLocked(targetVariant) }

    @Suppress("TooGenericExceptionCaught")
    private fun applyLauncherIconLocked(targetVariant: LauncherIconVariant): Boolean = try {
        val pm = context.packageManager
        val pkg = context.packageName
        var stateChanged = false

        val targetComponent = ComponentName(pkg, targetVariant.aliasName)
        if (!isComponentEffectivelyEnabled(pm, targetComponent, targetVariant)) {
            pm.setComponentEnabledSetting(
                targetComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            stateChanged = true
        }
        for (variant in LauncherIconVariant.entries) {
            if (variant == targetVariant) continue
            val component = ComponentName(pkg, variant.aliasName)
            if (isComponentEffectivelyEnabled(pm, component, variant)) {
                pm.setComponentEnabledSetting(
                    component,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
                stateChanged = true
            }
        }
        stateChanged
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Failed to update launcher icon component state", e)
        false
    }

    private fun isComponentEffectivelyEnabled(
        pm: PackageManager,
        component: ComponentName,
        variant: LauncherIconVariant
    ): Boolean = when (pm.getComponentEnabledSetting(component)) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> {
            val info = try {
                pm.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
            } catch (_: Exception) {
                null
            }
            if (info != null && !info.name.isNullOrEmpty()) info.enabled
            else variant == defaultManifestVariantProvider.invoke()
        }
        else -> variant == defaultManifestVariantProvider.invoke()
    }

    private fun isProcessCurrentlyStarted(): Boolean =
        isProcessLifecycleStartedProvider?.invoke()
            ?: if (!isObserverRegistered) {
                false
            } else {
                try {
                    ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                } catch (_: Exception) {
                    false
                }
            }

    companion object {
        private const val TAG = "LauncherIconManager"

        @Volatile
        private var instance: LauncherIconManager? = null

        fun getInstance(context: Context): LauncherIconManager =
            instance ?: synchronized(this) {
                instance ?: LauncherIconManager(context.applicationContext).also { instance = it }
            }

        /** Zero-context bridge for external launches (§5.5 JVM test safe without constructing singletons). */
        fun notifyExternalNavigationLaunched() {
            instance?.suppressNextStopForExternalNavigation()
        }

        internal fun armExternalNavigationIfIdleForSingleton(): Boolean =
            instance?.armExternalNavigationIfIdle() ?: false

        fun notifyHostActivityPaused() {
            instance?.onHostActivityPaused()
        }

        fun notifyHostActivityResumed() {
            instance?.onHostActivityResumed()
        }

        fun clearExternalNavigationSuppressionIfInitialized() {
            instance?.clearExternalNavigationSuppression()
        }

        @VisibleForTesting
        fun setInstanceForTesting(manager: LauncherIconManager?) {
            synchronized(this) { instance = manager }
        }

        internal fun defaultManifestVariant(): LauncherIconVariant =
            if (BuildConfig.IS_OPEN_SOURCE_BUILD) LauncherIconVariant.OPEN_SOURCE else LauncherIconVariant.STANDARD

        internal fun defaultHasExternalActivityOnTaskStack(context: Context): Boolean {
            val am = try {
                context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            } catch (_: Exception) {
                null
            } ?: return false
            return try {
                val ownPackage = context.packageName
                am.appTasks.orEmpty().any { appTask ->
                    val info = appTask.taskInfo ?: return@any false
                    info.numActivities > 1 || (info.topActivity != null && info.topActivity!!.packageName != ownPackage)
                }
            } catch (_: Exception) {
                true
            }
        }
    }
}
