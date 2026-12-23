/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 * GPL-3.0-or-later
 */
package com.atrainingtracker.trainingtracker.migration

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Triggers cooldown-throttled cloud Auto-Import on app foreground (`ON_START`, `REQ-MIG-070.5`).
 */
class AutoImportForegroundObserver @VisibleForTesting internal constructor(
    private val appContext: Context,
    private val onForegroundTrigger: (Context) -> Unit = { AutoImportManager.triggerSyncIfNeeded(it) },
    private val processLifecycleProvider: (() -> Lifecycle?)? = null,
    private val mainThreadDispatcher: ((Runnable) -> Unit)? = null
) : DefaultLifecycleObserver {

    private val stateLock = Any()
    private var isObserverRegistered = false

    @Volatile
    private var detached = false

    fun attach() {
        detached = false
        val provider = processLifecycleProvider
        if (provider == null && Build.VERSION.SDK_INT == 0) return
        dispatchToMainThread { if (!detached) registerLocked(provider) }
    }

    fun detach() {
        detached = true
        val provider = processLifecycleProvider
        if (provider == null && Build.VERSION.SDK_INT == 0) return
        dispatchToMainThread {
            val remove = synchronized(stateLock) {
                isObserverRegistered.also { if (it) isObserverRegistered = false }
            }
            if (remove) {
                resolveLifecycle(provider)?.let { lc ->
                    runCatching { lc.removeObserver(this) }
                        .onFailure { runCatching { Log.w(TAG, "Unregister observer failed", it) } }
                }
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) = onForegroundTrigger(appContext)

    private fun registerLocked(provider: (() -> Lifecycle?)?) {
        val claimed = synchronized(stateLock) {
            if (isObserverRegistered) false else { isObserverRegistered = true; true }
        }
        val lifecycle = if (claimed) resolveLifecycle(provider) else null
        if (claimed && lifecycle == null) {
            synchronized(stateLock) { isObserverRegistered = false }
        } else if (lifecycle != null) {
            runCatching { lifecycle.addObserver(this) }.onFailure {
                synchronized(stateLock) { isObserverRegistered = false }
                runCatching { Log.w(TAG, "Register observer failed", it) }
            }
        }
    }

    private fun resolveLifecycle(override: (() -> Lifecycle?)?): Lifecycle? =
        runCatching { override?.invoke() ?: ProcessLifecycleOwner.get().lifecycle }.getOrNull()

    private fun dispatchToMainThread(task: Runnable) {
        val override = mainThreadDispatcher
        val mainLooper = if (override == null) runCatching { Looper.getMainLooper() }.getOrNull() else null
        when {
            override != null -> override.invoke(task)
            mainLooper == null || runCatching { Looper.myLooper() }.getOrNull() === mainLooper -> task.run()
            else -> Handler(mainLooper).post(task)
        }
    }

    companion object {
        private const val TAG = "AutoImportForeground"
        private val globalLock = Any()
        @Volatile private var globalObserver: AutoImportForegroundObserver? = null

        @JvmStatic
        fun attachGlobal(context: Context) {
            val appCtx = context.applicationContext ?: context
            val obs = synchronized(globalLock) {
                globalObserver ?: AutoImportForegroundObserver(appCtx).also { globalObserver = it }
            }
            obs.attach()
        }

        @VisibleForTesting
        internal fun resetGlobalForTesting() {
            synchronized(globalLock) { globalObserver.also { globalObserver = null } }?.detach()
        }
    }
}
