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

package com.atrainingtracker.trainingtracker.ui.settings.healthconnect

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

@Composable
internal fun HealthConnectUnavailableBanner(sdkStatus: Int) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = if (sdkStatus == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
                stringResource(R.string.health_connect_update_required)
            } else {
                stringResource(R.string.health_connect_not_available)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
internal fun HealthConnectWorkoutSyncSection(
    syncEnabled: Boolean,
    hasPermissions: Boolean,
    lastSyncText: String,
    onCheckedChange: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.health_connect_sync_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.health_connect_sync_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = lastSyncText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = syncEnabled,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { testTag = "health_connect_sync_switch" }
            )
        }

        if (syncEnabled && !hasPermissions) {
            Text(
                text = stringResource(R.string.health_connect_permissions_needed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Button(
                onClick = onRequestPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.health_connect_grant_permissions_cta),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Unified recovery import section (HRV, resting heart rate, and sleep) with partial-grant resilience
 * (`REQ-SET-103.3`, `ATT-11027`):
 * - `3/3` granted: active toggle without warning chrome.
 * - `1..2/3` granted: active toggle + non-error hint + [OutlinedButton] to grant remaining permission(s).
 * - `0/3` granted while ON (externally revoked): error prompt + filled [Button] to re-grant permissions.
 */
@Composable
internal fun HealthConnectRecoveryImportSection(
    recoveryImportEnabled: Boolean,
    hasAnyPermissions: Boolean,
    hasAllPermissions: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.health_connect_hrv_import_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.health_connect_hrv_import_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = recoveryImportEnabled,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { testTag = "health_connect_hrv_switch" }
            )
        }

        if (recoveryImportEnabled && !hasAllPermissions) {
            HealthConnectRecoveryPermissionPrompt(
                hasAnyPermissions = hasAnyPermissions,
                onRequestPermissions = onRequestPermissions
            )
        }
    }
}

@Composable
private fun HealthConnectRecoveryPermissionPrompt(
    hasAnyPermissions: Boolean,
    onRequestPermissions: () -> Unit
) {
    if (!hasAnyPermissions) {
        Text(
            text = stringResource(R.string.health_connect_hrv_permissions_needed),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { testTag = "health_connect_recovery_error_prompt" }
        )
        Button(
            onClick = onRequestPermissions,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .semantics { testTag = "health_connect_recovery_permissions_button" }
        ) {
            Text(
                text = stringResource(R.string.health_connect_grant_permissions_cta),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Text(
            text = stringResource(R.string.health_connect_recovery_partial_permissions_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { testTag = "health_connect_recovery_partial_hint" }
        )
        OutlinedButton(
            onClick = onRequestPermissions,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .semantics { testTag = "health_connect_recovery_permissions_button" }
        ) {
            Text(
                text = stringResource(R.string.health_connect_grant_remaining_permissions_cta),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun HealthConnectMorningCheckExportSection(
    exportEnabled: Boolean,
    hasAllPermissions: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.health_connect_morning_check_export_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = stringResource(R.string.health_connect_morning_check_export_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = exportEnabled,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { testTag = "health_connect_morning_check_export_switch" }
            )
        }

        if (exportEnabled && !hasAllPermissions) {
            Text(
                text = stringResource(R.string.health_connect_morning_check_permissions_needed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Button(
                onClick = onRequestPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .semantics { testTag = "health_connect_morning_check_permissions_button" }
            ) {
                Text(
                    text = stringResource(R.string.health_connect_grant_permissions_cta),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun HealthConnectPrivacyRationaleButton(onShowRationale: () -> Unit) {
    OutlinedButton(
        onClick = onShowRationale,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .semantics { testTag = "health_connect_show_rationale_button" }
    ) {
        Icon(
            imageVector = Icons.Default.Shield,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.health_connect_privacy_info_cta),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun HealthConnectRecoveryImportPartialLightPreview() {
    ATrainingTrackerTheme {
        HealthConnectRecoveryImportSection(
            recoveryImportEnabled = true,
            hasAnyPermissions = true,
            hasAllPermissions = false,
            onCheckedChange = {},
            onRequestPermissions = {}
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HealthConnectRecoveryImportRevokedDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        HealthConnectRecoveryImportSection(
            recoveryImportEnabled = true,
            hasAnyPermissions = false,
            hasAllPermissions = false,
            onCheckedChange = {},
            onRequestPermissions = {}
        )
    }
}
