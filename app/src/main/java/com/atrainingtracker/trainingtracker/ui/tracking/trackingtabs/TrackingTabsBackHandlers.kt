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

package com.atrainingtracker.trainingtracker.ui.tracking.trackingtabs

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import com.atrainingtracker.trainingtracker.ui.tracking.ScreenMode

/**
 * Registers Compose LIFO [BackHandler]s for [TrackingTabsScreen]:
 * - `ScreenMode.CONFIGURATION` -> [onBackToPreview] (`ATT-245`)
 * - `ScreenMode.PREVIEW` -> [onExitConfiguration] (`ATT-1456`)
 * - `ScreenMode.TRACKING` with `currentPage != 0` -> [onNavigateToControlTab] (`REQ-TRK-059.13`)
 *
 * When in `ScreenMode.TRACKING` on page `0`, all handlers are disabled so Back falls through
 * to `ATrainingTrackerApp` Layer 3 (`moveTaskToBack(true)`, `REQ-TRK-059.8`).
 */
@Composable
internal fun TrackingTabsBackHandlers(
    screenMode: ScreenMode,
    currentPage: Int,
    onBackToPreview: () -> Unit,
    onExitConfiguration: () -> Unit,
    onNavigateToControlTab: () -> Unit
) {
    // BACK NAVIGATION HANDLER: CONFIG -> PREVIEW -> TRACKING (ATT-245 / ATT-1456)
    BackHandler(enabled = screenMode == ScreenMode.CONFIGURATION) {
        onBackToPreview()
    }
    BackHandler(enabled = screenMode == ScreenMode.PREVIEW) {
        onExitConfiguration()
    }
    // REQ-TRK-059.13, ATT-9929: Return from non-control tracking tabs to Control Tracking view (page 0)
    BackHandler(enabled = screenMode == ScreenMode.TRACKING && currentPage != 0) {
        onNavigateToControlTab()
    }
}
