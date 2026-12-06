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

package com.atrainingtracker.trainingtracker.ui.tracking.radar

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.R
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeMode
import com.atrainingtracker.banalservice.devices.radar.RadarAudioSnoozeState
import com.atrainingtracker.banalservice.devices.radar.RadarConnectionState
import com.atrainingtracker.banalservice.devices.radar.RadarSnoozeController
import com.atrainingtracker.banalservice.devices.radar.RadarState
import com.atrainingtracker.banalservice.devices.radar.RadarTarget
import com.atrainingtracker.banalservice.devices.radar.ThreatLevel
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor
import kotlinx.coroutines.delay

/**
 * Resolves localized snooze label for threat badge accessibility descriptions (REQ-TRK-064.2).
 */
@Composable
private fun resolveSnoozeLabel(
    snoozeState: RadarAudioSnoozeState,
    snoozeBadgeText: String?
): String = when {
    snoozeState.mode == RadarAudioSnoozeMode.FAST_ONLY -> stringResource(R.string.radar_snooze_fast_only)
    snoozeState.isPelotonSyncActive -> stringResource(R.string.radar_light_mode_peloton)
    snoozeState.isUrbanMuteActive -> stringResource(R.string.radar_smart_urban_mute_title)
    snoozeBadgeText != null -> snoozeBadgeText
    else -> stringResource(R.string.radar_snooze_title)
}

/**
 * Mode-aware clickable radar status badge pill for disconnect errors and active threats
 * (REQ-TRK-062.3/.4, REQ-TRK-064.2, ATT-9718).
 *
 * - In [isFullScreen] mode (`RadarEdgeSide.FULL_SCREEN`), renders a handlebar-legible horizontal
 *   dual-rim stadium capsule matching full-screen vehicle distance pills (solid opaque fill,
 *   [TTColor.RadarFullScreenMarkerInnerBorder] inner rim, [TTColor.RadarFullScreenMarkerScrim]
 *   outer scrim, subtle elevation).
 * - In Edge Rail mode (`LEFT` / `RIGHT`), renders a compact dynamically-sized pill using
 *   [PlatformTextStyle] (`includeFontPadding = false`) and explicit tight `lineHeight` so both
 *   the muted-bell + snooze code (`"P"`, `"15m"`, `"U"`, `"!"`, `"M"`) and the approaching vehicle
 *   count (`targets.size`) remain completely unclipped across `1.0x` and `1.3x` system font scales.
 */
@Composable
internal fun RadarStatusBadgePill(
    radarState: RadarState,
    isDisconnectError: Boolean,
    isFullScreen: Boolean,
    pulseAlphaProvider: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snoozeState = radarState.audioSnoozeState
    var snoozeClockMs by remember(snoozeState.snoozeUntilElapsedRealtimeMs) {
        mutableStateOf(RadarSnoozeController.DEFAULT_TIME_PROVIDER())
    }
    LaunchedEffect(snoozeState.isSnoozed, snoozeState.snoozeUntilElapsedRealtimeMs) {
        val until = snoozeState.snoozeUntilElapsedRealtimeMs
        if (snoozeState.isSnoozed && until != null) {
            while (true) {
                val now = RadarSnoozeController.DEFAULT_TIME_PROVIDER()
                snoozeClockMs = now
                if (now >= until) break
                delay(1000L)
            }
        }
    }
    val snoozeBadgeText = RadarOverlayMath.formatSnoozeBadgeText(snoozeState, snoozeClockMs)
    val isFastApproaching = !isDisconnectError && radarState.overallThreatLevel == ThreatLevel.FAST_APPROACHING

    val description: String
    val badgeColor: Color
    val badgeTextColor: Color

    when {
        isDisconnectError -> {
            description = stringResource(R.string.radar_overlay_disconnected)
            badgeColor = TTColor.RadarDisconnectedAmber
            badgeTextColor = TTColor.RadarFullScreenFastContent
        }
        isFastApproaching -> {
            val baseDesc = stringResource(R.string.radar_overlay_threats_fast_format, radarState.targets.size)
            description = if (snoozeState.isSnoozed) {
                val snoozeLabel = resolveSnoozeLabel(snoozeState, snoozeBadgeText)
                "$baseDesc, " + stringResource(R.string.radar_snooze_active_format, snoozeLabel)
            } else {
                baseDesc
            }
            badgeColor = TTColor.RadarThreatRed
            badgeTextColor = TTColor.RadarFullScreenFastContent
        }
        else -> {
            val baseDesc = stringResource(R.string.radar_overlay_threats_format, radarState.targets.size)
            description = if (snoozeState.isSnoozed) {
                val snoozeLabel = resolveSnoozeLabel(snoozeState, snoozeBadgeText)
                "$baseDesc, " + stringResource(R.string.radar_snooze_active_format, snoozeLabel)
            } else {
                baseDesc
            }
            badgeColor = TTColor.RadarThreatAmber
            badgeTextColor = TTColor.RadarFullScreenApproachingContent
        }
    }

    val hasThreats = radarState.targets.isNotEmpty() || radarState.overallThreatLevel != ThreatLevel.NONE
    val isSnoozedWithThreats = snoozeState.isSnoozed && hasThreats && !isDisconnectError

    if (isFullScreen) {
        FullScreenRadarStatusBadgePill(
            targetCount = radarState.targets.size,
            isDisconnectError = isDisconnectError,
            isSnoozedWithThreats = isSnoozedWithThreats,
            snoozeBadgeText = snoozeBadgeText,
            badgeColor = badgeColor,
            badgeTextColor = badgeTextColor,
            description = description,
            onClick = onClick,
            modifier = modifier
        )
    } else {
        EdgeRailRadarStatusBadgePill(
            targetCount = radarState.targets.size,
            isDisconnectError = isDisconnectError,
            isFastApproaching = isFastApproaching,
            isSnoozedWithThreats = isSnoozedWithThreats,
            snoozeBadgeText = snoozeBadgeText,
            badgeColor = badgeColor,
            badgeTextColor = badgeTextColor,
            description = description,
            pulseAlphaProvider = pulseAlphaProvider,
            onClick = onClick,
            modifier = modifier
        )
    }
}

@Composable
private fun FullScreenRadarStatusBadgePill(
    targetCount: Int,
    isDisconnectError: Boolean,
    isSnoozedWithThreats: Boolean,
    snoozeBadgeText: String?,
    badgeColor: Color,
    badgeTextColor: Color,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val capsuleShape = RoundedCornerShape(percent = 50)
    val countTextStyle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.ExtraBold,
        fontFeatureSettings = "tnum",
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    val snoozeTextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )

    // Accessible >= 48.dp touch target wrapping the compact stadium visual capsule (REQ-UI-2810.4)
    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = description }
            .testTag("RadarStatusBadge"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .shadow(elevation = 4.dp, shape = capsuleShape, clip = false)
                .clip(capsuleShape)
                .background(TTColor.RadarFullScreenMarkerScrim, capsuleShape)
                .padding(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .widthIn(min = 36.dp)
                    .heightIn(min = 32.dp)
                    .clip(capsuleShape)
                    .drawBehind {
                        drawRect(color = badgeColor)
                    }
                    .border(
                        width = 1.5.dp,
                        color = TTColor.RadarFullScreenMarkerInnerBorder,
                        shape = capsuleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                when {
                    isDisconnectError -> {
                        Icon(
                            painter = painterResource(R.drawable.ic_device_not_available),
                            contentDescription = stringResource(R.string.radar_overlay_disconnected),
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .size(18.dp),
                            tint = badgeTextColor
                        )
                    }
                    isSnoozedWithThreats -> {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$targetCount",
                                color = badgeTextColor,
                                style = countTextStyle,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.testTag("RadarStatusBadgeCount")
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(14.dp)
                                    .background(badgeTextColor.copy(alpha = 0.35f))
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_radar_bell_muted),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = badgeTextColor
                                )
                                if (snoozeBadgeText != null) {
                                    Text(
                                        text = snoozeBadgeText,
                                        color = badgeTextColor,
                                        style = snoozeTextStyle,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.testTag("RadarStatusBadgeSnooze")
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = "$targetCount",
                            color = badgeTextColor,
                            style = countTextStyle,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("RadarStatusBadgeCount")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EdgeRailRadarStatusBadgePill(
    targetCount: Int,
    isDisconnectError: Boolean,
    isFastApproaching: Boolean,
    isSnoozedWithThreats: Boolean,
    snoozeBadgeText: String?,
    badgeColor: Color,
    badgeTextColor: Color,
    description: String,
    pulseAlphaProvider: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val badgeShape = if (isSnoozedWithThreats) RoundedCornerShape(12.dp) else CircleShape
    val visualSizedModifier = when {
        isDisconnectError -> Modifier.size(24.dp)
        isSnoozedWithThreats -> Modifier.widthIn(min = 24.dp).heightIn(min = 38.dp)
        else -> Modifier.widthIn(min = 24.dp).heightIn(min = 24.dp)
    }
    val snoozeTextStyle = TextStyle(
        fontSize = 9.sp,
        lineHeight = 11.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    val countTextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = "tnum",
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )

    // Accessible >= 48.dp touch target wrapping the compact edge-rail visual pill (REQ-UI-2810.4)
    Box(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = description }
            .testTag("RadarStatusBadge"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = visualSizedModifier
                .clip(badgeShape)
                .drawBehind {
                    val alpha = if (isFastApproaching) pulseAlphaProvider() else 1.0f
                    drawRect(color = badgeColor.copy(alpha = alpha))
                }
                .then(
                    if (isSnoozedWithThreats) {
                        Modifier.border(
                            width = 1.dp,
                            color = TTColor.RadarFullScreenMarkerInnerBorder.copy(alpha = 0.7f),
                            shape = badgeShape
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
        when {
            isDisconnectError -> {
                Icon(
                    painter = painterResource(R.drawable.ic_device_not_available),
                    contentDescription = stringResource(R.string.radar_overlay_disconnected),
                    modifier = Modifier.size(16.dp),
                    tint = badgeTextColor
                )
            }
            isSnoozedWithThreats -> {
                Column(
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_radar_bell_muted),
                            contentDescription = null,
                            modifier = Modifier.size(10.dp),
                            tint = badgeTextColor
                        )
                        if (snoozeBadgeText != null) {
                            Text(
                                text = snoozeBadgeText,
                                color = badgeTextColor,
                                style = snoozeTextStyle,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.testTag("RadarStatusBadgeSnooze")
                            )
                        }
                    }
                    Text(
                        text = "$targetCount",
                        color = badgeTextColor,
                        style = countTextStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("RadarStatusBadgeCount")
                    )
                }
            }
            else -> {
                Text(
                    text = "$targetCount",
                    color = badgeTextColor,
                    style = countTextStyle,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .testTag("RadarStatusBadgeCount")
                )
            }
        }
        }
    }
}

@Preview(name = "Radar Status Badge - FullScreen & Rail Snoozed Light", showBackground = true)
@Composable
private fun PreviewRadarStatusBadgeSnoozedLight() {
    val pelotonApproaching = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.APPROACHING,
        targets = listOf(RadarTarget(targetId = 1, rangeMeters = 85f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)),
        audioSnoozeState = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isPelotonSyncActive = true)
    )
    val timedFast = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.FAST_APPROACHING,
        targets = listOf(
            RadarTarget(targetId = 1, rangeMeters = 45f, approachSpeedMps = 22f, threatLevel = ThreatLevel.FAST_APPROACHING),
            RadarTarget(targetId = 2, rangeMeters = 90f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING)
        ),
        audioSnoozeState = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.SNOOZE_15M, remainingSeconds = 900)
    )
    ATrainingTrackerTheme(darkTheme = false) {
        Surface {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadarStatusBadgePill(pelotonApproaching, isDisconnectError = false, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                RadarStatusBadgePill(timedFast, isDisconnectError = false, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                RadarStatusBadgePill(pelotonApproaching, isDisconnectError = false, isFullScreen = false, pulseAlphaProvider = { 1f }, onClick = {})
                RadarStatusBadgePill(timedFast, isDisconnectError = false, isFullScreen = false, pulseAlphaProvider = { 1f }, onClick = {})
            }
        }
    }
}

@Preview(
    name = "Radar Status Badge - FullScreen & Rail Snoozed Dark",
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    showBackground = true
)
@Composable
private fun PreviewRadarStatusBadgeSnoozedDark() {
    val urbanApproaching = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.APPROACHING,
        targets = listOf(RadarTarget(targetId = 1, rangeMeters = 60f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING)),
        audioSnoozeState = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.NONE, isUrbanMuteActive = true)
    )
    val fastOnlyThreat = RadarState(
        connectionState = RadarConnectionState.CONNECTED,
        overallThreatLevel = ThreatLevel.FAST_APPROACHING,
        targets = listOf(
            RadarTarget(targetId = 1, rangeMeters = 35f, approachSpeedMps = 24f, threatLevel = ThreatLevel.FAST_APPROACHING),
            RadarTarget(targetId = 2, rangeMeters = 80f, approachSpeedMps = 12f, threatLevel = ThreatLevel.APPROACHING),
            RadarTarget(targetId = 3, rangeMeters = 120f, approachSpeedMps = 10f, threatLevel = ThreatLevel.APPROACHING)
        ),
        audioSnoozeState = RadarAudioSnoozeState(isSnoozed = true, mode = RadarAudioSnoozeMode.FAST_ONLY)
    )
    ATrainingTrackerTheme(darkTheme = true) {
        Surface {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadarStatusBadgePill(urbanApproaching, isDisconnectError = false, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                RadarStatusBadgePill(fastOnlyThreat, isDisconnectError = false, isFullScreen = true, pulseAlphaProvider = { 1f }, onClick = {})
                RadarStatusBadgePill(urbanApproaching, isDisconnectError = false, isFullScreen = false, pulseAlphaProvider = { 1f }, onClick = {})
                RadarStatusBadgePill(fastOnlyThreat, isDisconnectError = false, isFullScreen = false, pulseAlphaProvider = { 1f }, onClick = {})
            }
        }
    }
}
