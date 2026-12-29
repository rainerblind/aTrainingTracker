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

package com.atrainingtracker.trainingtracker.ui.tracking.controltracking

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.TrackingMode
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTAlpha
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

private enum class ControlButtonVisualState { READY, TRACKING, PAUSED, SAVING }

private val SAVING_BOX_SIZE = 100.dp
private val SAVING_SPINNER_SIZE = 56.dp
private val SAVING_SPINNER_STROKE = 4.dp
private val SAVING_SPACING = 8.dp
private const val SAVING_LABEL_MAX_LINES = 2
internal const val CONTROL_SAVING_WORKOUT_TEST_TAG = "ControlSavingWorkoutState"

@Composable
fun ControlTrackingButton(
    modifier: Modifier = Modifier,
    mode: TrackingMode,
    isStopping: Boolean = false,
    enabled: Boolean = true,
    hasPermissionWarning: Boolean = false,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    val visualState = when {
        isStopping -> ControlButtonVisualState.SAVING
        mode == TrackingMode.TRACKING -> ControlButtonVisualState.TRACKING
        mode == TrackingMode.PAUSED -> ControlButtonVisualState.PAUSED
        else -> ControlButtonVisualState.READY
    }
    AnimatedContent(
        targetState = visualState,
        label = "ControlTransition",
        modifier = modifier
    ) { targetState ->
        when (targetState) {
            ControlButtonVisualState.SAVING -> ControlSavingItem()

            ControlButtonVisualState.TRACKING -> {
                ControlItem(
                    iconRes = R.drawable.control_pause,
                    labelRes = R.string.pause_tracking,
                    onClick = onPause,
                    iconSize = 100.dp
                )
            }

            ControlButtonVisualState.PAUSED -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ControlItem(
                        iconRes = R.drawable.control_start,
                        labelRes = R.string.resume_tracking,
                        onClick = onResume,
                        iconSize = 80.dp
                    )
                    ControlItem(
                        iconRes = R.drawable.control_stop,
                        labelRes = R.string.stop_tracking,
                        onClick = onStop,
                        iconSize = 80.dp
                    )
                }
            }

            ControlButtonVisualState.READY -> { // IDLE / DEFAULT
                // START BUTTON (No Shape, Vertical)
                ControlItem(
                    iconRes = R.drawable.control_start,
                    labelRes = R.string.start_tracking,
                    onClick = onStart,
                    iconSize = 100.dp,
                    enabled = enabled,
                    hasPermissionWarning = hasPermissionWarning
                )
            }
        }
    }
}

@Composable
private fun ControlSavingItem() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .testTag(CONTROL_SAVING_WORKOUT_TEST_TAG)
            .padding(SAVING_SPACING)
    ) {
        Box(
            modifier = Modifier.size(SAVING_BOX_SIZE),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(SAVING_SPINNER_SIZE),
                strokeWidth = SAVING_SPINNER_STROKE,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(SAVING_SPACING))
        Text(
            text = stringResource(id = R.string.saving_workout),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = SAVING_LABEL_MAX_LINES
        )
    }
}

@Composable
private fun ControlItem(
    iconRes: Int,
    labelRes: Int,
    onClick: () -> Unit,
    iconSize: androidx.compose.ui.unit.Dp,
    enabled: Boolean = true,
    hasPermissionWarning: Boolean = false
) {
    // Determine the alpha based on the enabled state
    val contentAlpha = if (enabled) TTAlpha.High else TTAlpha.Disabled

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            // Only allow clicking if enabled is true
            .clickable(enabled = enabled, onClick = onClick)
            .padding(8.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = safePainterResource(id = iconRes, fallback = Icons.Default.PlayArrow),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                // Apply alpha to the tint
                tint = MaterialTheme.colorScheme.primary.copy(alpha = contentAlpha)
            )
            if (hasPermissionWarning) {
                Surface(
                    shape = CircleShape,
                    color = TTColor.PauseAmber,
                    contentColor = TTColor.PermissionWarningBadgeContent,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 4.dp)
                ) {
                    Icon(
                        painter = safePainterResource(id = R.drawable.ic_place, fallback = Icons.Default.Place),
                        contentDescription = stringResource(id = R.string.permission_warning_badge_desc),
                        tint = TTColor.PermissionWarningBadgeContent,
                        modifier = Modifier
                            .size(24.dp)
                            .padding(4.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(id = labelRes),
            style = MaterialTheme.typography.titleSmall,
            // Apply alpha to the text color
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            textAlign = TextAlign.Center
        )
    }
}

// --- Previews ---

@Preview(showBackground = true, name = "Start State with Permission Warning")
@Composable
private fun PreviewControlStartWithWarning() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.READY,
                hasPermissionWarning = true,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Start State")
@Composable
private fun PreviewControlStart() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.READY,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Tracking State")
@Composable
private fun PreviewControlTracking() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.TRACKING,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Paused State")
@Composable
private fun PreviewControlPaused() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.PAUSED,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}


@Preview(showBackground = true, name = "Light Mode - Start")
@Preview(
    showBackground = true,
    name = "Dark Mode - Start",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlStartDark() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.READY,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - Tracking")
@Preview(
    showBackground = true,
    name = "Dark Mode - Tracking",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlTrackingDark() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.TRACKING,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - Paused")
@Preview(
    showBackground = true,
    name = "Dark Mode - Paused",
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun PreviewControlPausedDark() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.PAUSED,
                onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Light Mode - Saving")
@Preview(showBackground = true, name = "Dark - Saving", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewControlSaving() {
    ATrainingTrackerTheme {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.READY, isStopping = true, onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "AMOLED Mode - Saving")
@Composable
private fun PreviewControlSavingAmoled() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface {
            ControlTrackingButton(
                mode = TrackingMode.READY, isStopping = true, onStart = {}, onPause = {}, onResume = {}, onStop = {}
            )
        }
    }
}