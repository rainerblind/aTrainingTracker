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

package com.atrainingtracker.trainingtracker.database

import android.content.Context
import com.atrainingtracker.database.inTransaction

/**
 * Shared Referencing-First cross-DB deletion orchestrator (`WorkoutSummaries.db` -> `Routes.db` ->
 * `RouteClusters.db`) with exact pre-mutation snapshot compensation (`REQ-STB-066.1.1`).
 */
internal object ClusterCrossDbDeleteHelper {

    @Suppress("TooGenericExceptionCaught")
    fun deleteClusterReferencingFirst(
        context: Context,
        clusterDb: WorkoutClusterDatabaseManager,
        id: Long,
        workoutPort: ClusterWorkoutDataPort = ClusterWorkoutDataPortRegistry.resolve(context),
        routesPort: ClusterRoutesPort = ClusterPersistencePorts.resolveRoutesPort(context),
    ) {
        synchronized(WorkoutClusterEngine.getInstance(context).clusterLock) {
            val workoutIds = workoutPort.getWorkoutIdsForCluster(id)
            val routeIds = routesPort.getRouteIdsForCluster(id)
            workoutPort.runInTransaction { workoutPort.reassignClusterWorkouts(id, -1L) }
            try {
                routesPort.runInTransaction { routesPort.clearClusterLink(id) }
            } catch (e: Exception) {
                compensateSilently(e) {
                    workoutPort.runInTransaction { workoutPort.reassignWorkoutsToCluster(workoutIds, id) }
                }
                throw e
            }
            try {
                clusterDb.getDatabase().inTransaction { clusterDb.deleteCluster(id) }
            } catch (e: Exception) {
                compensateSilently(e) {
                    routesPort.runInTransaction { routesPort.reassignRoutesToCluster(routeIds, id) }
                }
                compensateSilently(e) {
                    workoutPort.runInTransaction { workoutPort.reassignWorkoutsToCluster(workoutIds, id) }
                }
                throw e
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun deleteAllClustersReferencingFirst(
        context: Context,
        clusterDb: WorkoutClusterDatabaseManager,
        workoutPort: ClusterWorkoutDataPort = ClusterWorkoutDataPortRegistry.resolve(context),
        routesPort: ClusterRoutesPort = ClusterPersistencePorts.resolveRoutesPort(context),
    ) {
        synchronized(WorkoutClusterEngine.getInstance(context).clusterLock) {
            val workoutLinks = workoutPort.getAllClusteredWorkoutLinks()
            val routeLinks = routesPort.getAllClusteredRouteLinks()
            workoutPort.runInTransaction { workoutPort.clearAllClusterLinks() }
            try {
                routesPort.runInTransaction { routesPort.clearAllClusterLinks() }
            } catch (e: Exception) {
                compensateSilently(e) {
                    workoutPort.runInTransaction { workoutPort.restoreWorkoutClusterLinks(workoutLinks) }
                }
                throw e
            }
            try {
                clusterDb.getDatabase().inTransaction { clusterDb.deleteAllClusters() }
            } catch (e: Exception) {
                compensateSilently(e) {
                    routesPort.runInTransaction { routesPort.restoreRouteClusterLinks(routeLinks) }
                }
                compensateSilently(e) {
                    workoutPort.runInTransaction { workoutPort.restoreWorkoutClusterLinks(workoutLinks) }
                }
                throw e
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun compensateSilently(primary: Exception, action: () -> Unit) {
        try {
            action()
        } catch (ce: Exception) {
            primary.addSuppressed(ce)
        }
    }
}
