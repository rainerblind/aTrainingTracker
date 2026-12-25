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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.segments.LiveSegmentData
import com.atrainingtracker.trainingtracker.segments.LiveSegmentStatus
import com.atrainingtracker.trainingtracker.segments.LiveSegmentsRepository
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

@Composable
fun SegmentLiveDetails(
    liveSegmentData: LiveSegmentData,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Distance Progress
            Column {
                when (liveSegmentData.segmentStatus) {
                    LiveSegmentStatus.APPROACHING -> {
                        Text(
                            text = stringResource(
                                id = R.string.segment_status_start_in,
                                liveSegmentData.distanceToStart
                            ),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(
                                id = R.string.segment_status_remaining,
                                liveSegmentData.remainingDistance
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LiveSegmentStatus.FINISHED -> {
                        Text(
                            text = liveSegmentData.distanceOnSegment,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(
                                id = R.string.segment_status_past_finish,
                                liveSegmentData.distancePastFinish
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    else -> {
                        Text(
                            text = liveSegmentData.distanceOnSegment,
                            style = if (liveSegmentData.segmentStatus != LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH) {
                                MaterialTheme.typography.titleLarge
                            } else {
                                MaterialTheme.typography.bodyLarge
                            },
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = stringResource(
                                id = R.string.segment_status_remaining,
                                liveSegmentData.remainingDistance
                            ),
                            style = if (liveSegmentData.segmentStatus == LiveSegmentStatus.ON_SEGMENT_CLOSE_TO_FINISH) {
                                MaterialTheme.typography.titleLarge
                            } else {
                                MaterialTheme.typography.bodyLarge
                            },
                            fontWeight = FontWeight.Bold
                        )
                        val offsetRaw = liveSegmentData.segmentOffset_raw
                        val threshold = LiveSegmentsRepository.SEGMENT_DISTANCE_THRESHOLD
                        Text(
                            text = stringResource(id = R.string.segment_status_offset, liveSegmentData.segmentOffset),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (offsetRaw < threshold * 0.5f) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else if (offsetRaw < threshold * 0.75f) {
                                TTColor.Zone3
                            } else {
                                TTColor.Zone4
                            }
                        )
                    }
                }
            }

            // Right: Live Time & PR Delta
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = liveSegmentData.timeOnSegment,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.primary
                )
                val isFinishedWithPr = liveSegmentData.segmentStatus == LiveSegmentStatus.FINISHED &&
                    liveSegmentData.prDeltaFormatted != null
                if (isFinishedWithPr) {
                    val deltaSeconds = liveSegmentData.prDeltaSeconds ?: 0L
                    Text(
                        text = stringResource(id = R.string.segment_status_pr_delta, liveSegmentData.prDeltaFormatted),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (deltaSeconds <= 0L) {
                            TTColor.Zone2
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Live Segment Details - On Segment")
@Composable
private fun PreviewSegmentLiveDetails() {
    ATrainingTrackerTheme {
        SegmentLiveDetails(
            liveSegmentData = LiveSegmentData(
                segmentStatus = LiveSegmentStatus.ON_SEGMENT,
                timeOnSegment = "12:34",
                distanceOnSegment = "3.2 km",
                remainingDistance = "1.8 km",
                segmentOffset = "+5m",
                segmentOffset_raw = 5.0
            ),
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, name = "Live Segment Details - Finished PR Beat")
@Composable
private fun PreviewSegmentLiveDetailsFinished() {
    ATrainingTrackerTheme {
        SegmentLiveDetails(
            liveSegmentData = LiveSegmentData(
                segmentStatus = LiveSegmentStatus.FINISHED,
                timeOnSegment = "03:39",
                timeOnSegment_raw = 219L,
                distanceOnSegment = "1.2 km",
                distanceOnSegment_raw = 1200.0,
                remainingDistance = "0 m",
                remainingDistance_raw = 0.0,
                distancePastFinish = "210 m",
                distancePastFinish_raw = 210.0,
                prDeltaSeconds = -10L,
                prDeltaFormatted = "-0:10"
            ),
            modifier = Modifier.padding(16.dp)
        )
    }
}
