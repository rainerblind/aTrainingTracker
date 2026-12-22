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

package com.atrainingtracker.trainingtracker.ui.onboarding.permission

import android.content.Context
import android.content.SharedPreferences

/**
 * Device-local SharedPreferences store for runtime permission request history (REQ-STB-055.3 / ATT-10635).
 *
 * Excluded from Android Auto Backup (`data_extraction_rules.xml`, `full_backup_content.xml`) and
 * portable `.attbackup` archives (`BackupManager`) so reinstalls where Android never restores runtime
 * permissions never inherit stale `pref_has_requested_foreground_perms = true` flags.
 */
object DeviceLocalPermissionPrefs {
    const val PREFS_NAME = "device_local_permission_state"
    const val PREFS_FILE_NAME = "device_local_permission_state.xml"
    const val KEY_HAS_REQUESTED_FOREGROUND_PERMS = "pref_has_requested_foreground_perms"
    const val KEY_HAS_REQUESTED_BACKGROUND_PERMS = "pref_has_requested_background_perms"

    fun getPrefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun hasRequestedForegroundLocation(context: Context): Boolean = try {
        getPrefs(context).getBoolean(KEY_HAS_REQUESTED_FOREGROUND_PERMS, false)
    } catch (_: Throwable) {
        false
    }

    fun markForegroundLocationRequested(context: Context) {
        try {
            getPrefs(context).edit().putBoolean(KEY_HAS_REQUESTED_FOREGROUND_PERMS, true).apply()
        } catch (_: Throwable) {
            // Safe no-op in mocked contexts
        }
    }

    /**
     * Returns whether `ACCESS_BACKGROUND_LOCATION` has already been requested on this device install
     * (excluded from Android Auto Backup & `.attbackup` archives per REQ-STB-055.3 / ATT-10636).
     */
    fun hasRequestedBackgroundLocation(context: Context): Boolean = try {
        getPrefs(context).getBoolean(KEY_HAS_REQUESTED_BACKGROUND_PERMS, false)
    } catch (_: Throwable) {
        false
    }

    /**
     * Records that `ACCESS_BACKGROUND_LOCATION` was requested on this device install (ATT-10636).
     */
    fun markBackgroundLocationRequested(context: Context) {
        try {
            getPrefs(context).edit().putBoolean(KEY_HAS_REQUESTED_BACKGROUND_PERMS, true).apply()
        } catch (_: Throwable) {
            // Safe no-op in mocked contexts
        }
    }

    fun resetForTesting(context: Context) {
        try {
            getPrefs(context).edit().clear().commit()
        } catch (_: Throwable) {
            // Safe no-op in mocked contexts
        }
    }
}
