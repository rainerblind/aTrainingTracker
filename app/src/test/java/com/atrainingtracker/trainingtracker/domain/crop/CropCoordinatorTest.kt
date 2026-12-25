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

package com.atrainingtracker.trainingtracker.domain.crop

import com.atrainingtracker.trainingtracker.testing.Tst
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Direct unit tests for [CropCoordinator] synchronization behavior (`REQ-GEO-004.4`, `TST-GEO-004.4`).
 */
class CropCoordinatorTest {

    @Test
    @Tst("TST-GEO-004.4")
    fun cropCoordinator_exposesSingletonMutexAndReleasesOnException() = runBlocking {
        assertSame(CropCoordinator.mutex, CropCoordinator.mutex)
        assertFalse("Mutex should start unlocked", CropCoordinator.mutex.isLocked)

        var threw = false
        try {
            CropCoordinator.mutex.withLock {
                assertTrue("Mutex must be locked inside withLock", CropCoordinator.mutex.isLocked)
                throw IllegalStateException("simulated crop failure")
            }
        } catch (_: IllegalStateException) {
            threw = true
        }

        assertTrue("Exception must propagate from critical section", threw)
        assertFalse("Mutex must unlock after exception", CropCoordinator.mutex.isLocked)
    }

    @Test
    @Tst("TST-GEO-004.4")
    fun cropCoordinator_mutexSerializesConcurrentCropAndExportCriticalSections() = runBlocking {
        val activeCount = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val executionLog = mutableListOf<String>()

        val cropJob = async {
            CropCoordinator.mutex.withLock {
                val active = activeCount.incrementAndGet()
                maxConcurrent.accumulateAndGet(active, ::maxOf)
                executionLog.add("crop-start")
                delay(40L)
                executionLog.add("crop-end")
                activeCount.decrementAndGet()
            }
        }

        val exportJob = async {
            CropCoordinator.mutex.withLock {
                val active = activeCount.incrementAndGet()
                maxConcurrent.accumulateAndGet(active, ::maxOf)
                executionLog.add("export-start")
                delay(20L)
                executionLog.add("export-end")
                activeCount.decrementAndGet()
            }
        }

        cropJob.await()
        exportJob.await()

        assertEquals("Crop and export must never overlap inside CropCoordinator.mutex", 1, maxConcurrent.get())
        assertEquals(4, executionLog.size)
        val firstPair = executionLog.subList(0, 2)
        assertTrue(
            "First entrant must complete before second enters: $executionLog",
            firstPair == listOf("crop-start", "crop-end") || firstPair == listOf("export-start", "export-end")
        )
    }
}
