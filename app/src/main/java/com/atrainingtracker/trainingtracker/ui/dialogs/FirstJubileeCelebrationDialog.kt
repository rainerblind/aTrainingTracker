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

package com.atrainingtracker.trainingtracker.ui.dialogs

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.monetization.SupporterTier
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private const val JUBILEE_LOG_TAG = "FirstJubileeAction"
private const val SUPPORTER_CARD_CONTAINER_ALPHA = 0.45f
private const val PREVIEW_MILESTONE_COUNT = 100

/**
 * Celebratory Material 3 dialog presented upon reaching the athlete's very first
 * workout milestone ever (e.g. 100th ride or run) (REQ-REV-003 / ATT-2308, ATT-5658).
 *
 * Features:
 * 1. Grounded celebratory milestone message.
 * 2. Section 1 (Top): Personal feedback email draft to Rainer.
 * 3. Section 2 (Middle): Google Play In-App Review launch with store URI fallback.
 * 4. Section 3 (Bottom): Appreciative supporter appeal note for Free-tier and Pioneer athletes
 *    (cleanly omitted when an active paid supporter tier is active).
 */
internal fun shouldShowPlayStoreReviewForTier(supporterTier: SupporterTier): Boolean =
    supporterTier != SupporterTier.OPEN_SOURCE

internal fun shouldShowFinancialSupportForTier(supporterTier: SupporterTier): Boolean =
    supporterTier == SupporterTier.FREE || supporterTier == SupporterTier.PIONEER

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstJubileeCelebrationDialog(
    count: Int,
    sportName: String,
    supporterTier: SupporterTier,
    onRequestInAppReview: () -> Unit,
    onSendFeedbackEmail: () -> Unit,
    onNavigateToSupporter: () -> Unit,
    onDismiss: () -> Unit
) {
    val showPlayStoreReview = shouldShowPlayStoreReviewForTier(supporterTier)
    val showFinancialSupport = shouldShowFinancialSupportForTier(supporterTier)

    AppModalBottomSheet(
        title = stringResource(R.string.jubilee_dialog_title, count, sportName),
        onDismissRequest = onDismiss,
        icon = Icons.Filled.EmojiEvents,
        actions = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.jubilee_action_dismiss),
                    textAlign = TextAlign.Center
                )
            }
        }
    ) {
        Text(
            text = stringResource(R.string.jubilee_dialog_message, count, sportName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        JubileeFeedbackSection(onSendFeedbackEmail = onSendFeedbackEmail)

        if (showPlayStoreReview) {
            JubileePlayStoreReviewSection(onRequestInAppReview = onRequestInAppReview)
        }

        if (showFinancialSupport) {
            JubileeSupporterAppealCard(onNavigateToSupporter = onNavigateToSupporter)
        }
    }
}

@Composable
private fun JubileeFeedbackSection(onSendFeedbackEmail: () -> Unit) {
    Text(
        text = stringResource(R.string.jubilee_email_feedback_prompt),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedButton(
        onClick = onSendFeedbackEmail,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.Filled.Email,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(text = stringResource(R.string.jubilee_action_email_feedback))
    }
}

@Composable
private fun JubileePlayStoreReviewSection(onRequestInAppReview: () -> Unit) {
    Text(
        text = stringResource(R.string.jubilee_review_prompt),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    Button(
        onClick = onRequestInAppReview,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(text = stringResource(R.string.jubilee_action_review))
    }
}

@Composable
private fun JubileeSupporterAppealCard(onNavigateToSupporter: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = SUPPORTER_CARD_CONTAINER_ALPHA)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.jubilee_supporter_appeal_title),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Text(
                text = stringResource(R.string.jubilee_supporter_appeal_message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            FilledTonalButton(
                onClick = onNavigateToSupporter,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Filled.VolunteerActivism,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(text = stringResource(R.string.jubilee_action_upgrade_pro))
            }
        }
    }
}

/**
 * Unwraps nested [ContextWrapper] instances (e.g. from Compose theming or dependency injection)
 * to locate the hosting [Activity], or returns null if not an Activity context.
 */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}

/**
 * Helper object managing Google Play In-App Review requests and feedback email dispatches.
 */
object FirstJubileeActionHelper {

    /**
     * Launches the official Google Play In-App Review flow (ReviewManager).
     * Falls back seamlessly to opening the app's Play Store page if unavailable, rejected,
     * running in BuildConfig.DEBUG, or completing without user UI interaction (< 300 ms).
     */
    @JvmStatic
    fun launchInAppReviewOrStore(context: Context) {
        val activity = context.findActivity()
        if (activity != null && (activity.isFinishing || activity.isDestroyed)) {
            return
        }
        val launchedInApp = !BuildConfig.DEBUG &&
            activity != null &&
            PlayInAppReviewLauncher.launch(activity) { openPlayStorePage(context) }
        if (!launchedInApp) {
            openPlayStorePage(context)
        }
    }

    /**
     * Fallback opening market://details?id=... or web Play Store URL.
     */
    @JvmStatic
    fun openPlayStorePage(context: Context) {
        val packageName = context.packageName
            .removeSuffix(".debug")
            .removeSuffix(".opensource")
        val marketUri = Uri.parse("market://details?id=$packageName")
        val intent = Intent(Intent.ACTION_VIEW, marketUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openPlayStoreWebFallback(context, packageName)
        } catch (_: SecurityException) {
            openPlayStoreWebFallback(context, packageName)
        }
    }

    private fun openPlayStoreWebFallback(context: Context, packageName: String) {
        val webUri = Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, webUri).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        } catch (_: ActivityNotFoundException) {
            // No browser available on device; fail gracefully without crashing
        } catch (_: SecurityException) {
            // Security restriction opening browser; fail gracefully without crashing
        }
    }

    /**
     * Launches an email draft to Rainer with pre-filled subject and version information.
     */
    @JvmStatic
    fun launchFeedbackEmail(context: Context) {
        val subject = "aTrainingTracker Feedback (${BuildConfig.VERSION_NAME})"
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:rainer.blind@gmail.com")
            putExtra(Intent.EXTRA_SUBJECT, subject)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(JUBILEE_LOG_TAG, "No email app available for jubilee feedback", e)
        } catch (e: SecurityException) {
            Log.w(JUBILEE_LOG_TAG, "Security error launching email app for jubilee feedback", e)
        }
    }
}

@Preview(name = "Jubilee Free - Light", showBackground = true)
@Preview(name = "Jubilee Free - Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FirstJubileeCelebrationDialogFreePreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        FirstJubileeCelebrationDialog(
            count = PREVIEW_MILESTONE_COUNT,
            sportName = "Bike",
            supporterTier = SupporterTier.FREE,
            onRequestInAppReview = {},
            onSendFeedbackEmail = {},
            onNavigateToSupporter = {},
            onDismiss = {}
        )
    }
}

@Preview(name = "Jubilee Gold - Light", showBackground = true)
@Composable
private fun FirstJubileeCelebrationDialogGoldPreview() {
    ATrainingTrackerTheme(setWindowColors = false) {
        FirstJubileeCelebrationDialog(
            count = PREVIEW_MILESTONE_COUNT,
            sportName = "Run",
            supporterTier = SupporterTier.GOLD,
            onRequestInAppReview = {},
            onSendFeedbackEmail = {},
            onNavigateToSupporter = {},
            onDismiss = {}
        )
    }
}

