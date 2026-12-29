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

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme
import com.atrainingtracker.trainingtracker.ui.theme.safePainterResource

private const val TAG = "HealthConnectRationale"

/** Android 13 and lower Health Connect permissions rationale intent action (`REQ-SET-100.2`). */
const val ACTION_SHOW_HEALTH_CONNECT_PERMISSIONS_RATIONALE = "androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE"

/** Android 14+ Health Connect permission usage intent action (`REQ-SET-100.2`, API 26-safe literal). */
const val ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE = "android.intent.action.VIEW_PERMISSION_USAGE"

/** Android 14+ Health Connect permission usage category (`REQ-SET-100.2`). */
const val CATEGORY_HEALTH_CONNECT_PERMISSIONS = "android.intent.category.HEALTH_PERMISSIONS"

/**
 * Returns `true` when [intent] is an Android Health Connect permissions rationale or Android 14+
 * health permission usage launch request (`REQ-SET-100.2`).
 */
fun isHealthConnectRationaleIntent(intent: Intent?): Boolean = when (intent?.action) {
    ACTION_SHOW_HEALTH_CONNECT_PERMISSIONS_RATIONALE -> true
    ACTION_VIEW_HEALTH_CONNECT_PERMISSION_USAGE -> intent.hasCategory(CATEGORY_HEALTH_CONNECT_PERMISSIONS)
    else -> false
}

/**
 * Safely opens the hosted V5.0.0 Privacy Policy (`R.string.url_privacy`) in an external browser,
 * returning `true` when launched and `false` if no browser handler is available.
 */
fun openPrivacyPolicySafely(context: Context): Boolean {
    val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(context.getString(R.string.url_privacy))).apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return try {
        context.startActivity(browserIntent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "No browser available to open privacy policy: ${e.message}")
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "SecurityException opening privacy policy: ${e.message}")
        false
    }
}

/**
 * Material 3 modal bottom sheet presenting Android Health Connect read/write data-usage rationale,
 * local-first Limited Use compliance, and a direct link to the hosted Privacy Policy (`REQ-SET-100.2`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthConnectRationaleSheet(
    onOpenPrivacyPolicy: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppModalBottomSheet(
        title = stringResource(R.string.health_connect_rationale_title),
        iconPainter = safePainterResource(id = R.drawable.ic_health_connect, fallback = Icons.Default.Favorite),
        iconTint = Color.Unspecified,
        onDismissRequest = onDismiss,
        showCloseButton = true,
        modifier = modifier.semantics { testTag = "health_connect_rationale_sheet" },
        actions = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().semantics { testTag = "health_connect_rationale_close_button" }
            ) {
                Text(stringResource(R.string.close), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
    ) {
        HealthConnectRationaleBody(onOpenPrivacyPolicy = onOpenPrivacyPolicy)
    }
}

@Composable
internal fun HealthConnectRationaleBody(onOpenPrivacyPolicy: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.health_connect_rationale_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RationaleSection(
            heading = stringResource(R.string.health_connect_rationale_write_heading),
            body = stringResource(R.string.health_connect_rationale_write_body)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RationaleSection(
            heading = stringResource(R.string.health_connect_rationale_read_heading),
            body = stringResource(R.string.health_connect_rationale_read_body)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RationaleSection(
            heading = stringResource(R.string.health_connect_rationale_limited_use_heading),
            body = stringResource(R.string.health_connect_rationale_limited_use_body)
        )
        Button(
            onClick = onOpenPrivacyPolicy,
            modifier = Modifier.fillMaxWidth().semantics { testTag = "health_connect_rationale_open_policy_button" }
        ) {
            Text(
                text = stringResource(R.string.health_connect_rationale_open_privacy_policy),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RationaleSection(heading: String, body: String) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun HealthConnectRationaleBodyLightPreview() {
    ATrainingTrackerTheme {
        HealthConnectRationaleBody(onOpenPrivacyPolicy = {})
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HealthConnectRationaleBodyDarkPreview() {
    ATrainingTrackerTheme {
        HealthConnectRationaleBody(onOpenPrivacyPolicy = {})
    }
}
