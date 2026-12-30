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

package com.atrainingtracker.trainingtracker.database;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.atrainingtracker.R;

/**
 * Persisted extrema metric types recorded in {@code WorkoutSummaries.db} ({@code EXTREMA_VALUES}).
 *
 * Decoupled from global {@code TrainingApplication.getAppContext()} (`REQ-DAT-055.4`, `ATT-10139`):
 * {@link #toString()} returns the canonical enum {@link #name()}, while UI callers format localized
 * labels explicitly via {@link #getNameId()} or {@link #getDisplayName(Context)}.
 */
public enum ExtremaType {
    MAX(R.string.max),
    MIN(R.string.min),
    AVG(R.string.average),
    START(R.string.start),
    MAX_LINE_DISTANCE(R.string.max_line_distance),
    END(R.string.end),
    EFFICIENCY_FACTOR(R.string.efficiency_factor_short),
    AEROBIC_DECOUPLING(R.string.aerobic_decoupling_short),
    DFA_A1_FRESH_BASELINE(R.string.hrv_durability_fresh_baseline),
    DFA_A1_LATE_MEAN(R.string.hrv_durability_late_mean),
    DFA_A1_DRIFT_PCT(R.string.hrv_durability_drift);

    @StringRes
    private final int nameId;

    ExtremaType(@StringRes int nameId) {
        this.nameId = nameId;
    }

    /**
     * Returns the string resource ID for localized UI rendering (`REQ-DAT-055.4`).
     */
    @StringRes
    public int getNameId() {
        return nameId;
    }

    /**
     * Resolves the localized display label for this extrema type using an explicit {@link Context}
     * (`REQ-DAT-055.4`).
     */
    @NonNull
    public String getDisplayName(@NonNull Context context) {
        return context.getString(nameId);
    }

    @NonNull
    @Override
    public String toString() {
        return name();
    }
}
