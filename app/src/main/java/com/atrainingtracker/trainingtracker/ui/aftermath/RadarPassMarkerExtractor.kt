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

package com.atrainingtracker.trainingtracker.ui.aftermath

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.ui.geometry.Offset
import com.atrainingtracker.R
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore
import com.atrainingtracker.trainingtracker.ui.map.LocationMarker
import com.atrainingtracker.trainingtracker.ui.map.RadarPassBearingStreamTracker
import com.atrainingtracker.trainingtracker.ui.map.RadarPassColorCategory
import com.atrainingtracker.trainingtracker.ui.map.RadarPassMarkerData
import com.atrainingtracker.trainingtracker.ui.map.resolveRadarPassColorCategory
import com.atrainingtracker.trainingtracker.routes.GeoUtils
import com.google.android.gms.maps.model.LatLng
import java.util.Locale

private const val EXTRACTOR_TAG = "RadarPassMarkerExtractor"
private const val DEFAULT_CLOSE_PASS_THRESHOLD_M = 1.5f
private const val MPS_TO_KPH = 3.6
private const val HIGH_THREAT_TARGET_COUNT = 2
private const val CENTER_ANCHOR = 0.5f

/**
 * Extracts road-rotated top-down radar vehicle pass [LocationMarker]s in a single `O(1)` streaming
 * pass over recorded workout samples (`REQ-RAD-006`, `REQ-TRK-073.5`, `ATT-8735`, `ATT-9812`).
 */
internal object RadarPassMarkerExtractor {

    @Suppress("TooGenericExceptionCaught")
    fun extract(
        application: Context,
        context: Context,
        fileBaseName: String,
        streamSamples: (String, (WorkoutSampleRecord) -> Unit) -> Unit,
        destination: MutableList<LocationMarker>
    ) {
        try {
            var prevVehicles = 0
            var prevLargeVehicles = 0
            var passIndex = 0
            val closePassThresholdM = resolveClosePassThresholdM(context)
            val bearingTracker = RadarPassBearingStreamTracker<LocationMarker> { baseMarker, bearingDeg ->
                destination.add(
                    baseMarker.copy(
                        rotation = bearingDeg,
                        flat = true,
                        radarPass = baseMarker.radarPass?.copy(bearingDeg = bearingDeg)
                    )
                )
            }
            streamSamples(fileBaseName) { sample ->
                val lat = sample.latitude
                val lng = sample.longitude
                val validPos = if (lat != null && lng != null && GeoUtils.isValidGpsCoordinate(lat, lng)) {
                    LatLng(lat, lng)
                } else {
                    null
                }
                val vehCount = sample.radarVehicleCount
                val largeVehCount = sample.radarLargeVehicleCount
                if (vehCount != null && vehCount > prevVehicles) {
                    prevVehicles = vehCount
                    val isLargeVehicle = if (largeVehCount != null && largeVehCount > prevLargeVehicles) {
                        prevLargeVehicles = largeVehCount
                        true
                    } else {
                        false
                    }
                    if (validPos != null) {
                        passIndex++
                        val marker = buildRadarPassLocationMarker(
                            application = application,
                            position = validPos,
                            passIndex = passIndex,
                            isLargeVehicle = isLargeVehicle,
                            sample = sample,
                            closePassThresholdM = closePassThresholdM
                        )
                        bearingTracker.recordPass(validPos, marker)
                    }
                } else if (largeVehCount != null && largeVehCount > prevLargeVehicles) {
                    prevLargeVehicles = largeVehCount
                }
                if (validPos != null) {
                    bearingTracker.onGpsSample(validPos)
                }
            }
            bearingTracker.finish()
        } catch (e: Exception) {
            Log.w(EXTRACTOR_TAG, "Failed to stream radar markers for $fileBaseName", e)
        }
    }

    private fun resolveClosePassThresholdM(context: Context): Float = if (Build.VERSION.SDK_INT == 0) {
        DEFAULT_CLOSE_PASS_THRESHOLD_M
    } else {
        try {
            TuningPreferencesDataStore.getInstance(context).getTuningConfig().radarClosePassThresholdM
        } catch (_: Throwable) {
            DEFAULT_CLOSE_PASS_THRESHOLD_M
        }
    }

    private fun buildRadarPassLocationMarker(
        application: Context,
        position: LatLng,
        passIndex: Int,
        isLargeVehicle: Boolean,
        sample: WorkoutSampleRecord,
        closePassThresholdM: Float
    ): LocationMarker {
        val approachSpeedMps = sample.radarApproachSpeedMps ?: 0.0
        val appSpdKph = approachSpeedMps * MPS_TO_KPH
        val passDistM = sample.radarPassingDistanceM
        val colorCategory = resolveRadarPassColorCategory(
            approachSpeedMps = approachSpeedMps,
            passingDistanceM = passDistM,
            closePassThresholdM = closePassThresholdM
        )
        val isClosePass = colorCategory == RadarPassColorCategory.CLOSE_PASS
        val isHighThreat = colorCategory == RadarPassColorCategory.HIGH_SPEED ||
            (sample.radarThreatCount ?: 0) >= HIGH_THREAT_TARGET_COUNT
        val title = formatPassTitle(application, isClosePass, isHighThreat, isLargeVehicle, passDistM, appSpdKph)
        return LocationMarker(
            position = position,
            iconResId = if (isLargeVehicle) R.drawable.ic_radar_map_truck else R.drawable.ic_radar_map_car,
            title = title,
            flat = true,
            anchor = Offset(CENTER_ANCHOR, CENTER_ANCHOR),
            radarPass = RadarPassMarkerData(
                passIndex = passIndex,
                colorCategory = colorCategory,
                isLargeVehicle = isLargeVehicle,
                approachSpeedMps = approachSpeedMps,
                passingDistanceM = passDistM
            )
        )
    }

    private fun formatPassTitle(
        application: Context,
        isClosePass: Boolean,
        isHighThreat: Boolean,
        isLargeVehicle: Boolean,
        passDistM: Double?,
        appSpdKph: Double
    ): String = when {
        isClosePass -> {
            val vehDesc = if (isLargeVehicle) {
                application.getString(R.string.radar_vehicle_size_truck)
            } else {
                application.getString(R.string.radar_vehicle_size_car)
            }
            application.getString(
                R.string.radar_marker_close_pass_title,
                String.format(Locale.getDefault(), "%.1f", passDistM),
                vehDesc,
                String.format(Locale.getDefault(), "%.1f", appSpdKph)
            )
        }
        isHighThreat -> {
            application.getString(
                R.string.radar_marker_high_threat_title,
                String.format(Locale.getDefault(), "%.1f", appSpdKph)
            )
        }
        else -> {
            application.getString(
                R.string.radar_marker_pass_title,
                String.format(Locale.getDefault(), "%.1f", appSpdKph)
            )
        }
    }
}
