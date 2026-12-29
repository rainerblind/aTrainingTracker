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
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.ui.theme.ATrainingTrackerTheme

private const val MAX_SEGMENT_DIGITS = 2
private const val MAX_MINUTES_OR_SECONDS = 60
private const val PASTE_DIGITS_MMSS = 4
private const val PASTE_DIGITS_HMMSS = 5
private const val PASTE_DIGITS_HHMMSS = 6
private const val PASTE_PREFIX_DELTA = 2
private const val PARTS_MMSS = 2
private const val PARTS_HHMMSS = 3
private const val PLACEHOLDER_ALPHA = 0.45f
private const val COMPACT_PAIR_STACK_THRESHOLD_DP = 280f
private const val LABEL_TOP_OVERHANG_DP = 8
private const val SEGMENT_MIN_TOUCH_HEIGHT_DP = 28
private const val DEFAULT_HH_PLACEHOLDER = "HH"
private const val DEFAULT_MM_PLACEHOLDER = "MM"
private const val DEFAULT_SS_PLACEHOLDER = "SS"

/** Identifies one of the three numeric segments in [DurationInput]. */
enum class DurationSegment {
    HOURS,
    MINUTES,
    SECONDS
}

/**
 * Deterministic Compose semantics test tags for [DurationInput] (`REQ-REV-026`, `REQ-REV-027`,
 * `REQ-WKO-040`, `ATT-10733`).
 */
object DurationInputTestTags {
    fun hours(baseTag: String): String = "${baseTag}_hh"
    fun minutes(baseTag: String): String = "${baseTag}_mm"
    fun seconds(baseTag: String): String = "${baseTag}_ss"
    fun trailingArea(baseTag: String): String = "${baseTag}_trailing"
}

/**
 * Result of applying a user edit or paste to a [DurationSegments] instance.
 */
@Immutable
data class DurationSegmentEditResult(
    val segments: DurationSegments,
    val emittedValue: String,
    val nextFocus: DurationSegment? = null
)

/**
 * Immutable 3-segment duration state (`HH`, `MM`, `SS`) with pure parsing, smart paste,
 * serialization, and range/zero validation (`ATT-10733`).
 */
@Immutable
data class DurationSegments(
    val hours: String = "",
    val minutes: String = "",
    val seconds: String = ""
) {
    val isAllBlank: Boolean
        get() = hours.isEmpty() && minutes.isEmpty() && seconds.isEmpty()

    fun valueOf(segment: DurationSegment): String = when (segment) {
        DurationSegment.HOURS -> hours
        DurationSegment.MINUTES -> minutes
        DurationSegment.SECONDS -> seconds
    }

    fun withSegment(segment: DurationSegment, value: String): DurationSegments = when (segment) {
        DurationSegment.HOURS -> copy(hours = value)
        DurationSegment.MINUTES -> copy(minutes = value)
        DurationSegment.SECONDS -> copy(seconds = value)
    }

    /**
     * Serializes the segments into a canonical race time string (`""`, `"MM:SS"`, `"H:MM:SS"`,
     * or an intentionally unparseable 3-part string when `MM >= 60` so `RaceResultFormState`
     * validation rejects out-of-range minutes reliably).
     */
    fun toFormValue(): String {
        if (isAllBlank) return ""
        val hVal = hours.toIntOrNull() ?: 0
        val mVal = minutes.toIntOrNull() ?: 0
        val mText = if (minutes.isEmpty()) "00" else minutes.padStart(MAX_SEGMENT_DIGITS, '0')
        val sText = if (seconds.isEmpty()) "00" else seconds.padStart(MAX_SEGMENT_DIGITS, '0')
        return when {
            hours.isNotEmpty() -> "$hVal:$mText:$sText"
            mVal >= MAX_MINUTES_OR_SECONDS -> "0:$mText:$sText"
            else -> "$mText:$sText"
        }
    }

    /**
     * Returns an immediate inline validation error resource when `MM >= 60`, `SS >= 60`, or an
     * explicit all-zero duration (`00:00:00` or blank-`HH` `00:00`) has been entered.
     * Does not flag a single `"0"` mid-entry while typing `"01:28:42"`.
     */
    @StringRes
    fun localValidationErrorRes(): Int? {
        val mVal = minutes.toIntOrNull()
        val sVal = seconds.toIntOrNull()
        val hasRangeError = (mVal != null && mVal >= MAX_MINUTES_OR_SECONDS) ||
            (sVal != null && sVal >= MAX_MINUTES_OR_SECONDS)
        val isCompletedAllZero = (hours == "00" && minutes == "00" && seconds == "00") ||
            (hours.isEmpty() && minutes == "00" && seconds == "00")
        return if (hasRangeError || isCompletedAllZero) {
            R.string.race_result_error_invalid_time
        } else {
            null
        }
    }

    /**
     * Processes a text update on [segment], handling selection-aware smart paste ([insertedText]),
     * 2-digit numeric filtering, and automatic focus progression (`HH -> MM -> SS`).
     */
    fun onSegmentValueChange(
        segment: DurationSegment,
        rawInput: String,
        insertedText: String? = null
    ): DurationSegmentEditResult {
        val previous = valueOf(segment)
        val pasted = resolveSmartPaste(rawInput, previous, insertedText)
        if (pasted != null) {
            return DurationSegmentEditResult(
                segments = pasted,
                emittedValue = pasted.toFormValue(),
                nextFocus = null
            )
        }

        val digits = rawInput.filter { it.isDigit() }.take(MAX_SEGMENT_DIGITS)
        val updated = withSegment(segment, digits)
        val grewToFull = digits.length == MAX_SEGMENT_DIGITS && previous.length < MAX_SEGMENT_DIGITS
        val nextFocus = if (grewToFull) resolveAutoAdvanceTarget(segment, digits) else null
        return DurationSegmentEditResult(
            segments = updated,
            emittedValue = updated.toFormValue(),
            nextFocus = nextFocus
        )
    }

    private fun resolveSmartPaste(
        rawInput: String,
        previous: String,
        insertedText: String?
    ): DurationSegments? {
        val insertedCandidate = insertedText?.trim().orEmpty()
        val fromInserted = if (looksLikeMultiSegmentPaste(insertedCandidate)) {
            parseSmartPaste(insertedCandidate)
        } else {
            null
        }
        if (fromInserted != null) return fromInserted

        val shouldTryRaw = rawInput.contains(':') ||
            (rawInput.length > MAX_SEGMENT_DIGITS &&
                (previous.isEmpty() || rawInput.length - previous.length >= PASTE_PREFIX_DELTA))
        return if (shouldTryRaw) parseSmartPaste(rawInput, previous) else null
    }

    private fun looksLikeMultiSegmentPaste(candidate: String): Boolean {
        if (candidate.isEmpty()) return false
        return candidate.contains(':') || candidate.count { it.isDigit() } >= PASTE_DIGITS_MMSS
    }

    private fun resolveAutoAdvanceTarget(segment: DurationSegment, digits: String): DurationSegment? = when (segment) {
        DurationSegment.HOURS -> DurationSegment.MINUTES
        DurationSegment.MINUTES -> {
            val minVal = digits.toIntOrNull() ?: MAX_MINUTES_OR_SECONDS
            if (minVal < MAX_MINUTES_OR_SECONDS) DurationSegment.SECONDS else null
        }
        DurationSegment.SECONDS -> null
    }

    companion object {
        /**
         * Hydrates [DurationSegments] from a stored or formatted time string (`""`, `"02:45"`,
         * `"1:28:42"`, `"10:45:12"`, `"42:18.5"`). Fractional seconds are stripped cleanly for
         * whole-second display; untouched fields preserve the caller's original string.
         */
        fun fromTimeString(raw: String): DurationSegments {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return DurationSegments()
            val parts = trimmed.split(":")
            return when (parts.size) {
                PARTS_MMSS -> hydrateTwoPart(parts[0], parts[1])
                PARTS_HHMMSS -> hydrateThreePart(parts[0], parts[1], parts[2])
                else -> DurationSegments()
            }
        }

        /**
         * Extracts the exact newly inserted substring when comparing [previous] against [incoming],
         * supporting pastes at any cursor index or over any text selection inside non-empty segments.
         */
        fun extractInsertedText(previous: TextFieldValue, incoming: TextFieldValue): String? {
            val prevText = previous.text
            val newText = incoming.text
            val selMin = previous.selection.min.coerceIn(0, prevText.length)
            val selMax = previous.selection.max.coerceIn(selMin, prevText.length)
            val prefix = prevText.substring(0, selMin)
            val suffix = prevText.substring(selMax)
            val matchesSelection = newText.length >= prefix.length + suffix.length &&
                newText.startsWith(prefix) &&
                newText.endsWith(suffix)
            return if (matchesSelection) {
                newText.substring(prefix.length, newText.length - suffix.length)
                    .takeIf { it.isNotEmpty() }
            } else {
                extractInsertedByCommonAffix(prevText, newText)
            }
        }

        private fun extractInsertedByCommonAffix(prevText: String, newText: String): String? {
            var prefixLen = 0
            val minLen = minOf(prevText.length, newText.length)
            while (prefixLen < minLen && prevText[prefixLen] == newText[prefixLen]) {
                prefixLen++
            }
            var suffixLen = 0
            while (
                suffixLen < prevText.length - prefixLen &&
                suffixLen < newText.length - prefixLen &&
                prevText[prevText.length - 1 - suffixLen] == newText[newText.length - 1 - suffixLen]
            ) {
                suffixLen++
            }
            val endIndex = newText.length - suffixLen
            return if (endIndex > prefixLen) newText.substring(prefixLen, endIndex) else null
        }

        /**
         * Parses a pasted duration string (`"1:28:42"`, `"10:45:12"`, `"03:25"`, `"42:18.5"`,
         * `"42:18,5"`, `"012842"`, `"4218"`) into normalized segments, or returns `null` if the
         * input is not a recognized multi-segment duration.
         */
        fun parseSmartPaste(raw: String, previousSegmentValue: String = ""): DurationSegments? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            return if (trimmed.contains(':')) {
                parseColonPaste(trimmed, previousSegmentValue)
            } else {
                parseCompactDigitsPaste(trimmed, previousSegmentValue)
            }
        }

        private fun parseColonPaste(trimmed: String, previousSegmentValue: String): DurationSegments? {
            val candidate = stripPreviousPrefixIfPasted(trimmed, previousSegmentValue)
            val parts = candidate.split(":")
            return when (parts.size) {
                PARTS_MMSS -> parseStrictTwoPart(parts[0], parts[1])
                PARTS_HHMMSS -> parseStrictThreePart(parts[0], parts[1], parts[2])
                else -> null
            }
        }

        private fun stripPreviousPrefixIfPasted(trimmed: String, previous: String): String {
            if (previous.isEmpty()) return trimmed
            val strippedPrefix = if (trimmed.startsWith(previous)) trimmed.removePrefix(previous) else null
            val strippedSuffix = if (trimmed.endsWith(previous)) trimmed.removeSuffix(previous) else null
            val prefixPartTooLong = trimmed.substringBefore(':').length > MAX_SEGMENT_DIGITS
            val suffixPartTooLong = trimmed.substringAfterLast(':').substringBefore('.').substringBefore(',')
                .length > MAX_SEGMENT_DIGITS
            return when {
                prefixPartTooLong && strippedPrefix?.contains(':') == true -> strippedPrefix
                suffixPartTooLong && strippedSuffix?.contains(':') == true -> strippedSuffix
                else -> trimmed
            }
        }

        private fun parseStrictTwoPart(mmRaw: String, ssRaw: String): DurationSegments? {
            val mm = mmRaw.trim()
            val ss = stripFractionalSeconds(ssRaw.trim()) ?: return null
            val validDigits = mm.length in 1..MAX_SEGMENT_DIGITS &&
                ss.length in 1..MAX_SEGMENT_DIGITS &&
                mm.all { it.isDigit() } &&
                ss.all { it.isDigit() }
            return if (validDigits) {
                DurationSegments(
                    hours = "",
                    minutes = mm.padStart(MAX_SEGMENT_DIGITS, '0'),
                    seconds = ss.padStart(MAX_SEGMENT_DIGITS, '0')
                )
            } else {
                null
            }
        }

        private fun parseStrictThreePart(hhRaw: String, mmRaw: String, ssRaw: String): DurationSegments? {
            val hh = hhRaw.trim()
            val mm = mmRaw.trim()
            val ss = stripFractionalSeconds(ssRaw.trim()) ?: return null
            val validDigits = hh.length in 1..MAX_SEGMENT_DIGITS &&
                mm.length in 1..MAX_SEGMENT_DIGITS &&
                ss.length in 1..MAX_SEGMENT_DIGITS &&
                hh.all { it.isDigit() } &&
                mm.all { it.isDigit() } &&
                ss.all { it.isDigit() }
            return if (validDigits) hydrateThreePart(hh, mm, ss) else null
        }

        private fun parseCompactDigitsPaste(trimmed: String, previousSegmentValue: String = ""): DurationSegments? {
            val digits = trimmed.filter { it.isDigit() }
            val stripped = stripCompactPreviousDigits(digits, previousSegmentValue)
            return parseCompactDigitsLength(stripped)
        }

        private fun stripCompactPreviousDigits(digits: String, previous: String): String {
            val prevDigits = previous.filter { it.isDigit() }
            if (prevDigits.isEmpty() || digits.length <= PASTE_DIGITS_HHMMSS) return digits
            return when {
                digits.startsWith(prevDigits) -> digits.removePrefix(prevDigits)
                digits.endsWith(prevDigits) -> digits.removeSuffix(prevDigits)
                else -> digits
            }
        }

        private fun parseCompactDigitsLength(digits: String): DurationSegments? = when (digits.length) {
            PASTE_DIGITS_HHMMSS -> hydrateThreePart(
                digits.substring(0, MAX_SEGMENT_DIGITS),
                digits.substring(MAX_SEGMENT_DIGITS, PASTE_DIGITS_MMSS),
                digits.substring(PASTE_DIGITS_MMSS, PASTE_DIGITS_HHMMSS)
            )
            PASTE_DIGITS_HMMSS -> hydrateThreePart(
                digits.substring(0, 1),
                digits.substring(1, PARTS_HHMMSS),
                digits.substring(PARTS_HHMMSS, PASTE_DIGITS_HMMSS)
            )
            PASTE_DIGITS_MMSS -> DurationSegments(
                hours = "",
                minutes = digits.substring(0, MAX_SEGMENT_DIGITS),
                seconds = digits.substring(MAX_SEGMENT_DIGITS, PASTE_DIGITS_MMSS)
            )
            else -> null
        }

        private fun hydrateTwoPart(mmRaw: String, ssRaw: String): DurationSegments {
            val mm = mmRaw.trim().filter { it.isDigit() }.take(MAX_SEGMENT_DIGITS)
            val ssClean = stripFractionalSeconds(ssRaw.trim()).orEmpty()
                .filter { it.isDigit() }
                .take(MAX_SEGMENT_DIGITS)
            return DurationSegments(
                hours = "",
                minutes = padIfSingle(mm),
                seconds = padIfSingle(ssClean)
            )
        }

        private fun hydrateThreePart(hhRaw: String, mmRaw: String, ssRaw: String): DurationSegments {
            val hh = hhRaw.trim().filter { it.isDigit() }.take(MAX_SEGMENT_DIGITS)
            val mm = mmRaw.trim().filter { it.isDigit() }.take(MAX_SEGMENT_DIGITS)
            val ssClean = stripFractionalSeconds(ssRaw.trim()).orEmpty()
                .filter { it.isDigit() }
                .take(MAX_SEGMENT_DIGITS)
            val hVal = hh.toIntOrNull()
            val mVal = mm.toIntOrNull() ?: 0
            val sVal = ssClean.toIntOrNull() ?: 0
            val isAllZero = hVal == 0 && mVal == 0 && sVal == 0
            val normalizedHours = when {
                hh.isEmpty() -> ""
                isAllZero -> "00"
                hVal == 0 -> ""
                else -> padIfSingle(hh)
            }
            return DurationSegments(
                hours = normalizedHours,
                minutes = padIfSingle(mm),
                seconds = padIfSingle(ssClean)
            )
        }

        private fun stripFractionalSeconds(raw: String): String? {
            val normalized = raw.replace(',', '.')
            val pieces = normalized.split('.')
            val isValidFraction = pieces.size == 1 ||
                (pieces.size == 2 && pieces[1].isNotEmpty() && pieces[1].all { it.isDigit() })
            return if (isValidFraction) pieces[0] else null
        }

        private fun padIfSingle(digits: String): String =
            if (digits.length == 1) "0$digits" else digits
    }
}

private class LastEmittedRef(var value: String)
private class ActiveFocusRef(var focus: FocusInteraction.Focus? = null)

private class DurationFocusControllers(
    val hours: FocusRequester,
    val minutes: FocusRequester,
    val seconds: FocusRequester,
    val containerInteractionSource: MutableInteractionSource,
    val onSegmentFocusChanged: (DurationSegment, Boolean) -> Unit,
    val onRequestCursorToEnd: (DurationSegment) -> Unit
) {
    fun request(segment: DurationSegment?) {
        when (segment) {
            DurationSegment.HOURS -> {
                onRequestCursorToEnd(DurationSegment.HOURS)
                hours.requestFocus()
            }
            DurationSegment.MINUTES -> {
                onRequestCursorToEnd(DurationSegment.MINUTES)
                minutes.requestFocus()
            }
            DurationSegment.SECONDS -> {
                onRequestCursorToEnd(DurationSegment.SECONDS)
                seconds.requestFocus()
            }
            null -> Unit
        }
    }
}

private class DurationCursorEpochs(
    val hoursEpoch: Int,
    val minutesEpoch: Int,
    val secondsEpoch: Int
)

@Composable
private fun SyncContainerFocusEffect(
    isAnyFocused: Boolean,
    interactionSource: MutableInteractionSource
) {
    val activeFocusRef = remember { ActiveFocusRef() }
    LaunchedEffect(isAnyFocused) {
        if (isAnyFocused && activeFocusRef.focus == null) {
            val focus = FocusInteraction.Focus()
            activeFocusRef.focus = focus
            interactionSource.emit(focus)
        } else if (!isAnyFocused) {
            activeFocusRef.focus?.let { prev ->
                activeFocusRef.focus = null
                interactionSource.emit(FocusInteraction.Unfocus(prev))
            }
        }
    }
}

@Composable
private fun rememberDurationFocusControllers(): Pair<DurationFocusControllers, DurationCursorEpochs> {
    val hhRequester = remember { FocusRequester() }
    val mmRequester = remember { FocusRequester() }
    val ssRequester = remember { FocusRequester() }
    var hhFocused by remember { mutableStateOf(false) }
    var mmFocused by remember { mutableStateOf(false) }
    var ssFocused by remember { mutableStateOf(false) }
    var hhCursorEpoch by remember { mutableStateOf(0) }
    var mmCursorEpoch by remember { mutableStateOf(0) }
    var ssCursorEpoch by remember { mutableStateOf(0) }
    val interactionSource = remember { MutableInteractionSource() }
    SyncContainerFocusEffect(hhFocused || mmFocused || ssFocused, interactionSource)

    val controllers = remember(hhRequester, mmRequester, ssRequester, interactionSource) {
        DurationFocusControllers(
            hours = hhRequester,
            minutes = mmRequester,
            seconds = ssRequester,
            containerInteractionSource = interactionSource,
            onSegmentFocusChanged = { segment, focused ->
                when (segment) {
                    DurationSegment.HOURS -> hhFocused = focused
                    DurationSegment.MINUTES -> mmFocused = focused
                    DurationSegment.SECONDS -> ssFocused = focused
                }
            },
            onRequestCursorToEnd = { segment ->
                when (segment) {
                    DurationSegment.HOURS -> hhCursorEpoch++
                    DurationSegment.MINUTES -> mmCursorEpoch++
                    DurationSegment.SECONDS -> ssCursorEpoch++
                }
            }
        )
    }
    return controllers to DurationCursorEpochs(hhCursorEpoch, mmCursorEpoch, ssCursorEpoch)
}

/**
 * Shared Material 3 segmented `HH : MM : SS` numeric duration input component (`ATT-10733`,
 * `REQ-REV-026`, `REQ-REV-027`, `REQ-WKO-040`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DurationInput(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    testTagPrefix: String? = null
) {
    var segments by remember { mutableStateOf(DurationSegments.fromTimeString(value)) }
    val lastEmittedRef = remember { LastEmittedRef(value) }
    LaunchedEffect(value) {
        if (value != lastEmittedRef.value) {
            lastEmittedRef.value = value
            segments = DurationSegments.fromTimeString(value)
        }
    }

    val (focusControllers, cursorEpochs) = rememberDurationFocusControllers()
    val localErrorRes = segments.localValidationErrorRes()
    val effectiveIsError = isError || localErrorRes != null
    val effectiveSupportingText: (@Composable () -> Unit)? = supportingText ?: localErrorRes?.let { errRes ->
        { Text(text = stringResource(errRes)) }
    }
    val placeholders = parseDurationPlaceholders(stringResource(R.string.race_result_official_time_placeholder))
    val containerModifier = modifier
        .padding(top = LABEL_TOP_OVERHANG_DP.dp)
        .defaultMinSize(minHeight = OutlinedTextFieldDefaults.MinHeight)
        .then(if (testTagPrefix != null) Modifier.testTag(testTagPrefix) else Modifier)

    DurationOutlinedContainer(
        label = label,
        enabled = enabled,
        isError = effectiveIsError,
        supportingText = effectiveSupportingText,
        interactionSource = focusControllers.containerInteractionSource,
        modifier = containerModifier
    ) {
        DurationSegmentsRow(
            segments = segments,
            placeholders = placeholders,
            label = label,
            enabled = enabled,
            testTagPrefix = testTagPrefix,
            focusControllers = focusControllers,
            cursorEpochs = cursorEpochs,
            onSegmentEdit = { segment, raw, inserted ->
                val result = segments.onSegmentValueChange(segment, raw, inserted)
                segments = result.segments
                lastEmittedRef.value = result.emittedValue
                onValueChange(result.emittedValue)
                focusControllers.request(result.nextFocus)
                result.segments.valueOf(segment)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DurationOutlinedContainer(
    label: String,
    enabled: Boolean,
    isError: Boolean,
    supportingText: (@Composable () -> Unit)?,
    interactionSource: MutableInteractionSource,
    modifier: Modifier = Modifier,
    innerTextField: @Composable () -> Unit
) {
    val colors = OutlinedTextFieldDefaults.colors()
    Box(modifier = modifier) {
        OutlinedTextFieldDefaults.DecorationBox(
            value = " ",
            innerTextField = innerTextField,
            enabled = enabled,
            singleLine = true,
            visualTransformation = VisualTransformation.None,
            interactionSource = interactionSource,
            isError = isError,
            label = {
                Text(
                    text = label,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            },
            supportingText = supportingText,
            colors = colors,
            contentPadding = OutlinedTextFieldDefaults.contentPadding(start = 10.dp, end = 10.dp),
            container = {
                OutlinedTextFieldDefaults.Container(
                    enabled = enabled,
                    isError = isError,
                    interactionSource = interactionSource,
                    colors = colors,
                    shape = OutlinedTextFieldDefaults.shape
                )
            }
        )
    }
}

@Composable
private fun DurationSegmentsRow(
    segments: DurationSegments,
    placeholders: Triple<String, String, String>,
    label: String,
    enabled: Boolean,
    testTagPrefix: String?,
    focusControllers: DurationFocusControllers,
    cursorEpochs: DurationCursorEpochs,
    onSegmentEdit: (DurationSegment, String, String?) -> String
) {
    val textColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = PLACEHOLDER_ALPHA)
    }
    val tabularStyle = MaterialTheme.typography.bodyLarge.copy(
        color = textColor, fontFeatureSettings = "tnum", textAlign = TextAlign.Center
    )
    val dividerColor = MaterialTheme.colorScheme.onSurfaceVariant
    val trailingTag = testTagPrefix?.let { DurationInputTestTags.trailingArea(it) }

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        DurationSegmentField(
            value = segments.hours, placeholder = placeholders.first,
            contentDescription = "$label ${placeholders.first}", textStyle = tabularStyle,
            enabled = enabled, imeAction = ImeAction.Next, focusRequester = focusControllers.hours,
            cursorToEndEpoch = cursorEpochs.hoursEpoch, onRequestPreviousFocus = null,
            onRequestNextFocus = { focusControllers.request(DurationSegment.MINUTES) },
            testTag = testTagPrefix?.let { DurationInputTestTags.hours(it) },
            onFocusChanged = { focusControllers.onSegmentFocusChanged(DurationSegment.HOURS, it) },
            onValueChange = { raw, inserted -> onSegmentEdit(DurationSegment.HOURS, raw, inserted) }
        )
        DurationColonDivider(style = tabularStyle, color = dividerColor)
        DurationSegmentField(
            value = segments.minutes, placeholder = placeholders.second,
            contentDescription = "$label ${placeholders.second}", textStyle = tabularStyle,
            enabled = enabled, imeAction = ImeAction.Next, focusRequester = focusControllers.minutes,
            cursorToEndEpoch = cursorEpochs.minutesEpoch,
            onRequestPreviousFocus = { focusControllers.request(DurationSegment.HOURS) },
            onRequestNextFocus = { focusControllers.request(DurationSegment.SECONDS) },
            testTag = testTagPrefix?.let { DurationInputTestTags.minutes(it) },
            onFocusChanged = { focusControllers.onSegmentFocusChanged(DurationSegment.MINUTES, it) },
            onValueChange = { raw, inserted -> onSegmentEdit(DurationSegment.MINUTES, raw, inserted) }
        )
        DurationColonDivider(style = tabularStyle, color = dividerColor)
        DurationSegmentField(
            value = segments.seconds, placeholder = placeholders.third,
            contentDescription = "$label ${placeholders.third}", textStyle = tabularStyle,
            enabled = enabled, imeAction = ImeAction.Done, focusRequester = focusControllers.seconds,
            cursorToEndEpoch = cursorEpochs.secondsEpoch,
            onRequestPreviousFocus = { focusControllers.request(DurationSegment.MINUTES) },
            onRequestNextFocus = null,
            testTag = testTagPrefix?.let { DurationInputTestTags.seconds(it) },
            onFocusChanged = { focusControllers.onSegmentFocusChanged(DurationSegment.SECONDS, it) },
            onValueChange = { raw, inserted -> onSegmentEdit(DurationSegment.SECONDS, raw, inserted) }
        )
        DurationTrailingFocusSpacer(
            enabled = enabled, segments = segments, focusControllers = focusControllers,
            modifier = Modifier.weight(1f).then(if (trailingTag != null) Modifier.testTag(trailingTag) else Modifier)
        )
    }
}

@Composable
private fun DurationTrailingFocusSpacer(
    enabled: Boolean,
    segments: DurationSegments,
    focusControllers: DurationFocusControllers,
    modifier: Modifier = Modifier
) {
    val latestSegments = rememberUpdatedState(segments)
    Box(
        modifier = modifier
            .height(SEGMENT_MIN_TOUCH_HEIGHT_DP.dp)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                val current = latestSegments.value
                val target = when {
                    current.isAllBlank -> DurationSegment.HOURS
                    current.minutes.isEmpty() -> DurationSegment.MINUTES
                    else -> DurationSegment.SECONDS
                }
                focusControllers.request(target)
            }
    )
}

@Composable
private fun DurationColonDivider(style: TextStyle, color: Color) {
    Text(
        text = ":",
        style = style.copy(color = color),
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .padding(horizontal = 2.dp)
            .clearAndSetSemantics {}
    )
}

private fun Modifier.backspaceToPrevious(
    isEmpty: () -> Boolean,
    onRequestPreviousFocus: (() -> Unit)?
): Modifier = if (onRequestPreviousFocus != null) {
    onPreviewKeyEvent { keyEvent ->
        val isBackspaceDown = keyEvent.type == KeyEventType.KeyDown &&
            (keyEvent.key == Key.Backspace || keyEvent.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DEL)
        if (isBackspaceDown && isEmpty()) {
            onRequestPreviousFocus()
            true
        } else {
            false
        }
    }
} else {
    this
}

@Composable
private fun rememberManagedSegmentFieldValue(
    value: String,
    cursorToEndEpoch: Int
): MutableState<TextFieldValue> {
    val state = remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    LaunchedEffect(value) {
        if (state.value.text != value) {
            state.value = TextFieldValue(text = value, selection = TextRange(value.length))
        }
    }
    LaunchedEffect(cursorToEndEpoch) {
        if (cursorToEndEpoch > 0) {
            state.value = state.value.copy(selection = TextRange(state.value.text.length))
        }
    }
    return state
}

@Composable
private fun DurationSegmentField(
    value: String,
    placeholder: String,
    contentDescription: String,
    textStyle: TextStyle,
    enabled: Boolean,
    imeAction: ImeAction,
    focusRequester: FocusRequester,
    cursorToEndEpoch: Int,
    onRequestPreviousFocus: (() -> Unit)?,
    onRequestNextFocus: (() -> Unit)?,
    testTag: String?,
    onFocusChanged: (Boolean) -> Unit,
    onValueChange: (String, String?) -> String
) {
    val placeholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = PLACEHOLDER_ALPHA)
    val cursorColor = MaterialTheme.colorScheme.primary
    var fieldValue by rememberManagedSegmentFieldValue(value, cursorToEndEpoch)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minHeight = SEGMENT_MIN_TOUCH_HEIGHT_DP.dp)
            .padding(horizontal = 2.dp)
    ) {
        Text(
            text = DEFAULT_MM_PLACEHOLDER,
            style = textStyle,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alpha(0f).clearAndSetSemantics {}
        )
        BasicTextField(
            value = fieldValue,
            onValueChange = { incoming ->
                fieldValue = applySegmentTextFieldEdit(fieldValue, incoming, onValueChange)
            },
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(cursorColor),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
            keyboardActions = KeyboardActions(onNext = { onRequestNextFocus?.invoke() }),
            decorationBox = { innerTextField ->
                DurationSegmentPlaceholderBox(value, placeholder, textStyle, placeholderColor, innerTextField)
            },
            modifier = Modifier
                .matchParentSize()
                .focusRequester(focusRequester)
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .backspaceToPrevious(
                    isEmpty = { fieldValue.text.isEmpty() },
                    onRequestPreviousFocus = onRequestPreviousFocus
                )
                .semantics { this.contentDescription = contentDescription }
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
        )
    }
}

private fun applySegmentTextFieldEdit(
    previous: TextFieldValue,
    incoming: TextFieldValue,
    onValueChange: (String, String?) -> String
): TextFieldValue {
    if (incoming.text == previous.text) return incoming
    val inserted = DurationSegments.extractInsertedText(previous, incoming)
    val nextText = onValueChange(incoming.text, inserted)
    val isSmartPasteRewrite = inserted != null &&
        (inserted.contains(':') || inserted.count { it.isDigit() } >= PASTE_DIGITS_MMSS)
    val nextSelection = if (isSmartPasteRewrite) {
        TextRange(nextText.length)
    } else {
        TextRange(incoming.selection.end.coerceIn(0, nextText.length))
    }
    return TextFieldValue(text = nextText, selection = nextSelection)
}

@Composable
private fun DurationSegmentPlaceholderBox(
    value: String,
    placeholder: String,
    textStyle: TextStyle,
    placeholderColor: Color,
    innerTextField: @Composable () -> Unit
) {
    Box(contentAlignment = Alignment.Center) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = textStyle.copy(color = placeholderColor),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
        innerTextField()
    }
}

private fun parseDurationPlaceholders(raw: String): Triple<String, String, String> {
    val parts = raw.split(":")
    return if (parts.size == PARTS_HHMMSS && parts.all { it.isNotBlank() }) {
        Triple(parts[0].trim(), parts[1].trim(), parts[2].trim())
    } else {
        Triple(DEFAULT_HH_PLACEHOLDER, DEFAULT_MM_PLACEHOLDER, DEFAULT_SS_PLACEHOLDER)
    }
}

/**
 * Responsive 2-field container for pairing Distance and [DurationInput]: renders side-by-side in a
 * 2-column `Row` on standard viewports, and stacks vertically in a `Column` on compact high-scale
 * viewports (`360dp @ 1.3x`) so neither labels nor tabular digits clip (`Rule 8.5`).
 */
@Composable
fun ResponsiveDurationFieldPair(
    modifier: Modifier = Modifier,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stackVertically = (maxWidth.value / fontScale) < COMPACT_PAIR_STACK_THRESHOLD_DP
        if (stackVertically) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

@Preview(name = "DurationInput States Light", showBackground = true)
@Preview(name = "DurationInput States Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewDurationInputStates() {
    ATrainingTrackerTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DurationInput(
                    value = "",
                    onValueChange = {},
                    label = stringResource(R.string.race_result_official_time_label),
                    modifier = Modifier.fillMaxWidth()
                )
                DurationInput(
                    value = "1:28:42",
                    onValueChange = {},
                    label = stringResource(R.string.race_result_official_time_label),
                    modifier = Modifier.fillMaxWidth()
                )
                DurationInput(
                    value = "02:45",
                    onValueChange = {},
                    label = stringResource(R.string.race_result_split_t1),
                    modifier = Modifier.fillMaxWidth()
                )
                DurationInput(
                    value = "0:65:10",
                    onValueChange = {},
                    label = stringResource(R.string.race_result_official_time_label),
                    isError = true,
                    supportingText = { Text(stringResource(R.string.race_result_error_invalid_time)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
