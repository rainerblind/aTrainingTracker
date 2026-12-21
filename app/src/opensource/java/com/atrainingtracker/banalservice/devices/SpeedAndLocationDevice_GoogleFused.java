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

package com.atrainingtracker.banalservice.devices;

import android.content.Context;

import com.atrainingtracker.banalservice.sensor.MySensorManager;

/**
 * Open-source no-op stub omitting proprietary Google Play Services Location SDK
 * (`REQ-BLD-004.2`, `REQ-BLD-004.3`). The opensource flavor uses Android GPS and ATT Fused instead.
 */
public class SpeedAndLocationDevice_GoogleFused extends SpeedAndLocationDevice {

    public SpeedAndLocationDevice_GoogleFused(Context context, MySensorManager mySensorManager) {
        super(context, mySensorManager, DeviceType.SPEED_AND_LOCATION_GOOGLE_FUSED);
        LocationUnavailable();
    }

    public synchronized boolean isLocationUpdatesRegistered() {
        return false;
    }

    @Override
    public synchronized void shutDown() {
        LocationUnavailable();
        super.shutDown();
    }
}
