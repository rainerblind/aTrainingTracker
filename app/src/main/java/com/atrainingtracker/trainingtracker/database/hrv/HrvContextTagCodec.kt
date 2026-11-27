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

package com.atrainingtracker.trainingtracker.database.hrv

/**
 * Structured representation of a single morning readiness context tag parsed from
 * `HrvReadinessEntry.contextTags` (`REQ-HRV-054`).
 *
 * Supports both legacy plain tags (e.g. `"Alcohol"`, `"Sick"`, `"REST_DAY"`) where [count] is `null`,
 * and quantified tags (e.g. `"Alcohol:2"`, `"Alcohol:4+"`) carrying an explicit portion count.
 */
data class ParsedHrvContextTag(
    val key: String,
    val count: Int? = null,
    val isPlus: Boolean = false
) {
    /**
     * Human-readable count suffix (e.g. `"2"`, `"4+"`), or `null` when no count was recorded.
     */
    val formattedCount: String?
        get() = count?.let { if (isPlus) "$it+" else it.toString() }
}

/**
 * Pure-Kotlin backward-compatible codec for `HrvReadinessEntry.contextTags` (`REQ-HRV-054`).
 *
 * Encodes alcohol portion counts inside the existing comma-separated `context_tags` SQLite column
 * (e.g. `"Alcohol:2,Travel"` or `"Alcohol:4+"`) with zero database schema migration while parsing
 * pre-existing plain `"Alcohol"` and custom legacy entries without regression.
 */
object HrvContextTagCodec {

    const val TAG_SICK = "Sick"
    const val TAG_ALCOHOL = "Alcohol"
    const val TAG_TRAVEL = "Travel"
    const val TAG_REST = "Rest"

    const val MIN_ALCOHOL_PORTIONS = 1
    const val MAX_ALCOHOL_PORTIONS = 4
    const val DEFAULT_ALCOHOL_PORTIONS = 1

    val ALCOHOL_PORTION_OPTIONS: List<Int> = listOf(1, 2, 3, 4)

    /**
     * Formats an alcohol portion count (`1..4`, where `4` represents `4+`) for display and persistence.
     */
    @JvmStatic
    fun formatPortionValue(portions: Int): String {
        val clamped = portions.coerceAtLeast(MIN_ALCOHOL_PORTIONS)
        return if (clamped >= MAX_ALCOHOL_PORTIONS) "${MAX_ALCOHOL_PORTIONS}+" else clamped.toString()
    }

    /**
     * Serializes [selectedTags] and optional [alcoholPortions] into the canonical comma-separated
     * `context_tags` storage string, or returns `null` when no tags are selected.
     */
    @JvmStatic
    fun encode(selectedTags: Set<String>, alcoholPortions: Int? = null): String? {
        val normalized = selectedTags.map { it.trim() }.filter { it.isNotEmpty() }.toSortedSet()
        if (normalized.isEmpty()) return null

        return normalized.joinToString(",") { tag ->
            if (tag == TAG_ALCOHOL && alcoholPortions != null && alcoholPortions >= MIN_ALCOHOL_PORTIONS) {
                "$TAG_ALCOHOL:${formatPortionValue(alcoholPortions)}"
            } else {
                tag
            }
        }
    }

    /**
     * Parses a persisted `context_tags` string into ordered [ParsedHrvContextTag] items.
     *
     * Accepts both legacy plain tags (`"Alcohol"`, `"Rest"`, `"REST_DAY"`) and quantified tokens
     * (`"Alcohol:2"`, `"Alcohol:4+"`, `"Alcohol:5"`). Malformed or non-positive counts gracefully
     * fall back to `count = null` rather than failing.
     */
    @JvmStatic
    fun parse(rawContextTags: String?): List<ParsedHrvContextTag> {
        if (rawContextTags.isNullOrBlank()) return emptyList()

        return rawContextTags
            .split(",")
            .mapNotNull { rawToken ->
                val token = rawToken.trim()
                if (token.isEmpty()) return@mapNotNull null

                val colonIndex = token.indexOf(':')
                if (colonIndex < 0) {
                    ParsedHrvContextTag(key = token, count = null, isPlus = false)
                } else {
                    val key = token.substring(0, colonIndex).trim()
                    if (key.isEmpty()) return@mapNotNull null

                    val valuePart = token.substring(colonIndex + 1).trim()
                    val isPlus = valuePart.endsWith("+")
                    val numericPart = if (isPlus) valuePart.dropLast(1).trim() else valuePart
                    val parsedCount = numericPart.toIntOrNull()?.takeIf { it > 0 }
                    if (parsedCount != null) {
                        ParsedHrvContextTag(key = key, count = parsedCount, isPlus = isPlus)
                    } else {
                        ParsedHrvContextTag(key = key, count = null, isPlus = false)
                    }
                }
            }
    }

    /**
     * Extracts the persisted alcohol portion count from [rawContextTags], or `null` if the
     * `Alcohol` tag is absent or stored in legacy unquantified form (`"Alcohol"`).
     */
    @JvmStatic
    fun extractAlcoholPortions(rawContextTags: String?): Int? =
        parse(rawContextTags).firstNotNullOfOrNull { tag ->
            if (tag.key.equals(TAG_ALCOHOL, ignoreCase = true)) tag.count else null
        }

    /**
     * Returns `true` if [rawContextTags] contains the `Alcohol` tag (with or without a portion count).
     */
    @JvmStatic
    fun hasAlcoholTag(rawContextTags: String?): Boolean =
        parse(rawContextTags).any { it.key.equals(TAG_ALCOHOL, ignoreCase = true) }
}
