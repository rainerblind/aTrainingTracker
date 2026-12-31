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

val DEFAULT_TELEMETRY_CHART_ORDER: List<TelemetryChartKind>
    get() = com.atrainingtracker.trainingtracker.settings.DEFAULT_TELEMETRY_CHART_ORDER

fun normalizeTelemetryChartOrder(rawOrder: List<TelemetryChartKind>): List<TelemetryChartKind> =
    com.atrainingtracker.trainingtracker.settings.normalizeTelemetryChartOrder(rawOrder)

fun decodeTelemetryChartOrder(rawEncoded: String?): List<TelemetryChartKind> =
    com.atrainingtracker.trainingtracker.settings.decodeTelemetryChartOrder(rawEncoded)

fun encodeTelemetryChartOrder(order: List<TelemetryChartKind>): String =
    com.atrainingtracker.trainingtracker.settings.encodeTelemetryChartOrder(order)

fun orderAvailableTelemetryChartKinds(
    availableKinds: List<TelemetryChartKind>,
    persistedOrder: List<TelemetryChartKind>
): List<TelemetryChartKind> =
    com.atrainingtracker.trainingtracker.settings.orderAvailableTelemetryChartKinds(availableKinds, persistedOrder)

fun moveTelemetryChartInOrder(
    fullOrder: List<TelemetryChartKind>,
    visibleAvailableOrder: List<TelemetryChartKind>,
    fromAvailableIndex: Int,
    toAvailableIndex: Int
): List<TelemetryChartKind> = com.atrainingtracker.trainingtracker.settings.moveTelemetryChartInOrder(
    fullOrder = fullOrder,
    visibleAvailableOrder = visibleAvailableOrder,
    fromAvailableIndex = fromAvailableIndex,
    toAvailableIndex = toAvailableIndex
)

fun isDefaultTelemetryChartOrder(order: List<TelemetryChartKind>): Boolean =
    com.atrainingtracker.trainingtracker.settings.isDefaultTelemetryChartOrder(order)
