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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.BuildConfig
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.tracker.DiagnosticCategory
import com.atrainingtracker.trainingtracker.tracker.WorkoutRecordingErrorCollector
import com.atrainingtracker.trainingtracker.ui.components.core.AppDialogActions
import com.atrainingtracker.trainingtracker.ui.components.core.AppModalBottomSheet
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private const val WORKOUT_DIAGNOSTIC_LOG_TAG = "WorkoutDiagnosticSheet"
private const val DIAGNOSTIC_CARD_ALPHA = 0.5f

/**
 * Actionable Material 3 diagnostic bottom sheet surfacing caught workout exceptions (REQ-TRK-053.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDiagnosticBottomSheet(
    recordingErrorsJson: String,
    workoutName: String,
    sportName: String,
    onClearWarning: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSendEmailReport: ((subject: String, body: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var showDetails by remember { mutableStateOf(false) }
    var showConfirmClearDialog by remember { mutableStateOf(false) }
    val (explanationText, emailSubject, emailBody) = rememberWorkoutDiagnosticStrings(
        context = context,
        workoutName = workoutName,
        sportName = sportName,
        recordingErrorsJson = recordingErrorsJson
    )

    AppModalBottomSheet(
        title = stringResource(R.string.workout_diagnostic_dialog_title),
        icon = Icons.Default.WarningAmber,
        onDismissRequest = onDismiss,
        modifier = modifier.testTag(WorkoutDiagnosticTestTags.SHEET),
        actions = {}
    ) {
        WorkoutDiagnosticSheetBody(
            explanationText = explanationText,
            emailBody = emailBody,
            showDetails = showDetails,
            onToggleDetails = { showDetails = !showDetails },
            onCopyDetails = {
                clipboardManager.setText(AnnotatedString(emailBody))
                Toast.makeText(context, R.string.workout_diagnostic_copied_toast, Toast.LENGTH_SHORT).show()
            },
            onSendEmail = {
                if (onSendEmailReport != null) {
                    onSendEmailReport(emailSubject, emailBody)
                } else {
                    launchEmailIntent(context, emailSubject, emailBody)
                }
            },
            onRequestClearWarning = { showConfirmClearDialog = true }
        )
    }

    if (showConfirmClearDialog) {
        WorkoutDiagnosticClearConfirmDialog(
            onConfirm = {
                showConfirmClearDialog = false
                onClearWarning()
                onDismiss()
            },
            onDismiss = { showConfirmClearDialog = false }
        )
    }
}

@Composable
private fun rememberWorkoutDiagnosticStrings(
    context: Context,
    workoutName: String,
    sportName: String,
    recordingErrorsJson: String
): Triple<String, String, String> {
    val entries = remember(recordingErrorsJson) {
        WorkoutRecordingErrorCollector.fromJson(recordingErrorsJson)
    }
    val category = remember(entries) {
        WorkoutRecordingErrorCollector.resolvePrimaryCauseCategory(entries)
    }
    val explanationText = resolveDiagnosticExplanation(category)
    val emailSubject = stringResource(R.string.workout_diagnostic_email_subject, BuildConfig.VERSION_NAME)
    val emailBody = remember(context, workoutName, sportName, recordingErrorsJson) {
        WorkoutRecordingErrorCollector.formatEmailBody(
            context = context,
            workoutName = workoutName,
            sportName = sportName,
            recordingErrorsJson = recordingErrorsJson
        )
    }
    return Triple(explanationText, emailSubject, emailBody)
}

@Composable
private fun resolveDiagnosticExplanation(category: DiagnosticCategory): String = when (category) {
    DiagnosticCategory.STORAGE_FULL -> stringResource(R.string.workout_diagnostic_explanation_storage_full)
    DiagnosticCategory.SAMPLE_WRITE -> stringResource(R.string.workout_diagnostic_explanation_sample_write)
    DiagnosticCategory.FINALIZE -> stringResource(R.string.workout_diagnostic_explanation_finalize)
    DiagnosticCategory.GENERIC -> stringResource(R.string.workout_diagnostic_explanation_generic)
}

@Composable
internal fun WorkoutDiagnosticSheetBody(
    explanationText: String,
    emailBody: String,
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onCopyDetails: () -> Unit,
    onSendEmail: () -> Unit,
    onRequestClearWarning: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WorkoutDiagnosticExplanationCard(explanationText = explanationText)

        WorkoutDiagnosticTechnicalDetailsCard(
            emailBody = emailBody,
            showDetails = showDetails,
            onToggleDetails = onToggleDetails,
            onCopyDetails = onCopyDetails
        )

        Button(
            onClick = onSendEmail,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(WorkoutDiagnosticTestTags.EMAIL_BUTTON)
        ) {
            Icon(
                imageVector = Icons.Default.Email,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(text = stringResource(R.string.workout_diagnostic_action_send_email))
        }

        OutlinedButton(
            onClick = onRequestClearWarning,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(WorkoutDiagnosticTestTags.CLEAR_BUTTON)
        ) {
            Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = stringResource(R.string.workout_diagnostic_action_clear_warning),
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun WorkoutDiagnosticExplanationCard(explanationText: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = DIAGNOSTIC_CARD_ALPHA),
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(WorkoutDiagnosticTestTags.EXPLANATION)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = explanationText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun WorkoutDiagnosticTechnicalDetailsCard(
    emailBody: String,
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onCopyDetails: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = DIAGNOSTIC_CARD_ALPHA),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            WorkoutDiagnosticDetailsHeader(
                showDetails = showDetails,
                onToggleDetails = onToggleDetails,
                onCopyDetails = onCopyDetails
            )
            AnimatedVisibility(visible = showDetails) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState())
                        .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = emailBody,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkoutDiagnosticDetailsHeader(
    showDetails: Boolean,
    onToggleDetails: () -> Unit,
    onCopyDetails: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onToggleDetails)
            .testTag(WorkoutDiagnosticTestTags.DETAILS_TOGGLE),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.workout_diagnostic_technical_details_title),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onCopyDetails,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(WorkoutDiagnosticTestTags.COPY_BUTTON)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.workout_diagnostic_action_copy),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            val chevron = if (showDetails) {
                Icons.Default.KeyboardArrowUp
            } else {
                Icons.Default.KeyboardArrowDown
            }
            Icon(
                imageVector = chevron,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun WorkoutDiagnosticClearConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = { Text(stringResource(R.string.workout_diagnostic_clear_confirm_title)) },
        text = { Text(stringResource(R.string.workout_diagnostic_clear_confirm_message)) },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirm,
                modifier = Modifier.testTag(WorkoutDiagnosticTestTags.CONFIRM_CLEAR),
                text = stringResource(R.string.workout_diagnostic_action_clear_warning)
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}

private fun launchEmailIntent(context: Context, subject: String, body: String) {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:rainer.blind@gmail.com")
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w(WORKOUT_DIAGNOSTIC_LOG_TAG, "No email app installed to send diagnostic report", e)
        Toast.makeText(
            context,
            context.getString(R.string.workout_diagnostic_no_email_app),
            Toast.LENGTH_SHORT
        ).show()
    } catch (e: SecurityException) {
        Log.w(WORKOUT_DIAGNOSTIC_LOG_TAG, "Unable to launch email app for diagnostic report", e)
        Toast.makeText(
            context,
            context.getString(R.string.workout_diagnostic_no_email_app),
            Toast.LENGTH_SHORT
        ).show()
    }
}

@Preview(showBackground = true, name = "Workout Diagnostic Body - Light")
@Composable
private fun PreviewWorkoutDiagnosticBodyLight() {
    ATrainingTrackerTheme(setWindowColors = false) {
        Surface {
            WorkoutDiagnosticSheetBody(
                explanationText = "A sample write error occurred while recording this workout.",
                emailBody = "SQLiteFullException: database or disk is full",
                showDetails = true,
                onToggleDetails = {},
                onCopyDetails = {},
                onSendEmail = {},
                onRequestClearWarning = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Workout Diagnostic Body - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewWorkoutDiagnosticBodyDark() {
    ATrainingTrackerTheme(darkTheme = true, setWindowColors = false) {
        Surface {
            WorkoutDiagnosticSheetBody(
                explanationText = "A sample write error occurred while recording this workout.",
                emailBody = "SQLiteFullException: database or disk is full",
                showDetails = false,
                onToggleDetails = {},
                onCopyDetails = {},
                onSendEmail = {},
                onRequestClearWarning = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}

