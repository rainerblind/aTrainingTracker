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

package com.atrainingtracker.banalservice.devices.raw

import android.content.Context
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawMetadata
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawSidecarRecovery
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarRawTelemetryRecorder
import com.atrainingtracker.banalservice.devices.bluetooth_le.polar.RawTelemetryRow
import java.io.File

/**
 * Shared sidecar discovery, salvage, and path resolution across all `FileFormat.RAW_SENSOR`
 * archives (`.polar_raw.csv.gz`, `.phone_raw.csv.gz`, and `.radar_raw.csv.gz`)
 * (`REQ-EXP-045.3`, `REQ-EXP-045.4`, `REQ-EXP-056.3`, `ATT-9348`, `ATT-10547`).
 */
object RawSensorSidecarFiles {

    /**
     * Triggers abandoned `.tmp` crash-recovery salvage for Polar, smartphone, and radar raw
     * sidecars and returns all existing non-empty finalized sidecar files in deterministic order:
     * `[.polar_raw.csv.gz, .phone_raw.csv.gz, .radar_raw.csv.gz]` (omitting whichever is absent).
     */
    @JvmStatic
    fun resolveExportableSidecars(context: Context?, fileBaseName: String?): List<File> {
        if (context == null || fileBaseName.isNullOrBlank()) return emptyList()
        val result = ArrayList<File>(SIDECAR_FAMILY_COUNT)

        try {
            val polarFile = PolarRawTelemetryRecorder.getSidecarFile(context, fileBaseName)
            if (!polarFile.exists() || polarFile.length() == 0L) {
                PolarRawSidecarRecovery.recoverAbandonedTmpToFinal(context, fileBaseName)
            }
            if (polarFile.exists() && polarFile.length() > 0L) {
                result.add(polarFile)
            }
        } catch (_: Throwable) {
            // Safe fallback in headless unit tests
        }

        resolvePhoneRawSidecar(context, fileBaseName)?.let { result.add(it) }
        resolveRadarRawSidecar(context, fileBaseName)?.let { result.add(it) }

        return result
    }

    /**
     * Resolves an existing finalized or crash-salvaged `.phone_raw.csv.gz` sidecar for
     * [fileBaseName] without touching Polar sidecar recovery (`REQ-FIL-084.3`, `ATT-10460`).
     * Returns `null` when absent, empty, or in headless/unmocked contexts.
     */
    @JvmStatic
    fun resolvePhoneRawSidecar(context: Context?, fileBaseName: String?): File? {
        if (context == null || fileBaseName.isNullOrBlank()) return null
        return try {
            SmartphoneRawTelemetryRecorder.getSidecarFile(context, fileBaseName)?.let { phoneFile ->
                if (!phoneFile.exists() || phoneFile.length() == 0L) {
                    PhoneRawSidecarRecovery.recoverAbandonedTmpToFinal(context, fileBaseName)
                }
                phoneFile.takeIf { it.exists() && it.length() > 0L }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Resolves an existing finalized or crash-salvaged `.radar_raw.csv.gz` sidecar for
     * [fileBaseName] while respecting active/draining session guards (`REQ-EXP-056.3`, `ATT-10547`).
     * Returns `null` when absent, empty, or in headless/unmocked contexts.
     */
    @JvmStatic
    fun resolveRadarRawSidecar(context: Context?, fileBaseName: String?): File? {
        if (context == null || fileBaseName.isNullOrBlank()) return null
        return try {
            RadarRawTelemetryRecorder.getSidecarFile(context, fileBaseName)?.let { radarFile ->
                if (!radarFile.exists() || radarFile.length() == 0L) {
                    RadarRawSidecarRecovery.recoverAbandonedTmpToFinal(context, fileBaseName)
                }
                radarFile.takeIf { it.exists() && it.length() > 0L }
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Returns `true` if a Polar, smartphone, or radar raw sidecar exists and is non-empty.
     */
    @JvmStatic
    fun hasAnySidecar(context: Context?, fileBaseName: String?): Boolean {
        if (context == null || fileBaseName.isNullOrBlank()) return false
        return isNonEmptyFile { PolarRawTelemetryRecorder.getSidecarFile(context, fileBaseName) } ||
            isNonEmptyFile { SmartphoneRawTelemetryRecorder.getSidecarFile(context, fileBaseName) } ||
            isNonEmptyFile { RadarRawTelemetryRecorder.getSidecarFile(context, fileBaseName) }
    }

    private inline fun isNonEmptyFile(provider: () -> File?): Boolean = try {
        val file = provider()
        file != null && file.exists() && file.length() > 0L
    } catch (_: Throwable) {
        false
    }

    private const val SIDECAR_FAMILY_COUNT = 3
    private const val SALVAGE_EXTENSION = ".salvage"
    private const val RECOVERED_TMP_EXTENSION = ".recovered.tmp"
    private const val INITIAL_CASCADE_CAPACITY = 15

    /**
     * Returns all sidecar, active `.tmp`, crash-recovery `.salvage`, and `.recovered.tmp` staging
     * file candidates for [fileBaseName] (Polar + Phone + Radar, 15 paths) for workout cascade
     * deletion (`REQ-DAT-049.1`, `REQ-EXP-056.3`).
     */
    @JvmStatic
    fun getAllSidecarAndTmpFiles(context: Context?, fileBaseName: String?): List<File> {
        if (context == null || fileBaseName.isNullOrBlank()) return emptyList()
        val out = ArrayList<File>(INITIAL_CASCADE_CAPACITY)
        try {
            val dir = PolarRawTelemetryRecorder.getRawSensorDir(context)
            addSidecarFamily(out, dir, fileBaseName, PolarRawTelemetryRecorder.SIDECAR_EXTENSION)
            addSidecarFamily(out, dir, fileBaseName, SmartphoneRawTelemetryRecorder.SIDECAR_EXTENSION)
            addSidecarFamily(out, dir, fileBaseName, RadarRawTelemetryRecorder.SIDECAR_EXTENSION)
        } catch (_: Throwable) {
            // Safe fallback
        }
        return out
    }

    private fun addSidecarFamily(out: MutableList<File>, dir: File, fileBaseName: String, ext: String) {
        val mainName = "$fileBaseName$ext"
        val tmpName = "$mainName${PolarRawTelemetryRecorder.TMP_EXTENSION}"
        out.add(File(dir, mainName))
        out.add(File(dir, tmpName))
        out.add(File(dir, "$tmpName$SALVAGE_EXTENSION"))
        out.add(File(dir, "$mainName$SALVAGE_EXTENSION"))
        out.add(File(dir, "$mainName$RECOVERED_TMP_EXTENSION"))
    }

    /**
     * Returns `true` if [file] is a Polar, smartphone, or radar raw sidecar (or `.tmp`,
     * `.salvage`, `.recovered.tmp` artifact) eligible for retention pruning (`REQ-EXP-056.3`).
     */
    @JvmStatic
    fun isManagedSidecarFile(file: File): Boolean {
        val name = file.name
        val base = name.removeSuffix(SALVAGE_EXTENSION)
            .removeSuffix(RECOVERED_TMP_EXTENSION)
            .removeSuffix(PolarRawTelemetryRecorder.TMP_EXTENSION)
        return base.endsWith(PolarRawTelemetryRecorder.SIDECAR_EXTENSION) ||
            base.endsWith(SmartphoneRawTelemetryRecorder.SIDECAR_EXTENSION) ||
            base.endsWith(RadarRawTelemetryRecorder.SIDECAR_EXTENSION) ||
            name.endsWith(PolarRawTelemetryRecorder.TMP_EXTENSION) ||
            name.endsWith(SALVAGE_EXTENSION)
    }

    /**
     * Extracts the workout `fileBaseName` prefix from any Polar, smartphone, or radar raw sidecar
     * or staging (`.tmp`, `.salvage`, `.recovered.tmp`) file (`REQ-EXP-056.3`).
     */
    @JvmStatic
    fun extractFileBaseName(file: File): String {
        return file.name
            .removeSuffix(SALVAGE_EXTENSION)
            .removeSuffix(RECOVERED_TMP_EXTENSION)
            .removeSuffix(PolarRawTelemetryRecorder.TMP_EXTENSION)
            .removeSuffix(PolarRawTelemetryRecorder.SIDECAR_EXTENSION)
            .removeSuffix(SmartphoneRawTelemetryRecorder.SIDECAR_EXTENSION)
            .removeSuffix(RadarRawTelemetryRecorder.SIDECAR_EXTENSION)
    }

    /**
     * Synchronizes resolved sport metadata (`sportId`, `bSportType`, `sportDbId`) onto active
     * Polar, smartphone, and radar raw sidecar recorders without blocking (`REQ-EXP-059.3`).
     */
    @JvmStatic
    fun syncActiveSessionSportMetadata(sportId: Long, bSport: BSportType?) {
        if (sportId <= 0L) return
        val bSportName = bSport?.name ?: ""
        runCatching { PolarRawTelemetryRecorder.updateActiveSessionSportMetadata(sportId.toInt(), bSportName, sportId) }
        runCatching { SmartphoneRawTelemetryRecorder.updateSportState(sportId, bSport?.ordinal ?: -1) }
        runCatching { RadarRawTelemetryRecorder.updateActiveSessionSportMetadata(sportId) }
    }

    /**
     * Updates finalized Polar, phone, and radar sidecars if post-trim recomputation resolves new
     * sport metadata while preserving any previously known `bSportType` (`TST-EXP-059.3`).
     */
    @JvmStatic
    fun syncFinalizedSidecarsSportMetadata(
        context: Context?,
        fileBaseName: String?,
        sportId: Long,
        bSport: BSportType?
    ) {
        if (context == null || fileBaseName.isNullOrBlank() || sportId <= 0L) return
        if (isAnySessionActiveOrDraining(fileBaseName)) return
        val resolvedBName = bSport?.takeIf { it != BSportType.UNKNOWN }?.name.orEmpty()
        RawSidecarAtomicFileMover.rewriteHeaderIfChanged(
            PolarRawTelemetryRecorder.getSidecarFile(context, fileBaseName),
            PhoneRawMetadata.METADATA_PREFIX, RawTelemetryRow.CSV_HEADER, RawTelemetryRow.CSV_HEADER_V2
        ) { line ->
            parsePolarMetadataLine(line)?.takeIf {
                it.sportId != sportId.toInt() || it.sportDbId != sportId ||
                    (resolvedBName.isNotBlank() && it.bSportType != resolvedBName)
            }?.let {
                val updated = it.copy(
                    sportId = sportId.toInt(),
                    bSportType = resolvedBName.ifBlank { it.bSportType },
                    sportDbId = sportId
                )
                "${PhoneRawMetadata.METADATA_PREFIX} ${updated.toJsonString()}"
            }
        }
        RawSidecarAtomicFileMover.rewriteHeaderIfChanged(
            SmartphoneRawTelemetryRecorder.getSidecarFile(context, fileBaseName),
            PhoneRawMetadata.METADATA_PREFIX, PhoneRawTelemetryRow.CSV_HEADER, PhoneRawTelemetryRow.CSV_HEADER
        ) { line ->
            PhoneRawMetadata.parseHeaderLine(line)?.takeIf {
                it.sportId != sportId || it.sportDbId != sportId ||
                    (resolvedBName.isNotBlank() && it.bSportType != resolvedBName)
            }?.let {
                it.copy(
                    sportId = sportId,
                    bSportType = resolvedBName.ifBlank { it.bSportType },
                    sportDbId = sportId
                ).toHeaderLine()
            }
        }
        RawSidecarAtomicFileMover.rewriteHeaderIfChanged(
            RadarRawTelemetryRecorder.getSidecarFile(context, fileBaseName),
            RadarRawMetadata.METADATA_PREFIX, RadarRawTelemetryRow.CSV_HEADER, RadarRawTelemetryRow.CSV_HEADER
        ) { line ->
            RadarRawMetadata.parseHeaderLine(line)?.takeIf { it.sportId != sportId }
                ?.copy(sportId = sportId)?.toHeaderLine()
        }
    }

    private fun parsePolarMetadataLine(line: String): PolarRawMetadata? {
        val trimmed = line.trimStart()
        val json = if (trimmed.startsWith(PhoneRawMetadata.METADATA_PREFIX)) {
            trimmed.removePrefix(PhoneRawMetadata.METADATA_PREFIX).trim()
        } else {
            ""
        }
        return json.takeIf { it.isNotEmpty() }?.let(PolarRawMetadata::fromJsonStringOrNull)
    }

    /**
     * Returns `true` if any raw telemetry recorder (`Polar`, `Smartphone`, or `Radar`) is actively
     * recording or asynchronously draining [fileBaseName] (`REQ-TRK-109.2`).
     */
    @JvmStatic
    fun isAnySessionActiveOrDraining(fileBaseName: String?): Boolean {
        if (fileBaseName.isNullOrBlank()) return false
        return PolarRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName) ||
            SmartphoneRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName) ||
            RadarRawTelemetryRecorder.isSessionActiveOrDraining(fileBaseName)
    }

    /**
     * Returns the relative export short path (e.g. `raw_sensor/2026-11-21_080000.phone_raw.csv.gz`).
     */
    @JvmStatic
    fun shortPathFor(sidecarFile: File): String {
        return "${SmartphoneRawTelemetryRecorder.RAW_SENSOR_DIR}/${sidecarFile.name}"
    }
}
