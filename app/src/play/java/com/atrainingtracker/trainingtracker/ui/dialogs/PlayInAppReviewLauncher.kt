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

package com.atrainingtracker.trainingtracker.ui.dialogs

import android.app.Activity
import android.util.Log
import androidx.annotation.VisibleForTesting
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Play-flavor Google Play In-App Review launcher (`REQ-BLD-004.2`, `REQ-BLD-004.3`).
 */
internal object PlayInAppReviewLauncher {
    private const val TAG = "PlayInAppReviewLauncher"
    internal const val IN_APP_REVIEW_FALLBACK_THRESHOLD_MS = 300L

    @VisibleForTesting
    internal var reviewManagerFactory: (Activity) -> ReviewManager = { activity ->
        ReviewManagerFactory.create(activity)
    }

    @VisibleForTesting
    internal var clockMillisProvider: () -> Long = { System.currentTimeMillis() }

    @Suppress("TooGenericExceptionCaught")
    fun launch(activity: Activity, onFallback: () -> Unit): Boolean {
        if (activity.isFinishing || activity.isDestroyed) {
            return false
        }
        return try {
            val manager = reviewManagerFactory(activity)
            val request = manager.requestReviewFlow()
            request.addOnCompleteListener { task ->
                if (activity.isFinishing || activity.isDestroyed) {
                    return@addOnCompleteListener
                }
                if (task.isSuccessful) {
                    val reviewInfo = task.result
                    val launchStartTime = clockMillisProvider()
                    val flow = manager.launchReviewFlow(activity, reviewInfo)
                    flow.addOnCompleteListener {
                        if (activity.isFinishing || activity.isDestroyed) {
                            return@addOnCompleteListener
                        }
                        val elapsed = clockMillisProvider() - launchStartTime
                        if (elapsed < IN_APP_REVIEW_FALLBACK_THRESHOLD_MS) {
                            onFallback()
                        }
                    }
                } else {
                    onFallback()
                }
            }
            true
        } catch (e: Exception) {
            try {
                Log.w(TAG, "Play In-App Review failed; falling back to store page", e)
            } catch (_: Exception) {
                // Plain JVM unit tests without Android Log stub
            }
            false
        }
    }
}
