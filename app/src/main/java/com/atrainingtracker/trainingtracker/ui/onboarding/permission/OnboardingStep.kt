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

import com.atrainingtracker.R

/** Sequential permission onboarding steps for Settings on-demand wizard (REQ-PRI-007 / ATT-4455). */
enum class OnboardingStep {
    LOCATION,
    BLUETOOTH,
    NOTIFICATION,
    BATTERY_OPTIMIZATION
}

val OnboardingStep.iconRes: Int
    get() = when (this) {
        OnboardingStep.LOCATION -> R.drawable.ic_location
        OnboardingStep.BLUETOOTH -> R.drawable.ic_my_paired_devices
        OnboardingStep.NOTIFICATION -> R.drawable.ic_lap_timer
        OnboardingStep.BATTERY_OPTIMIZATION -> R.drawable.ic_battery_full
    }

val OnboardingStep.titleRes: Int
    get() = when (this) {
        OnboardingStep.LOCATION -> R.string.permission_onboarding_location_title
        OnboardingStep.BLUETOOTH -> R.string.permission_onboarding_bluetooth_title
        OnboardingStep.NOTIFICATION -> R.string.permission_onboarding_notification_title
        OnboardingStep.BATTERY_OPTIMIZATION -> R.string.permission_onboarding_battery_title
    }

val OnboardingStep.descRes: Int
    get() = when (this) {
        OnboardingStep.LOCATION -> R.string.permission_onboarding_location_desc
        OnboardingStep.BLUETOOTH -> R.string.permission_onboarding_bluetooth_desc
        OnboardingStep.NOTIFICATION -> R.string.permission_onboarding_notification_desc
        OnboardingStep.BATTERY_OPTIMIZATION -> R.string.permission_onboarding_battery_desc
    }
