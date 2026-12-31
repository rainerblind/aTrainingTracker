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

package com.atrainingtracker.trainingtracker.monetization

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.atrainingtracker.R

/**
 * Supported homescreen launcher icon variants with Option A badges & Variant C stadium overlays
 * (`REQ-UI-445` / `ATT-1406` / `ATT-5496` / `REQ-ARC-012.2`).
 */
enum class LauncherIconVariant(
    val id: String,
    val aliasName: String,
    val tier: SupporterTier,
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    @DrawableRes val foregroundRes: Int,
    @DrawableRes val emblemRes: Int?
) {
    STANDARD(
        id = "standard",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivityStandard",
        tier = SupporterTier.FREE,
        titleRes = R.string.launcher_icon_standard,
        iconRes = R.mipmap.ic_launcher,
        foregroundRes = R.drawable.ic_launcher_foreground,
        emblemRes = null
    ),
    PIONEER(
        id = "pioneer",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivityPioneer",
        tier = SupporterTier.PIONEER,
        titleRes = R.string.launcher_icon_pioneer,
        iconRes = R.mipmap.ic_launcher_pioneer,
        foregroundRes = R.drawable.ic_launcher_foreground_pioneer,
        emblemRes = R.drawable.ic_supporter_emblem_pioneer
    ),
    BRONZE(
        id = "bronze",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivityBronze",
        tier = SupporterTier.BRONZE,
        titleRes = R.string.launcher_icon_bronze,
        iconRes = R.mipmap.ic_launcher_bronze,
        foregroundRes = R.drawable.ic_launcher_foreground_bronze,
        emblemRes = R.drawable.ic_supporter_emblem_bronze
    ),
    SILVER(
        id = "silver",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivitySilver",
        tier = SupporterTier.SILVER,
        titleRes = R.string.launcher_icon_silver,
        iconRes = R.mipmap.ic_launcher_silver,
        foregroundRes = R.drawable.ic_launcher_foreground_silver,
        emblemRes = R.drawable.ic_supporter_emblem_silver
    ),
    GOLD(
        id = "gold",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivityGold",
        tier = SupporterTier.GOLD,
        titleRes = R.string.launcher_icon_gold,
        iconRes = R.mipmap.ic_launcher_gold,
        foregroundRes = R.drawable.ic_launcher_foreground_gold,
        emblemRes = R.drawable.ic_supporter_emblem_gold
    ),
    DIAMOND(
        id = "diamond",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivityDiamond",
        tier = SupporterTier.DIAMOND,
        titleRes = R.string.launcher_icon_diamond,
        iconRes = R.mipmap.ic_launcher_diamond,
        foregroundRes = R.drawable.ic_launcher_foreground_diamond,
        emblemRes = R.drawable.ic_supporter_emblem_diamond
    ),
    OPEN_SOURCE(
        id = "open_source",
        aliasName = "com.atrainingtracker.trainingtracker.activities.MainActivityOpenSource",
        tier = SupporterTier.OPEN_SOURCE,
        titleRes = R.string.launcher_icon_open_source,
        iconRes = R.mipmap.ic_launcher_open_source,
        foregroundRes = R.drawable.ic_launcher_foreground_open_source,
        emblemRes = R.drawable.ic_supporter_emblem_open_source
    );

    /**
     * Evaluates whether this launcher icon is unlocked for the athlete.
     */
    fun isUnlocked(effectiveTier: SupporterTier, isPioneer: Boolean): Boolean = when {
        this == STANDARD -> true
        this == OPEN_SOURCE -> effectiveTier == SupporterTier.OPEN_SOURCE
        this == PIONEER ->
            isPioneer || effectiveTier == SupporterTier.PIONEER || effectiveTier == SupporterTier.DIAMOND
        effectiveTier == SupporterTier.OPEN_SOURCE -> false
        else -> effectiveTier.rank >= this.tier.rank
    }

    companion object {
        fun fromId(id: String?): LauncherIconVariant =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: STANDARD

        fun fromTier(tier: SupporterTier): LauncherIconVariant = when (tier) {
            SupporterTier.FREE -> STANDARD
            SupporterTier.PIONEER -> PIONEER
            SupporterTier.BRONZE -> BRONZE
            SupporterTier.SILVER -> SILVER
            SupporterTier.GOLD -> GOLD
            SupporterTier.DIAMOND -> DIAMOND
            SupporterTier.OPEN_SOURCE -> OPEN_SOURCE
        }
    }
}
