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

package com.atrainingtracker.trainingtracker.ui.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.os.ConfigurationCompat
import com.atrainingtracker.R
import java.util.Locale

/**
 * Helpers for Android 13+ (API 33+) per-app language configuration (`REQ-LOC-003`).
 */
object AppLanguageSettingsHelper {

    /**
     * Safely resolves the primary [Locale] from [configuration], falling back to
     * [Locale.getDefault] when the locale list is empty (`REQ-SET-157.4`).
     */
    fun resolvePrimaryLocale(configuration: Configuration): Locale {
        val locales = ConfigurationCompat.getLocales(configuration)
        return if (locales.isEmpty) Locale.getDefault() else (locales[0] ?: Locale.getDefault())
    }

    /**
     * Returns whether Android's per-app language settings screen is supported on [sdkInt].
     */
    fun isAppLanguageSettingsSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.TIRAMISU

    /**
     * Constructs the platform [Settings.ACTION_APP_LOCALE_SETTINGS] intent scoped to [packageName].
     */
    @SuppressLint("InlinedApi")
    fun buildAppLanguageSettingsIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APP_LOCALE_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }

    /**
     * Opens Android's per-app language settings screen on API 33+ and guards against missing
     * settings handlers (`ActivityNotFoundException` / `SecurityException`).
     *
     * @return `true` if the settings activity was launched, `false` otherwise.
     */
    fun launchAppLanguageSettings(
        context: Context,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        if (!isAppLanguageSettingsSupported(sdkInt)) {
            return false
        }
        val intent = buildAppLanguageSettingsIntent(context.packageName).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            showUnavailableToast(context)
            false
        } catch (_: SecurityException) {
            showUnavailableToast(context)
            false
        }
    }

    private fun showUnavailableToast(context: Context) {
        runCatching {
            Toast.makeText(
                context,
                R.string.settings_app_language_unavailable,
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
