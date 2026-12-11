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

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import com.atrainingtracker.trainingtracker.TrainingApplication
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaEquipmentSynchronizeThread
import com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaHelper
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.*
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Unit tests verifying reactive Strava equipment sync progress, in-memory StateFlow lifecycle,
 * persistent storage decoupling, two-tier debounce guard, 9-language resource parity, and
 * non-blocking dialog-free background execution (REQ-EXP-016, REQ-EXP-017, TST-EXP-013, TST-EXP-014, ATT-1231, ATT-1242).
 */
class EquipmentRepositorySyncTest {

    private lateinit var mockContext: Context
    private lateinit var mockApplication: Application

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.v(any<String>(), any<String>()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any<Throwable>()) } returns 0

        mockApplication = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)
        every { mockContext.applicationContext } returns mockApplication
        every { mockContext.packageName } returns "com.atrainingtracker"
        every { mockApplication.packageName } returns "com.atrainingtracker"

        mockkConstructor(Intent::class)
        every { anyConstructed<Intent>().setPackage(any()) } answers { self as Intent }

        mockkStatic(TrainingApplication::class)
        every { TrainingApplication.getDebug(any()) } returns false
        every { TrainingApplication.getLastUpdateTimeOfStravaEquipment() } returns "01.01.2026, 12:00"
        every { TrainingApplication.setLastUpdateTimeOfStravaEquipment(any()) } just Runs

        mockkStatic(StravaHelper::class)
        every { StravaHelper.getRefreshedAccessToken() } returns null

        EquipmentRepository.resetSyncingForTesting()
    }

    @After
    fun tearDown() {
        EquipmentRepository.resetSyncingForTesting()
        EquipmentRepository.resetForTesting(null)
        unmockkAll()
    }

    @Test
    fun testIsSyncingInitialStateIsFalse() {
        assertFalse("EquipmentRepository.isSyncing must initially be false", EquipmentRepository.isSyncing.value)
    }

    @Test
    fun testSetSyncingUpdatesStateFlow() {
        assertFalse(EquipmentRepository.isSyncing.value)
        EquipmentRepository.setSyncing(true)
        assertTrue("isSyncing must be true after setSyncing(true)", EquipmentRepository.isSyncing.value)
        EquipmentRepository.setSyncing(false)
        assertFalse("isSyncing must be false after setSyncing(false)", EquipmentRepository.isSyncing.value)
    }

    @Test
    fun testThreadLifecycleTransitionsAndReset() {
        assertFalse(EquipmentRepository.isSyncing.value)

        var observedSyncingDuringExecution = false
        every { StravaHelper.getRefreshedAccessToken() } answers {
            observedSyncingDuringExecution = EquipmentRepository.isSyncing.value
            null
        }

        val thread = StravaEquipmentSynchronizeThread(mockContext)
        thread.run()

        assertTrue("EquipmentRepository.isSyncing must be true during thread execution", observedSyncingDuringExecution)
        assertFalse("EquipmentRepository.isSyncing must reset to false in finally", EquipmentRepository.isSyncing.value)
    }

    @Test
    fun testExceptionInRunGuaranteesResetToFalse() {
        assertFalse(EquipmentRepository.isSyncing.value)

        every { StravaHelper.getRefreshedAccessToken() } throws RuntimeException("Simulated catastrophic network failure")

        val thread = StravaEquipmentSynchronizeThread(mockContext)
        thread.run()

        assertFalse("EquipmentRepository.isSyncing MUST reset to false even when an unhandled exception occurs", EquipmentRepository.isSyncing.value)
    }

    @Test
    @Tst("TST-EXP-055.4")
    fun testThrowableInRunGuaranteesResetToFalse() {
        assertFalse(EquipmentRepository.isSyncing.value)

        every { StravaHelper.getRefreshedAccessToken() } throws OutOfMemoryError("Simulated OOM Error")

        val thread = StravaEquipmentSynchronizeThread(mockContext)
        thread.run()

        assertFalse("EquipmentRepository.isSyncing MUST reset to false even when an unhandled Throwable occurs", EquipmentRepository.isSyncing.value)
        assertEquals(
            "Throwable in run() must set RETRYABLE_FAILURE so workers never fall back to stale-timestamp success",
            StravaEquipmentSynchronizeThread.SyncOutcome.RETRYABLE_FAILURE,
            thread.lastOutcome
        )
    }

    @Test
    fun testWorkerDebounceSuppressesDuplicateRuns() {
        EquipmentRepository.setSyncing(true)

        var helperCalled = false
        every { StravaHelper.getRefreshedAccessToken() } answers {
            helperCalled = true
            null
        }

        val thread = StravaEquipmentSynchronizeThread(mockContext)
        thread.run()

        assertFalse("Worker thread must abort immediately when isSyncing is already true (debounce guard)", helperCalled)
        assertTrue("isSyncing should remain true if already set before debounced call", EquipmentRepository.isSyncing.value)
    }

    @Test
    fun testSharedPreferencesNeverMutatedWithTransientNow() {
        val capturedTimestamps = mutableListOf<String>()
        every { TrainingApplication.setLastUpdateTimeOfStravaEquipment(capture(capturedTimestamps)) } just Runs

        val thread = StravaEquipmentSynchronizeThread(mockContext)
        thread.run()

        for (ts in capturedTimestamps) {
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'now'", "now", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'jetzt'", "jetzt", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'ahora'", "ahora", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'maintenant'", "maintenant", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'adesso'", "adesso", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string '今'", "今", ts)
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'nu'", "nu", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'teraz'", "teraz", ts.lowercase())
            assertNotEquals("SharedPreferences must NEVER be populated with transient string 'agora'", "agora", ts.lowercase())
        }
    }

    @Test
    fun testNineLanguageParityForLastUpdateOfEquipmentNow() {
        val resDir = findResDirectory()
        val expectedTranslations = mapOf(
            "" to "now",
            "de" to "jetzt",
            "es" to "ahora",
            "fr" to "maintenant",
            "it" to "adesso",
            "ja" to "今",
            "nl" to "nu",
            "pl" to "teraz",
            "pt" to "agora"
        )

        for ((locale, expectedText) in expectedTranslations) {
            val valuesDir = if (locale.isEmpty()) "values" else "values-$locale"
            val file = File(resDir, "$valuesDir/strings.xml")
            assertTrue("Resource file must exist: $file", file.exists())

            val strings = parseStringsFile(file)
            val actual = strings["lastUpdateOfEquipmentNow"]
            assertNotNull("Key 'lastUpdateOfEquipmentNow' must exist in $valuesDir/strings.xml", actual)
            assertEquals("Translation mismatch for locale '$locale' ($valuesDir)", expectedText, actual)
        }
    }

    @Test
    @Tst("TST-EXP-055.4")
    fun testNonBlockingDialogFreeExecutionAndBroadcast() {
        var appBroadcastCalled = false
        var rawContextBroadcastCalled = false
        every { mockApplication.sendBroadcast(any()) } answers {
            appBroadcastCalled = true
        }
        every { mockContext.sendBroadcast(any()) } answers {
            rawContextBroadcastCalled = true
        }

        val thread = StravaEquipmentSynchronizeThread(mockContext)
        thread.run()

        assertTrue("Broadcast must be sent via applicationContext upon synchronization completion", appBroadcastCalled)
        assertFalse("Raw Activity context must NOT be retained for broadcasts", rawContextBroadcastCalled)
    }

    @Test
    @Tst("TST-EXP-055.4")
    fun testConcurrentTryAcquireAndReleaseSync_neverAllowsTwoWinnersOrClobbersActiveState() {
        val threadsCount = 6
        val rounds = 200
        val clobberDetected = java.util.concurrent.atomic.AtomicBoolean(false)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(threadsCount)
        try {
            for (round in 0 until rounds) {
                val startLatch = java.util.concurrent.CountDownLatch(1)
                val doneLatch = java.util.concurrent.CountDownLatch(threadsCount)
                val winners = java.util.concurrent.atomic.AtomicInteger(0)

                repeat(threadsCount) {
                    executor.execute {
                        try {
                            startLatch.await()
                            if (EquipmentRepository.tryAcquireSync()) {
                                winners.incrementAndGet()
                                if (!EquipmentRepository.isSyncing.value) {
                                    clobberDetected.set(true)
                                }
                                EquipmentRepository.releaseSync()
                            }
                        } finally {
                            doneLatch.countDown()
                        }
                    }
                }
                startLatch.countDown()
                assertTrue(doneLatch.await(10, java.util.concurrent.TimeUnit.SECONDS))
                assertTrue("At least 1 thread must acquire per round", winners.get() >= 1)
                assertFalse("isSyncing must return to false after all threads finish round", EquipmentRepository.isSyncing.value)
            }
            assertFalse("Active winner's isSyncing == true must never be clobbered by prior releaser", clobberDetected.get())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun testPrunedProgressStringsRemovedAcrossAllLocales() {
        val resDir = findResDirectory()
        val locales = listOf("", "de", "es", "fr", "it", "ja", "nl", "pl", "pt")
        val removedKeys = listOf("getting_equipment_from_strava", "got_shoe", "got_bike")

        for (locale in locales) {
            val valuesDir = if (locale.isEmpty()) "values" else "values-$locale"
            val file = File(resDir, "$valuesDir/strings.xml")
            assertTrue("Resource file must exist: $file", file.exists())

            val strings = parseStringsFile(file)
            for (key in removedKeys) {
                assertNull(
                    "Obsolete string key '$key' must NOT be present in $valuesDir/strings.xml (ATT-1242)",
                    strings[key]
                )
            }
        }
    }

    private fun findResDirectory(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("../app/src/main/res")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("res directory not found in candidate paths: $candidates")
    }

    private fun parseStringsFile(file: File): Map<String, String> {
        val map = mutableMapOf<String, String>()
        if (!file.exists()) return map

        val factory = DocumentBuilderFactory.newInstance()
        val builder = factory.newDocumentBuilder()
        val doc = builder.parse(file)
        val stringNodes = doc.getElementsByTagName("string")

        for (i in 0 until stringNodes.length) {
            val element = stringNodes.item(i) as Element
            val name = element.getAttribute("name")
            val text = element.textContent
            map[name] = text
        }
        return map
    }

    @Test
    @Tst("TST-STB-043.4")
    fun resetForTesting_cancelsPreviousSupervisorJobOnlyWhenDifferentAndResetsSyncing() {
        val repo1 = EquipmentRepository.getInstance(mockApplication)
        val job1 = repo1.coroutineContext[Job]!!
        assertTrue(job1.isActive)

        EquipmentRepository.setSyncing(true)
        assertTrue(EquipmentRepository.isSyncing.value)

        // Passing the same instance must NOT cancel its SupervisorJob, but still resets _isSyncing
        EquipmentRepository.resetForTesting(repo1)
        assertTrue("resetForTesting(sameInstance) must not cancel active job", job1.isActive)
        assertFalse("resetForTesting must reset _isSyncing to false", EquipmentRepository.isSyncing.value)

        // Passing null (or a different instance) must cancel the previous instance's SupervisorJob
        EquipmentRepository.setSyncing(true)
        EquipmentRepository.resetForTesting(null)
        assertFalse("resetForTesting(null) must cancel previous SupervisorJob", job1.isActive)
        assertFalse("resetForTesting(null) must reset _isSyncing to false", EquipmentRepository.isSyncing.value)

        // MockK-injected instances with uninitialized null job field must not NPE on teardown
        val mockRepo = mockk<EquipmentRepository>(relaxed = true)
        EquipmentRepository.resetForTesting(mockRepo)
        EquipmentRepository.resetForTesting(null)
        assertFalse(EquipmentRepository.isSyncing.value)
    }
}
