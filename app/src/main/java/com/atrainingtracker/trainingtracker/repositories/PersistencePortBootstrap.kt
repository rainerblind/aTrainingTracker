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

package com.atrainingtracker.trainingtracker.repositories

import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeMutationNotifier
import com.atrainingtracker.banalservice.ui.devices.devicedata.DeviceDataRepository
import com.atrainingtracker.trainingtracker.database.ClusterPersistencePorts
import com.atrainingtracker.trainingtracker.database.ClusterSportTypePort
import com.atrainingtracker.trainingtracker.database.ClusterWorkoutDataPortRegistry
import com.atrainingtracker.trainingtracker.database.EquipmentMutationNotifier
import com.atrainingtracker.trainingtracker.database.PostWorkoutCalibrationPorts
import com.atrainingtracker.trainingtracker.database.hrv.HrvPostWorkoutRepositoryRegistry
import com.atrainingtracker.trainingtracker.ui.aftermath.WorkoutRepository
import com.atrainingtracker.trainingtracker.ui.components.export.ExportNotificationManager
import com.atrainingtracker.trainingtracker.ui.components.export.ExportStatusRepository

/**
 * Application composition-root bootstrapper that eagerly wires all `database/` and
 * `banalservice/database/` dependency-inversion ports and mutation notifiers during
 * `TrainingApplication.onCreate()` (`REQ-DAT-055.1`, `REQ-PER-038`, `ATT-10139`).
 *
 * Eager registration prevents cold-process background flows (Polar H10 offline sync,
 * FIT/TCX/Strava import, post-trim ERTS recompute) from missing repository providers or
 * calibration observers that were previously registered only in lazy companion `init` blocks.
 */
object PersistencePortBootstrap {

    private val sportTypeMutationListener = SportTypeMutationNotifier.Listener {
        SportTypesRepository.notifySportTypesChanged()
    }

    private val equipmentMutationListener = object : EquipmentMutationNotifier.Listener {
        override fun onEquipmentLinksChanged(deviceId: Long?) {
            EquipmentRepository.notifyEquipmentLinksChanged(deviceId)
        }

        override fun onCircumferenceHistoryChanged(equipmentId: Long?) {
            EquipmentRepository.notifyCircumferenceHistoryChanged(equipmentId)
        }

        override fun onFootPodCalibrationHistoryChanged(equipmentId: Long?) {
            EquipmentRepository.notifyFootPodCalibrationHistoryChanged(equipmentId)
        }
    }

    private val clusterRefreshListener = ClusterPersistencePorts.RefreshListener { ctx ->
        WorkoutClusterRepository.getInstance(ctx).refreshClustersAsync()
    }

    @JvmStatic
    fun install() {
        registerWorkoutPorts()
        registerItpmsPorts()
        registerFootPodPorts()
        registerEquipmentPorts()
        registerSportTypePorts()
        registerClusterPorts()
        registerExportPorts()
    }

    internal fun registerWorkoutPorts() {
        HrvPostWorkoutRepositoryRegistry.registerProvider { ctx -> WorkoutRepository.getInstance(ctx) }
        ClusterWorkoutDataPortRegistry.registerProvider(
            factory = { ctx -> WorkoutRepository.getInstance(ctx) },
            onReset = { WorkoutRepository.resetForTesting(null) },
        )
    }

    internal fun registerItpmsPorts() {
        PostWorkoutCalibrationPorts.registerItpmsBaselineLearnedObserver { deviceId, meters ->
            DeviceDataRepository.notifyBaselineCircumferenceLearned(deviceId, meters)
        }
    }

    internal fun registerFootPodPorts() {
        PostWorkoutCalibrationPorts.registerFootPodInitialLiveFactorProvider { workoutId, deviceId ->
            FootPodCalibrationSessionCoordinator.getExistingInstanceOrNull()
                ?.getWorkoutInitialLiveFactor(workoutId, deviceId)
        }
    }

    internal fun registerEquipmentPorts() {
        EquipmentMutationNotifier.registerListener(equipmentMutationListener)
        PostWorkoutCalibrationPorts.registerEquipmentPortProvider { ctx -> EquipmentRepository.getInstance(ctx) }
    }

    internal fun registerSportTypePorts() {
        SportTypeMutationNotifier.registerListener(sportTypeMutationListener)
        ClusterPersistencePorts.registerSportTypePortProvider { ctx ->
            val repo = SportTypesRepository.getInstance(ctx)
            object : ClusterSportTypePort {
                override fun getBSportType(sportId: Long): BSportType = repo.getBSportType(sportId)
            }
        }
    }

    internal fun registerClusterPorts() {
        ClusterPersistencePorts.registerStoragePortProvider { ctx -> WorkoutClusterRepository.getInstance(ctx) }
        ClusterPersistencePorts.registerRefreshListener(clusterRefreshListener)
    }

    internal fun registerExportPorts() {
        ExportNotificationPort.register { ctx, info, isFinished ->
            ExportNotificationManager.getInstance(ctx).updateNotification(info, isFinished)
        }
        StravaUploadPersistencePort.registerProvider { ctx -> ExportStatusRepository.getInstance(ctx) }
    }
}
