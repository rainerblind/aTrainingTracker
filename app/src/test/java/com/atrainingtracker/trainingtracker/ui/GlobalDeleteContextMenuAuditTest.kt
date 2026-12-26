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

package com.atrainingtracker.trainingtracker.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Architectural and structural AST/source audit test verifying universal
 * adherence to the delete-only long-press context menu standard (REQ-UI-061 / TST-UI-070.1).
 *
 * Invariants Enforced:
 * 1. Context menus on deletable list item cards SHALL anchor to `Alignment.TopStart`.
 * 2. Context menus SHALL use uniform offset `padding(start = 12.dp, top = 8.dp)`.
 * 3. Context menus SHALL strictly offer deletion (or documented lifecycle actions) and
 *    SHALL NOT introduce secondary actions such as "Show on Map" or "Edit".
 * 4. List cards SHALL NOT feature redundant 3-dots overflow buttons (`MoreVert`).
 */
class GlobalDeleteContextMenuAuditTest {

    private val cardFiles = listOf(
        "app/src/main/java/com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationCard.kt",
        "app/src/main/java/com/atrainingtracker/trainingtracker/ui/routes/RouteItem.kt",
        "app/src/main/java/com/atrainingtracker/trainingtracker/ui/equipment/EquipmentTabsScreen.kt",
        "app/src/main/java/com/atrainingtracker/banalservice/ui/sporttype/SportTypesTabsScreen.kt",
        "app/src/main/java/com/atrainingtracker/trainingtracker/ui/clusters/WorkoutClusterComponents.kt",
        "app/src/main/java/com/atrainingtracker/trainingtracker/ui/aftermath/workoutlist/WorkoutSummaryCompact.kt"
    )

    private fun resolveSourceFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Source file not found for audit: $relativePath")
    }

    @Test
    fun testAllCardContextMenusAnchorToTopStartWithStandardPadding() {
        for (relativePath in cardFiles) {
            val file = resolveSourceFile(relativePath)
            val content = file.readText()

            // 1. Must anchor to TopStart
            assertTrue(
                "File ${file.name} must anchor its context menu container to Alignment.TopStart per REQ-UI-061",
                content.contains(".align(Alignment.TopStart)")
            )

            // 2. Must apply standard start = 12.dp, top = 8.dp padding
            assertTrue(
                "File ${file.name} must specify padding(start = 12.dp, top = 8.dp) for context menu positioning per REQ-UI-061",
                content.contains("padding(start = 12.dp, top = 8.dp)")
            )

            // 3. Must NOT anchor to TopEnd
            assertFalse(
                "File ${file.name} must NOT anchor context menu to TopEnd",
                content.contains(".align(Alignment.TopEnd)") && content.contains("padding(end = 12.dp, top = 8.dp)")
            )
        }
    }

    @Test
    fun testKnownLocationCardDoesNotContainOverflowButtonOrSecondaryActions() {
        val cardFile = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationCard.kt")
        val screenFile = resolveSourceFile("app/src/main/java/com/atrainingtracker/trainingtracker/ui/knownlocations/KnownLocationsScreen.kt")
        val cardContent = cardFile.readText()
        val combinedContent = cardContent + "\n" + screenFile.readText()

        // Forbidden overflow icon button across split KnownLocations card & screen
        assertFalse(
            "KnownLocationCard / KnownLocationsScreen must not contain MoreVert overflow button",
            combinedContent.contains("Icons.Default.MoreVert") || combinedContent.contains("location_overflow_button_")
        )

        // Forbidden secondary actions in context menu across split KnownLocations card & screen
        assertFalse(
            "KnownLocationCard / KnownLocationsScreen must not contain 'Show on Map' context menu action",
            combinedContent.contains("location_show_on_map_action_")
        )
        assertFalse(
            "KnownLocationCard / KnownLocationsScreen must not contain 'Edit' context menu action",
            combinedContent.contains("location_edit_action_")
        )

        // Required delete action in KnownLocationCard
        assertTrue(
            "KnownLocationCard must contain 'location_delete_action_' test tag",
            cardContent.contains("location_delete_action_")
        )
    }

    @Test
    fun testDeletableListCardsContainDeleteAction() {
        for (relativePath in cardFiles) {
            val file = resolveSourceFile(relativePath)
            val content = file.readText()

            assertTrue(
                "File ${file.name} must offer delete functionality in its context menu",
                content.contains("R.string.delete") || content.contains("onDelete")
            )
        }
    }

    // -------------------------------------------------------------------------
    // REQ-UI-2807.3 / TST-UI-2807.3 (ATT-9799): App-Wide Destructive Dialog CTA Audit
    // -------------------------------------------------------------------------

    data class DestructiveDialogViolation(
        val filePath: String,
        val lineNumber: Int,
        val reason: String
    ) {
        override fun toString(): String = "$filePath:$lineNumber — $reason"
    }

    private fun findMainJavaDir(): File {
        val candidates = listOf(
            File("app/src/main/java"),
            File("src/main/java"),
            File("../app/src/main/java"),
            File("../src/main/java")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate app/src/main/java")
    }

    companion object {
        private val ALERT_DIALOG_CALL_REGEX = Regex("""\bAlertDialog\s*\(""")
        private val CONFIRM_BUTTON_PARAM_REGEX = Regex("""\bconfirmButton\s*=\s*\{""")
        private val DESTRUCTIVE_CONFIRM_SIGNAL_REGEX = Regex(
            """R\.string\.(?:delete\b|delete_lap_confirm\b|offline_maps_action_delete\b|crop_workout_confirm_action\b|strava_disconnect_dialog_confirm\b|workout_diagnostic_action_clear_warning\b|restore_backup\b|cluster_tuning_recalculate_button\b|reset_defaults_dialog_confirm\b)|colorScheme\.error\b"""
        )

        private fun findMatchingDelimiter(text: String, openIndex: Int, openCh: Char, closeCh: Char): Int {
            var depth = 0
            var i = openIndex
            while (i < text.length) {
                when (text[i]) {
                    openCh -> depth++
                    closeCh -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
                i++
            }
            return -1
        }

        internal fun findDestructiveDialogViolations(
            filePath: String,
            source: String
        ): List<DestructiveDialogViolation> {
            val violations = mutableListOf<DestructiveDialogViolation>()
            for (match in ALERT_DIALOG_CALL_REGEX.findAll(source)) {
                val openParen = source.indexOf('(', match.range.first)
                if (openParen < 0) continue
                val closeParen = findMatchingDelimiter(source, openParen, '(', ')')
                if (closeParen < 0) continue

                val dialogArgs = source.substring(openParen + 1, closeParen)
                val confirmMatch = CONFIRM_BUTTON_PARAM_REGEX.find(dialogArgs) ?: continue
                val openBrace = dialogArgs.indexOf('{', confirmMatch.range.first)
                if (openBrace < 0) continue
                val closeBrace = findMatchingDelimiter(dialogArgs, openBrace, '{', '}')
                if (closeBrace < 0) continue

                val confirmBody = dialogArgs.substring(openBrace + 1, closeBrace)
                val isDestructive = DESTRUCTIVE_CONFIRM_SIGNAL_REGEX.containsMatchIn(confirmBody) ||
                    confirmBody.contains("DestructiveConfirmButton")
                if (!isDestructive) continue

                val lineNumber = source.substring(0, match.range.first).count { it == '\n' } + 1
                if (!confirmBody.contains("AppDialogActions.DestructiveConfirmButton")) {
                    violations += DestructiveDialogViolation(
                        filePath = filePath,
                        lineNumber = lineNumber,
                        reason = "Destructive AlertDialog confirmButton must use AppDialogActions.DestructiveConfirmButton (REQ-UI-2807)"
                    )
                }
                if (!dialogArgs.contains("containerColor = MaterialTheme.colorScheme.surface") ||
                    !dialogArgs.contains("tonalElevation = 0.dp")
                ) {
                    violations += DestructiveDialogViolation(
                        filePath = filePath,
                        lineNumber = lineNumber,
                        reason = "Destructive AlertDialog must declare containerColor = MaterialTheme.colorScheme.surface and tonalElevation = 0.dp"
                    )
                }
            }
            return violations
        }
    }

    @Test
    fun testAllDestructiveConfirmationDialogsUseCanonicalDestructiveButton() {
        val mainJavaDir = findMainJavaDir()
        val violations = mutableListOf<DestructiveDialogViolation>()
        var auditedDestructiveDialogs = 0

        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .sortedBy { it.path }
            .forEach { file ->
                val relPath = file.relativeTo(mainJavaDir).invariantSeparatorsPath
                val source = file.readText()
                if (source.contains("AppDialogActions.DestructiveConfirmButton(")) {
                    auditedDestructiveDialogs += Regex("""AppDialogActions\.DestructiveConfirmButton\s*\(""").findAll(source).count()
                }
                violations += findDestructiveDialogViolations(relPath, source)
            }

        assertTrue(
            "Expected at least 14 canonical destructive dialog call sites across app/src/main/java/, found $auditedDestructiveDialogs",
            auditedDestructiveDialogs >= 14
        )
        assertTrue(
            "Found non-canonical destructive AlertDialog confirmation buttons (REQ-UI-2807, docs/design_guidelines.md §5.3):\n  " +
                violations.joinToString("\n  "),
            violations.isEmpty()
        )
    }

    @Test
    fun testDestructiveDialogAudit_negativeSelfTest_detectsPrimaryBlueAndAdHocErrorButtons() {
        val primaryBlueDelete = """
            @Composable
            fun BrokenDeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
                AlertDialog(
                    onDismissRequest = onDismiss,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    title = { Text("Delete") },
                    confirmButton = {
                        TextButton(onClick = onConfirm) {
                            Text(stringResource(R.string.delete))
                        }
                    },
                    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
                )
            }
        """.trimIndent()

        val adHocRedTextButton = """
            @Composable
            fun AdHocRedTextDeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
                AlertDialog(
                    onDismissRequest = onDismiss,
                    title = { Text("Delete") },
                    confirmButton = {
                        TextButton(
                            onClick = onConfirm,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(stringResource(R.string.delete))
                        }
                    },
                    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
                )
            }
        """.trimIndent()

        val v1 = findDestructiveDialogViolations("BrokenDeleteDialog.kt", primaryBlueDelete)
        assertFalse("Primary-blue TextButton delete dialog must fail audit", v1.isEmpty())

        val v2 = findDestructiveDialogViolations("AdHocRedTextDeleteDialog.kt", adHocRedTextButton)
        assertTrue("Ad-hoc red TextButton without surface/tonalElevation must report 2 violations, got $v2", v2.size == 2)
    }

    @Test
    fun testDestructiveDialogAudit_positiveSelfTest_canonicalAndNonDestructiveDialogsPass() {
        val compliant = """
            @Composable
            fun GoodDialogs(onConfirm: () -> Unit, onDismiss: () -> Unit) {
                AlertDialog(
                    onDismissRequest = onDismiss,
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    title = { Text("Delete item") },
                    confirmButton = {
                        AppDialogActions.DestructiveConfirmButton(
                            onClick = onConfirm,
                            text = stringResource(R.string.delete)
                        )
                    },
                    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
                )
                AlertDialog(
                    onDismissRequest = onDismiss,
                    title = { Text("Save") },
                    confirmButton = {
                        Button(onClick = onConfirm) { Text(stringResource(R.string.save)) }
                    }
                )
            }
        """.trimIndent()

        val violations = findDestructiveDialogViolations("GoodDialogs.kt", compliant)
        assertTrue("Canonical destructive dialog and non-destructive dialog must pass audit: $violations", violations.isEmpty())
    }
}
