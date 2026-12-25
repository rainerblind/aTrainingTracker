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

package com.atrainingtracker.trainingtracker.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.trainingtracker.repositories.SimpleSportTypeInfo
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

/**
 * Loads sport types asynchronously on [ioDispatcher] and observes [SportTypesRepository.sportTypesChanged]
 * concurrently so Compose sport-type pickers never block the Main Thread (`REQ-NFR-018`, `REQ-STB-056.5`)
 * and recompute immediately after Swimming activation or any external `SportType.db` mutation (`REQ-SET-134.3`).
 */
@Composable
fun rememberSportTypesList(
    bSportType: BSportType? = BSportType.UNKNOWN,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO
): List<SimpleSportTypeInfo> {
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val sportTypes by produceState<List<SimpleSportTypeInfo>>(
        initialValue = emptyList(),
        key1 = appContext,
        key2 = bSportType,
        key3 = ioDispatcher
    ) {
        merge(flowOf(Unit), SportTypesRepository.sportTypesChanged)
            .conflate()
            .collect {
                value = withContext(ioDispatcher) {
                    val repository = SportTypesRepository.getInstance(appContext)
                    if (bSportType == BSportType.UNKNOWN) {
                        repository.sportTypesList
                    } else {
                        repository.getSportTypes(bSportType)
                    }
                }
            }
    }
    return sportTypes
}
