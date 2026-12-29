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

package com.atrainingtracker.banalservice.sensor;

import com.atrainingtracker.banalservice.devices.MyDevice;
import com.atrainingtracker.trainingtracker.TrainingApplication;

import java.util.Objects;
import java.util.function.BinaryOperator;

public class MyAccumulatorSensor<N extends Number> extends MySensor<N> {
    private static final String TAG = "MyAccumulatorSensor";

    Boolean mRespectPause;
    protected volatile N mInitialValue;  // necessary to manipulate the output that we get via getValue()...
    protected N mZeroValue; // In almost all cases, this will be 0.  In some special cases, like a lap sensor, this will be 1.
    protected volatile N mLastAbsoluteValue;
    private final BinaryOperator<N> mAddOp;
    private final BinaryOperator<N> mSubOp;
    private final Object mNotificationLock = new Object();

    private static boolean isFiniteNumber(Number value) {
        return value != null && isFiniteValue(value);
    }

    private void notifyListeners(N value) {
        for (SensorListener sensorListener : mSensorListeners) {
            sensorListener.newValue(value);
        }
    }

    @Override
    @Deprecated
    // Do not use the newValue method directly. Use the accumulate method instead.
    public void newValue(N value) {
        if (!isFiniteNumber(value)) {
            logNonFiniteDrop("accumulator.newValue", value);
            return;
        }
        super.newValue(value);
    }

    protected final N add(N a, N b) {
        return mAddOp.apply(a, b);
    }

    protected final N sub(N a, N b) {
        return mSubOp.apply(a, b);
    }


    public void accumulate(N absoluteValue) {
        if (!isFiniteNumber(absoluteValue)) {
            logNonFiniteDrop("accumulate", absoluteValue);
            return;
        }
        synchronized (mNotificationLock) {
            N incrementBy = null;
            synchronized (this) {
                if (mLastAbsoluteValue != null) {
                    N diff = sub(absoluteValue, mLastAbsoluteValue);
                    if (!isFiniteNumber(diff)) { logNonFiniteDrop("accumulate.diff", diff); return; }
                    if (diff.doubleValue() >= 0) {
                        incrementBy = diff;
                    } else {
                        try {
                            android.util.Log.w(TAG, "Negative increment detected (" + diff
                                    + "). Sensor reset or wrap-around? Ignoring.");
                        } catch (Throwable ignored) { }
                    }
                }
                mLastAbsoluteValue = absoluteValue;
            }
            if (incrementBy != null) increment(incrementBy);
        }
    }

    public void increment(N incrementBy) {
        increment(incrementBy, Boolean.TRUE.equals(mRespectPause));
    }

    /**
     * Increments this accumulator by {@code incrementBy}, optionally overriding pause gating so
     * callers such as {@link com.atrainingtracker.banalservice.devices.ClockDevice} can evaluate
     * active/paused state once per tick ({@code REQ-TRK-099.1}). Listener dispatch is serialized
     * under {@link #mNotificationLock} outside {@code synchronized (this)} ({@code REQ-TRK-102.4}).
     */
    public void increment(N incrementBy, boolean respectPause) {
        if (!isFiniteNumber(incrementBy)) { logNonFiniteDrop("increment", incrementBy); return; }
        if (respectPause && (!TrainingApplication.isTracking() || TrainingApplication.isPaused() || TrainingApplication.isAutoPaused())) {
            return;
        }
        synchronized (mNotificationLock) {
            N currentTotal = null;
            boolean active;
            synchronized (this) {
                active = mActivated;
                if (active) {
                    N nextValue = add(mValue, incrementBy);
                    N nextTotal = isFiniteNumber(nextValue) ? add(mInitialValue, nextValue) : null;
                    if (!isFiniteNumber(nextTotal)) { logNonFiniteDrop("increment.overflow", nextValue); return; }
                    mValue = nextValue;
                    mLastUpdateTimestamp = System.currentTimeMillis();
                    currentTotal = nextTotal;
                }
            }
            if (active) notifyListeners(currentTotal);
        }
    }

    @Override
    public void deactivateSensor() {
        // Keep session accumulators silent on transient disconnect so bound cockpit filters
        // retain accumulated workout totals (REQ-FIL-038.1).
        mActivated = false;
    }

    @Override
    public synchronized N getValue() {
        if (mActivated) {
            return add(mInitialValue, mValue);
        } else {
            return null;
        }
    }

    /** Returns {@code mInitialValue + mValue} regardless of {@code mActivated} (REQ-FIL-100.2, ATT-10861). */
    public synchronized N getCompositeValue() {
        return add(mInitialValue, mValue);
    }

    @Override
    public void addSensorListener(SensorListener sensorListener) {
        if (sensorListener == null) {
            return;
        }
        mSensorListeners.addIfAbsent(sensorListener);
        // Push composite total (mInitialValue + mValue), not raw incremental mValue, so rehydrated
        // or re-registered accumulators never notify bound ProxySensor/FilterManager listeners with 0.
        N currentTotal = getValue();
        if (currentTotal != null) {
            sensorListener.newValue(currentTotal);
        }
    }

    /**
     * @param myDevice
     * @param sensorType
     * @param respectPause parameter to specify whether or not the value should be incremented when the app is paused.
     *    Unfortunately, this seems to be difficult for the ANT+ and Bluetooth LE devices.  These devices simply count the wheel revolutions or steps.  Thus, it is difficult to not increment the distance when paused.
     */
    @SuppressWarnings("unchecked")
    public MyAccumulatorSensor(
            MyDevice myDevice,
            SensorType sensorType,
            Boolean respectPause,
            N zeroValue,
            BinaryOperator<N> addOp,
            BinaryOperator<N> subOp) {
        super(myDevice, sensorType);
        mAddOp = Objects.requireNonNull(addOp, "addOp must not be null");
        mSubOp = Objects.requireNonNull(subOp, "subOp must not be null");
        mRespectPause = respectPause;
        mZeroValue = zeroValue;
        N initialVal = zeroValue;
        if (myDevice != null && myDevice.getMySensorManager() != null) {
            Object registeredInitial = myDevice.getMySensorManager().getInitialValue(sensorType);
            if (registeredInitial instanceof Number && isFiniteNumber((Number) registeredInitial)) {
                N candidate = null;
                if (zeroValue instanceof Double) {
                    candidate = (N) Double.valueOf(((Number) registeredInitial).doubleValue());
                } else if (zeroValue instanceof Integer) {
                    candidate = (N) Integer.valueOf(((Number) registeredInitial).intValue());
                } else if (zeroValue instanceof Long) {
                    candidate = (N) Long.valueOf(((Number) registeredInitial).longValue());
                } else if (zeroValue instanceof Float) {
                    candidate = (N) Float.valueOf(((Number) registeredInitial).floatValue());
                }
                if (isFiniteNumber(candidate)) {
                    initialVal = candidate;
                }
            }
        }
        // Normalize against zeroValue so getValue() = mInitialValue + mValue equals initialVal
        // even for 1-based accumulators like SensorType.LAP_NR (mZeroValue = 1, REQ-STB-025.1).
        mInitialValue = sub(initialVal, zeroValue);
        newValue(zeroValue);
    }

    public final void setInitialValue(N value) {
        if (!isFiniteNumber(value)) {
            logNonFiniteDrop("setInitialValue", value);
            return;
        }
        synchronized (mNotificationLock) {
            N currentTotal;
            boolean active;
            synchronized (this) {
                N nextInitial = sub(value, mZeroValue);
                N nextTotal = add(nextInitial, mValue);
                if (!isFiniteNumber(nextInitial) || !isFiniteNumber(nextTotal)) {
                    logNonFiniteDrop("setInitialValue.overflow", nextTotal);
                    return;
                }
                mInitialValue = nextInitial;
                currentTotal = nextTotal;
                active = mActivated;
            }
            if (active) {
                notifyListeners(currentTotal);
            }
        }
    }

    /**
     * Returns the baseline zero value defined for this accumulator sensor (e.g. 0 for time/distance/elevation, 1 for LAP_NR).
     *
     * @return the baseline zero value.
     */
    public N getZeroValue() {
        return mZeroValue;
    }

    public final void reset() {
        synchronized (mNotificationLock) {
            boolean active;
            synchronized (this) {
                mInitialValue = sub(mZeroValue, mValue);
                mLastAbsoluteValue = null;
                active = mActivated;
            }
            if (active) {
                notifyListeners(mZeroValue);
            }
        }
    }

    /**
     * Retroactively re-anchors this accumulator's composite total ({@code mInitialValue + mValue})
     * to {@code targetValue} without altering {@code mValue}, {@code mLastAbsoluteValue}, or
     * {@code MySensorManager}'s global initial-value map ({@code REQ-FIL-031.2}, {@code ATT-8917}).
     *
     * <p>Listeners are notified outside {@code synchronized (this)} when activated and serialized
     * per sensor via {@link #mNotificationLock} ({@code REQ-TRK-102.4}).
     *
     * @param targetValue The exact composite value this accumulator shall immediately report.
     */
    public final void resetTo(N targetValue) {
        if (!isFiniteNumber(targetValue)) {
            if (targetValue != null) {
                logNonFiniteDrop("resetTo", targetValue);
            }
            return;
        }
        synchronized (mNotificationLock) {
            boolean active;
            synchronized (this) {
                N nextInitial = sub(targetValue, mValue);
                if (!isFiniteNumber(nextInitial)) {
                    logNonFiniteDrop("resetTo.overflow", nextInitial);
                    return;
                }
                mInitialValue = nextInitial;
                active = mActivated;
            }
            if (active) {
                notifyListeners(targetValue);
            }
        }
    }

    /**
     * Raises composite total to at least {@code minValue} without altering {@code mValue} or
     * {@code mLastAbsoluteValue}, notifying listeners outside {@code synchronized (this)} under
     * {@link #mNotificationLock} strictly when raised and active ({@code REQ-FIL-100.2}, {@code REQ-TRK-102.4}).
     */
    public final boolean ensureAtLeast(N minValue) {
        if (!isFiniteNumber(minValue)) {
            if (minValue != null) logNonFiniteDrop("ensureAtLeast", minValue);
            return false;
        }
        synchronized (mNotificationLock) {
            boolean raised = false, active = false;
            synchronized (this) {
                N currentTotal = add(mInitialValue, mValue);
                if (isFiniteNumber(currentTotal) && minValue.doubleValue() > currentTotal.doubleValue()) {
                    N nextInitial = sub(minValue, mValue);
                    if (!isFiniteNumber(nextInitial)) { logNonFiniteDrop("ensureAtLeast.overflow", nextInitial); return false; }
                    mInitialValue = nextInitial;
                    raised = true;
                    active = mActivated;
                }
            }
            if (raised && active) notifyListeners(minValue);
            return raised;
        }
    }

    /**
     * Atomically adjusts this accumulator's composite total ({@code mInitialValue + mValue}) by
     * {@code delta}, clamped to {@code >= minValue} (and {@code <= Integer.MAX_VALUE} for integer
     * accumulators), without altering {@code mValue}, {@code mLastAbsoluteValue}, or
     * {@code MySensorManager}'s initial-value map ({@code REQ-TRK-111.3}, {@code REQ-TRK-102.4}).
     *
     * @param delta Signed adjustment to apply to the composite total.
     * @param minValue Inclusive lower clamp bound (e.g. {@code 0}).
     * @return Resulting composite total after clamping.
     */
    public final N adjustByClamped(N delta, N minValue) {
        if (!isFiniteNumber(delta) || !isFiniteNumber(minValue)) {
            if (delta != null && !isFiniteNumber(delta)) logNonFiniteDrop("adjustByClamped.delta", delta);
            if (minValue != null && !isFiniteNumber(minValue)) logNonFiniteDrop("adjustByClamped.min", minValue);
            return getCompositeValue();
        }
        synchronized (mNotificationLock) {
            N targetTotal;
            boolean active;
            boolean changed;
            synchronized (this) {
                N currentTotal = add(mInitialValue, mValue);
                if (!isFiniteNumber(currentTotal)) {
                    logNonFiniteDrop("adjustByClamped.current", currentTotal);
                    return currentTotal;
                }
                targetTotal = clampAdjustedTotal(currentTotal, delta, minValue);
                if (!isFiniteNumber(targetTotal)) {
                    logNonFiniteDrop("adjustByClamped.target", targetTotal);
                    return currentTotal;
                }
                if (mZeroValue instanceof Integer) {
                    long nextInitLong = (long) targetTotal.intValue() - (long) mValue.intValue();
                    if (nextInitLong < Integer.MIN_VALUE || nextInitLong > Integer.MAX_VALUE) {
                        logNonFiniteDrop("adjustByClamped.intOverflow", targetTotal);
                        return currentTotal;
                    }
                }
                N nextInitial = sub(targetTotal, mValue);
                if (!isFiniteNumber(nextInitial)) {
                    logNonFiniteDrop("adjustByClamped.overflow", nextInitial);
                    return currentTotal;
                }
                changed = !Objects.equals(mInitialValue, nextInitial);
                mInitialValue = nextInitial;
                active = mActivated;
            }
            if (changed && active) {
                notifyListeners(targetTotal);
            }
            return targetTotal;
        }
    }

    @SuppressWarnings("unchecked")
    private N clampAdjustedTotal(N currentTotal, N delta, N minValue) {
        if (mZeroValue instanceof Integer) {
            long sum = (long) currentTotal.intValue() + (long) delta.intValue();
            long clamped = Math.max((long) minValue.intValue(), Math.min((long) Integer.MAX_VALUE, sum));
            return (N) Integer.valueOf((int) clamped);
        } else if (mZeroValue instanceof Long) {
            long a = currentTotal.longValue();
            long b = delta.longValue();
            long sum;
            if (b > 0L && a > Long.MAX_VALUE - b) {
                sum = Long.MAX_VALUE;
            } else if (b < 0L && a < Long.MIN_VALUE - b) {
                sum = Long.MIN_VALUE;
            } else {
                sum = a + b;
            }
            return (N) Long.valueOf(Math.max(minValue.longValue(), sum));
        } else if (mZeroValue instanceof Double) {
            double sum = currentTotal.doubleValue() + delta.doubleValue();
            return (N) Double.valueOf(Math.max(minValue.doubleValue(), sum));
        } else if (mZeroValue instanceof Float) {
            float sum = (float) Math.max(minValue.doubleValue(), currentTotal.doubleValue() + delta.doubleValue());
            return (N) Float.valueOf(sum);
        }
        return add(currentTotal, delta);
    }
}
