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

import android.content.res.Configuration
import androidx.core.os.ConfigurationCompat
import java.util.Locale

/**
 * Safely returns the primary configured [Locale] via [ConfigurationCompat.getLocales],
 * falling back to [Locale.getDefault] when the locale list is empty (`REQ-UI-2818.4`, `REQ-UI-2819.2`).
 */
fun Configuration.safePrimaryLocale(): Locale =
    ConfigurationCompat.getLocales(this)[0] ?: Locale.getDefault()
