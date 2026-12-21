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

package com.atrainingtracker.banalservice.devices.ant_plus

import com.atrainingtracker.banalservice.database.DevicesDatabaseMigrationV20Helper
import com.atrainingtracker.banalservice.devices.power.AutoZeroState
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
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.AutoZeroStatus
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CalibrationId
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CalibrationMessage
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CrankLengthSetting
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CrankLengthStatus
import com.dsi.ant.plugins.antplus.pcc.AntPlusBikePowerPcc.CrankParameters
import com.dsi.ant.plugins.antplus.pcc.defines.RequestStatus
import com.dsi.ant.plugins.antplus.pccbase.AntPlusCommonPcc.IRequestFinishedReceiver
import java.math.BigDecimal

/**
 * Thread-safe ANT+ Bicycle Power calibration, auto-zero, and crank-length state machine (`REQ-CON-083.1`).
 *
 * Enforces:
 * - Per-PCC capability-probe re-entry guard (`subscribeSpecificEvents()` re-invoked by `onNewCalibrationFactor`).
 * - Single-flight command execution with `15 s` timeout and leaf-lock discipline (released before PCC/UI callbacks).
 * - Explicit two-phase ANT+ completion: non-`SUCCESS` [RequestStatus] fails immediately; `SUCCESS` awaits
 *   `ICalibrationMessageReceiver` / `ICrankParametersReceiver` within `15 s` for calibration/crank-read,
 *   while completing directly for `requestSetCrankParameters`.
 * - Graceful spider-meter classification (`FAIL_NOT_SUPPORTED` / `INVALID_CRANK_LENGTH` ->
 *   [CrankLengthSupport.UNSUPPORTED]).
 */
class AntBikePowerCalibrationCoordinator @JvmOverloads constructor(
    private val deviceId: Long,
    private val timeoutScheduler: PowerMeterTimeoutScheduler = DefaultPowerMeterTimeoutScheduler,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onCrankLengthCapabilityConfirmed: (() -> Unit)? = null
) : PowerMeterCalibrationClient {

    private enum class PendingType {
        MANUAL_CALIBRATION,
        CRANK_READ_USER,
        CRANK_READ_PROBE,
        CRANK_SET
    }

    private data class PendingRequest(
        val id: Long,
        val type: PendingType,
        val targetCrankLengthMm: Double? = null,
        val calibrationCallback: PowerMeterCalibrationCallback? = null,
        val crankCallback: PowerMeterCrankLengthCallback? = null,
        var awaitingEvent: Boolean = false,
        var timeoutHandle: PowerMeterCancellable? = null
    )

    private val lock = Any()
    private var activePcc: AntPlusBikePowerPcc? = null
    private var probedPcc: AntPlusBikePowerPcc? = null
    private var nextRequestId: Long = 0L
    private var pending: PendingRequest? = null
    private var snapshotListener: PowerMeterSnapshotListener? = null
    private var snapshot: PowerMeterControlSnapshot = PowerMeterControlSnapshot(deviceId = deviceId)

    override fun getControlSnapshot(): PowerMeterControlSnapshot = synchronized(lock) { snapshot }

    override fun setSnapshotListener(listener: PowerMeterSnapshotListener?) {
        val current = synchronized(lock) {
            snapshotListener = listener
            snapshot
        }
        listener?.onSnapshotChanged(current)
    }

    /**
     * Attaches a connected [pcc] instance, subscribes calibration/auto-zero/crank receivers, and
     * triggers at most one initial `requestCrankParameters()` capability probe per PCC instance.
     * When [isConnected] is `false` (e.g. `onNewCalibrationFactor()` re-entry during transient
     * `SEARCHING`), receivers are subscribed without falsely marking the channel connected.
     */
    @JvmOverloads
    fun attachAndSubscribe(pcc: AntPlusBikePowerPcc, isConnected: Boolean = true) {
        val shouldProbe: Boolean
        val listener: PowerMeterSnapshotListener?
        val updatedSnapshot: PowerMeterControlSnapshot?
        synchronized(lock) {
            if (!isConnected) {
                shouldProbe = false
                updatedSnapshot = null
                listener = null
            } else {
                val isNewPcc = activePcc !== pcc && probedPcc !== pcc
                activePcc = pcc
                shouldProbe = probedPcc !== pcc && pending == null
                if (shouldProbe) {
                    probedPcc = pcc
                }
                if (isNewPcc) {
                    snapshot = snapshot.copy(
                        isConnected = true,
                        offsetCompensationSupported = true,
                        crankLengthSupport = CrankLengthSupport.UNKNOWN,
                        operationState = PowerMeterOperationState.Idle
                    )
                } else if (!snapshot.isConnected) {
                    snapshot = snapshot.copy(
                        isConnected = true,
                        offsetCompensationSupported = true,
                        operationState = clearTransientDisconnectState(snapshot.operationState)
                    )
                }
                updatedSnapshot = snapshot
                listener = snapshotListener
            }
        }
        updatedSnapshot?.let { listener?.onSnapshotChanged(it) }

        pcc.subscribeCalibrationMessageEvent { _, _, calibrationMessage ->
            onCalibrationMessage(calibrationMessage)
        }
        pcc.subscribeAutoZeroStatusEvent { _, _, autoZeroStatus ->
            onAutoZeroStatus(autoZeroStatus)
        }
        pcc.subscribeCrankParametersEvent { _, _, crankParameters ->
            onCrankParameters(crankParameters)
        }

        if (shouldProbe) {
            startSilentCrankProbe(pcc)
        }
    }

    /**
     * Restores outbound calibration availability when a retained [pcc] recovers to `TRACKING`
     * after a transient `SEARCHING`/`CLOSED` dropout, re-probing crank parameters only if no
     * probe has completed for this PCC instance (`REQ-CON-083.1`).
     */
    fun onLinkRestored(pcc: AntPlusBikePowerPcc) {
        val shouldProbe: Boolean
        val updated: PowerMeterControlSnapshot?
        val listener: PowerMeterSnapshotListener?
        synchronized(lock) {
            val needsRestore = activePcc !== pcc || !snapshot.isConnected
            activePcc = pcc
            shouldProbe = probedPcc !== pcc && pending == null
            if (shouldProbe) {
                probedPcc = pcc
            }
            if (needsRestore) {
                snapshot = snapshot.copy(
                    isConnected = true,
                    offsetCompensationSupported = true,
                    operationState = clearTransientDisconnectState(snapshot.operationState)
                )
                updated = snapshot
                listener = snapshotListener
            } else {
                updated = null
                listener = null
            }
        }
        updated?.let { listener?.onSnapshotChanged(it) }
        if (shouldProbe) {
            startSilentCrankProbe(pcc)
        }
    }

    private fun clearTransientDisconnectState(state: PowerMeterOperationState): PowerMeterOperationState =
        when (state) {
            is PowerMeterOperationState.CalibrationFailure ->
                if (state.error == PowerMeterCalibrationError.DISCONNECTED) PowerMeterOperationState.Idle else state
            is PowerMeterOperationState.CrankLengthFailure ->
                if (state.error == PowerMeterCalibrationError.DISCONNECTED) PowerMeterOperationState.Idle else state
            else -> state
        }

    /**
     * Handles transient ANT+ link loss (`SEARCHING`/`CLOSED`): aborts any in-flight command with
     * [reason] and disables outbound controls while preserving completed per-PCC capability state
     * so `onLinkRestored(pcc)` can cleanly resume when `TRACKING` returns (`REQ-CON-083.1`).
     */
    fun onTransientLinkLost(reason: PowerMeterCalibrationError = PowerMeterCalibrationError.DISCONNECTED) {
        handleLinkLostInternal(reason = reason, permanent = false)
    }

    /**
     * Marks the ANT+ channel permanently released (`DEAD`/`releaseAccess`/`shutDown`), clears the
     * PCC and probe state, cancels the timeout timer, and fails any in-flight command with [reason].
     */
    fun onLinkLostOrReleased(reason: PowerMeterCalibrationError = PowerMeterCalibrationError.DISCONNECTED) {
        handleLinkLostInternal(reason = reason, permanent = true)
    }

    private fun handleLinkLostInternal(reason: PowerMeterCalibrationError, permanent: Boolean) {
        val aborted: PendingRequest?
        val updated: PowerMeterControlSnapshot
        val listener: PowerMeterSnapshotListener?
        synchronized(lock) {
            activePcc = null
            aborted = pending
            pending = null
            if (permanent || aborted?.type == PendingType.CRANK_READ_PROBE) {
                probedPcc = null
            }
            val nextOpState = when (aborted?.type) {
                PendingType.MANUAL_CALIBRATION ->
                    PowerMeterOperationState.CalibrationFailure(reason, clockMs())
                PendingType.CRANK_READ_USER, PendingType.CRANK_SET ->
                    PowerMeterOperationState.CrankLengthFailure(reason, clockMs())
                PendingType.CRANK_READ_PROBE, null -> PowerMeterOperationState.Idle
            }
            snapshot = snapshot.copy(
                isConnected = false,
                offsetCompensationSupported = false,
                operationState = nextOpState
            )
            updated = snapshot
            listener = snapshotListener
        }
        aborted?.timeoutHandle?.cancel()
        listener?.onSnapshotChanged(updated)
        deliverFailure(aborted, reason)
    }

    override fun cancelPendingRequests(reason: PowerMeterCalibrationError) {
        val aborted: PendingRequest
        val updated: PowerMeterControlSnapshot
        val listener: PowerMeterSnapshotListener?
        synchronized(lock) {
            aborted = pending ?: return
            pending = null
            val nextOpState = when (aborted.type) {
                PendingType.MANUAL_CALIBRATION ->
                    PowerMeterOperationState.CalibrationFailure(reason, clockMs())
                PendingType.CRANK_READ_USER, PendingType.CRANK_SET ->
                    PowerMeterOperationState.CrankLengthFailure(reason, clockMs())
                PendingType.CRANK_READ_PROBE -> snapshot.operationState
            }
            snapshot = snapshot.copy(operationState = nextOpState)
            updated = snapshot
            listener = snapshotListener
        }
        aborted.timeoutHandle?.cancel()
        listener?.onSnapshotChanged(updated)
        deliverFailure(aborted, reason)
    }

    override fun requestManualZeroOffset(callback: PowerMeterCalibrationCallback?) {
        val pcc: AntPlusBikePowerPcc?
        val req: PendingRequest?
        val updated: PowerMeterControlSnapshot?
        val listener: PowerMeterSnapshotListener?
        var immediateError: PowerMeterCalibrationError? = null
        var cancelledProbe: PendingRequest? = null
        synchronized(lock) {
            val currentPcc = activePcc
            if (currentPcc == null || !snapshot.isConnected) {
                immediateError = PowerMeterCalibrationError.NOT_CONNECTED
                pcc = null; req = null; updated = null; listener = null
            } else if (pending != null && pending?.type != PendingType.CRANK_READ_PROBE) {
                immediateError = PowerMeterCalibrationError.BUSY
                pcc = null; req = null; updated = null; listener = null
            } else {
                if (pending?.type == PendingType.CRANK_READ_PROBE) {
                    cancelledProbe = pending
                    pending = null
                }
                pcc = currentPcc
                val id = ++nextRequestId
                val created = PendingRequest(
                    id = id,
                    type = PendingType.MANUAL_CALIBRATION,
                    calibrationCallback = callback
                )
                created.timeoutHandle = scheduleTimeout(id)
                pending = created
                req = created
                snapshot = snapshot.copy(operationState = PowerMeterOperationState.Calibrating)
                updated = snapshot
                listener = snapshotListener
            }
        }
        if (immediateError != null) {
            callback?.onCalibrationFailure(immediateError!!)
            return
        }
        cancelledProbe?.timeoutHandle?.cancel()
        if (updated != null) listener?.onSnapshotChanged(updated)

        val submitted = runCatching {
            pcc!!.requestManualCalibration(IRequestFinishedReceiver { status ->
                onRequestFinished(req!!.id, status)
            })
        }.getOrDefault(false)
        if (!submitted) {
            failRequestIfActive(req!!.id, PowerMeterCalibrationError.OPERATION_FAILED)
        }
    }

    override fun requestCrankLength(callback: PowerMeterCrankLengthCallback?) {
        val pcc: AntPlusBikePowerPcc?
        val req: PendingRequest?
        val updated: PowerMeterControlSnapshot?
        val listener: PowerMeterSnapshotListener?
        var immediateError: PowerMeterCalibrationError? = null
        var cancelledProbe: PendingRequest? = null
        synchronized(lock) {
            val currentPcc = activePcc
            if (currentPcc == null || !snapshot.isConnected) {
                immediateError = PowerMeterCalibrationError.NOT_CONNECTED
                pcc = null; req = null; updated = null; listener = null
            } else if (pending != null && pending?.type != PendingType.CRANK_READ_PROBE) {
                immediateError = PowerMeterCalibrationError.BUSY
                pcc = null; req = null; updated = null; listener = null
            } else {
                if (pending?.type == PendingType.CRANK_READ_PROBE) {
                    cancelledProbe = pending
                    pending = null
                }
                pcc = currentPcc
                val id = ++nextRequestId
                val created = PendingRequest(
                    id = id,
                    type = PendingType.CRANK_READ_USER,
                    crankCallback = callback
                )
                created.timeoutHandle = scheduleTimeout(id)
                pending = created
                req = created
                snapshot = snapshot.copy(operationState = PowerMeterOperationState.ReadingCrankLength)
                updated = snapshot
                listener = snapshotListener
            }
        }
        if (immediateError != null) {
            callback?.onCrankLengthFailure(immediateError!!)
            return
        }
        cancelledProbe?.timeoutHandle?.cancel()
        if (updated != null) listener?.onSnapshotChanged(updated)

        val submitted = runCatching {
            pcc!!.requestCrankParameters(IRequestFinishedReceiver { status ->
                onRequestFinished(req!!.id, status)
            })
        }.getOrDefault(false)
        if (!submitted) {
            failRequestIfActive(req!!.id, PowerMeterCalibrationError.OPERATION_FAILED)
        }
    }

    private data class SetCrankStartResult(
        val pcc: AntPlusBikePowerPcc? = null,
        val req: PendingRequest? = null,
        val updated: PowerMeterControlSnapshot? = null,
        val listener: PowerMeterSnapshotListener? = null,
        val cancelledProbe: PendingRequest? = null,
        val immediateError: PowerMeterCalibrationError? = null
    )

    private fun prepareSetCrankLengthLocked(
        normalized: Double,
        callback: PowerMeterCrankLengthCallback?
    ): SetCrankStartResult {
        val currentPcc = activePcc
        val error = when {
            currentPcc == null || !snapshot.isConnected -> PowerMeterCalibrationError.NOT_CONNECTED
            snapshot.crankLengthSupport == CrankLengthSupport.UNSUPPORTED -> PowerMeterCalibrationError.UNSUPPORTED
            pending != null && pending?.type != PendingType.CRANK_READ_PROBE -> PowerMeterCalibrationError.BUSY
            else -> null
        }
        if (error != null) return SetCrankStartResult(immediateError = error)
        val cancelledProbe = if (pending?.type == PendingType.CRANK_READ_PROBE) {
            pending.also { pending = null }
        } else {
            null
        }
        val id = ++nextRequestId
        val created = PendingRequest(
            id = id,
            type = PendingType.CRANK_SET,
            targetCrankLengthMm = normalized,
            crankCallback = callback
        )
        created.timeoutHandle = scheduleTimeout(id)
        pending = created
        snapshot = snapshot.copy(operationState = PowerMeterOperationState.ApplyingCrankLength(normalized))
        return SetCrankStartResult(
            pcc = currentPcc,
            req = created,
            updated = snapshot,
            listener = snapshotListener,
            cancelledProbe = cancelledProbe
        )
    }

    override fun setCrankLength(crankLengthMm: Double, callback: PowerMeterCrankLengthCallback?) {
        if (!DevicesDatabaseMigrationV20Helper.isValidAntCrankLengthMm(crankLengthMm)) {
            callback?.onCrankLengthFailure(PowerMeterCalibrationError.INVALID_OPERAND)
            return
        }
        val normalized = DevicesDatabaseMigrationV20Helper.normalizeCrankLengthMm(crankLengthMm)
        val start = synchronized(lock) { prepareSetCrankLengthLocked(normalized, callback) }
        if (start.immediateError != null) {
            callback?.onCrankLengthFailure(start.immediateError)
            return
        }
        start.cancelledProbe?.timeoutHandle?.cancel()
        start.updated?.let { start.listener?.onSnapshotChanged(it) }

        val req = start.req!!
        val submitted = runCatching {
            start.pcc!!.requestSetCrankParameters(
                CrankLengthSetting.MANUAL_CRANK_LENGTH,
                BigDecimal.valueOf(normalized),
                IRequestFinishedReceiver { status -> onRequestFinished(req.id, status) }
            )
        }.getOrDefault(false)
        if (!submitted) {
            failRequestIfActive(req.id, PowerMeterCalibrationError.OPERATION_FAILED)
        }
    }

    private fun startSilentCrankProbe(pcc: AntPlusBikePowerPcc) {
        val req: PendingRequest
        synchronized(lock) {
            if (activePcc !== pcc || pending != null) return
            val id = ++nextRequestId
            req = PendingRequest(id = id, type = PendingType.CRANK_READ_PROBE)
            req.timeoutHandle = scheduleTimeout(id)
            pending = req
        }
        val submitted = runCatching {
            pcc.requestCrankParameters(IRequestFinishedReceiver { status ->
                onRequestFinished(req.id, status)
            })
        }.getOrDefault(false)
        if (!submitted) {
            finishSilentProbeUnsupported(req.id)
        }
    }

    internal fun onRequestFinished(requestId: Long, status: RequestStatus?) {
        if (status == RequestStatus.SUCCESS) {
            handleRequestSuccess(requestId)
        } else {
            handleRequestFailure(requestId, status)
        }
    }

    private fun handleRequestSuccess(requestId: Long) {
        var completedSet: PendingRequest? = null
        var updated: PowerMeterControlSnapshot? = null
        var listener: PowerMeterSnapshotListener? = null
        var notifyCapability = false
        synchronized(lock) {
            val active = pending
            if (active == null || active.id != requestId) return
            val targetMm = active.targetCrankLengthMm
            if (active.type == PendingType.CRANK_SET && targetMm != null) {
                pending = null
                completedSet = active
                notifyCapability = snapshot.crankLengthSupport != CrankLengthSupport.SUPPORTED
                snapshot = snapshot.copy(
                    crankLengthSupport = CrankLengthSupport.SUPPORTED,
                    hardwareCrankLengthMm = targetMm,
                    operationState = PowerMeterOperationState.CrankLengthSuccess(targetMm, clockMs())
                )
                updated = snapshot
                listener = snapshotListener
            } else if (active.type != PendingType.CRANK_SET) {
                active.awaitingEvent = true
            }
        }
        completedSet?.let { done ->
            done.timeoutHandle?.cancel()
            if (notifyCapability) onCrankLengthCapabilityConfirmed?.invoke()
            updated?.let { listener?.onSnapshotChanged(it) }
            done.targetCrankLengthMm?.let { done.crankCallback?.onCrankLengthSuccess(it) }
        }
    }

    private fun handleRequestFailure(requestId: Long, status: RequestStatus?) {
        val isProbe = synchronized(lock) { pending?.id == requestId && pending?.type == PendingType.CRANK_READ_PROBE }
        if (isProbe) {
            val unsupportedProbe = status == RequestStatus.FAIL_NOT_SUPPORTED ||
                status == RequestStatus.FAIL_BAD_PARAMS ||
                status == RequestStatus.FAIL_DEVICE_COMMUNICATION_FAILURE
            if (unsupportedProbe) finishSilentProbeUnsupported(requestId) else clearSilentProbeKeepUnknown(requestId)
            return
        }
        val mappedError = mapRequestStatusToError(status)
        val markUnsupported = status == RequestStatus.FAIL_NOT_SUPPORTED && synchronized(lock) {
            pending?.id == requestId &&
                (pending?.type == PendingType.CRANK_READ_USER || pending?.type == PendingType.CRANK_SET)
        }
        failRequestIfActive(requestId, mappedError, markCrankUnsupported = markUnsupported)
    }

    private data class CalibrationOutcome(
        val completed: PendingRequest? = null,
        val updated: PowerMeterControlSnapshot? = null,
        val listener: PowerMeterSnapshotListener? = null,
        val successOffset: Int? = null,
        val failureError: PowerMeterCalibrationError? = null
    )

    internal fun onCalibrationMessage(message: CalibrationMessage?) {
        val id = message?.calibrationId ?: return
        val outcome = synchronized(lock) { processCalibrationMessageLocked(id, message) }
        outcome.completed?.timeoutHandle?.cancel()
        outcome.updated?.let { outcome.listener?.onSnapshotChanged(it) }
        outcome.completed?.let { done ->
            val err = outcome.failureError
            if (err != null) {
                done.calibrationCallback?.onCalibrationFailure(err)
            } else {
                done.calibrationCallback?.onCalibrationSuccess(outcome.successOffset)
            }
        }
    }

    private fun processCalibrationMessageLocked(
        id: CalibrationId,
        message: CalibrationMessage
    ): CalibrationOutcome = when (id) {
        CalibrationId.GENERAL_CALIBRATION_SUCCESS -> applyCalibrationOffsetLocked(message.calibrationData)
        CalibrationId.CTF_ZERO_OFFSET -> applyCalibrationOffsetLocked(message.ctfOffset ?: message.calibrationData)
        CalibrationId.GENERAL_CALIBRATION_FAIL -> applyCalibrationFailureLocked()
        else -> CalibrationOutcome()
    }

    private fun applyCalibrationOffsetLocked(offset: Int?): CalibrationOutcome {
        val active = pending
        val now = clockMs()
        val completed = if (active != null && active.type == PendingType.MANUAL_CALIBRATION) {
            pending = null
            snapshot = snapshot.copy(
                lastCalibrationOffset = offset,
                lastCalibrationTimestampMs = now,
                operationState = PowerMeterOperationState.CalibrationSuccess(offset, now)
            )
            active
        } else {
            snapshot = snapshot.copy(lastCalibrationOffset = offset, lastCalibrationTimestampMs = now)
            null
        }
        return CalibrationOutcome(
            completed = completed,
            updated = snapshot,
            listener = snapshotListener,
            successOffset = offset
        )
    }

    private fun applyCalibrationFailureLocked(): CalibrationOutcome {
        val active = pending
        if (active == null || active.type != PendingType.MANUAL_CALIBRATION) return CalibrationOutcome()
        pending = null
        snapshot = snapshot.copy(
            operationState = PowerMeterOperationState.CalibrationFailure(
                PowerMeterCalibrationError.OPERATION_FAILED,
                clockMs()
            )
        )
        return CalibrationOutcome(
            completed = active,
            updated = snapshot,
            listener = snapshotListener,
            failureError = PowerMeterCalibrationError.OPERATION_FAILED
        )
    }

    internal fun onAutoZeroStatus(status: AutoZeroStatus?) {
        val mapped = when (status) {
            AutoZeroStatus.ON -> AutoZeroState.ON
            AutoZeroStatus.OFF -> AutoZeroState.OFF
            AutoZeroStatus.NOT_SUPPORTED -> AutoZeroState.NOT_SUPPORTED
            else -> AutoZeroState.UNKNOWN
        }
        val updated: PowerMeterControlSnapshot?
        val listener: PowerMeterSnapshotListener?
        synchronized(lock) {
            if (snapshot.autoZeroState == mapped) return
            snapshot = snapshot.copy(autoZeroState = mapped)
            updated = snapshot
            listener = snapshotListener
        }
        if (updated != null) listener?.onSnapshotChanged(updated)
    }

    private data class CrankParamsOutcome(
        val completed: PendingRequest?,
        val updated: PowerMeterControlSnapshot,
        val listener: PowerMeterSnapshotListener?,
        val newlyConfirmedSupported: Boolean
    )

    internal fun onCrankParameters(params: CrankParameters?) {
        if (params == null) return
        val validLength = params.fullCrankLength?.toDouble()
            ?.takeIf { DevicesDatabaseMigrationV20Helper.isValidAntCrankLengthMm(it) }
            ?.let { DevicesDatabaseMigrationV20Helper.normalizeCrankLengthMm(it) }
        val isSupported = params.crankLengthStatus != CrankLengthStatus.INVALID_CRANK_LENGTH && validLength != null
        val outcome = synchronized(lock) { applyCrankParametersLocked(isSupported, validLength) }
        outcome.completed?.timeoutHandle?.cancel()
        if (outcome.newlyConfirmedSupported) onCrankLengthCapabilityConfirmed?.invoke()
        outcome.listener?.onSnapshotChanged(outcome.updated)
        deliverCrankReadResult(outcome.completed, isSupported, validLength)
    }

    private fun applyCrankParametersLocked(
        isSupported: Boolean,
        validLength: Double?
    ): CrankParamsOutcome {
        val active = pending
        val matchesRead = active != null &&
            (active.type == PendingType.CRANK_READ_PROBE || active.type == PendingType.CRANK_READ_USER)
        val completed = if (matchesRead) active.also { pending = null } else null
        val newlyConfirmed = isSupported && snapshot.crankLengthSupport != CrankLengthSupport.SUPPORTED
        val nextOpState = when {
            completed?.type == PendingType.CRANK_READ_USER && isSupported && validLength != null ->
                PowerMeterOperationState.CrankLengthSuccess(validLength, clockMs())
            completed?.type == PendingType.CRANK_READ_USER ->
                PowerMeterOperationState.CrankLengthFailure(PowerMeterCalibrationError.UNSUPPORTED, clockMs())
            else -> snapshot.operationState
        }
        snapshot = snapshot.copy(
            crankLengthSupport = if (isSupported) CrankLengthSupport.SUPPORTED else CrankLengthSupport.UNSUPPORTED,
            hardwareCrankLengthMm = if (isSupported) validLength else snapshot.hardwareCrankLengthMm,
            operationState = nextOpState
        )
        return CrankParamsOutcome(completed, snapshot, snapshotListener, newlyConfirmed)
    }

    private fun deliverCrankReadResult(
        completed: PendingRequest?,
        isSupported: Boolean,
        validLength: Double?
    ) {
        if (completed?.type != PendingType.CRANK_READ_USER) return
        if (isSupported && validLength != null) {
            completed.crankCallback?.onCrankLengthSuccess(validLength)
        } else {
            completed.crankCallback?.onCrankLengthFailure(PowerMeterCalibrationError.UNSUPPORTED)
        }
    }

    private fun scheduleTimeout(requestId: Long): PowerMeterCancellable =
        timeoutScheduler.schedule(PowerMeterCalibrationClient.COMMAND_TIMEOUT_MS) {
            val isProbe = synchronized(lock) {
                pending?.id == requestId && pending?.type == PendingType.CRANK_READ_PROBE
            }
            if (isProbe) {
                finishSilentProbeUnsupported(requestId)
            } else {
                failRequestIfActive(requestId, PowerMeterCalibrationError.TIMEOUT)
            }
        }

    private fun finishSilentProbeUnsupported(requestId: Long) {
        val finished: PendingRequest
        val updated: PowerMeterControlSnapshot
        val listener: PowerMeterSnapshotListener?
        synchronized(lock) {
            val active = pending
            if (active == null || active.id != requestId) return
            pending = null
            finished = active
            snapshot = snapshot.copy(crankLengthSupport = CrankLengthSupport.UNSUPPORTED)
            updated = snapshot
            listener = snapshotListener
        }
        finished.timeoutHandle?.cancel()
        listener?.onSnapshotChanged(updated)
    }

    private fun clearSilentProbeKeepUnknown(requestId: Long) {
        val finished: PendingRequest
        synchronized(lock) {
            val active = pending
            if (active == null || active.id != requestId) return
            pending = null
            finished = active
        }
        finished.timeoutHandle?.cancel()
    }

    private fun failRequestIfActive(
        requestId: Long,
        error: PowerMeterCalibrationError,
        markCrankUnsupported: Boolean = false
    ) {
        val failed: PendingRequest
        val updated: PowerMeterControlSnapshot
        val listener: PowerMeterSnapshotListener?
        synchronized(lock) {
            val active = pending
            if (active == null || active.id != requestId) return
            pending = null
            failed = active
            val nextSupport = if (markCrankUnsupported) CrankLengthSupport.UNSUPPORTED else snapshot.crankLengthSupport
            val nextOpState = when (active.type) {
                PendingType.MANUAL_CALIBRATION ->
                    PowerMeterOperationState.CalibrationFailure(error, clockMs())
                PendingType.CRANK_READ_USER, PendingType.CRANK_SET ->
                    PowerMeterOperationState.CrankLengthFailure(error, clockMs())
                PendingType.CRANK_READ_PROBE -> snapshot.operationState
            }
            snapshot = snapshot.copy(crankLengthSupport = nextSupport, operationState = nextOpState)
            updated = snapshot
            listener = snapshotListener
        }
        failed.timeoutHandle?.cancel()
        listener?.onSnapshotChanged(updated)
        deliverFailure(failed, error)
    }

    private fun deliverFailure(req: PendingRequest?, error: PowerMeterCalibrationError) {
        if (req == null) return
        req.calibrationCallback?.onCalibrationFailure(error)
        req.crankCallback?.onCrankLengthFailure(error)
    }

    private fun mapRequestStatusToError(status: RequestStatus?): PowerMeterCalibrationError = when (status) {
        RequestStatus.FAIL_ALREADY_BUSY_EXTERNAL -> PowerMeterCalibrationError.BUSY
        RequestStatus.FAIL_NOT_SUPPORTED -> PowerMeterCalibrationError.UNSUPPORTED
        RequestStatus.FAIL_BAD_PARAMS -> PowerMeterCalibrationError.INVALID_OPERAND
        RequestStatus.FAIL_DEVICE_TRANSMISSION_LOST,
        RequestStatus.FAIL_CANCELLED -> PowerMeterCalibrationError.DISCONNECTED
        else -> PowerMeterCalibrationError.OPERATION_FAILED
    }
}
