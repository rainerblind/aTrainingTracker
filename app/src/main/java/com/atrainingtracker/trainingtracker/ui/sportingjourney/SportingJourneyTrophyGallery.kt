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

package com.atrainingtracker.trainingtracker.ui.sportingjourney

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.TTColor

internal const val TROPHY_GRID_COLUMNS = 2

private const val TROPHY_CARD_RADIUS_DP = 12
private const val TROPHY_CARD_MIN_HEIGHT_DP = 148
private const val TROPHY_EMBLEM_SIZE_DP = 54
private const val TROPHY_EMBLEM_INNER_PAD_DP = 5
private const val TROPHY_RING_STROKE_DP = 4
private const val TROPHY_UNLOCKED_ICON_DP = 22
private const val TROPHY_LOCKED_ICON_DP = 22
private const val TROPHY_CHECK_BADGE_DP = 16
private const val TROPHY_TIER_PILL_RADIUS_DP = 6
private const val TROPHY_DETAIL_ICON_BOX_DP = 40
private const val TROPHY_DETAIL_ICON_DP = 22
private const val TROPHY_MAX_ICON_DP = 16
private const val TROPHY_PROGRESS_BAR_HEIGHT_DP = 5
private const val TROPHY_PROGRESS_BAR_RADIUS_DP = 3
private const val FULL_CIRCLE_DEGREES = 360f
private const val RING_START_ANGLE_DEGREES = -90f
private const val UNLOCKED_BORDER_ALPHA = 0.45f
private const val LOCKED_ICON_ALPHA = 0.72f
private const val DETAIL_DIVIDER_ALPHA = 0.25f
private const val ACCENT_TRACK_ALPHA = 0.22f
private const val SELECTED_BORDER_WIDTH_DP = 1.5f
private const val DEFAULT_BORDER_WIDTH_DP = 1f
private const val PREVIEW_EVEREST_FRACTION = 0.79f
private const val PREVIEW_WORLD_NEXT_FRACTION = 0.14f
private const val PREVIEW_WORLD_TIER = 2
private const val PREVIEW_WORLD_MAX_TIER = 6
private const val PREVIEW_PIONEER_MAX_TIER = 5
private const val PREVIEW_SAMPLE_WORKOUT_ID = 42L

/**
 * Exhaustive strongly-typed Material vector icon resolution for every [SportingBadgeType]
 * (`REQ-SPT-005.2`, `ATT-9841`). Zero string-ID lookups and zero generic fallback stars.
 */
internal fun resolveBadgeIcon(badgeType: SportingBadgeType): ImageVector = when (badgeType) {
    SportingBadgeType.CENTURY_RIDER -> Icons.AutoMirrored.Filled.DirectionsBike
    SportingBadgeType.EVEREST_CLUB -> Icons.Default.Terrain
    SportingBadgeType.DAWN_PATROL -> Icons.Default.WbSunny
    SportingBadgeType.MILLION_CRANKS -> Icons.Default.Repeat
    SportingBadgeType.PIONEER_ATHLETE -> Icons.Default.WorkspacePremium
    SportingBadgeType.LOCAL_LEGEND -> Icons.Default.Place
    SportingBadgeType.HUMAN_POWER_PLANT -> Icons.Default.Bolt
    SportingBadgeType.HALF_WAY_WORLD -> Icons.Default.Public
    SportingBadgeType.HALF_MARATHON_FINISHER -> Icons.AutoMirrored.Filled.DirectionsRun
    SportingBadgeType.MARATHON_FINISHER -> Icons.Default.Flag
    SportingBadgeType.CONSISTENCY_STREAK -> Icons.Default.LocalFireDepartment
    SportingBadgeType.RACE_COMPETITOR -> Icons.Default.SportsScore
    SportingBadgeType.PODIUM_TOP_TEN -> Icons.Default.EmojiEvents
    SportingBadgeType.EPIC_ADVENTURER -> Icons.Default.AutoAwesome
}

/**
 * Spacious 2-column Trophy Gallery with Material 3 unlocked medals, progressive multi-tier badges
 * and Canvas progress rings toward next tier/unlock, and interactive workout drill-down detail card
 * (`REQ-SPT-003`, `REQ-SPT-005`, `ATT-9841`, `ATT-10017`).
 */
@Composable
fun AchievementRoomSection(
    achievements: List<SportingAchievement>,
    onWorkoutClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = TTColor.resolveSportingJourneyPalette(MaterialTheme.colorScheme)
    var selectedBadge by remember(achievements) {
        mutableStateOf(achievements.firstOrNull { it.isUnlocked } ?: achievements.firstOrNull())
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("sporting_journey_trophy_gallery"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TrophyGalleryHeader(achievements = achievements, palette = palette)
        TrophyGalleryGrid(
            achievements = achievements,
            selectedBadgeId = selectedBadge?.id,
            palette = palette,
            onSelectBadge = { selectedBadge = it }
        )
        selectedBadge?.let { badge ->
            TrophyDetailCard(badge = badge, palette = palette, onWorkoutClick = onWorkoutClick)
        }
    }
}

@Composable
private fun TrophyGalleryHeader(
    achievements: List<SportingAchievement>,
    palette: TTColor.SportingJourneyPalette
) {
    val unlockedCount = achievements.count { it.isUnlocked }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_achievements_header"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_achievements_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.sporting_journey_achievements_count, unlockedCount, achievements.size),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = palette.accent
        )
        Text(
            text = stringResource(R.string.sporting_journey_achievements_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TrophyGalleryGrid(
    achievements: List<SportingAchievement>,
    selectedBadgeId: String?,
    palette: TTColor.SportingJourneyPalette,
    onSelectBadge: (SportingAchievement) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sporting_journey_trophy_grid"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        achievements.chunked(TROPHY_GRID_COLUMNS).forEachIndexed { rowIndex, rowBadges ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .testTag("trophy_grid_row_$rowIndex"),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rowBadges.forEach { badge ->
                    TrophyGalleryCard(
                        badge = badge,
                        isSelected = selectedBadgeId == badge.id,
                        palette = palette,
                        onClick = { onSelectBadge(badge) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
                repeat(TROPHY_GRID_COLUMNS - rowBadges.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

private data class TrophyCardColors(
    val container: androidx.compose.ui.graphics.Color,
    val border: androidx.compose.ui.graphics.Color,
    val title: androidx.compose.ui.graphics.Color,
    val caption: androidx.compose.ui.graphics.Color
)

@Composable
private fun resolveTrophyCardColors(
    unlocked: Boolean,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette
): TrophyCardColors = TrophyCardColors(
    container = when {
        unlocked && isSelected -> palette.accentContainer
        unlocked -> palette.cardSurface
        else -> palette.statSurface
    },
    border = when {
        isSelected -> palette.accent
        unlocked -> palette.accent.copy(alpha = UNLOCKED_BORDER_ALPHA)
        else -> palette.cardBorder
    },
    title = when {
        unlocked && isSelected -> palette.onAccentContainer
        unlocked -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    },
    caption = when {
        unlocked && isSelected -> palette.onAccentContainer
        unlocked -> palette.accent
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
)

@Composable
private fun TrophyGalleryCard(
    badge: SportingAchievement,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = resolveTrophyCardColors(badge.isUnlocked, isSelected, palette)
    val borderWidth = if (isSelected) SELECTED_BORDER_WIDTH_DP.dp else DEFAULT_BORDER_WIDTH_DP.dp
    val captionText = if (badge.isUnlocked) badge.subtitle else badge.progressLabel.ifBlank { badge.subtitle }

    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = TROPHY_CARD_MIN_HEIGHT_DP.dp)
            .testTag("trophy_card_${badge.id}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(TROPHY_CARD_RADIUS_DP.dp),
        color = colors.container,
        border = BorderStroke(borderWidth, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
        ) {
            if (badge.isUnlocked) {
                UnlockedTrophyEmblem(badge = badge, isSelected = isSelected, palette = palette)
            } else {
                LockedTrophyProgressRing(badge = badge, palette = palette)
            }
            if (badge.isUnlocked && badge.maxTierLevel > 1 && badge.tierBadgeLabel.isNotBlank()) {
                TrophyTierPill(badge.id, badge.tierBadgeLabel, isSelected, palette)
            }
            Text(
                text = badge.name,
                style = MaterialTheme.typography.titleSmall.copy(
                    hyphens = Hyphens.Auto,
                    lineBreak = LineBreak.Heading
                ),
                fontWeight = if (badge.isUnlocked) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = colors.title,
                modifier = Modifier.testTag("trophy_title_${badge.id}")
            )
            Text(
                text = captionText,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum", hyphens = Hyphens.Auto),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                color = colors.caption,
                modifier = Modifier.testTag("trophy_caption_${badge.id}")
            )
        }
    }
}

@Composable
private fun TrophyTierPill(
    badgeId: String,
    label: String,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette
) {
    val container = if (isSelected) palette.cardSurface else palette.accentContainer
    val content = if (isSelected) palette.accent else palette.onAccentContainer
    Surface(
        shape = RoundedCornerShape(TROPHY_TIER_PILL_RADIUS_DP.dp),
        color = container
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = content,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 2.dp)
                .testTag("trophy_tier_pill_$badgeId")
        )
    }
}

@Composable
private fun UnlockedTrophyEmblem(
    badge: SportingAchievement,
    isSelected: Boolean,
    palette: TTColor.SportingJourneyPalette
) {
    val emblemSurface = if (isSelected) palette.cardSurface else palette.accentContainer
    val iconTint = if (isSelected) palette.accent else palette.onAccentContainer
    val hasNextTierRing = badge.maxTierLevel > 1 && !badge.isMaxTier
    val nextFraction = badge.nextTierProgressFraction.coerceIn(0f, 1f)
    val trackColor = if (isSelected) {
        palette.onAccentContainer.copy(alpha = ACCENT_TRACK_ALPHA)
    } else {
        palette.progressTrack
    }
    val progressColor = if (isSelected) palette.onAccentContainer else palette.accent

    val boxModifier = Modifier
        .size(TROPHY_EMBLEM_SIZE_DP.dp)
        .testTag(if (hasNextTierRing) "trophy_next_tier_ring_${badge.id}" else "trophy_emblem_${badge.id}")
        .let { mod ->
            if (hasNextTierRing) {
                mod.semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(current = nextFraction, range = 0f..1f)
                }
            } else {
                mod
            }
        }

    Box(
        modifier = boxModifier,
        contentAlignment = Alignment.Center
    ) {
        if (hasNextTierRing) {
            TrophyNextTierCanvasRing(nextFraction, trackColor, progressColor)
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (hasNextTierRing) TROPHY_EMBLEM_INNER_PAD_DP.dp else 0.dp),
            shape = CircleShape,
            color = emblemSurface,
            border = if (hasNextTierRing) null else BorderStroke(SELECTED_BORDER_WIDTH_DP.dp, palette.accent)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = resolveBadgeIcon(badge.badgeType),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(TROPHY_UNLOCKED_ICON_DP.dp)
                )
            }
        }
        UnlockedEmblemCheckBadge(palette = palette, modifier = Modifier.align(Alignment.BottomEnd))
    }
}

@Composable
private fun UnlockedEmblemCheckBadge(
    palette: TTColor.SportingJourneyPalette,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.size(TROPHY_CHECK_BADGE_DP.dp),
        shape = CircleShape,
        color = palette.cardSurface
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun TrophyNextTierCanvasRing(
    fraction: Float,
    trackColor: androidx.compose.ui.graphics.Color,
    progressColor: androidx.compose.ui.graphics.Color
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokePx = TROPHY_RING_STROKE_DP.dp.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(size.width - strokePx, size.height - strokePx)
        val topLeft = Offset(inset, inset)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = FULL_CIRCLE_DEGREES,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
        if (fraction > 0f) {
            drawArc(
                color = progressColor,
                startAngle = RING_START_ANGLE_DEGREES,
                sweepAngle = fraction * FULL_CIRCLE_DEGREES,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun LockedTrophyProgressRing(
    badge: SportingAchievement,
    palette: TTColor.SportingJourneyPalette
) {
    val fraction = badge.progressFraction.coerceIn(0f, 1f)
    val trackColor = palette.progressTrack
    val progressColor = palette.accent

    Box(
        modifier = Modifier
            .size(TROPHY_EMBLEM_SIZE_DP.dp)
            .testTag("trophy_progress_ring_${badge.id}")
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(current = fraction, range = 0f..1f)
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = TROPHY_RING_STROKE_DP.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = FULL_CIRCLE_DEGREES,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            if (fraction > 0f) {
                drawArc(
                    color = progressColor,
                    startAngle = RING_START_ANGLE_DEGREES,
                    sweepAngle = fraction * FULL_CIRCLE_DEGREES,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        Icon(
            imageVector = resolveBadgeIcon(badge.badgeType),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = LOCKED_ICON_ALPHA),
            modifier = Modifier.size(TROPHY_LOCKED_ICON_DP.dp)
        )
    }
}

@Composable
private fun TrophyDetailCard(
    badge: SportingAchievement,
    palette: TTColor.SportingJourneyPalette,
    onWorkoutClick: (Long) -> Unit
) {
    val canDrillDown = badge.isUnlocked && badge.workoutId != null
    val containerColor = if (badge.isUnlocked) palette.accentContainer else palette.cardSurface
    val borderColor = if (badge.isUnlocked) palette.accent else palette.cardBorder

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trophy_detail_card")
            .clickable(enabled = canDrillDown) { badge.workoutId?.let(onWorkoutClick) },
        shape = RoundedCornerShape(TROPHY_CARD_RADIUS_DP.dp),
        color = containerColor,
        border = BorderStroke(DEFAULT_BORDER_WIDTH_DP.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TrophyDetailHeader(badge = badge, palette = palette, borderColor = borderColor)
            when {
                !badge.isUnlocked -> TrophyDetailProgressBar(
                    fraction = badge.progressFraction,
                    palette = palette,
                    onAccentContainer = false
                )
                badge.maxTierLevel > 1 && !badge.isMaxTier -> TrophyDetailNextTierSection(
                    badge = badge,
                    palette = palette
                )
                badge.maxTierLevel > 1 && badge.isMaxTier -> TrophyDetailMaxTierRow(
                    badge = badge,
                    palette = palette
                )
            }
            if (canDrillDown) {
                TrophyDetailWorkoutCta(palette = palette)
            }
        }
    }
}

@Composable
private fun TrophyDetailHeader(
    badge: SportingAchievement,
    palette: TTColor.SportingJourneyPalette,
    borderColor: androidx.compose.ui.graphics.Color
) {
    val primaryColor = if (badge.isUnlocked) palette.onAccentContainer else MaterialTheme.colorScheme.onSurface
    val secondaryColor = if (badge.isUnlocked) palette.onAccentContainer else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = if (badge.isUnlocked) palette.cardSurface else palette.statSurface,
            border = BorderStroke(DEFAULT_BORDER_WIDTH_DP.dp, borderColor),
            modifier = Modifier.size(TROPHY_DETAIL_ICON_BOX_DP.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = resolveBadgeIcon(badge.badgeType),
                    contentDescription = null,
                    tint = if (badge.isUnlocked) palette.accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(TROPHY_DETAIL_ICON_DP.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (badge.isUnlocked) badge.storyTitle else badge.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = primaryColor,
                modifier = Modifier.testTag("trophy_detail_title")
            )
            Text(
                text = badge.storyText,
                style = MaterialTheme.typography.bodySmall,
                color = secondaryColor,
                modifier = Modifier.testTag("trophy_detail_story")
            )
        }
    }
}

@Composable
private fun TrophyDetailNextTierSection(
    badge: SportingAchievement,
    palette: TTColor.SportingJourneyPalette
) {
    HorizontalDivider(color = palette.accent.copy(alpha = DETAIL_DIVIDER_ALPHA))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trophy_detail_next_tier"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (badge.nextTierTitle.isNotBlank()) {
            Text(
                text = stringResource(R.string.sporting_journey_badge_next_tier_label, badge.nextTierTitle),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = palette.onAccentContainer,
                modifier = Modifier.testTag("trophy_detail_next_tier_title")
            )
        }
        if (badge.nextTierProgressLabel.isNotBlank()) {
            Text(
                text = badge.nextTierProgressLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = palette.onAccentContainer,
                modifier = Modifier.testTag("trophy_detail_next_tier_progress")
            )
        }
        TrophyDetailProgressBar(
            fraction = badge.nextTierProgressFraction,
            palette = palette,
            onAccentContainer = true
        )
    }
}

@Composable
private fun TrophyDetailMaxTierRow(
    badge: SportingAchievement,
    palette: TTColor.SportingJourneyPalette
) {
    HorizontalDivider(color = palette.accent.copy(alpha = DETAIL_DIVIDER_ALPHA))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trophy_detail_max_tier"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.WorkspacePremium,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(TROPHY_MAX_ICON_DP.dp)
        )
        Text(
            text = stringResource(
                R.string.sporting_journey_badge_max_tier_reached,
                badge.tierLevel,
                badge.maxTierLevel
            ),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = palette.onAccentContainer
        )
    }
}

@Composable
private fun TrophyDetailWorkoutCta(palette: TTColor.SportingJourneyPalette) {
    HorizontalDivider(color = palette.accent.copy(alpha = DETAIL_DIVIDER_ALPHA))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trophy_detail_view_workout"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.sporting_journey_view_workout),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = palette.onAccentContainer,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = palette.onAccentContainer,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun TrophyDetailProgressBar(
    fraction: Float,
    palette: TTColor.SportingJourneyPalette,
    onAccentContainer: Boolean
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val trackColor = if (onAccentContainer) {
        palette.onAccentContainer.copy(alpha = ACCENT_TRACK_ALPHA)
    } else {
        palette.progressTrack
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(TROPHY_PROGRESS_BAR_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(TROPHY_PROGRESS_BAR_RADIUS_DP.dp))
            .background(trackColor)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(current = clamped, range = 0f..1f)
            }
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(TROPHY_PROGRESS_BAR_RADIUS_DP.dp))
                    .background(palette.accent)
            )
        }
    }
}

private fun previewTrophySample(): List<SportingAchievement> = listOf(
    SportingAchievement(
        id = SportingBadgeType.HALF_WAY_WORLD.id,
        emoji = "",
        name = "Around the World",
        subtitle = "1× Equator",
        isUnlocked = true,
        storyTitle = "Around the World — Unlocked!",
        storyText = "Covered 45,686 km (1.1× Earth's Equator).",
        badgeType = SportingBadgeType.HALF_WAY_WORLD,
        tierLevel = PREVIEW_WORLD_TIER,
        maxTierLevel = PREVIEW_WORLD_MAX_TIER,
        tierBadgeLabel = "Tier 2/6",
        nextTierTitle = "2× Around the World",
        nextTierProgressFraction = PREVIEW_WORLD_NEXT_FRACTION,
        nextTierProgressLabel = "14% · 34,465 km to go",
        isMaxTier = false
    ),
    SportingAchievement(
        id = SportingBadgeType.PIONEER_ATHLETE.id,
        emoji = "",
        name = "ANT+ & BLE Pioneer",
        subtitle = "15+ yr",
        isUnlocked = true,
        storyTitle = "Pioneer Athlete — Unlocked!",
        storyText = "Recorded over 5,600 days of sporting history with aTrainingTracker.",
        workoutId = PREVIEW_SAMPLE_WORKOUT_ID,
        badgeType = SportingBadgeType.PIONEER_ATHLETE,
        tierLevel = PREVIEW_PIONEER_MAX_TIER,
        maxTierLevel = PREVIEW_PIONEER_MAX_TIER,
        tierBadgeLabel = "Max 5/5",
        isMaxTier = true
    ),
    SportingAchievement(
        id = SportingBadgeType.EVEREST_CLUB.id,
        emoji = "",
        name = "Everest Club",
        subtitle = "8,848 m Ascent",
        isUnlocked = false,
        storyTitle = "Everest Club",
        storyText = "Progress: 79% · 1,848 m to go. Keep training to unlock!",
        badgeType = SportingBadgeType.EVEREST_CLUB,
        progressFraction = PREVIEW_EVEREST_FRACTION,
        progressLabel = "79% · 1,848 m to go",
        tierLevel = 0,
        maxTierLevel = PREVIEW_WORLD_MAX_TIER
    )
)

@Preview(name = "Trophy Gallery Light", showBackground = true, widthDp = 360)
@Composable
private fun TrophyGalleryLightPreview() {
    ATrainingTrackerTheme(darkTheme = false, amoled = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AchievementRoomSection(
                achievements = previewTrophySample(),
                onWorkoutClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Trophy Gallery Dark", showBackground = true, widthDp = 360)
@Composable
private fun TrophyGalleryDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AchievementRoomSection(
                achievements = previewTrophySample(),
                onWorkoutClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(name = "Trophy Gallery AMOLED", showBackground = true, widthDp = 360)
@Composable
private fun TrophyGalleryAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            AchievementRoomSection(
                achievements = previewTrophySample(),
                onWorkoutClick = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
