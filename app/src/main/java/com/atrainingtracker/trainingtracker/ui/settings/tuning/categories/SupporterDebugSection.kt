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

package com.atrainingtracker.trainingtracker.ui.settings.tuning.categories

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvaluator
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvent
import com.atrainingtracker.trainingtracker.monetization.GarageStats
import com.atrainingtracker.trainingtracker.monetization.ProFeatureManager
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.monetization.SupporterTierOverride
import com.atrainingtracker.trainingtracker.settings.SettingsDataStore
import com.atrainingtracker.trainingtracker.ui.dialogs.FirstJubileeActionHelper
import com.atrainingtracker.trainingtracker.ui.dialogs.FirstJubileeCelebrationDialog
import com.atrainingtracker.trainingtracker.ui.settings.supporter.GarageUpgradeNudgeDialog
import kotlinx.coroutines.launch

private const val DEBUG_CARD_ALPHA = 0.5f
private const val DEBUG_SUBTITLE_ALPHA = 0.8f
private const val DEBUG_DIVIDER_ALPHA = 0.2f
private const val PREVIEW_JUBILEE_COUNT = 100
private const val GOLD_BIKES = 3
private const val GOLD_SHOES = 2
private const val GOLD_SENSORS = 5
private const val GOLD_POWER_METERS = 1
private const val DIAMOND_BIKES = 4
private const val DIAMOND_SHOES = 3
private const val DIAMOND_SENSORS = 8
private const val DIAMOND_POWER_METERS = 2

/**
 * Diagnostic Supporter Tier Override UI strictly compiled and exposed in BuildConfig.DEBUG (`REQ-SET-087.2`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupporterDebugSection() {
    if (!BuildConfig.DEBUG) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsDataStore = remember { SettingsDataStore.getInstance(context) }
    val currentOverride by settingsDataStore.supporterTierOverride.collectAsState(initial = SupporterTierOverride.AUTO)
    var showPreviewJubileeDialog by remember { mutableStateOf(false) }
    var showPreviewGoldGarageDialog by remember { mutableStateOf(false) }
    var showPreviewDiamondGarageDialog by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = DEBUG_CARD_ALPHA)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            SupporterTierOverrideControls(
                currentOverride = currentOverride,
                onSelectOverride = { override ->
                    scope.launch { settingsDataStore.setSupporterTierOverride(override) }
                }
            )
            SupporterJubileePreviewControls(onPreviewClick = { showPreviewJubileeDialog = true })
            SupporterGaragePreviewControls(
                onPreviewGold = { showPreviewGoldGarageDialog = true },
                onPreviewDiamond = { showPreviewDiamondGarageDialog = true },
                onResetFlags = {
                    scope.launch {
                        settingsDataStore.resetGarageNudgeFlags()
                        Toast.makeText(
                            context,
                            R.string.debug_garage_flags_reset_toast,
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
        }
    }

    SupporterDebugPreviewDialogs(
        context = context,
        showPreviewJubileeDialog = showPreviewJubileeDialog,
        showPreviewGoldGarageDialog = showPreviewGoldGarageDialog,
        showPreviewDiamondGarageDialog = showPreviewDiamondGarageDialog,
        onDismissJubilee = { showPreviewJubileeDialog = false },
        onDismissGold = { showPreviewGoldGarageDialog = false },
        onDismissDiamond = { showPreviewDiamondGarageDialog = false }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupporterTierOverrideControls(
    currentOverride: SupporterTierOverride,
    onSelectOverride: (SupporterTierOverride) -> Unit
) {
    Text(
        text = stringResource(R.string.debug_supporter_override_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onTertiaryContainer
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.debug_supporter_override_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = DEBUG_SUBTITLE_ALPHA)
    )
    Spacer(modifier = Modifier.height(10.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SupporterTierOverride.entries.forEach { override ->
            val isSelected = currentOverride == override
            FilterChip(
                selected = isSelected,
                onClick = { onSelectOverride(override) },
                label = {
                    Text(
                        text = override.name.removePrefix("FORCE_"),
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.tertiary,
                    selectedLabelColor = MaterialTheme.colorScheme.onTertiary
                )
            )
        }
    }
}

@Composable
private fun SupporterJubileePreviewControls(onPreviewClick: () -> Unit) {
    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = DEBUG_DIVIDER_ALPHA))
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = stringResource(R.string.debug_jubilee_preview_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onTertiaryContainer
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.debug_jubilee_preview_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = DEBUG_SUBTITLE_ALPHA)
    )
    Spacer(modifier = Modifier.height(10.dp))
    FilledTonalButton(onClick = onPreviewClick, modifier = Modifier.fillMaxWidth()) {
        Icon(imageVector = Icons.Filled.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text(text = stringResource(R.string.debug_jubilee_preview_button))
    }
}

@Composable
private fun SupporterGaragePreviewControls(
    onPreviewGold: () -> Unit,
    onPreviewDiamond: () -> Unit,
    onResetFlags: () -> Unit
) {
    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = DEBUG_DIVIDER_ALPHA))
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = stringResource(R.string.debug_garage_nudge_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onTertiaryContainer
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.debug_garage_nudge_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = DEBUG_SUBTITLE_ALPHA)
    )
    Spacer(modifier = Modifier.height(10.dp))
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = onPreviewGold, modifier = Modifier.fillMaxWidth()) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.DirectionsBike,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.debug_garage_preview_gold),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        FilledTonalButton(onClick = onPreviewDiamond, modifier = Modifier.fillMaxWidth()) {
            Icon(imageVector = Icons.Default.Diamond, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.debug_garage_preview_diamond),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    OutlinedButton(onClick = onResetFlags, modifier = Modifier.fillMaxWidth()) {
        Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text(text = stringResource(R.string.debug_garage_reset_flags))
    }
}

@Composable
private fun SupporterDebugPreviewDialogs(
    context: Context,
    showPreviewJubileeDialog: Boolean,
    showPreviewGoldGarageDialog: Boolean,
    showPreviewDiamondGarageDialog: Boolean,
    onDismissJubilee: () -> Unit,
    onDismissGold: () -> Unit,
    onDismissDiamond: () -> Unit
) {
    if (showPreviewJubileeDialog) {
        val proFeatureManager = remember { ProFeatureManager.getInstance(context) }
        val effectiveTier by proFeatureManager.effectiveTier.collectAsState()
        FirstJubileeCelebrationDialog(
            count = PREVIEW_JUBILEE_COUNT,
            sportName = stringResource(R.string.sport_types),
            supporterTier = effectiveTier,
            onRequestInAppReview = {
                onDismissJubilee()
                FirstJubileeActionHelper.launchInAppReviewOrStore(context)
            },
            onSendFeedbackEmail = {
                onDismissJubilee()
                FirstJubileeActionHelper.launchFeedbackEmail(context)
            },
            onNavigateToSupporter = onDismissJubilee,
            onDismiss = onDismissJubilee
        )
    }
    if (showPreviewGoldGarageDialog) {
        GarageUpgradeNudgeDialog(
            event = GarageNudgeEvent(
                league = GarageLeague.GOLD,
                stats = GarageStats(
                    bikeCount = GOLD_BIKES,
                    shoeCount = GOLD_SHOES,
                    sensorCount = GOLD_SENSORS,
                    powerMeterCount = GOLD_POWER_METERS
                ),
                recommendedPlanId = GarageNudgeEvaluator.PLAN_GOLD,
                currentTier = SupporterTier.SILVER
            ),
            onUpgrade = { onDismissGold() },
            onDismiss = onDismissGold
        )
    }
    if (showPreviewDiamondGarageDialog) {
        GarageUpgradeNudgeDialog(
            event = GarageNudgeEvent(
                league = GarageLeague.DIAMOND,
                stats = GarageStats(
                    bikeCount = DIAMOND_BIKES,
                    shoeCount = DIAMOND_SHOES,
                    sensorCount = DIAMOND_SENSORS,
                    powerMeterCount = DIAMOND_POWER_METERS
                ),
                recommendedPlanId = GarageNudgeEvaluator.PLAN_DIAMOND,
                currentTier = SupporterTier.GOLD
            ),
            onUpgrade = { onDismissDiamond() },
            onDismiss = onDismissDiamond
        )
    }
}
