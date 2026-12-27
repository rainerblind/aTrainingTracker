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

package com.atrainingtracker.trainingtracker.ui.routes

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.util.LocalMetricFormatter
import com.atrainingtracker.trainingtracker.routes.TurnDirection
import com.atrainingtracker.trainingtracker.routes.TurnNavigationState
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDefaults
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import com.atrainingtracker.trainingtracker.util.safeCoerceIn
import com.atrainingtracker.trainingtracker.util.safeNonNegativeRoundToInt
import kotlinx.coroutines.delay

private const val SOLID_CUE_ALPHA = 1f

/**
 * High-visibility turn-by-turn navigation HUD prompt and off-route warning banner
 * (REQ-MAP-028, REQ-UI-287 / ATT-1450, ATT-2632).
 *
 * Appears dynamically when approaching upcoming turn decision points, when executing turns,
 * or when the athlete leaves the defined route corridor.
 * Applies configurable transparency alpha and auto-dismiss countdown timer from Expert Settings.
 */
@Composable
fun TurnPromptBanner(
    navigationState: TurnNavigationState,
    promptsEnabled: Boolean = true,
    overlayAlpha: Float = TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_TRANSPARENCY,
    dismissDurationSec: Int = TuningPreferencesDefaults.DEFAULT_NAVIGATION_CUE_DISMISS_DURATION_SEC,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null
) {
    val cueKey = navigationState.upcomingCue?.let { cue ->
        listOf(
            cue.id,
            cue.distanceFromStart.toBits(),
            cue.latLng.latitude.toBits(),
            cue.latLng.longitude.toBits(),
            cue.direction,
            cue.wayName
        ).joinToString("_")
    }
    val triggerKey = listOf(
        cueKey,
        navigationState.passedCuesCount,
        navigationState.isApproaching,
        navigationState.isTurnNow,
        navigationState.isOffRoute
    ).joinToString("#")

    var isDismissed by remember(triggerKey, dismissDurationSec) { mutableStateOf(false) }

    LaunchedEffect(triggerKey, dismissDurationSec) {
        isDismissed = false
        if (dismissDurationSec > 0 && (navigationState.isApproaching || navigationState.isOffRoute)) {
            delay(dismissDurationSec * 1000L)
            isDismissed = true
            onDismiss?.invoke()
        }
    }

    val isVisible = promptsEnabled && !isDismissed && (navigationState.isApproaching || navigationState.isOffRoute)

    val safeAlpha = overlayAlpha.safeCoerceIn(
        min = 0f,
        max = 1f,
        fallback = SOLID_CUE_ALPHA
    )

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        if (navigationState.isOffRoute) {
            OffRouteCard(navigationState = navigationState, overlayAlpha = safeAlpha)
        } else if (navigationState.isApproaching && navigationState.upcomingCue != null) {
            TurnCueCard(navigationState = navigationState, overlayAlpha = safeAlpha)
        }
    }
}

@Composable
private fun TurnCueCard(
    navigationState: TurnNavigationState,
    overlayAlpha: Float
) {
    val cue = navigationState.upcomingCue ?: return
    val isTurnNow = navigationState.isTurnNow
    val distanceRemaining = navigationState.distanceToNextCueMeters.safeNonNegativeRoundToInt()

    val containerColor = if (isTurnNow) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
        .copy(alpha = overlayAlpha)
    val borderColor = TTColor.RouteActiveNavigation.copy(alpha = overlayAlpha.coerceAtLeast(0.4f))

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(id = cue.direction.iconResId),
                contentDescription = stringResource(id = cue.direction.displayNameResId),
                tint = if (isTurnNow) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(40.dp)
            )

            Spacer(modifier = Modifier.width(14.dp))

            TurnCueTextColumn(
                cue = cue,
                isTurnNow = isTurnNow,
                distanceRemaining = distanceRemaining,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private const val TURN_NOW_SUBTITLE_ALPHA = 0.9f
private const val TURN_UPCOMING_SUBTITLE_ALPHA = 0.8f

@Composable
private fun TurnCueTextColumn(
    cue: com.atrainingtracker.trainingtracker.routes.TurnCue,
    isTurnNow: Boolean,
    distanceRemaining: Int,
    modifier: Modifier = Modifier
) {
    val primaryColor = if (isTurnNow) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(modifier = modifier) {
        Text(
            text = if (isTurnNow) {
                stringResource(R.string.turn_cue_now)
            } else {
                LocalMetricFormatter.current.distance.format_with_units(distanceRemaining)
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = primaryColor
        )
        val cueTitle = cue.wayName.ifBlank { stringResource(cue.direction.displayNameResId) }
        Text(
            text = cueTitle,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = primaryColor.copy(alpha = if (isTurnNow) TURN_NOW_SUBTITLE_ALPHA else TURN_UPCOMING_SUBTITLE_ALPHA)
        )
    }
}

@Composable
private fun OffRouteCard(
    navigationState: TurnNavigationState,
    overlayAlpha: Float
) {
    val deviation = navigationState.crossTrackDistanceMeters.safeNonNegativeRoundToInt()

    val containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = overlayAlpha)
    val borderColor = MaterialTheme.colorScheme.error.copy(alpha = overlayAlpha.coerceAtLeast(0.4f))

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_nav_off_route),
                contentDescription = stringResource(id = R.string.turn_cue_off_route, deviation),
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(36.dp)
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.turn_cue_off_route, deviation),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )

                Text(
                    text = stringResource(R.string.off_route_corridor_threshold_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                )
            }
        }
    }
}

/**
 * Visual gallery displaying all 8 [TurnDirection] navigation symbols (REQ-UI-360 / TST-UI-323).
 * Provides interactive Android Studio Preview validation in Light and Dark themes.
 * Scoped as private to ensure complete R8 stripping from release builds.
 */
@Composable
private fun TurnCueIconsGallery(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.padding(16.dp),
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.turn_cue_gallery_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            val directions = TurnDirection.values().toList()
            val chunked = directions.chunked(4)

            for (row in chunked) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    for (direction in row) {
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .padding(4.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = direction.iconResId),
                                    contentDescription = stringResource(id = direction.displayNameResId),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(id = direction.displayNameResId),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Preview(name = "Turn Cue Icons Gallery - Light", showBackground = true)
@Preview(
    name = "Turn Cue Icons Gallery - Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun TurnCueIconsGalleryPreview() {
    ATrainingTrackerTheme {
        TurnCueIconsGallery()
    }
}
