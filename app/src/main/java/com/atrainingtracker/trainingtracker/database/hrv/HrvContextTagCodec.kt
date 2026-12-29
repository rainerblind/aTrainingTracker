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

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Structured optional metadata attached to an `Injured` or `Sick` Morning Check context tag
 * (`REQ-HRV-054`, `ATT-9978`).
 *
 * @property severity Intensity level (`1 = Mild`, `2 = Moderate`, `3 = Severe`).
 * @property detailKeys Canonical selected body region keys (for `Injured`) or symptom keys (for `Sick`).
 * @property note Optional short single-line free-text note.
 */
data class StructuredHrvTagDetails(
    val severity: Int = HrvContextTagCodec.DEFAULT_SEVERITY,
    val detailKeys: Set<String> = emptySet(),
    val note: String = ""
) {
    /** Severity clamped to `1..3` (`Mild` / `Moderate` / `Severe`). */
    val normalizedSeverity: Int
        get() = severity.coerceIn(HrvContextTagCodec.MIN_SEVERITY, HrvContextTagCodec.MAX_SEVERITY)
}

/**
 * Structured representation of a single morning readiness context tag parsed from
 * `HrvReadinessEntry.contextTags` (`REQ-HRV-054`).
 *
 * Supports:
 * - Legacy plain tags (e.g. `"Alcohol"`, `"Sick"`, `"REST_DAY"`) where [count] and [severity] are `null`,
 * - Quantified alcohol tags (e.g. `"Alcohol:2"`, `"Alcohol:4+"`) carrying an explicit portion [count],
 * - Structured health tags (e.g. `"Injured:s=2;d=knee|other;n=left%20outer%20knee"`) carrying
 *   [severity], [detailKeys], and an optional percent-decoded [note].
 */
data class ParsedHrvContextTag(
    val key: String,
    val count: Int? = null,
    val isPlus: Boolean = false,
    val severity: Int? = null,
    val detailKeys: List<String> = emptyList(),
    val note: String? = null
) {
    /**
     * Human-readable count suffix (e.g. `"2"`, `"4+"`), or `null` when no count was recorded.
     */
    val formattedCount: String?
        get() = count?.let { if (isPlus) "$it+" else it.toString() }

    /**
     * Whether this parsed tag carries structured severity, region/symptom keys, or a note.
     */
    val hasStructuredMetadata: Boolean
        get() = severity != null || detailKeys.isNotEmpty() || !note.isNullOrBlank()

    /**
     * Converts structured metadata on this tag into [StructuredHrvTagDetails], or returns `null`
     * for legacy plain tags lacking structured fields.
     */
    fun toStructuredDetailsOrNull(): StructuredHrvTagDetails? = if (hasStructuredMetadata) {
        StructuredHrvTagDetails(
            severity = (severity ?: HrvContextTagCodec.DEFAULT_SEVERITY)
                .coerceIn(HrvContextTagCodec.MIN_SEVERITY, HrvContextTagCodec.MAX_SEVERITY),
            detailKeys = detailKeys.toSet(),
            note = note.orEmpty()
        )
    } else {
        null
    }
}

/**
 * Pure-Kotlin backward-compatible codec for `HrvReadinessEntry.contextTags` (`REQ-HRV-054`, `ATT-9978`).
 *
 * Encodes quantified alcohol portions (`"Alcohol:2"`, `"Alcohol:4+"`) and structured `Injured` /
 * `Sick` metadata (`"Injured:s=2;d=knee|other;n=left%20outer%20knee%2C%20stairs"`) inside the
 * existing comma-separated `context_tags` SQLite column with zero database schema migration while
 * parsing all legacy plain and custom entries without regression.
 */
object HrvContextTagCodec {

    const val TAG_SICK = "Sick"
    const val TAG_INJURED = "Injured"
    const val TAG_ALCOHOL = "Alcohol"
    const val TAG_TRAVEL = "Travel"
    const val TAG_REST = "Rest"

    const val MIN_ALCOHOL_PORTIONS = 1
    const val MAX_ALCOHOL_PORTIONS = 4
    const val DEFAULT_ALCOHOL_PORTIONS = 1

    const val SEVERITY_MILD = 1
    const val SEVERITY_MODERATE = 2
    const val SEVERITY_SEVERE = 3
    const val MIN_SEVERITY = SEVERITY_MILD
    const val MAX_SEVERITY = SEVERITY_SEVERE
    const val DEFAULT_SEVERITY = SEVERITY_MILD

    const val MAX_NOTE_LENGTH = 120

    const val REGION_KNEE = "knee"
    const val REGION_CALF = "calf"
    const val REGION_ACHILLES = "achilles"
    const val REGION_FOOT_ANKLE = "foot_ankle"
    const val REGION_HAMSTRING = "hamstring"
    const val REGION_QUAD = "quad"
    const val REGION_HIP_GLUTE = "hip_glute"
    const val REGION_BACK = "back"
    const val REGION_SHOULDER = "shoulder"
    const val DETAIL_OTHER = "other"

    const val SYMPTOM_COLD_RESPIRATORY = "cold_respiratory"
    const val SYMPTOM_SORE_THROAT = "sore_throat"
    const val SYMPTOM_FEVER = "fever"
    const val SYMPTOM_GI_STOMACH = "gi_stomach"
    const val SYMPTOM_HEADACHE = "headache"
    const val SYMPTOM_FATIGUE = "fatigue"

    val ALCOHOL_PORTION_OPTIONS: List<Int> = listOf(1, 2, 3, 4)
    val SEVERITY_OPTIONS: List<Int> = listOf(SEVERITY_MILD, SEVERITY_MODERATE, SEVERITY_SEVERE)

    val INJURED_REGION_KEYS: List<String> = listOf(
        REGION_KNEE,
        REGION_CALF,
        REGION_ACHILLES,
        REGION_FOOT_ANKLE,
        REGION_HAMSTRING,
        REGION_QUAD,
        REGION_HIP_GLUTE,
        REGION_BACK,
        REGION_SHOULDER,
        DETAIL_OTHER
    )

    val SICK_SYMPTOM_KEYS: List<String> = listOf(
        SYMPTOM_COLD_RESPIRATORY,
        SYMPTOM_SORE_THROAT,
        SYMPTOM_FEVER,
        SYMPTOM_GI_STOMACH,
        SYMPTOM_HEADACHE,
        SYMPTOM_FATIGUE,
        DETAIL_OTHER
    )

    private const val FIELD_SEVERITY = "s"
    private const val FIELD_DETAILS = "d"
    private const val FIELD_NOTE = "n"
    private const val HEX_DIGITS = "0123456789ABCDEF"
    private const val HEX_RADIX = 16
    private const val HEX_MASK = 0x0F
    private const val BYTE_MASK = 0xFF
    private const val NIBBLE_SHIFT = 4
    private const val PERCENT_ESCAPE_LEN = 3
    private const val STRUCTURED_PARTS_CAPACITY = 3

    /**
     * Returns `true` if [tagKey] supports structured severity, region/symptom keys, and notes.
     */
    @JvmStatic
    fun isStructuredHealthTag(tagKey: String): Boolean =
        tagKey.equals(TAG_INJURED, ignoreCase = true) || tagKey.equals(TAG_SICK, ignoreCase = true)

    /**
     * Sanitizes a single-line free-text note by collapsing line breaks and enforcing [MAX_NOTE_LENGTH].
     */
    @JvmStatic
    fun sanitizeNoteInput(rawNote: String): String =
        rawNote.replace('\r', ' ').replace('\n', ' ').take(MAX_NOTE_LENGTH)

    /**
     * Formats an alcohol portion count (`1..4`, where `4` represents `4+`) for display and persistence.
     */
    @JvmStatic
    fun formatPortionValue(portions: Int): String {
        val clamped = portions.coerceAtLeast(MIN_ALCOHOL_PORTIONS)
        return if (clamped >= MAX_ALCOHOL_PORTIONS) "${MAX_ALCOHOL_PORTIONS}+" else clamped.toString()
    }

    /**
     * Serializes [selectedTags] together with optional [alcoholPortions], [injuredDetails], and
     * [sickDetails] into the canonical comma-separated `context_tags` storage string, or returns
     * `null` when no tags are selected.
     */
    @JvmStatic
    @JvmOverloads
    fun encode(
        selectedTags: Set<String>,
        alcoholPortions: Int? = null,
        injuredDetails: StructuredHrvTagDetails? = null,
        sickDetails: StructuredHrvTagDetails? = null
    ): String? {
        val normalized = selectedTags.map { it.trim() }.filter { it.isNotEmpty() }.toSortedSet()
        if (normalized.isEmpty()) return null

        return normalized.joinToString(",") { tag ->
            when {
                tag == TAG_ALCOHOL && alcoholPortions != null && alcoholPortions >= MIN_ALCOHOL_PORTIONS ->
                    "$TAG_ALCOHOL:${formatPortionValue(alcoholPortions)}"
                tag == TAG_INJURED && injuredDetails != null ->
                    encodeStructuredToken(TAG_INJURED, injuredDetails, INJURED_REGION_KEYS)
                tag == TAG_SICK && sickDetails != null ->
                    encodeStructuredToken(TAG_SICK, sickDetails, SICK_SYMPTOM_KEYS)
                else -> tag
            }
        }
    }

    /**
     * Parses a persisted `context_tags` string into ordered [ParsedHrvContextTag] items.
     *
     * Accepts legacy plain tags (`"Alcohol"`, `"Sick"`, `"Rest"`, `"REST_DAY"`), quantified alcohol
     * tokens (`"Alcohol:2"`, `"Alcohol:4+"`, `"Alcohol:5"`), and structured health tokens
     * (`"Injured:s=2;d=knee|other;n=..."`, `"Sick:s=1;d=fever"`). Malformed payloads fall back
     * gracefully without throwing.
     */
    @JvmStatic
    fun parse(rawContextTags: String?): List<ParsedHrvContextTag> {
        if (rawContextTags.isNullOrBlank()) return emptyList()
        return rawContextTags
            .split(",")
            .mapNotNull { rawToken -> parseSingleToken(rawToken.trim()) }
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
    fun hasAlcoholTag(rawContextTags: String?): Boolean = hasTag(rawContextTags, TAG_ALCOHOL)

    /**
     * Returns `true` if [rawContextTags] contains [tagKey] (case-insensitive, plain or structured).
     */
    @JvmStatic
    fun hasTag(rawContextTags: String?, tagKey: String): Boolean =
        parse(rawContextTags).any { it.key.equals(tagKey, ignoreCase = true) }

    /**
     * Extracts structured metadata for [TAG_INJURED], or `null` when absent or stored without
     * structured fields.
     */
    @JvmStatic
    fun extractInjuredDetails(rawContextTags: String?): StructuredHrvTagDetails? =
        extractStructuredDetails(rawContextTags, TAG_INJURED)

    /**
     * Extracts structured metadata for [TAG_SICK], or `null` when absent or stored in legacy plain
     * `"Sick"` form.
     */
    @JvmStatic
    fun extractSickDetails(rawContextTags: String?): StructuredHrvTagDetails? =
        extractStructuredDetails(rawContextTags, TAG_SICK)

    /**
     * Extracts structured metadata for [tagKey], preferring structured entries over plain duplicates,
     * or returns `null` if [tagKey] is absent or has no structured metadata.
     */
    @JvmStatic
    fun extractStructuredDetails(rawContextTags: String?, tagKey: String): StructuredHrvTagDetails? =
        parse(rawContextTags)
            .filter { it.key.equals(tagKey, ignoreCase = true) }
            .firstNotNullOfOrNull { it.toStructuredDetailsOrNull() }

    /**
     * Extracts carry-over details for [tagKey] from a prior entry's [rawContextTags].
     * Returns `null` if [tagKey] was not present in the prior entry; if present in legacy plain
     * form (e.g. `"Sick"`), returns default mild [StructuredHrvTagDetails].
     */
    @JvmStatic
    fun extractCarryOverDetails(rawContextTags: String?, tagKey: String): StructuredHrvTagDetails? {
        val matching = parse(rawContextTags).filter { it.key.equals(tagKey, ignoreCase = true) }
        return if (matching.isEmpty()) {
            null
        } else {
            matching.firstNotNullOfOrNull { it.toStructuredDetailsOrNull() }
                ?: StructuredHrvTagDetails(severity = DEFAULT_SEVERITY)
        }
    }

    private fun encodeStructuredToken(
        tagKey: String,
        details: StructuredHrvTagDetails,
        canonicalOrder: List<String>
    ): String {
        val parts = ArrayList<String>(STRUCTURED_PARTS_CAPACITY)
        parts.add("$FIELD_SEVERITY=${details.normalizedSeverity}")

        val orderedDetails = orderDetailKeys(details.detailKeys, canonicalOrder)
        if (orderedDetails.isNotEmpty()) {
            parts.add("$FIELD_DETAILS=${orderedDetails.joinToString("|")}")
        }

        val cleanedNote = sanitizeNoteInput(details.note).trim()
        if (cleanedNote.isNotEmpty()) {
            parts.add("$FIELD_NOTE=${percentEncodeUtf8(cleanedNote)}")
        }
        return "$tagKey:${parts.joinToString(";")}"
    }

    private fun orderDetailKeys(
        detailKeys: Set<String>,
        canonicalOrder: List<String>
    ): List<String> {
        val cleaned = detailKeys
            .map { sanitizeDetailKey(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (cleaned.isEmpty()) return emptyList()

        val canonicalSet = canonicalOrder.toSet()
        val ordered = canonicalOrder.filter { it in cleaned }
        val extras = cleaned.filterNot { it in canonicalSet }.sorted()
        return ordered + extras
    }

    private fun sanitizeDetailKey(raw: String): String = raw
        .trim()
        .lowercase(Locale.ROOT)
        .filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' }

    private fun parseSingleToken(token: String): ParsedHrvContextTag? {
        if (token.isEmpty()) return null
        val colonIndex = token.indexOf(':')
        val parsed = if (colonIndex < 0) {
            ParsedHrvContextTag(key = token, count = null, isPlus = false)
        } else {
            val key = token.substring(0, colonIndex).trim()
            val valuePart = token.substring(colonIndex + 1).trim()
            when {
                key.isEmpty() -> null
                '=' in valuePart -> parseStructuredPayload(key, valuePart)
                else -> parseQuantifiedPayload(key, valuePart)
            }
        }
        return parsed
    }

    private fun parseQuantifiedPayload(key: String, valuePart: String): ParsedHrvContextTag {
        val isPlus = valuePart.endsWith("+")
        val numericPart = if (isPlus) valuePart.dropLast(1).trim() else valuePart
        val parsedCount = numericPart.toIntOrNull()?.takeIf { it > 0 }
        return if (parsedCount != null) {
            ParsedHrvContextTag(key = key, count = parsedCount, isPlus = isPlus)
        } else {
            ParsedHrvContextTag(key = key, count = null, isPlus = false)
        }
    }

    private fun parseStructuredPayload(key: String, payload: String): ParsedHrvContextTag {
        var severity: Int? = null
        var detailKeys: List<String> = emptyList()
        var note: String? = null

        for (segment in payload.split(";")) {
            val eqIndex = segment.indexOf('=')
            if (eqIndex <= 0) continue
            val fieldName = segment.substring(0, eqIndex).trim().lowercase(Locale.ROOT)
            val fieldValue = segment.substring(eqIndex + 1)
            when (fieldName) {
                FIELD_SEVERITY -> {
                    severity = fieldValue.trim().toIntOrNull()?.takeIf { it in MIN_SEVERITY..MAX_SEVERITY }
                }
                FIELD_DETAILS -> {
                    detailKeys = fieldValue
                        .split("|")
                        .map { sanitizeDetailKey(it) }
                        .filter { it.isNotEmpty() }
                        .distinct()
                }
                FIELD_NOTE -> {
                    note = percentDecodeUtf8(fieldValue).takeIf { it.isNotEmpty() }
                }
            }
        }
        return ParsedHrvContextTag(
            key = key,
            count = null,
            isPlus = false,
            severity = severity,
            detailKeys = detailKeys,
            note = note
        )
    }

    /**
     * Pure-Kotlin RFC 3986 unreserved-pass-through UTF-8 percent encoder guaranteeing zero commas,
     * colons, semicolons, pipes, equals, spaces, or control characters in encoded note payloads.
     */
    internal fun percentEncodeUtf8(input: String): String {
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val unsigned = b.toInt() and BYTE_MASK
            if (isUnreservedByte(unsigned)) {
                out.append(unsigned.toChar())
            } else {
                out.append('%')
                out.append(HEX_DIGITS[unsigned shr NIBBLE_SHIFT])
                out.append(HEX_DIGITS[unsigned and HEX_MASK])
            }
        }
        return out.toString()
    }

    /**
     * Defensive UTF-8 percent decoder that preserves malformed `%` sequences verbatim without throwing.
     */
    internal fun percentDecodeUtf8(encoded: String): String {
        val out = ByteArrayOutputStream(encoded.length)
        var i = 0
        while (i < encoded.length) {
            val ch = encoded[i]
            val decodedByte = if (ch == '%' && i + 2 < encoded.length) {
                decodeHexByte(encoded[i + 1], encoded[i + 2])
            } else {
                null
            }
            if (decodedByte != null) {
                out.write(decodedByte)
                i += PERCENT_ESCAPE_LEN
            } else {
                val utf8 = ch.toString().toByteArray(StandardCharsets.UTF_8)
                out.write(utf8)
                i += 1
            }
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun isUnreservedByte(code: Int): Boolean =
        (code in 'A'.code..'Z'.code) ||
            (code in 'a'.code..'z'.code) ||
            (code in '0'.code..'9'.code) ||
            code == '-'.code ||
            code == '_'.code ||
            code == '.'.code ||
            code == '~'.code

    private fun decodeHexByte(hi: Char, lo: Char): Int? {
        val h = Character.digit(hi, HEX_RADIX)
        val l = Character.digit(lo, HEX_RADIX)
        return if (h >= 0 && l >= 0) (h shl NIBBLE_SHIFT) or l else null
    }
}
