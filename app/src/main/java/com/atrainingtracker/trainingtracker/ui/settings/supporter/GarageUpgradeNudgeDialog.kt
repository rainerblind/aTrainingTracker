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

package com.atrainingtracker.trainingtracker.ui.settings.supporter

import android.content.res.Configuration
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.GarageLeague
import com.atrainingtracker.trainingtracker.monetization.GarageNudgeEvent
import com.atrainingtracker.trainingtracker.monetization.GarageStats
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Humorous Material 3 N+1 Cyclist & Runner Garage Upgrade Dialog (`REQ-SET-088.5`, Rule 23).
 *
 * Displays dynamic fleet counts (bikes, shoes, sensors, power meters) and invites
 * the athlete to upgrade to the matching Supporter League with pre-selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GarageUpgradeNudgeDialog(
    event: GarageNudgeEvent,
    onUpgrade: (planId: String) -> Unit,
    onDismiss: () -> Unit
) {
    val isDiamond = event.league == GarageLeague.DIAMOND
    val titleRes = if (isDiamond) {
        R.string.garage_detector_dialog_title_diamond
    } else {
        R.string.garage_detector_dialog_title_gold
    }
    val upgradeButtonRes = if (isDiamond) {
        R.string.garage_detector_action_upgrade_diamond
    } else {
        R.string.garage_detector_action_upgrade_gold
    }
    val headerIcon = if (isDiamond) Icons.Default.Diamond else Icons.AutoMirrored.Filled.DirectionsBike

    AppModalBottomSheet(
        title = stringResource(titleRes),
        onDismissRequest = onDismiss,
        icon = headerIcon,
        actions = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.garage_detector_action_dismiss),
                    textAlign = TextAlign.Center
                )
            }
        }
    ) {
        Text(
            text = resolveGarageNudgeMessage(event),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = { onUpgrade(event.recommendedPlanId) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = headerIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(upgradeButtonRes))
        }
    }
}

@Composable
private fun resolveGarageNudgeMessage(event: GarageNudgeEvent): String {
    val currentTierName = stringResource(event.currentTier.titleRes)
    val messageRes = when {
        event.league == GarageLeague.DIAMOND && event.stats.isStravaSubscriber ->
            R.string.garage_detector_dialog_message_diamond_strava
        event.league == GarageLeague.DIAMOND ->
            R.string.garage_detector_dialog_message_diamond
        event.stats.isStravaSubscriber ->
            R.string.garage_detector_dialog_message_gold_strava
        else ->
            R.string.garage_detector_dialog_message_gold
    }
    return stringResource(
        messageRes,
        event.stats.bikeCount,
        event.stats.shoeCount,
        event.stats.sensorCount,
        event.stats.powerMeterCount,
        currentTierName
    )
}

@Preview(name = "GarageUpgradeNudgeDialog - Light", showBackground = true)
@Preview(name = "GarageUpgradeNudgeDialog - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun GarageUpgradeNudgeDialogPreview() {
    ATrainingTrackerTheme {
        Surface {
            Text(
                text = resolveGarageNudgeMessage(
                    GarageNudgeEvent(
                        league = GarageLeague.GOLD,
                        recommendedPlanId = "gold-yearly",
                        currentTier = SupporterTier.SILVER,
                        stats = GarageStats(
                            bikeCount = 3,
                            shoeCount = 2,
                            sensorCount = 5,
                            powerMeterCount = 2,
                            isStravaSubscriber = false
                        )
                    )
                ),
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
