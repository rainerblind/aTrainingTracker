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

package com.atrainingtracker.trainingtracker.tcx.parser

import com.atrainingtracker.trainingtracker.tcx.serializer.TcxSerializer
import java.io.InputStream

/**
 * Bounded O(1)-memory streaming [InputStream] wrapper repairing legacy aTrainingTracker TCX
 * files where an `<Activity>` omits the opening `<Lap ...>` and `<Track>` tags before its first
 * `<Trackpoint>` while still emitting closing `</Track></Lap>` tags (`ATT-10640`, `REQ-MIG-068`).
 */
internal class LegacyTcxLapRepairInputStream(
    private val delegate: InputStream
) : InputStream() {

    private enum class LexState {
        TEXT,
        TAG_PREFIX,
        TAG_ATTR,
        COMMENT,
        CDATA,
        PI,
        DECL
    }

    private enum class TagKind {
        OTHER,
        ACTIVITY_OPEN,
        ACTIVITY_CHILD_OPEN,
        ID_OPEN,
        CLOSING
    }

    private val inBuf = ByteArray(IN_BUFFER_SIZE)
    private var inPos = 0
    private var inLen = 0
    private var eofReached = false

    private val outBuf = ByteArray(OUT_BUFFER_SIZE)
    private var outPos = 0
    private var outLen = 0

    private val prefixBuf = ByteArray(MAX_TAG_PREFIX_BYTES)
    private var prefixLen = 0

    private val idBuf = ByteArray(MAX_ID_BYTES)
    private var idLen = 0
    private var idOverflowed = false

    private var state = LexState.TEXT
    private var currentTagKind = TagKind.OTHER
    private var quoteChar = 0
    private var lastAttrByte = 0
    private var commentDashCount = 0
    private var cdataBracketCount = 0
    private var piPrevByte = 0
    private var declBracketDepth = 0

    private var inActivity = false
    private var activityChildDepth = 0
    private var seenLapOrTrackInActivity = false
    private var capturingId = false
    private var capturedActivityId: String? = null

    override fun read(): Int {
        if (outPos >= outLen && !refillOutBuffer()) {
            return -1
        }
        return outBuf[outPos++].toInt() and BYTE_MASK
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (off < 0 || len < 0 || len > b.size - off) {
            throw IndexOutOfBoundsException("Invalid offset=$off, len=$len for array size=${b.size}")
        }
        val result: Int
        if (len == 0) {
            result = 0
        } else if (outPos >= outLen && !refillOutBuffer()) {
            result = -1
        } else {
            val toCopy = minOf(outLen - outPos, len)
            System.arraycopy(outBuf, outPos, b, off, toCopy)
            outPos += toCopy
            result = toCopy
        }
        return result
    }

    override fun close() {
        delegate.close()
    }

    private fun refillOutBuffer(): Boolean {
        outPos = 0
        outLen = 0
        while (outLen == 0 && !eofReached) {
            pump()
        }
        return outLen > 0
    }

    private fun nextByte(): Int {
        var result = -1
        if (inPos < inLen) {
            result = inBuf[inPos++].toInt() and BYTE_MASK
        } else if (!eofReached) {
            val read = delegate.read(inBuf)
            if (read <= 0) {
                eofReached = true
            } else {
                inPos = 0
                inLen = read
                result = inBuf[inPos++].toInt() and BYTE_MASK
            }
        }
        return result
    }

    private fun emitByte(b: Int) {
        outBuf[outLen++] = b.toByte()
    }

    private fun emitBytes(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size) {
        System.arraycopy(bytes, offset, outBuf, outLen, length)
        outLen += length
    }

    private fun recordIdByte(b: Int) {
        if (!capturingId) return
        if (idLen < MAX_ID_BYTES) {
            idBuf[idLen++] = b.toByte()
        } else {
            idOverflowed = true
        }
    }

    private fun pump() {
        while (!eofReached && outLen < OUT_SOFT_LIMIT) {
            when (state) {
                LexState.TEXT -> pumpText()
                LexState.TAG_PREFIX -> {
                    if (outLen > 0) return
                    pumpTagPrefix()
                }
                LexState.TAG_ATTR -> pumpTagAttr()
                LexState.COMMENT -> pumpComment()
                LexState.CDATA -> pumpCdata()
                LexState.PI -> pumpPi()
                LexState.DECL -> pumpDecl()
            }
        }
    }

    private fun pumpText() {
        while (outLen < OUT_SOFT_LIMIT) {
            val b = nextByte()
            if (b == -1) return
            if (b == LT_BYTE) {
                prefixBuf[0] = LT_BYTE.toByte()
                prefixLen = 1
                state = LexState.TAG_PREFIX
                return
            }
            emitByte(b)
            recordIdByte(b)
        }
    }

    private fun pumpTagPrefix() {
        var done = false
        while (!done) {
            val b = nextByte()
            if (b == -1) {
                emitBytes(prefixBuf, 0, prefixLen)
                state = LexState.TEXT
                done = true
            } else {
                prefixBuf[prefixLen++] = b.toByte()
                when {
                    tryEnterSpecialConstruct() -> done = true
                    isTagNameDelimiter(b, prefixLen) -> {
                        completeTagName(b)
                        done = true
                    }
                    prefixLen == prefixBuf.size -> {
                        emitBytes(prefixBuf, 0, prefixLen)
                        currentTagKind = TagKind.OTHER
                        state = LexState.TAG_ATTR
                        quoteChar = 0
                        lastAttrByte = 0
                        done = true
                    }
                }
            }
        }
    }

    private fun tryEnterSpecialConstruct(): Boolean {
        val matched = when {
            prefixLen == 2 && prefixBuf[1] == QUESTION_BYTE.toByte() -> {
                emitBytes(prefixBuf, 0, prefixLen)
                state = LexState.PI
                piPrevByte = 0
                true
            }
            prefixLen == COMMENT_PREFIX_BYTES.size && matchesPrefix(COMMENT_PREFIX_BYTES) -> {
                emitBytes(prefixBuf, 0, prefixLen)
                state = LexState.COMMENT
                commentDashCount = 0
                true
            }
            prefixLen == CDATA_PREFIX_BYTES.size && matchesPrefix(CDATA_PREFIX_BYTES) -> {
                emitBytes(prefixBuf, 0, prefixLen)
                state = LexState.CDATA
                cdataBracketCount = 0
                true
            }
            prefixLen >= 2 && prefixBuf[1] == BANG_BYTE.toByte() && !couldBeCommentOrCdata() -> {
                emitBytes(prefixBuf, 0, prefixLen)
                if (prefixBuf[prefixLen - 1] == GT_BYTE.toByte()) {
                    state = LexState.TEXT
                } else {
                    state = LexState.DECL
                    quoteChar = 0
                    declBracketDepth = 0
                }
                true
            }
            else -> false
        }
        return matched
    }

    private fun matchesPrefix(target: ByteArray): Boolean {
        return prefixLen == target.size && (0 until target.size).all { prefixBuf[it] == target[it] }
    }

    private fun couldBeCommentOrCdata(): Boolean {
        return isPrefixOf(COMMENT_PREFIX_BYTES) || isPrefixOf(CDATA_PREFIX_BYTES)
    }

    private fun isPrefixOf(target: ByteArray): Boolean {
        return prefixLen <= target.size && (0 until prefixLen).all { prefixBuf[it] == target[it] }
    }

    private fun completeTagName(delimiter: Int) {
        val isClosing = prefixLen >= MIN_CLOSING_PREFIX_LEN && prefixBuf[1] == SLASH_BYTE.toByte()
        val nameStart = if (isClosing) 2 else 1
        val nameEnd = prefixLen - 1
        val rawName = if (nameEnd > nameStart) {
            String(prefixBuf, nameStart, nameEnd - nameStart, Charsets.US_ASCII)
        } else {
            ""
        }
        val colonIdx = rawName.lastIndexOf(':')
        val localName = if (colonIdx >= 0) rawName.substring(colonIdx + 1) else rawName
        val nsPrefix = if (colonIdx >= 0) rawName.substring(0, colonIdx + 1) else ""

        onTagNameParsed(isClosing, localName, nsPrefix)
        emitBytes(prefixBuf, 0, nameEnd)

        state = LexState.TAG_ATTR
        quoteChar = 0
        lastAttrByte = 0
        processAttrByte(delimiter)
    }

    private fun onTagNameParsed(isClosing: Boolean, localName: String, nsPrefix: String) {
        if (isClosing) {
            handleClosingTag(localName)
        } else {
            handleOpeningTag(localName, nsPrefix)
        }
    }

    private fun handleOpeningTag(localName: String, nsPrefix: String) {
        if (!inActivity) {
            if (localName == TAG_ACTIVITY) {
                inActivity = true
                activityChildDepth = 0
                seenLapOrTrackInActivity = false
                capturedActivityId = null
                capturingId = false
                currentTagKind = TagKind.ACTIVITY_OPEN
            } else {
                currentTagKind = TagKind.OTHER
            }
            return
        }

        if (activityChildDepth == 0) {
            when (localName) {
                TAG_TRACKPOINT -> {
                    if (!seenLapOrTrackInActivity) {
                        injectLapAndTrack(nsPrefix)
                        seenLapOrTrackInActivity = true
                    }
                    currentTagKind = TagKind.ACTIVITY_CHILD_OPEN
                }
                TAG_LAP, TAG_TRACK -> {
                    seenLapOrTrackInActivity = true
                    currentTagKind = TagKind.ACTIVITY_CHILD_OPEN
                }
                TAG_ID -> {
                    if (!seenLapOrTrackInActivity) {
                        capturingId = true
                        idLen = 0
                        idOverflowed = false
                        currentTagKind = TagKind.ID_OPEN
                    } else {
                        currentTagKind = TagKind.ACTIVITY_CHILD_OPEN
                    }
                }
                else -> currentTagKind = TagKind.ACTIVITY_CHILD_OPEN
            }
        } else {
            capturingId = false
            currentTagKind = TagKind.ACTIVITY_CHILD_OPEN
        }
        activityChildDepth++
    }

    private fun handleClosingTag(localName: String) {
        currentTagKind = TagKind.CLOSING
        if (!inActivity) return
        if (localName == TAG_ACTIVITY && activityChildDepth == 0) {
            inActivity = false
            seenLapOrTrackInActivity = false
            capturingId = false
            capturedActivityId = null
            return
        }
        if (capturingId && localName == TAG_ID && activityChildDepth == 1) {
            capturedActivityId = finalizeCapturedId()
            capturingId = false
        }
        if (activityChildDepth > 0) {
            activityChildDepth--
        }
    }

    private fun injectLapAndTrack(nsPrefix: String) {
        val escapedId = capturedActivityId
        val opening = if (escapedId != null) {
            "<${nsPrefix}Lap StartTime=\"$escapedId\"><${nsPrefix}Track>"
        } else {
            "<${nsPrefix}Lap><${nsPrefix}Track>"
        }
        val bytes = opening.toByteArray(Charsets.UTF_8)
        emitBytes(bytes)
    }

    private fun finalizeCapturedId(): String? {
        if (idOverflowed || idLen <= 0) return null
        val trimmed = String(idBuf, 0, idLen, Charsets.UTF_8).trim()
        return if (trimmed.isEmpty()) {
            null
        } else {
            val unescaped = if ('&' in trimmed) {
                trimmed
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&apos;", "'")
                    .replace("&amp;", "&")
            } else {
                trimmed
            }
            TcxSerializer.escapeXml(unescaped)
        }
    }

    private fun pumpTagAttr() {
        while (outLen < OUT_SOFT_LIMIT) {
            val b = nextByte()
            if (b == -1 || processAttrByte(b)) return
        }
    }

    private fun processAttrByte(b: Int): Boolean {
        emitByte(b)
        var tagEnded = false
        if (quoteChar != 0) {
            if (b == quoteChar) {
                quoteChar = 0
            }
            lastAttrByte = b
        } else if (b == DOUBLE_QUOTE_BYTE || b == SINGLE_QUOTE_BYTE) {
            quoteChar = b
            lastAttrByte = b
        } else if (b == GT_BYTE) {
            if (lastAttrByte == SLASH_BYTE) {
                undoSelfClosingTag()
            }
            state = LexState.TEXT
            tagEnded = true
        } else if (!isAsciiWhitespace(b)) {
            lastAttrByte = b
        }
        return tagEnded
    }

    private fun undoSelfClosingTag() {
        when (currentTagKind) {
            TagKind.ACTIVITY_OPEN -> {
                inActivity = false
                activityChildDepth = 0
                seenLapOrTrackInActivity = false
                capturingId = false
                capturedActivityId = null
            }
            TagKind.ID_OPEN -> {
                capturingId = false
                if (activityChildDepth > 0) activityChildDepth--
            }
            TagKind.ACTIVITY_CHILD_OPEN -> {
                if (activityChildDepth > 0) activityChildDepth--
            }
            TagKind.OTHER, TagKind.CLOSING -> Unit
        }
    }

    private fun pumpComment() {
        while (outLen < OUT_SOFT_LIMIT) {
            val b = nextByte()
            if (b == -1) return
            emitByte(b)
            if (b == DASH_BYTE) {
                commentDashCount = minOf(commentDashCount + 1, 2)
            } else if (b == GT_BYTE && commentDashCount == 2) {
                state = LexState.TEXT
                return
            } else {
                commentDashCount = 0
            }
        }
    }

    private fun pumpCdata() {
        while (outLen < OUT_SOFT_LIMIT) {
            val b = nextByte()
            if (b == -1) return
            emitByte(b)
            if (b == RBRACKET_BYTE) {
                if (cdataBracketCount == 2) {
                    recordIdByte(RBRACKET_BYTE)
                } else {
                    cdataBracketCount++
                }
            } else if (b == GT_BYTE && cdataBracketCount == 2) {
                state = LexState.TEXT
                return
            } else {
                repeat(cdataBracketCount) { recordIdByte(RBRACKET_BYTE) }
                cdataBracketCount = 0
                recordIdByte(b)
            }
        }
    }

    private fun pumpPi() {
        while (outLen < OUT_SOFT_LIMIT) {
            val b = nextByte()
            if (b == -1) return
            emitByte(b)
            if (piPrevByte == QUESTION_BYTE && b == GT_BYTE) {
                state = LexState.TEXT
                return
            }
            piPrevByte = b
        }
    }

    private fun pumpDecl() {
        while (outLen < OUT_SOFT_LIMIT) {
            val b = nextByte()
            if (b == -1) return
            emitByte(b)
            if (quoteChar != 0) {
                if (b == quoteChar) quoteChar = 0
            } else if (b == DOUBLE_QUOTE_BYTE || b == SINGLE_QUOTE_BYTE) {
                quoteChar = b
            } else if (b == LBRACKET_BYTE) {
                declBracketDepth++
            } else if (b == RBRACKET_BYTE && declBracketDepth > 0) {
                declBracketDepth--
            } else if (b == GT_BYTE && declBracketDepth == 0) {
                state = LexState.TEXT
                return
            }
        }
    }

    companion object {
        private const val IN_BUFFER_SIZE = 8192
        private const val OUT_BUFFER_SIZE = 4096
        private const val OUT_SOFT_LIMIT = 2048
        private const val MAX_TAG_PREFIX_BYTES = 256
        private const val MAX_ID_BYTES = 256
        private const val MIN_CLOSING_PREFIX_LEN = 3
        private const val BYTE_MASK = 0xFF

        private const val LT_BYTE = '<'.code
        private const val GT_BYTE = '>'.code
        private const val SLASH_BYTE = '/'.code
        private const val QUESTION_BYTE = '?'.code
        private const val BANG_BYTE = '!'.code
        private const val DASH_BYTE = '-'.code
        private const val LBRACKET_BYTE = '['.code
        private const val RBRACKET_BYTE = ']'.code
        private const val DOUBLE_QUOTE_BYTE = '"'.code
        private const val SINGLE_QUOTE_BYTE = '\''.code

        private val COMMENT_PREFIX_BYTES = "<!--".toByteArray(Charsets.US_ASCII)
        private val CDATA_PREFIX_BYTES = "<![CDATA[".toByteArray(Charsets.US_ASCII)

        private const val TAG_ACTIVITY = "Activity"
        private const val TAG_ID = "Id"
        private const val TAG_LAP = "Lap"
        private const val TAG_TRACK = "Track"
        private const val TAG_TRACKPOINT = "Trackpoint"

        private fun isAsciiWhitespace(b: Int): Boolean {
            return b == ' '.code || b == '\t'.code || b == '\r'.code || b == '\n'.code
        }

        private fun isTagNameDelimiter(b: Int, currentPrefixLen: Int): Boolean {
            return isAsciiWhitespace(b) || b == GT_BYTE || (b == SLASH_BYTE && currentPrefixLen > 2)
        }
    }
}
