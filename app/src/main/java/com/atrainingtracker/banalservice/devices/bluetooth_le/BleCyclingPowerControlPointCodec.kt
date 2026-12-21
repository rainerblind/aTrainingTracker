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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.devices.bluetooth_le

import com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV20Helper
import com.atrainingtracker.banalservice.devices.power.CrankLengthSupport
import com.atrainingtracker.banalservice.devices.power.DefaultPowerMeterTimeoutScheduler
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationClient
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError
import com.atrainingtracker.banalservice.devices.power.PowerMeterCancellable
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot
import com.atrainingtracker.banalservice.devices.power.PowerMeterCrankLengthCallback
import com.atrainingtracker.banalservice.devices.power.PowerMeterOperationState
import com.atrainingtracker.banalservice.devices.power.PowerMeterSnapshotListener
import com.atrainingtracker.banalservice.devices.power.PowerMeterTimeoutScheduler
import kotlin.math.roundToInt

/**
 * Decoded Bluetooth SIG Cycling Power Service v1.1 `0x2A65` feature bitmask relevant to control-point
 * calibration and crank-length adjustment (`REQ-CON-083.2`).
 */
data class CyclingPowerFeatureCapabilities(
    val rawBitmask: Int,
    val offsetCompensationSupported: Boolean,
    val crankLengthAdjustmentSupported: Boolean,
    val enhancedOffsetCompensationSupported: Boolean
)

/**
 * Decoded Bluetooth SIG Cycling Power Service v1.1 `0x2A66` Response Code (`0x20`) indication payload.
 */
sealed interface BleControlPointResponse {
    val requestOpCode: Int

    data class OffsetCompensationSuccess(
        override val requestOpCode: Int,
        val offsetValue: Int?
    ) : BleControlPointResponse

    data class CrankLengthReadSuccess(
        override val requestOpCode: Int,
        val crankLengthMm: Double
    ) : BleControlPointResponse

    data class SetCrankLengthSuccess(
        override val requestOpCode: Int
    ) : BleControlPointResponse

    data class Failure(
        override val requestOpCode: Int,
        val responseValue: Int,
        val failureParameter: Int?,
        val error: PowerMeterCalibrationError
    ) : BleControlPointResponse
}

/**
 * Pure-JVM Bluetooth SIG Cycling Power Service (CPS v1.1) wire codec for `0x2A65` Feature flags
 * and `0x2A66` Cycling Power Control Point (`REQ-CON-083.2`).
 *
 * Authoritative CPS v1.1 OpCodes:
 * - `0x04`: Set Crank Length (`UINT16_LE` in `0.5 mm` resolution)
 * - `0x05`: Request Crank Length
 * - `0x0C`: Start Offset Compensation (`0x2A65` Bit 9)
 * - `0x10`: Start Enhanced Offset Compensation (decimal `16`, `0x2A65` Bit 19; never `0x16` RFU / `0x08` Chain Weight)
 * - `0x20`: Response Code (`[0x20, reqOp, status, ...]`, where Enhanced `0x10` Incorrect Calibration Position
 *   is `[0x20, 0x10, 0x04, 0x01]` and `0x10` success allows optional trailing manufacturer bytes with `size >= 5`).
 */
object BleCyclingPowerControlPointCodec {
    const val FEATURE_BIT_OFFSET_COMPENSATION: Int = 1 shl 9
    const val FEATURE_BIT_CRANK_LENGTH_ADJUSTMENT: Int = 1 shl 12
    const val FEATURE_BIT_ENHANCED_OFFSET_COMPENSATION: Int = 1 shl 19

    const val OPCODE_SET_CRANK_LENGTH: Int = 0x04
    const val OPCODE_REQUEST_CRANK_LENGTH: Int = 0x05
    const val OPCODE_START_OFFSET_COMPENSATION: Int = 0x0C
    const val OPCODE_START_ENHANCED_OFFSET_COMPENSATION: Int = 0x10
    const val OPCODE_RESPONSE_CODE: Int = 0x20

    const val RESPONSE_SUCCESS: Int = 0x01
    const val RESPONSE_OP_CODE_NOT_SUPPORTED: Int = 0x02
    const val RESPONSE_INVALID_OPERAND: Int = 0x03
    const val RESPONSE_OPERATION_FAILED: Int = 0x04
    const val RESPONSE_NON_STANDARD_INCORRECT_POSITION: Int = 0x05

    const val ENHANCED_FAILURE_INCORRECT_CALIBRATION_POSITION: Int = 0x01

    private const val BYTE_MASK: Int = 0xFF
    private const val SHIFT_BYTE_1: Int = 8
    private const val SHIFT_BYTE_2: Int = 16
    private const val SHIFT_BYTE_3: Int = 24
    private const val FEATURE_PAYLOAD_MIN_BYTES: Int = 4
    private const val RESPONSE_MIN_BYTES: Int = 3
    private const val RESPONSE_FAILURE_PARAM_MIN_BYTES: Int = 4
    private const val RESPONSE_U16_PAYLOAD_MIN_BYTES: Int = 5
    private const val IDX_REQ_OPCODE: Int = 1
    private const val IDX_STATUS: Int = 2
    private const val IDX_PAYLOAD_LO: Int = 3
    private const val IDX_PAYLOAD_HI: Int = 4
    private const val HALF_MM_UNITS_PER_MM: Double = 2.0

    /**
     * Decodes a 32-bit little-endian `0x2A65` Cycling Power Feature characteristic value.
     */
    @JvmStatic
    fun decodeFeatureFlags(payload: ByteArray?): CyclingPowerFeatureCapabilities? {
        if (payload == null || payload.size < FEATURE_PAYLOAD_MIN_BYTES) return null
        val mask = (payload[0].toInt() and BYTE_MASK) or
            ((payload[1].toInt() and BYTE_MASK) shl SHIFT_BYTE_1) or
            ((payload[IDX_STATUS].toInt() and BYTE_MASK) shl SHIFT_BYTE_2) or
            ((payload[IDX_PAYLOAD_LO].toInt() and BYTE_MASK) shl SHIFT_BYTE_3)
        return CyclingPowerFeatureCapabilities(
            rawBitmask = mask,
            offsetCompensationSupported = (mask and FEATURE_BIT_OFFSET_COMPENSATION) != 0,
            crankLengthAdjustmentSupported = (mask and FEATURE_BIT_CRANK_LENGTH_ADJUSTMENT) != 0,
            enhancedOffsetCompensationSupported = (mask and FEATURE_BIT_ENHANCED_OFFSET_COMPENSATION) != 0
        )
    }

    @JvmStatic
    fun encodeStartOffsetCompensation(): ByteArray = byteArrayOf(OPCODE_START_OFFSET_COMPENSATION.toByte())

    @JvmStatic
    fun encodeStartEnhancedOffsetCompensation(): ByteArray =
        byteArrayOf(OPCODE_START_ENHANCED_OFFSET_COMPENSATION.toByte())

    @JvmStatic
    fun encodeRequestCrankLength(): ByteArray = byteArrayOf(OPCODE_REQUEST_CRANK_LENGTH.toByte())

    /**
     * Encodes `0x04` Set Crank Length (`[0x04, lo, hi]` in `0.5 mm` `UINT16_LE` units),
     * or returns `null` if [crankLengthMm] is outside `110.0..237.5 mm` or not a `0.5 mm` multiple.
     */
    @JvmStatic
    fun encodeSetCrankLength(crankLengthMm: Double): ByteArray? {
        if (!DevicesDatabaseMigrationV20Helper.isValidCrankLengthMm(crankLengthMm)) return null
        val units = (crankLengthMm * HALF_MM_UNITS_PER_MM).roundToInt()
        return byteArrayOf(
            OPCODE_SET_CRANK_LENGTH.toByte(),
            (units and BYTE_MASK).toByte(),
            ((units ushr SHIFT_BYTE_1) and BYTE_MASK).toByte()
        )
    }

    /**
     * Decodes a `0x2A66` indication payload beginning with Response Code `0x20`.
     */
    @JvmStatic
    fun decodeResponse(payload: ByteArray?): BleControlPointResponse? {
        if (payload == null ||
            payload.size < RESPONSE_MIN_BYTES ||
            (payload[0].toInt() and BYTE_MASK) != OPCODE_RESPONSE_CODE
        ) {
            return null
        }
        val reqOp = payload[IDX_REQ_OPCODE].toInt() and BYTE_MASK
        val status = payload[IDX_STATUS].toInt() and BYTE_MASK
        return if (status == RESPONSE_SUCCESS) {
            decodeSuccessResponse(payload, reqOp, status)
        } else {
            decodeFailureResponse(payload, reqOp, status)
        }
    }

    private fun readUint16Le(payload: ByteArray): Int =
        (payload[IDX_PAYLOAD_LO].toInt() and BYTE_MASK) or
            ((payload[IDX_PAYLOAD_HI].toInt() and BYTE_MASK) shl SHIFT_BYTE_1)

    private fun decodeSuccessResponse(
        payload: ByteArray,
        reqOp: Int,
        status: Int
    ): BleControlPointResponse = when (reqOp) {
        OPCODE_START_OFFSET_COMPENSATION,
        OPCODE_START_ENHANCED_OFFSET_COMPENSATION -> {
            val offset: Int? = if (payload.size >= RESPONSE_U16_PAYLOAD_MIN_BYTES) {
                readUint16Le(payload).toShort().toInt()
            } else {
                null
            }
            BleControlPointResponse.OffsetCompensationSuccess(reqOp, offset)
        }
        OPCODE_REQUEST_CRANK_LENGTH -> decodeCrankLengthSuccessPayload(payload, reqOp, status)
        OPCODE_SET_CRANK_LENGTH -> BleControlPointResponse.SetCrankLengthSuccess(reqOp)
        else -> BleControlPointResponse.Failure(reqOp, status, null, PowerMeterCalibrationError.OPERATION_FAILED)
    }

    private fun decodeCrankLengthSuccessPayload(
        payload: ByteArray,
        reqOp: Int,
        status: Int
    ): BleControlPointResponse {
        if (payload.size < RESPONSE_U16_PAYLOAD_MIN_BYTES) {
            return BleControlPointResponse.Failure(reqOp, status, null, PowerMeterCalibrationError.OPERATION_FAILED)
        }
        val mm = readUint16Le(payload) / HALF_MM_UNITS_PER_MM
        return if (DevicesDatabaseMigrationV20Helper.isValidCrankLengthMm(mm)) {
            BleControlPointResponse.CrankLengthReadSuccess(reqOp, mm)
        } else {
            BleControlPointResponse.Failure(reqOp, status, null, PowerMeterCalibrationError.INVALID_OPERAND)
        }
    }

    private fun decodeFailureResponse(
        payload: ByteArray,
        reqOp: Int,
        status: Int
    ): BleControlPointResponse.Failure {
        val failureParam = if (payload.size >= RESPONSE_FAILURE_PARAM_MIN_BYTES) {
            payload[IDX_PAYLOAD_LO].toInt() and BYTE_MASK
        } else {
            null
        }
        val isEnhancedPositionError = status == RESPONSE_OPERATION_FAILED &&
            reqOp == OPCODE_START_ENHANCED_OFFSET_COMPENSATION &&
            failureParam == ENHANCED_FAILURE_INCORRECT_CALIBRATION_POSITION
        val error = when {
            status == RESPONSE_OP_CODE_NOT_SUPPORTED -> PowerMeterCalibrationError.UNSUPPORTED
            status == RESPONSE_INVALID_OPERAND -> PowerMeterCalibrationError.INVALID_OPERAND
            isEnhancedPositionError || status == RESPONSE_NON_STANDARD_INCORRECT_POSITION ->
                PowerMeterCalibrationError.INCORRECT_CALIBRATION_POSITION
            else -> PowerMeterCalibrationError.OPERATION_FAILED
        }
        return BleControlPointResponse.Failure(reqOp, status, failureParam, error)
    }
}

/**
 * Pure-JVM state machine coordinating single-flight BLE `0x2A66` Control Point commands,
 * `0x10 -> 0x0C` fallback, CCCD readiness gating, and `15 s` timeouts (`REQ-CON-083.2`).
 *
 * All public mutators are invoked on `BTLEBikePowerDevice`'s serialized `mHandler` thread.
 */
class BleCyclingPowerControlPointController @JvmOverloads constructor(
    private val deviceId: Long,
    private val writeCommand: (requestId: Long, payload: ByteArray) -> Unit,
    private val timeoutScheduler: PowerMeterTimeoutScheduler = DefaultPowerMeterTimeoutScheduler,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private enum class CccdState { ABSENT, ENABLING, READY, FAILED }
    private enum class PendingKind { CALIBRATION, CRANK_READ_PROBE, CRANK_READ_USER, CRANK_SET }

    private data class PendingCommand(
        val id: Long,
        val kind: PendingKind,
        var activeOpCode: Int,
        var fallbackToStandardAllowed: Boolean = false,
        val targetCrankLengthMm: Double? = null,
        val calibrationCallback: PowerMeterCalibrationCallback? = null,
        val crankCallback: PowerMeterCrankLengthCallback? = null,
        var timeoutHandle: PowerMeterCancellable? = null
    )

    private var cccdState: CccdState = CccdState.ABSENT
    private var features: CyclingPowerFeatureCapabilities? = null
    private var hasProbedCrankLength: Boolean = false
    private var nextRequestId: Long = 0L
    private var pending: PendingCommand? = null
    private var snapshotListener: PowerMeterSnapshotListener? = null
    @Volatile
    private var snapshot: PowerMeterControlSnapshot = PowerMeterControlSnapshot(deviceId = deviceId)

    fun getSnapshot(): PowerMeterControlSnapshot = snapshot

    fun setSnapshotListener(listener: PowerMeterSnapshotListener?) {
        snapshotListener = listener
        listener?.onSnapshotChanged(snapshot)
    }

    fun onServiceConfigured(hasControlPoint: Boolean, enablingCccd: Boolean) {
        cancelPendingInternal(PowerMeterCalibrationError.DISCONNECTED, updateOpState = false)
        features = null
        hasProbedCrankLength = false
        cccdState = when {
            !hasControlPoint -> CccdState.ABSENT
            enablingCccd -> CccdState.ENABLING
            else -> CccdState.FAILED
        }
        val initialCrankSupport = if (hasControlPoint && enablingCccd) {
            CrankLengthSupport.UNKNOWN
        } else {
            CrankLengthSupport.UNSUPPORTED
        }
        snapshot = snapshot.copy(
            isConnected = true,
            offsetCompensationSupported = hasControlPoint && enablingCccd,
            crankLengthSupport = initialCrankSupport,
            operationState = PowerMeterOperationState.Idle
        )
        notifySnapshot()
    }

    fun onCccdWriteResult(success: Boolean) {
        if (cccdState == CccdState.ABSENT) return
        if (success) {
            cccdState = CccdState.READY
            recomputeCapabilities()
            maybeStartCrankLengthProbe()
        } else {
            cccdState = CccdState.FAILED
            val failed = pending
            pending = null
            failed?.timeoutHandle?.cancel()
            snapshot = snapshot.copy(
                offsetCompensationSupported = false,
                crankLengthSupport = CrankLengthSupport.UNSUPPORTED,
                operationState = when (failed?.kind) {
                    PendingKind.CALIBRATION -> PowerMeterOperationState.CalibrationFailure(
                        PowerMeterCalibrationError.OPERATION_FAILED,
                        clockMs()
                    )
                    PendingKind.CRANK_READ_USER, PendingKind.CRANK_SET -> PowerMeterOperationState.CrankLengthFailure(
                        PowerMeterCalibrationError.OPERATION_FAILED,
                        clockMs()
                    )
                    PendingKind.CRANK_READ_PROBE, null -> snapshot.operationState
                }
            )
            notifySnapshot()
            deliverFailure(failed, PowerMeterCalibrationError.OPERATION_FAILED)
        }
    }

    fun onFeaturesRead(capabilities: CyclingPowerFeatureCapabilities) {
        features = capabilities
        recomputeCapabilities()
        maybeStartCrankLengthProbe()
    }

    fun onDisconnected(reason: PowerMeterCalibrationError = PowerMeterCalibrationError.DISCONNECTED) {
        cccdState = CccdState.ABSENT
        features = null
        hasProbedCrankLength = false
        val aborted = pending
        pending = null
        aborted?.timeoutHandle?.cancel()
        val nextOpState = when (aborted?.kind) {
            PendingKind.CALIBRATION -> PowerMeterOperationState.CalibrationFailure(reason, clockMs())
            PendingKind.CRANK_READ_USER, PendingKind.CRANK_SET ->
                PowerMeterOperationState.CrankLengthFailure(reason, clockMs())
            PendingKind.CRANK_READ_PROBE, null -> PowerMeterOperationState.Idle
        }
        snapshot = snapshot.copy(
            isConnected = false,
            offsetCompensationSupported = false,
            operationState = nextOpState
        )
        notifySnapshot()
        deliverFailure(aborted, reason)
    }

    fun cancelPendingRequests(reason: PowerMeterCalibrationError) {
        cancelPendingInternal(reason, updateOpState = true)
    }

    fun requestManualZeroOffset(callback: PowerMeterCalibrationCallback?) {
        val preflightError = checkReadyForCommand(requiresCrankLength = false)
        if (preflightError != null) {
            callback?.onCalibrationFailure(preflightError)
            return
        }
        if (pending != null && pending?.kind != PendingKind.CRANK_READ_PROBE) {
            callback?.onCalibrationFailure(PowerMeterCalibrationError.BUSY)
            return
        }
        cancelProbeIfActive()

        val caps = features
        val useEnhanced = caps?.enhancedOffsetCompensationSupported == true
        val fallbackAllowed = useEnhanced && caps.offsetCompensationSupported
        val opCode = if (useEnhanced) {
            BleCyclingPowerControlPointCodec.OPCODE_START_ENHANCED_OFFSET_COMPENSATION
        } else {
            BleCyclingPowerControlPointCodec.OPCODE_START_OFFSET_COMPENSATION
        }
        val payload = if (useEnhanced) {
            BleCyclingPowerControlPointCodec.encodeStartEnhancedOffsetCompensation()
        } else {
            BleCyclingPowerControlPointCodec.encodeStartOffsetCompensation()
        }

        val id = ++nextRequestId
        val cmd = PendingCommand(
            id = id,
            kind = PendingKind.CALIBRATION,
            activeOpCode = opCode,
            fallbackToStandardAllowed = fallbackAllowed,
            calibrationCallback = callback
        )
        cmd.timeoutHandle = scheduleTimeout(id)
        pending = cmd
        snapshot = snapshot.copy(operationState = PowerMeterOperationState.Calibrating)
        notifySnapshot()
        writeCommand(id, payload)
    }

    fun requestCrankLength(callback: PowerMeterCrankLengthCallback?) {
        val preflightError = checkReadyForCommand(requiresCrankLength = true)
        if (preflightError != null) {
            callback?.onCrankLengthFailure(preflightError)
            return
        }
        if (pending != null && pending?.kind != PendingKind.CRANK_READ_PROBE) {
            callback?.onCrankLengthFailure(PowerMeterCalibrationError.BUSY)
            return
        }
        cancelProbeIfActive()

        val id = ++nextRequestId
        val cmd = PendingCommand(
            id = id,
            kind = PendingKind.CRANK_READ_USER,
            activeOpCode = BleCyclingPowerControlPointCodec.OPCODE_REQUEST_CRANK_LENGTH,
            crankCallback = callback
        )
        cmd.timeoutHandle = scheduleTimeout(id)
        pending = cmd
        snapshot = snapshot.copy(operationState = PowerMeterOperationState.ReadingCrankLength)
        notifySnapshot()
        writeCommand(id, BleCyclingPowerControlPointCodec.encodeRequestCrankLength())
    }

    fun setCrankLength(crankLengthMm: Double, callback: PowerMeterCrankLengthCallback?) {
        val payload = BleCyclingPowerControlPointCodec.encodeSetCrankLength(crankLengthMm)
        val rejection = when {
            payload == null -> PowerMeterCalibrationError.INVALID_OPERAND
            else -> checkReadyForCommand(requiresCrankLength = true)
                ?: if (isUserCommandBusy()) PowerMeterCalibrationError.BUSY else null
        }
        if (rejection != null) {
            callback?.onCrankLengthFailure(rejection)
            return
        }
        cancelProbeIfActive()

        val normalized = DevicesDatabaseMigrationV20Helper.normalizeCrankLengthMm(crankLengthMm)
        val id = ++nextRequestId
        val cmd = PendingCommand(
            id = id,
            kind = PendingKind.CRANK_SET,
            activeOpCode = BleCyclingPowerControlPointCodec.OPCODE_SET_CRANK_LENGTH,
            targetCrankLengthMm = normalized,
            crankCallback = callback
        )
        cmd.timeoutHandle = scheduleTimeout(id)
        pending = cmd
        snapshot = snapshot.copy(operationState = PowerMeterOperationState.ApplyingCrankLength(normalized))
        notifySnapshot()
        writeCommand(id, payload!!)
    }

    fun onWriteFailed(requestId: Long? = null) {
        val active = pending ?: return
        if (requestId != null && active.id != requestId) return
        pending = null
        active.timeoutHandle?.cancel()
        if (active.kind != PendingKind.CRANK_READ_PROBE) {
            failCompleted(active, PowerMeterCalibrationError.OPERATION_FAILED)
        }
    }

    fun onIndicationReceived(payload: ByteArray) {
        val decoded = BleCyclingPowerControlPointCodec.decodeResponse(payload)
        val active = pending
        if (decoded == null || active == null || decoded.requestOpCode != active.activeOpCode) return
        when (decoded) {
            is BleControlPointResponse.OffsetCompensationSuccess -> handleOffsetCompensationSuccess(active, decoded)
            is BleControlPointResponse.CrankLengthReadSuccess -> handleCrankLengthReadSuccess(active, decoded)
            is BleControlPointResponse.SetCrankLengthSuccess -> handleSetCrankLengthSuccess(active)
            is BleControlPointResponse.Failure -> handleControlPointFailure(active, decoded)
        }
    }

    private fun handleOffsetCompensationSuccess(
        active: PendingCommand,
        decoded: BleControlPointResponse.OffsetCompensationSuccess
    ) {
        pending = null
        active.timeoutHandle?.cancel()
        val now = clockMs()
        snapshot = snapshot.copy(
            lastCalibrationOffset = decoded.offsetValue,
            lastCalibrationTimestampMs = now,
            operationState = PowerMeterOperationState.CalibrationSuccess(decoded.offsetValue, now)
        )
        notifySnapshot()
        active.calibrationCallback?.onCalibrationSuccess(decoded.offsetValue)
    }

    private fun handleCrankLengthReadSuccess(
        active: PendingCommand,
        decoded: BleControlPointResponse.CrankLengthReadSuccess
    ) {
        pending = null
        active.timeoutHandle?.cancel()
        val now = clockMs()
        snapshot = snapshot.copy(
            crankLengthSupport = CrankLengthSupport.SUPPORTED,
            hardwareCrankLengthMm = decoded.crankLengthMm,
            operationState = if (active.kind == PendingKind.CRANK_READ_USER) {
                PowerMeterOperationState.CrankLengthSuccess(decoded.crankLengthMm, now)
            } else {
                snapshot.operationState
            }
        )
        notifySnapshot()
        active.crankCallback?.onCrankLengthSuccess(decoded.crankLengthMm)
    }

    private fun handleSetCrankLengthSuccess(active: PendingCommand) {
        pending = null
        active.timeoutHandle?.cancel()
        val mm = active.targetCrankLengthMm ?: return
        val now = clockMs()
        snapshot = snapshot.copy(
            crankLengthSupport = CrankLengthSupport.SUPPORTED,
            hardwareCrankLengthMm = mm,
            operationState = PowerMeterOperationState.CrankLengthSuccess(mm, now)
        )
        notifySnapshot()
        active.crankCallback?.onCrankLengthSuccess(mm)
    }

    private fun handleControlPointFailure(
        active: PendingCommand,
        decoded: BleControlPointResponse.Failure
    ) {
        if (shouldFallbackToStandardOffset(active, decoded.error)) {
            active.fallbackToStandardAllowed = false
            active.activeOpCode = BleCyclingPowerControlPointCodec.OPCODE_START_OFFSET_COMPENSATION
            writeCommand(active.id, BleCyclingPowerControlPointCodec.encodeStartOffsetCompensation())
            return
        }
        pending = null
        active.timeoutHandle?.cancel()
        if (decoded.error == PowerMeterCalibrationError.UNSUPPORTED && isCrankCommand(active.kind)) {
            snapshot = snapshot.copy(crankLengthSupport = CrankLengthSupport.UNSUPPORTED)
        }
        if (active.kind == PendingKind.CRANK_READ_PROBE) {
            notifySnapshot()
        } else {
            failCompleted(active, decoded.error)
        }
    }

    private fun isUserCommandBusy(): Boolean =
        pending != null && pending?.kind != PendingKind.CRANK_READ_PROBE

    private fun shouldFallbackToStandardOffset(
        active: PendingCommand,
        error: PowerMeterCalibrationError
    ): Boolean {
        val isEnhancedCalibration = active.kind == PendingKind.CALIBRATION &&
            active.activeOpCode == BleCyclingPowerControlPointCodec.OPCODE_START_ENHANCED_OFFSET_COMPENSATION
        return isEnhancedCalibration &&
            error == PowerMeterCalibrationError.UNSUPPORTED &&
            active.fallbackToStandardAllowed
    }

    private fun isCrankCommand(kind: PendingKind): Boolean =
        kind == PendingKind.CRANK_READ_PROBE ||
            kind == PendingKind.CRANK_READ_USER ||
            kind == PendingKind.CRANK_SET

    private fun checkReadyForCommand(requiresCrankLength: Boolean): PowerMeterCalibrationError? = when {
        !snapshot.isConnected -> PowerMeterCalibrationError.NOT_CONNECTED
        cccdState == CccdState.ABSENT -> PowerMeterCalibrationError.UNSUPPORTED
        cccdState == CccdState.FAILED -> PowerMeterCalibrationError.OPERATION_FAILED
        cccdState != CccdState.READY -> PowerMeterCalibrationError.BUSY
        requiresCrankLength && snapshot.crankLengthSupport == CrankLengthSupport.UNSUPPORTED ->
            PowerMeterCalibrationError.UNSUPPORTED
        !requiresCrankLength && !snapshot.offsetCompensationSupported ->
            PowerMeterCalibrationError.UNSUPPORTED
        else -> null
    }

    private fun recomputeCapabilities() {
        val caps = features
        val controlPointUsable = cccdState == CccdState.READY || cccdState == CccdState.ENABLING
        val offsetSupported = controlPointUsable &&
            (caps == null || caps.offsetCompensationSupported || caps.enhancedOffsetCompensationSupported)
        val crankSupport = when {
            !controlPointUsable -> CrankLengthSupport.UNSUPPORTED
            caps == null -> CrankLengthSupport.UNKNOWN
            caps.crankLengthAdjustmentSupported -> CrankLengthSupport.SUPPORTED
            else -> CrankLengthSupport.UNSUPPORTED
        }
        snapshot = snapshot.copy(
            offsetCompensationSupported = offsetSupported,
            crankLengthSupport = crankSupport
        )
        notifySnapshot()
    }

    private fun maybeStartCrankLengthProbe() {
        if (hasProbedCrankLength || cccdState != CccdState.READY || pending != null) return
        if (features?.crankLengthAdjustmentSupported != true) return
        hasProbedCrankLength = true
        val id = ++nextRequestId
        val cmd = PendingCommand(
            id = id,
            kind = PendingKind.CRANK_READ_PROBE,
            activeOpCode = BleCyclingPowerControlPointCodec.OPCODE_REQUEST_CRANK_LENGTH
        )
        cmd.timeoutHandle = scheduleTimeout(id)
        pending = cmd
        writeCommand(id, BleCyclingPowerControlPointCodec.encodeRequestCrankLength())
    }

    private fun cancelProbeIfActive() {
        val active = pending
        if (active != null && active.kind == PendingKind.CRANK_READ_PROBE) {
            pending = null
            active.timeoutHandle?.cancel()
        }
    }

    private fun scheduleTimeout(requestId: Long): PowerMeterCancellable =
        timeoutScheduler.schedule(PowerMeterCalibrationClient.COMMAND_TIMEOUT_MS) {
            val active = pending
            if (active == null || active.id != requestId) return@schedule
            pending = null
            if (active.kind == PendingKind.CRANK_READ_PROBE) return@schedule
            failCompleted(active, PowerMeterCalibrationError.TIMEOUT)
        }

    private fun cancelPendingInternal(reason: PowerMeterCalibrationError, updateOpState: Boolean) {
        val active = pending ?: return
        pending = null
        active.timeoutHandle?.cancel()
        if (active.kind == PendingKind.CRANK_READ_PROBE) return
        if (updateOpState) {
            failCompleted(active, reason)
        } else {
            deliverFailure(active, reason)
        }
    }

    private fun failCompleted(cmd: PendingCommand, error: PowerMeterCalibrationError) {
        val now = clockMs()
        snapshot = snapshot.copy(
            operationState = when (cmd.kind) {
                PendingKind.CALIBRATION -> PowerMeterOperationState.CalibrationFailure(error, now)
                PendingKind.CRANK_READ_USER, PendingKind.CRANK_SET ->
                    PowerMeterOperationState.CrankLengthFailure(error, now)
                PendingKind.CRANK_READ_PROBE -> snapshot.operationState
            }
        )
        notifySnapshot()
        deliverFailure(cmd, error)
    }

    private fun deliverFailure(cmd: PendingCommand?, error: PowerMeterCalibrationError) {
        if (cmd == null) return
        cmd.calibrationCallback?.onCalibrationFailure(error)
        cmd.crankCallback?.onCrankLengthFailure(error)
    }

    private fun notifySnapshot() {
        snapshotListener?.onSnapshotChanged(snapshot)
    }
}
