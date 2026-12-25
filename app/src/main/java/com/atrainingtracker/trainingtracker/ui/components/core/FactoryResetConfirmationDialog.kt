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

package com.atrainingtracker.trainingtracker.ui.components.core

import android.content.res.Configuration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

/**
 * Shared canonical red destructive confirmation dialog for factory-reset actions across
 * settings screens (Advanced Settings, Auto-Pause, HRV DFA a1 thresholds), adhering to
 * `REQ-UI-2807`, `REQ-SET-157.3`, and `docs/design_guidelines.md` §5.3 (`surface` container,
 * `0.dp` tonal elevation, borderless red [AppDialogActions.DestructiveConfirmButton], neutral
 * Cancel [TextButton]).
 */
@Composable
fun FactoryResetConfirmationDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = stringResource(R.string.reset_defaults_dialog_confirm)
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        title = {
            Text(text = title)
        },
        text = {
            Text(text = message)
        },
        confirmButton = {
            AppDialogActions.DestructiveConfirmButton(
                onClick = onConfirm,
                text = confirmText,
                modifier = Modifier.testTag("factory_reset_confirm_button")
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("factory_reset_cancel_button")
            ) {
                Text(text = stringResource(R.string.Cancel))
            }
        }
    )
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Composable
private fun FactoryResetConfirmationDialogLightPreview() {
    ATrainingTrackerTheme(darkTheme = false) {
        FactoryResetConfirmationDialog(
            title = "Reset Expert Settings?",
            message = "All Expert Settings will be restored to factory defaults.",
            onConfirm = {},
            onDismiss = {},
            confirmText = "Reset"
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FactoryResetConfirmationDialogDarkPreview() {
    ATrainingTrackerTheme(darkTheme = true) {
        FactoryResetConfirmationDialog(
            title = "Reset Auto-Pause Settings?",
            message = "Auto-Pause settings for Bike will be restored to factory defaults.",
            onConfirm = {},
            onDismiss = {},
            confirmText = "Reset"
        )
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FactoryResetConfirmationDialogAmoledPreview() {
    ATrainingTrackerTheme(darkTheme = true, amoled = true) {
        FactoryResetConfirmationDialog(
            title = "Reset HRV Thresholds?",
            message = "Your custom HRV DFA α1 thresholds (T1 and T2) will be restored " +
                "to factory defaults (0.75 / 0.50).",
            onConfirm = {},
            onDismiss = {},
            confirmText = "Reset"
        )
    }
}
