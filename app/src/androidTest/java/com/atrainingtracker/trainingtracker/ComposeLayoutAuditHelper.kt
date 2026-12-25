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

package com.atrainingtracker.trainingtracker

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.view.WindowInsetsCompat
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.database.LapsDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager.WorkoutSummaries
import org.junit.Assert.assertTrue
import java.io.File
import java.io.FileOutputStream

/**
 * Shared real-device Compose semantics layout audit, synthetic multi-sensor workout seeding,
 * and Rule 8.5 screenshot capture helper for `app/src/androidTest/` (`REQ-TST-005.3`, `TST-TST-005.3`).
 */
internal object ComposeLayoutAuditHelper {

    data class LayoutViolation(
        val kind: String,
        val screenLabel: String,
        val detail: String
    )

    /**
     * Audits every active Compose root semantics tree for:
     * 1. Non-zero root layout bounds.
     * 2. Mid-word / single-letter orphan wrapping on rendered text nodes.
     * 3. Horizontal clipping / out-of-bounds escape (excluding children of horizontally scrollable containers).
     * 4. Status-bar overlap on visible text nodes when [statusBarTopPx] > 0.
     */
    fun assertComposeScreenHealthy(
        composeRule: ComposeTestRule,
        screenLabel: String,
        statusBarTopPx: Int = 0,
        boundsTolerancePx: Float = 4f
    ) {
        composeRule.waitForIdle()
        val roots = composeRule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("[$screenLabel] Expected at least one Compose semantics root", roots.isNotEmpty())

        val violations = mutableListOf<LayoutViolation>()
        var auditedTextNodes = 0

        for (root in roots) {
            val rootBounds = root.boundsInRoot
            if (rootBounds.width <= 0f || rootBounds.height <= 0f) {
                continue
            }
            val isFullWindowRoot = statusBarTopPx > 0 && rootBounds.top <= 1f && rootBounds.height > statusBarTopPx * 3
            visitNode(
                node = root,
                rootWidth = rootBounds.width,
                rootHeight = rootBounds.height,
                inHorizontalScroll = false,
                statusBarTopPx = if (isFullWindowRoot) statusBarTopPx else 0,
                boundsTolerancePx = boundsTolerancePx,
                screenLabel = screenLabel,
                violations = violations,
                onTextAudited = { auditedTextNodes++ }
            )
        }

        assertTrue(
            "[$screenLabel] Expected visible Compose text nodes to render (audited=$auditedTextNodes)",
            auditedTextNodes > 0
        )
        assertTrue(
            "[$screenLabel] Found ${violations.size} Compose layout defect(s):\n" +
                violations.joinToString("\n") { " - [${it.kind}] ${it.detail}" },
            violations.isEmpty()
        )
    }

    private fun visitNode(
        node: SemanticsNode,
        rootWidth: Float,
        rootHeight: Float,
        inHorizontalScroll: Boolean,
        statusBarTopPx: Int,
        boundsTolerancePx: Float,
        screenLabel: String,
        violations: MutableList<LayoutViolation>,
        onTextAudited: () -> Unit
    ) {
        val hasHScroll = inHorizontalScroll ||
            node.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null

        val bounds = node.boundsInRoot
        // Exclude nodes completely outside the horizontal or vertical viewport (e.g. closed ModalNavigationDrawer
        // off-screen at x < 0 or off-screen HorizontalPager pages), while keeping any partially clipped node.
        val isVisibleInViewport = bounds.width > 0f &&
            bounds.height > 0f &&
            bounds.bottom > 0f &&
            bounds.top < rootHeight &&
            bounds.right > 0f &&
            bounds.left < rootWidth

        val textLayoutAction = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
        if (textLayoutAction != null && isVisibleInViewport) {
            val layouts = mutableListOf<TextLayoutResult>()
            val ok = textLayoutAction.invoke(layouts)
            if (ok && layouts.isNotEmpty()) {
                val layout = layouts.first()
                val text = layout.layoutInput.text.text
                if (text.isNotBlank()) {
                    onTextAudited()
                    checkMidWordAndOrphanWrap(layout, text, screenLabel, violations)
                    if (!hasHScroll) {
                        if (bounds.left < -boundsTolerancePx || bounds.right > rootWidth + boundsTolerancePx) {
                            violations.add(
                                LayoutViolation(
                                    kind = "HORIZONTAL_CLIP",
                                    screenLabel = screenLabel,
                                    detail = "Text '${text.take(40)}' bounds=[${bounds.left.toInt()}..${bounds.right.toInt()}] exceed rootWidth=${rootWidth.toInt()}"
                                )
                            )
                        }
                    }
                    if (statusBarTopPx > 0 && bounds.top >= 0f && bounds.top < statusBarTopPx - boundsTolerancePx) {
                        violations.add(
                            LayoutViolation(
                                kind = "STATUS_BAR_OVERLAP",
                                screenLabel = screenLabel,
                                detail = "Text '${text.take(40)}' top=${bounds.top.toInt()}px overlaps statusBar=${statusBarTopPx}px"
                            )
                        )
                    }
                }
            }
        }

        for (child in node.children) {
            visitNode(
                node = child,
                rootWidth = rootWidth,
                rootHeight = rootHeight,
                inHorizontalScroll = hasHScroll,
                statusBarTopPx = statusBarTopPx,
                boundsTolerancePx = boundsTolerancePx,
                screenLabel = screenLabel,
                violations = violations,
                onTextAudited = onTextAudited
            )
        }
    }

    private fun checkMidWordAndOrphanWrap(
        layout: TextLayoutResult,
        text: String,
        screenLabel: String,
        violations: MutableList<LayoutViolation>
    ) {
        if (layout.lineCount < 2) return
        for (lineIdx in 0 until layout.lineCount - 1) {
            val lineEnd = layout.getLineEnd(lineIdx, visibleEnd = true)
            val nextStart = layout.getLineStart(lineIdx + 1)
            if (lineEnd == nextStart && lineEnd > 0 && lineEnd < text.length) {
                val prevChar = text[lineEnd - 1]
                val nextChar = text[lineEnd]
                if (prevChar.isLetter() && nextChar.isLetter()) {
                    val prevLine = text.substring(layout.getLineStart(lineIdx), lineEnd)
                    val nextLineEnd = layout.getLineEnd(lineIdx + 1, visibleEnd = true).coerceAtMost(text.length)
                    val nextLine = text.substring(nextStart, nextLineEnd)
                    violations.add(
                        LayoutViolation(
                            kind = "MID_WORD_WRAP",
                            screenLabel = screenLabel,
                            detail = "Mid-word/orphan break in '${text.take(60)}': '$prevLine' / '$nextLine'"
                        )
                    )
                    return
                }
            }
        }
    }

    /**
     * Returns true once at least one visible non-blank text node is rendered across active Compose roots.
     */
    fun hasVisibleTextNodes(composeRule: ComposeTestRule): Boolean {
        val roots = runCatching {
            composeRule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        }.getOrDefault(emptyList())
        for (root in roots) {
            val rootBounds = root.boundsInRoot
            if (rootBounds.width <= 0f || rootBounds.height <= 0f) continue
            if (containsVisibleText(root, rootBounds.width, rootBounds.height)) {
                return true
            }
        }
        return false
    }

    private fun containsVisibleText(node: SemanticsNode, rootWidth: Float, rootHeight: Float): Boolean {
        val bounds = node.boundsInRoot
        val visible = bounds.width > 0f &&
            bounds.height > 0f &&
            bounds.bottom > 0f &&
            bounds.top < rootHeight &&
            bounds.right > 0f &&
            bounds.left < rootWidth
        if (visible) {
            val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action
            if (action != null) {
                val out = mutableListOf<TextLayoutResult>()
                if (action.invoke(out) && out.isNotEmpty() && out.first().layoutInput.text.text.isNotBlank()) {
                    return true
                }
            }
        }
        return node.children.any { containsVisibleText(it, rootWidth, rootHeight) }
    }

    fun resolveStatusBarTopPx(activity: Activity): Int {
        val insets = activity.window?.decorView?.rootWindowInsets ?: return 0
        return WindowInsetsCompat.toWindowInsetsCompat(insets)
            .getInsets(WindowInsetsCompat.Type.statusBars())
            .top
    }

    /**
     * Seeds a realistic multi-sensor bike workout (GPS track, elevation, HR, power, cadence, speed,
     * 2 laps, race & epic flags) directly into SQLite for Workout Detail / Races & Epics / Lap Editing tests.
     */
    fun seedMultiSensorBikeWorkout(context: Context, fileBaseName: String): Long {
        val summariesDb = WorkoutSummariesDatabaseManager.getInstance(context).database
        val workoutId = summariesDb.insertOrThrow(WorkoutSummaries.TABLE, null, ContentValues().apply {
            put(WorkoutSummaries.WORKOUT_NAME, "ATT-9922 Alpine Tempo Race")
            put(WorkoutSummaries.DESCRIPTION, "Instrumented multi-locale telemetry & lap fixture")
            put(WorkoutSummaries.FILE_BASE_NAME, fileBaseName)
            put(WorkoutSummaries.SPORT_ID, 3L)
            put(WorkoutSummaries.B_SPORT, BSportType.BIKE.name)
            put(WorkoutSummaries.TIME_START, "2026-11-30 09:30:00")
            put(WorkoutSummaries.TIME_ACTIVE_s, 1200)
            put(WorkoutSummaries.TIME_TOTAL_s, 1200)
            put(WorkoutSummaries.DISTANCE_TOTAL_m, 10_000.0)
            put(WorkoutSummaries.SPEED_AVERAGE_mps, 8.33)
            put(WorkoutSummaries.ASCENDING, 145.0)
            put(WorkoutSummaries.DESCENDING, 130.0)
            put(WorkoutSummaries.LAPS, 2)
            put(WorkoutSummaries.RACE, 1)
            put(WorkoutSummaries.EPIC, 1)
            put(WorkoutSummaries.GC_DATA, "-GDHAPCSN")
            put(WorkoutSummaries.BOUND_MIN_LAT, 48.1350)
            put(WorkoutSummaries.BOUND_MAX_LAT, 48.1450)
            put(WorkoutSummaries.BOUND_MIN_LNG, 11.5740)
            put(WorkoutSummaries.BOUND_MAX_LNG, 11.5860)
            put(WorkoutSummaries.FINISHED, 1)
        })

        val samplesMgr = WorkoutSamplesDatabaseManager.getInstance(context)
        val sensors = listOf(
            SensorType.TIME_TOTAL,
            SensorType.TIME_ACTIVE,
            SensorType.DISTANCE_m,
            SensorType.SPEED_mps,
            SensorType.ALTITUDE,
            SensorType.LATITUDE,
            SensorType.LONGITUDE,
            SensorType.HR,
            SensorType.POWER,
            SensorType.CADENCE,
            SensorType.LAP_NR
        )
        samplesMgr.createNewTable(fileBaseName, sensors)
        val samplesDb = samplesMgr.database
        val table = WorkoutSamplesDatabaseManager.getTableName(fileBaseName)
        for (i in 0 until 20) {
            samplesDb.insertOrThrow(table, null, ContentValues().apply {
                put(SensorType.TIME_TOTAL.name, i * 60)
                put(SensorType.TIME_ACTIVE.name, i * 60)
                put(SensorType.DISTANCE_m.name, i * 500.0)
                put(SensorType.SPEED_mps.name, 7.8 + (i % 4) * 0.4)
                put(SensorType.ALTITUDE.name, 510.0 + i * 7.5)
                put(SensorType.LATITUDE.name, 48.1355 + i * 0.00045)
                put(SensorType.LONGITUDE.name, 11.5750 + i * 0.00050)
                put(SensorType.HR.name, 142 + i)
                put(SensorType.POWER.name, 215 + (i % 5) * 15)
                put(SensorType.CADENCE.name, 86 + (i % 3) * 2)
                put(SensorType.LAP_NR.name, if (i < 10) 1 else 2)
            })
        }

        val lapsMgr = LapsDatabaseManager.getInstance(context)
        lapsMgr.saveLap(workoutId, 1L, "2026-11-30 09:30:00", 600, 5000.0, 8.33, "Climb Lap 1", "Opening tempo")
        lapsMgr.saveLap(workoutId, 2L, "2026-11-30 09:40:00", 600, 5000.0, 8.33, "Finish Lap 2", "Final push")
        return workoutId
    }

    fun captureScreenshot(instrumentation: Instrumentation, context: Context, fileName: String): File {
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) {
            "uiAutomation.takeScreenshot() returned null for $fileName"
        }
        val outFile = File(context.cacheDir, fileName)
        try {
            FileOutputStream(outFile).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    "Failed to compress PNG screenshot for $fileName"
                }
            }
        } finally {
            bitmap.recycle()
        }
        return outFile
    }
}
