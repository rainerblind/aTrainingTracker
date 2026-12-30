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

package com.atrainingtracker.banalservice.database

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Lock-free mutation listener registry allowing `SportTypeDatabaseManager` and
 * `SportTypeReconciliationHelper` to broadcast sport-type mutations upward to `repositories/`
 * without upward layer imports (`REQ-DAT-055.1`, `ATT-10139`).
 */
object SportTypeMutationNotifier {

    fun interface Listener {
        fun onSportTypesChanged()
    }

    private val listeners = CopyOnWriteArrayList<Listener>()

    @JvmStatic
    fun registerListener(listener: Listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener)
        }
    }

    @JvmStatic
    fun unregisterListener(listener: Listener) {
        listeners.remove(listener)
    }

    @JvmStatic
    fun notifySportTypesChanged() {
        for (listener in listeners) {
            try {
                listener.onSportTypesChanged()
            } catch (_: RuntimeException) {
                // Isolate observer errors so DB commits are never aborted
            }
        }
    }
}
