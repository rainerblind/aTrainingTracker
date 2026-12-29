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

package com.atrainingtracker.trainingtracker.ui.util

import android.app.Application
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Behavioral unit tests for [SingleLiveEvent] verifying single-consumption semantics,
 * non-re-emission to subsequent observers, and `call()` dispatch (`TST-UI-2828.3`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SingleLiveEventTest {

    private class FakeLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    @Tst("TST-UI-2828.3")
    fun setValue_deliversOnceAndDoesNotReplayToNewObserver() {
        val event = SingleLiveEvent<String>()
        val owner1 = FakeLifecycleOwner().apply { registry.currentState = Lifecycle.State.RESUMED }
        val received1 = mutableListOf<String>()

        event.observe(owner1) { received1.add(it) }
        event.value = "OPEN_WORKOUT"
        assertEquals(listOf("OPEN_WORKOUT"), received1)

        // Simulating configuration change re-subscription must NOT replay consumed event
        val owner2 = FakeLifecycleOwner().apply { registry.currentState = Lifecycle.State.RESUMED }
        val received2 = mutableListOf<String>()
        event.observe(owner2) { received2.add(it) }
        assertEquals(emptyList<String>(), received2)
    }

    @Test
    @Tst("TST-UI-2828.3")
    fun call_emitsUnitSignalOnce() {
        val event = SingleLiveEvent<Unit>()
        val owner = FakeLifecycleOwner().apply { registry.currentState = Lifecycle.State.RESUMED }
        var callCount = 0

        event.observe(owner) { callCount++ }
        event.call()
        event.call()

        assertEquals(2, callCount)
    }
}
