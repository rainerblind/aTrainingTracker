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

package com.atrainingtracker.trainingtracker.ui.segments

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.atrainingtracker.trainingtracker.routes.MatchedRouteSegment
import com.atrainingtracker.trainingtracker.ui.components.core.EntityDetailSheetScaffold
import com.atrainingtracker.trainingtracker.ui.map.toMapSegment

/**
 * Dedicated Segment Detail Bottom Sheet (REQ-UI-315 / REQ-UI-333 / ATT-2860 / ATT-3053).
 */
@Composable
fun SegmentDetailSheet(
    matchedSegment: MatchedRouteSegment,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit
) {
    EntityDetailSheetScaffold(
        onDismiss = onDismiss,
        modifier = modifier
    ) {
        SegmentOnMapScreen(
            segmentSummary = matchedSegment.segment.summary,
            segment = matchedSegment.segment.toMapSegment(showStartAndFinishText = false),
            modifier = Modifier.fillMaxSize(),
            useStatusBarsPadding = false
        )
    }
}
