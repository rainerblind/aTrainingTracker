/*
 * aTrainingTracker (ANT+ BTLE)
 * Copyright (c) 2011 - 2026 Rainer Blind <rainer.blind@gmail.com>
 * GPL-3.0-or-later — see https://www.gnu.org/licenses/gpl-3.0
 */
package com.atrainingtracker.trainingtracker.tracker

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.util.LifecycleUtils

/**
 * Lifecycle-hardening helpers for [TrackerService] (`REQ-STB-036.1`, `REQ-STB-036.4`, `ATT-9940`):
 * fallback foreground notification, atomic receiver registration with reverse rollback, and
 * bounded-timeout `PARTIAL_WAKE_LOCK` acquisition.
 */
object TrackerServiceLifecycleHelper {
    private const val FALLBACK_TITLE = "aTrainingTracker"
    private const val WAKE_LOCK_TAG = "aTrainingTracker:TrackingLock"

    /** Bounded 24-hour safety ceiling for [TrackerService]'s partial WakeLock (`REQ-STB-036.4`). */
    const val WAKE_LOCK_TIMEOUT_MS: Long = 24L * 60L * 60L * 1000L

    /** Builds a minimal ongoing fallback notification on `NOTIFICATION_CHANNEL__TRACKING_2`. */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun buildFallbackTrackingNotification(context: Context): Notification {
        val title = try { context.getString(R.string.app_name) } catch (_: Throwable) { FALLBACK_TITLE }
        return NotificationCompat.Builder(context, TrainingApplication.NOTIFICATION_CHANNEL__TRACKING_2)
            .setSmallIcon(R.drawable.ic_stat_notify_logo)
            .setContentTitle(title)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /** Resolves primary tracking notification or falls back cleanly when null or throwing (`REQ-STB-036.1`). */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun resolveForegroundNotification(
        app: TrainingApplication?,
        fallbackSupplier: () -> Notification?,
        tag: String
    ): Notification {
        val primary = if (app != null) {
            try { app.searchingAndTrackingNotification } catch (e: RuntimeException) {
                LifecycleUtils.logWarning(tag, "Primary tracking notification failed; using fallback", e); null
            }
        } else null
        return primary ?: fallbackSupplier() ?: error("Fallback tracking notification was null")
    }

    /** Registers [receivers]/[filters] atomically; rolls back prior registrations in reverse order on error. */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun registerReceiversAtomically(
        context: Context,
        receivers: Array<BroadcastReceiver>,
        filters: Array<IntentFilter>,
        tag: String
    ): Boolean {
        if (receivers.size != filters.size) {
            LifecycleUtils.logWarning(tag, "Mismatched receiver/filter sizes (${receivers.size} != ${filters.size})")
            return false
        }
        var registeredCount = 0
        return try {
            for (i in receivers.indices) {
                ContextCompat.registerReceiver(context, receivers[i], filters[i], ContextCompat.RECEIVER_NOT_EXPORTED)
                registeredCount = i + 1
            }
            true
        } catch (t: Throwable) {
            LifecycleUtils.logWarning(tag, "Error registering transient receivers; rolling back $registeredCount", t)
            for (j in registeredCount - 1 downTo 0) {
                LifecycleUtils.safeUnregisterReceiver(context, receivers[j], tag)
            }
            false
        }
    }

    /** Safely unregisters each receiver in [receivers] via [LifecycleUtils.safeUnregisterReceiver]. */
    @JvmStatic
    fun unregisterReceiversSafely(context: Context, receivers: Array<BroadcastReceiver>, tag: String) {
        for (receiver in receivers) LifecycleUtils.safeUnregisterReceiver(context, receiver, tag)
    }

    /** Acquires or refreshes a non-ref-counted `PARTIAL_WAKE_LOCK` with [WAKE_LOCK_TIMEOUT_MS]. */
    @JvmStatic
    @Suppress("TooGenericExceptionCaught")
    fun acquireOrRefreshWakeLock(
        context: Context,
        currentWakeLock: PowerManager.WakeLock?,
        tag: String
    ): PowerManager.WakeLock? {
        if (currentWakeLock != null && currentWakeLock.isHeld) return currentWakeLock
        var lock = currentWakeLock
        try {
            if (lock == null) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                lock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                    setReferenceCounted(false)
                }
            }
            lock?.acquire(WAKE_LOCK_TIMEOUT_MS)
        } catch (t: Throwable) {
            LifecycleUtils.logWarning(tag, "Error acquiring WakeLock", t)
        }
        return lock
    }
}
