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

package com.atrainingtracker.trainingtracker.build

import org.junit.Assert

/**
 * Shared one-directional upper-bound evaluator (`actual <= baseline`) for architectural and
 * test-hygiene burn-down baselines (ATT-10515, C50-05/G50-05).
 *
 * Fails deterministically on net-new unallowlisted violations (`detected - baseline`) or ceiling
 * breaches, while passing with an `INFO` ratchet suggestion when burn-down improvements reduce
 * `actual` below `baseline`.
 */
internal object AuditBaselineRatchet {

    data class Evaluation(
        val passed: Boolean,
        val failureMessage: String? = null,
        val ratchetInfo: String? = null,
        val advisoryWarning: String? = null
    )

    fun evaluateSetBaseline(
        auditName: String,
        detected: Set<String>,
        baseline: Set<String>,
        ceiling: Int,
        baselineHintPath: String,
        requirementRef: String
    ): Evaluation {
        val failures = mutableListOf<String>()
        val unallowlisted = (detected - baseline).sorted()
        if (unallowlisted.isNotEmpty()) {
            failures.add(
                "$auditName found ${unallowlisted.size} unallowlisted violation(s) ($requirementRef):\n  " +
                    unallowlisted.joinToString("\n  ")
            )
        }
        if (detected.size > ceiling) {
            failures.add(
                "$auditName detected count (${detected.size}) exceeds ratcheted ceiling $ceiling ($requirementRef)"
            )
        }
        if (baseline.size > ceiling) {
            failures.add(
                "$auditName baseline size (${baseline.size}) exceeds ratcheted ceiling $ceiling ($requirementRef)"
            )
        }

        val reducible = (baseline - detected).sorted()
        val ratchetInfo = if (reducible.isNotEmpty()) {
            "INFO [$auditName] Positive ratchet suggestion ($requirementRef): " +
                "actual=${detected.size} <= baseline=${baseline.size} (${reducible.size} fixed entry/entries " +
                "in $baselineHintPath can be pruned): ${reducible.joinToString(", ")}"
        } else {
            null
        }
        return Evaluation(
            passed = failures.isEmpty(),
            failureMessage = failures.joinToString("\n\n").ifEmpty { null },
            ratchetInfo = ratchetInfo
        )
    }

    fun evaluateMonolithLocBaseline(
        actualLocByPath: Map<String, Int>,
        baselineMaxLocByPath: Map<String, Int>,
        locThreshold: Int,
        maxBaselineCount: Int,
        requirementRef: String,
        advisoryThreshold: Int = 1500
    ): Evaluation {
        val failures = mutableListOf<String>()
        val netNewGodClasses = actualLocByPath
            .filter { (path, loc) -> loc > locThreshold && path !in baselineMaxLocByPath }
            .entries
            .sortedBy { it.key }
            .map { (path, loc) -> "$path ($loc LoC > $locThreshold)" }
        if (netNewGodClasses.isNotEmpty()) {
            failures.add(
                "Detected net-new monolith(s) > $locThreshold LoC ($requirementRef):\n  " +
                    netNewGodClasses.joinToString("\n  ")
            )
        }
        if (baselineMaxLocByPath.size > maxBaselineCount) {
            failures.add(
                "Monolith baseline size (${baselineMaxLocByPath.size}) exceeds ceiling $maxBaselineCount ($requirementRef)"
            )
        }

        val growthViolations = mutableListOf<String>()
        val reducible = mutableListOf<String>()
        baselineMaxLocByPath.toSortedMap().forEach { (path, maxAllowedLoc) ->
            val actualLoc = actualLocByPath[path]
            when {
                actualLoc == null -> reducible.add("$path (removed from source tree)")
                actualLoc > maxAllowedLoc -> growthViolations.add("$path grew from $maxAllowedLoc to $actualLoc LoC")
                actualLoc <= locThreshold -> reducible.add("$path shrunk to $actualLoc <= $locThreshold LoC")
            }
        }
        if (growthViolations.isNotEmpty()) {
            failures.add(
                "Existing grandfathered > $locThreshold LoC monoliths exceeded ratcheted LoC ceilings ($requirementRef):\n  " +
                    growthViolations.joinToString("\n  ")
            )
        }
        val advisoryFiles = actualLocByPath
            .filter { (_, loc) -> loc in (advisoryThreshold + 1)..locThreshold }
            .entries
            .sortedByDescending { it.value }
            .map { (path, loc) -> "$path ($loc LoC)" }
        val advisoryWarning = if (advisoryFiles.isNotEmpty()) {
            "ADVISORY / WARN [ArchitectureConformanceContractTest] (${advisoryFiles.size} file(s) in " +
                "${advisoryThreshold + 1}..$locThreshold LoC advisory band — confirm architectural cohesion " +
                "rationale in Stage 3 / Stage 6 review, $requirementRef): ${advisoryFiles.joinToString(", ")}"
        } else {
            null
        }
        val ratchetInfo = if (reducible.isNotEmpty()) {
            "INFO [ArchitectureConformanceContractTest] Positive monolith ratchet suggestion ($requirementRef): " +
                "${reducible.size} baselined file(s) shrunk <= $locThreshold LoC or removed; " +
                "consider pruning MAX_MONOLITH_FILE_LOC_BASELINE: ${reducible.joinToString(", ")}"
        } else {
            null
        }
        return Evaluation(
            passed = failures.isEmpty(),
            failureMessage = failures.joinToString("\n\n").ifEmpty { null },
            ratchetInfo = ratchetInfo,
            advisoryWarning = advisoryWarning
        )
    }

    fun assertOneDirectionalSetBaseline(
        auditName: String,
        detected: Set<String>,
        baseline: Set<String>,
        ceiling: Int,
        baselineHintPath: String,
        requirementRef: String
    ) {
        val eval = evaluateSetBaseline(auditName, detected, baseline, ceiling, baselineHintPath, requirementRef)
        eval.ratchetInfo?.let { println(it) }
        if (!eval.passed) {
            Assert.fail(eval.failureMessage)
        }
    }

    fun assertOneDirectionalMonolithLocBaseline(
        actualLocByPath: Map<String, Int>,
        baselineMaxLocByPath: Map<String, Int>,
        locThreshold: Int,
        maxBaselineCount: Int,
        requirementRef: String,
        advisoryThreshold: Int = 1500
    ) {
        val eval = evaluateMonolithLocBaseline(
            actualLocByPath = actualLocByPath,
            baselineMaxLocByPath = baselineMaxLocByPath,
            locThreshold = locThreshold,
            maxBaselineCount = maxBaselineCount,
            requirementRef = requirementRef,
            advisoryThreshold = advisoryThreshold
        )
        eval.advisoryWarning?.let { println(it) }
        eval.ratchetInfo?.let { println(it) }
        if (!eval.passed) {
            Assert.fail(eval.failureMessage)
        }
    }
}
