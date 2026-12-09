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

package com.atrainingtracker.trainingtracker.ui.map

import com.atrainingtracker.util.safeEnumValueOfOrNull

/**
 * Canonical default vertical order for Workout Details telemetry charts (`REQ-PER-044.4`, `ATT-9355`,
 * `REQ-REV-021`, `REQ-REV-025`, `ATT-9969`, `REQ-REV-028`, `ATT-10308`):
 * `SPEED_PACE -> SLOPE -> CADENCE -> POWER -> HEART_RATE -> W_PRIME_BAL -> HRV_DFA_A1 -> HRV_RMSSD ->`
 * `VERTICAL_OSCILLATION -> GROUND_CONTACT_TIME -> STEP_LENGTH -> VERTICAL_RATIO ->`
 * `GROUND_CONTACT_BALANCE -> TEMPERATURE`.
 */
val DEFAULT_TELEMETRY_CHART_ORDER: List<TelemetryChartKind> = TelemetryChartKind.entries

/**
 * Normalizes a persisted or user-supplied [TelemetryChartKind] ordering into a complete permutation
 * of all [TelemetryChartKind.entries]: deduplicates entries while preserving relative order and
 * appends any missing (e.g. newly introduced future) chart kinds in [DEFAULT_TELEMETRY_CHART_ORDER]
 * (`REQ-REV-021.2`).
 */
fun normalizeTelemetryChartOrder(rawOrder: List<TelemetryChartKind>): List<TelemetryChartKind> {
    if (rawOrder.isEmpty()) return DEFAULT_TELEMETRY_CHART_ORDER
    val seen = LinkedHashSet<TelemetryChartKind>(TelemetryChartKind.entries.size)
    rawOrder.forEach { seen.add(it) }
    DEFAULT_TELEMETRY_CHART_ORDER.forEach { seen.add(it) }
    return seen.toList()
}

/**
 * Upgrade- and downgrade-safe decoder for persisted comma-separated [TelemetryChartKind.name] tokens
 * (`REQ-REV-021.2`). Unknown or malformed tokens are silently ignored and any missing chart kinds
 * are appended in canonical default order.
 */
fun decodeTelemetryChartOrder(rawEncoded: String?): List<TelemetryChartKind> {
    if (rawEncoded.isNullOrBlank()) return DEFAULT_TELEMETRY_CHART_ORDER
    val parsed = rawEncoded
        .split(",")
        .mapNotNull { token -> safeEnumValueOfOrNull<TelemetryChartKind>(token.trim()) }
    return normalizeTelemetryChartOrder(parsed)
}

/**
 * Encodes a [TelemetryChartKind] order as comma-separated enum `.name` tokens after normalizing
 * (`REQ-REV-021.2`).
 */
fun encodeTelemetryChartOrder(order: List<TelemetryChartKind>): String =
    normalizeTelemetryChartOrder(order).joinToString(",") { it.name }

/**
 * Orders a workout's [availableKinds] strictly according to the athlete's [persistedOrder] while
 * omitting unavailable chart kinds (`REQ-REV-021.2`).
 */
fun orderAvailableTelemetryChartKinds(
    availableKinds: List<TelemetryChartKind>,
    persistedOrder: List<TelemetryChartKind>
): List<TelemetryChartKind> {
    if (availableKinds.size <= 1) return availableKinds
    val availableSet = availableKinds.toSet()
    return normalizeTelemetryChartOrder(persistedOrder).filter { it in availableSet }
}

/**
 * Moves a chart within the full persisted permutation [fullOrder] when the athlete drags an item
 * from [fromAvailableIndex] to [toAvailableIndex] inside the workout's [visibleAvailableOrder]
 * subset (`REQ-REV-021.2`). Preserves the relative order of chart kinds not recorded in the current
 * workout.
 */
fun moveTelemetryChartInOrder(
    fullOrder: List<TelemetryChartKind>,
    visibleAvailableOrder: List<TelemetryChartKind>,
    fromAvailableIndex: Int,
    toAvailableIndex: Int
): List<TelemetryChartKind> {
    val normalized = normalizeTelemetryChartOrder(fullOrder).toMutableList()
    if (fromAvailableIndex !in visibleAvailableOrder.indices ||
        toAvailableIndex !in visibleAvailableOrder.indices ||
        fromAvailableIndex == toAvailableIndex
    ) {
        return normalized
    }
    val movingKind = visibleAvailableOrder[fromAvailableIndex]
    val targetKind = visibleAvailableOrder[toAvailableIndex]
    if (!normalized.remove(movingKind)) return normalized
    val targetFullIndex = normalized.indexOf(targetKind)
    if (targetFullIndex < 0) {
        normalized.add(movingKind)
        return normalized
    }
    val insertIndex = if (toAvailableIndex < fromAvailableIndex) {
        targetFullIndex
    } else {
        targetFullIndex + 1
    }
    normalized.add(insertIndex.coerceIn(0, normalized.size), movingKind)
    return normalized
}

/**
 * Returns `true` iff [order] matches [DEFAULT_TELEMETRY_CHART_ORDER] after normalization.
 */
fun isDefaultTelemetryChartOrder(order: List<TelemetryChartKind>): Boolean =
    normalizeTelemetryChartOrder(order) == DEFAULT_TELEMETRY_CHART_ORDER
