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

package com.atrainingtracker.banalservice.devices.bluetooth_le;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

public class BTLEBikePowerDevice extends MyBTLEDevice {
    private static final int CPS_WHEEL_TIME_RESOLUTION_HZ = 2048;
    private static final boolean DEBUG = BANALService.getDebug(false);

    private static final int PEDAL_POWER_BALANCE_SUPPORTED_MASK = 1;
    private static final int ACCUMULATED_TORQUE_SUPPORTED_MASK = 1 << 1;
    private static final int WHEEL_REVOLUTION_DATA_SUPPORTED_MASK = 1 << 2;
    private static final int CRANK_REVOLUTION_DATA_SUPPORTED_MASK = 1 << 3;
    private static final int EXTREME_MAGNITUDES_SUPPORTED_MASK = 1 << 4;
    private static final int EXTREME_ANGLES_SUPPORTED_MASK = 1 << 5;
    private static final int TOP_AND_BOTTOM_DEAD_SPOT_ANGLES_SUPPORTED_MASK = 1 << 6;
    private static final int ACCUMULATED_ENERGY_SUPPORTED_MASK = 1 << 7;

    private static final int PEDAL_POWER_BALANCE_PRESENT_MASK = 1;
    private static final int PEDAL_POWER_BALANCE_REFERENCE_MASK = 1 << 1;
    private static final int ACCUMULATED_TORQUE_PRESENT_MASK = 1 << 2;
    private static final int ACCUMULATED_TORQUE_SOURCE_MASK = 1 << 3;
    private static final int WHEEL_REVOLUTION_DATA_PRESENT_MASK = 1 << 4;
    private static final int CRANK_REVOLUTION_DATA_PRESENT_MASK = 1 << 5;
    private static final int EXTREME_FORCE_MAGNITUDE_PRESENT_MASK = 1 << 6;
    private static final int EXTREME_TORQUE_MAGNITUDE_PRESENT_MASK = 1 << 7;
    private static final int EXTREME_ANGLES_PRESENT_MASK = 1 << 8;
    private static final int TOP_DEAD_SPOT_ANGLE_PRESENT_MASK = 1 << 9;
    private static final int BOTTOM_DEAD_SPOT_ANGLE_PRESENT_MASK = 1 << 10;
    private static final int ACCUMULATED_ENERGY_PRESENT_MASK = 1 << 11;

    private static final int FLAGS_WIDTH = 2;
    private static final int INSTANTANEOUS_POWER_WIDTH = 2;
    private static final int PEDAL_POWER_BALANCE_WIDTH = 1;
    private static final int ACCUMULATED_TORQUE_WIDTH = 2;
    private static final int WHEEL_REVOLUTION_DATA__CUMULATIVE_WHEEL_REVOLUTIONS_WIDTH = 4;
    private static final int WHEEL_REVOLUTION_DATA__LAST_WHEEL_EVENT_TIME_WIDTH = 2;
    private static final int CRANK_REVOLUTION_DATA__CUMULATIVE_CRANK_REVOLUTIONS_WIDTH = 2;
    private static final int CRANK_REVOLUTION_DATA__LAST_CRANK_EVENT_TIME_WIDTH = 2;
    private static final int EXTREME_FORCE_MAGNITUDES__MAXIMUM_FORCE_MAGNITUDE_WIDTH = 2;
    private static final int EXTREME_FORCE_MAGNITUDES__MINIMUM_FORCE_MAGNITUDE_WIDTH = 2;
    private static final int EXTREME_TORQUE_MAGNITUDES__MAXIMUM_TORQUE_MAGNITUDE_WIDTH = 2;
    private static final int EXTREME_TORQUE_MAGNITUDES__MINIMUM_TORQUE_MAGNITUDE_WIDTH = 2;
    private static final int EXTREME_ANGELS_WIDTH = 3;  // really sucks?
    private static final int TOP_DEAD_SPOT_ANGLE_WIDTH = 2;
    private static final int BOTTOM_DEAD_SPOT_ANGLE_WIDTH = 2;
    private static final int ACCUMULATED_ENERGY_WIDTH = 2;


    protected final CscRevolutionTracker mCscRevolutionTracker = new CscRevolutionTracker(CPS_WHEEL_TIME_RESOLUTION_HZ);
    protected MySensor<Double> mCadenceSensor;
    protected MySensor<Double> mSpeedSensor;
    protected MySensor<Double> mPaceSensor;
    protected MyDoubleAccumulatorSensor mDistanceSensor;
    protected MyDoubleAccumulatorSensor mLapDistanceSensor;
    protected MySensor<Integer> mPowerSensor;
    protected MySensor<Double> mPowerBalanceSensor;
    protected boolean mIsPowerBalanceSupported = false;
    protected boolean mIsWheelRevolutionDataSupported = false;
    protected boolean mIsCrankRevolutionDataSupported = false;
    private final String TAG = BTLEBikePowerDevice.class.getName();
    private final BlePowerStreamWatchdog mPowerStreamWatchdog = new BlePowerStreamWatchdog();
    private final AtomicReference<Runnable> mStalenessRunnable = new AtomicReference<>(null);
    private final AtomicReference<Runnable> mSilentWatchdogRunnable = new AtomicReference<>(null);
    private volatile LongSupplier mClockMs = BlePowerStreamWatchdog::defaultMonotonicClockMs;


    /**
     * constructor
     **/
    public BTLEBikePowerDevice(Context context, MySensorManager mySensorManager, long deviceID, String address) {
        super(context, mySensorManager, DeviceType.BIKE_POWER, deviceID, address);

        if (DEBUG) Log.i(TAG, "BTLEBikePowerDevice, deviceId=" + deviceID + ", address=" + address);
        addSensors();
    }

    private static boolean isFeatureSupported(int feature, int mask) {
        return (feature & mask) != 0;
    }

    public static boolean isPowerBalanceSupported(int feature) { return isFeatureSupported(feature, PEDAL_POWER_BALANCE_SUPPORTED_MASK); }
    public static boolean isAccumulatedTorqueSupported(int feature) { return isFeatureSupported(feature, ACCUMULATED_TORQUE_SUPPORTED_MASK); }
    public static boolean isWheelRevolutionDataSupported(int feature) { return isFeatureSupported(feature, WHEEL_REVOLUTION_DATA_SUPPORTED_MASK); }
    public static boolean isCrankRevolutionDataSupported(int feature) { return isFeatureSupported(feature, CRANK_REVOLUTION_DATA_SUPPORTED_MASK); }
    public static boolean isExtremeMagnitudesSupported(int feature) { return isFeatureSupported(feature, EXTREME_MAGNITUDES_SUPPORTED_MASK); }
    public static boolean isExtremeAnglesSupported(int feature) { return isFeatureSupported(feature, EXTREME_ANGLES_SUPPORTED_MASK); }
    public static boolean isTopAndBottomDeadSpotAnglesSupported(int feature) { return isFeatureSupported(feature, TOP_AND_BOTTOM_DEAD_SPOT_ANGLES_SUPPORTED_MASK); }
    public static boolean isAccumulatedEnergySupported(int feature) { return isFeatureSupported(feature, ACCUMULATED_ENERGY_SUPPORTED_MASK); }

    private static boolean isFeaturePresent(int feature, int mask) {
        return (feature & mask) != 0;
    }

    private static boolean isPowerBalancePresent(int feature) {
        return isFeaturePresent(feature, PEDAL_POWER_BALANCE_PRESENT_MASK);
    }

    private static boolean isAccumulatedTorquePresent(int feature) {
        return isFeaturePresent(feature, ACCUMULATED_TORQUE_PRESENT_MASK);
    }

    private static boolean isWheelRevolutionDataPresent(int feature) {
        return isFeaturePresent(feature, WHEEL_REVOLUTION_DATA_PRESENT_MASK);
    }

    private static boolean isCrankRevolutionDataPresent(int feature) {
        return isFeaturePresent(feature, CRANK_REVOLUTION_DATA_PRESENT_MASK);
    }

    private static boolean isExtremeForceMagnitudesPresent(int feature) {
        return isFeaturePresent(feature, EXTREME_FORCE_MAGNITUDE_PRESENT_MASK);
    }

    private static boolean isExtremeTorqueMagnitudesPresent(int feature) {
        return isFeaturePresent(feature, EXTREME_TORQUE_MAGNITUDE_PRESENT_MASK);
    }

    private static boolean isExtremeAnglesPresent(int feature) {
        return isFeaturePresent(feature, EXTREME_ANGLES_PRESENT_MASK);
    }

    private static boolean isTopDeadSpotAnglePresent(int feature) {
        return isFeaturePresent(feature, TOP_DEAD_SPOT_ANGLE_PRESENT_MASK);
    }

    private static boolean isBottomDeadSpotAnglePresent(int feature) {
        return isFeaturePresent(feature, BOTTOM_DEAD_SPOT_ANGLE_PRESENT_MASK);
    }

    private static boolean isAccumulatedEnergyPresent(int feature) {
        return isFeaturePresent(feature, ACCUMULATED_ENERGY_PRESENT_MASK);
    }

    public static int btFeature2BikePowerSensorFlags(int feature) {
        int sensorFlags = 0;
        if (isPowerBalanceSupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addPowerBalanceFlag(sensorFlags);
        }
        if (isAccumulatedTorqueSupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addAccumulatedTorqueFlag(sensorFlags);
        }
        if (isWheelRevolutionDataSupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addWheelRevolutionDataFlag(sensorFlags);
        }
        if (isCrankRevolutionDataSupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addCrankRevolutionDataFlag(sensorFlags);
        }
        if (isExtremeForceMagnitudesPresent(feature)) {
            sensorFlags = BikePowerSensorsHelper.addExtremeMagnitudesFlag(sensorFlags);
        }
        if (isExtremeAnglesSupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addExtremeAnglesFlag(sensorFlags);
        }
        if (isTopAndBottomDeadSpotAnglesSupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addDeadSpotAnglesFlag(sensorFlags);
        }
        if (isAccumulatedEnergySupported(feature)) {
            sensorFlags = BikePowerSensorsHelper.addAccumulatedEnergyFlag(sensorFlags);
        }

        return sensorFlags;
    }

    @Override
    protected void addSensors() {
        if (DEBUG) Log.i(TAG, "addSensors()");

        if (getDeviceId() <= 0) {
            if (DEBUG) Log.i(TAG, "addSensors: aborting because mDeviceId not yet initialized.");
            return;
        }

        addPowerSensor();

        int sensorFlags = DevicesDatabaseManager.getInstance(mContext).getBikePowerSensorFlags(getDeviceId());
        if (BikePowerSensorsHelper.isPowerBalanceSupported(sensorFlags)) {
            mIsPowerBalanceSupported = true;
            addPowerBalanceSensor();
        }
        if (BikePowerSensorsHelper.isWheelRevolutionDataSupported(sensorFlags)) {
            mIsWheelRevolutionDataSupported = true;
            addSpeedAndDistanceSensors();
        }
        if (BikePowerSensorsHelper.isCrankRevolutionDataSupported(sensorFlags)) {
            mIsCrankRevolutionDataSupported = true;
            addCadenceSensor();
        }
    }


    protected void addPowerSensor() {
        if (DEBUG) Log.i(TAG, "addPowerSensor()");

        mPowerSensor = new MySensor<>(this, SensorType.POWER);
        addSensor(mPowerSensor);
    }

    protected void addPowerBalanceSensor() {
        mPowerBalanceSensor = new MySensor<>(this, SensorType.PEDAL_POWER_BALANCE);
        addSensor(mPowerBalanceSensor);
    }

    protected void addCadenceSensor() {
        if (DEBUG) Log.i(TAG, "addCadenceSensor()");

        mCadenceSensor = new MySensor<>(this, SensorType.CADENCE);
        addSensor(mCadenceSensor);
    }

    protected void addSpeedAndDistanceSensors() {
        if (DEBUG) Log.i(TAG, "addSpeedAndDistanceSensors()");

        mSpeedSensor = new MySensor<>(this, SensorType.SPEED_mps);
        mPaceSensor = new MySensor<>(this, SensorType.PACE_spm);
        mDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m, true);
        mLapDistanceSensor = new MyDoubleAccumulatorSensor(this, SensorType.DISTANCE_m_LAP, true);

        addSensor(mSpeedSensor);
        addSensor(mPaceSensor);
        addSensor(mDistanceSensor);
        addSensor(mLapDistanceSensor);
    }

    @Override
    protected void newLap() {
        if (mLapDistanceSensor != null) {
            mLapDistanceSensor.reset();
        }
    }

    @Override
    protected void configureServices(BluetoothGatt gatt) {
        super.configureServices(gatt);
        cancelPendingRunnable(mStalenessRunnable);
        long watchdogGen = mPowerStreamWatchdog.onConnected();
        if (!mIsShutDown && !isGattPaused()) {
            scheduleSilentWatchdogTimer(watchdogGen, mPowerStreamWatchdog.getSilentWatchdogTimeoutMs());
        }
    }

    @Override
    protected void onDescriptorWriteCompleted(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        if (mIsShutDown || isGattPaused() || gatt == null || gatt != mBluetoothGatt
                || descriptor == null || status == BluetoothGatt.GATT_SUCCESS) {
            return;
        }
        BluetoothGattCharacteristic parentChar = descriptor.getCharacteristic();
        if (parentChar != null
                && BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG.equals(descriptor.getUuid())
                && BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER).equals(parentChar.getUuid())
                && mPowerStreamWatchdog.consumeCccdFailureRetry()) {
            Log.w(TAG, "Bike Power 0x2A63 CCCD write failed (status=" + status + ") for " + getAddress() + "; retrying once");
            reenablePowerCccdNotifications(gatt);
        }
    }

    @SuppressLint("MissingPermission")
    private void reenablePowerCccdNotifications(@Nullable BluetoothGatt gatt) {
        if (gatt == null || mIsShutDown) return;
        BluetoothGattService powerService = gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER));
        if (powerService == null) return;
        BluetoothGattCharacteristic powerChar = powerService.getCharacteristic(BluetoothConstants.getCharacteristicUUID(DeviceType.BIKE_POWER));
        if (powerChar == null) return;
        try {
            gatt.setCharacteristicNotification(powerChar, true);
        } catch (SecurityException e) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission re-enabling Bike Power notifications", e);
            return;
        }
        BluetoothGattDescriptor descriptor = powerChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
        if (descriptor != null) {
            enqueueWriteDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        }
    }

    private void handleValidPowerMeasurement(long nowMs) {
        BlePowerStreamWatchdog.PacketDecision decision = mPowerStreamWatchdog.onValidPacketReceived(nowMs);
        if (decision.getCancelSilentWatchdog()) cancelPendingRunnable(mSilentWatchdogRunnable);
        if (!mIsShutDown && mState == State.CONNECTED_WITH_SERVICE && !isGattPaused()) {
            scheduleStalenessTimer(decision.getStalenessGeneration(), decision.getStalenessDelayMs());
        }
    }

    private void postGuardedTimer(AtomicReference<Runnable> slot, Runnable next, long delayMs, BooleanSupplier stillValid) {
        Runnable previous = slot.getAndSet(next);
        if (previous != null) mHandler.removeCallbacks(previous);
        mHandler.postDelayed(next, delayMs);
        if (mIsShutDown || !stillValid.getAsBoolean()) {
            slot.compareAndSet(next, null);
            mHandler.removeCallbacks(next);
        }
    }

    private void scheduleStalenessTimer(final long expectedGeneration, long delayMs) {
        if (mHandler == null || mIsShutDown) return;
        Runnable next = new Runnable() { @Override public void run() { onStalenessTimerFired(expectedGeneration, this); } };
        postGuardedTimer(mStalenessRunnable, next, delayMs, () -> mPowerStreamWatchdog.getStalenessGeneration() == expectedGeneration);
    }

    private void onStalenessTimerFired(long expectedGeneration, Runnable self) {
        if (mIsShutDown || mState != State.CONNECTED_WITH_SERVICE || isGattPaused()) return;
        BlePowerStreamWatchdog.StalenessDecision decision =
                mPowerStreamWatchdog.evaluateStaleness(expectedGeneration, mClockMs.getAsLong());
        if (decision.getRescheduleDelayMs() >= 0L) {
            scheduleStalenessTimer(expectedGeneration, decision.getRescheduleDelayMs());
            return;
        }
        if (!decision.getShouldClearSensors()) return;
        mStalenessRunnable.compareAndSet(self, null);
        clearStaleInstantaneousSensors();
        if (decision.getArmSilentWatchdogGeneration() != BlePowerStreamWatchdog.NO_GENERATION
                && !mIsShutDown && mState == State.CONNECTED_WITH_SERVICE && !isGattPaused()) {
            scheduleSilentWatchdogTimer(decision.getArmSilentWatchdogGeneration(), decision.getSilentWatchdogDelayMs());
        }
    }

    private void clearStaleInstantaneousSensors() {
        if (mPowerSensor != null) mPowerSensor.newValue(null);
        if (mPowerBalanceSensor != null) mPowerBalanceSensor.newValue(null);
        if (mCadenceSensor != null) mCadenceSensor.newValue(null);
        if (mSpeedSensor != null) mSpeedSensor.newValue(null);
        if (mPaceSensor != null) mPaceSensor.newValue(null);
    }

    private void scheduleSilentWatchdogTimer(final long expectedGeneration, long delayMs) {
        if (mHandler == null || mIsShutDown) return;
        Runnable next = new Runnable() { @Override public void run() { onSilentWatchdogTimeout(expectedGeneration, this); } };
        postGuardedTimer(mSilentWatchdogRunnable, next, delayMs, () -> mPowerStreamWatchdog.getSilentWatchdogGeneration() == expectedGeneration);
    }

    private void onSilentWatchdogTimeout(long expectedGeneration, Runnable self) {
        if (mIsShutDown || mState != State.CONNECTED_WITH_SERVICE
                || mPowerStreamWatchdog.getSilentWatchdogGeneration() != expectedGeneration) return;
        if (isGattPaused()) {
            scheduleSilentWatchdogTimer(expectedGeneration, mPowerStreamWatchdog.getSilentWatchdogTimeoutMs());
            return;
        }
        BleHrmSilentConnectionWatchdog.Action action = mPowerStreamWatchdog.onSilentWatchdogElapsed(expectedGeneration);
        if (action == BleHrmSilentConnectionWatchdog.Action.REENABLE_CCCD) {
            if (mIsShutDown || mState != State.CONNECTED_WITH_SERVICE
                    || mPowerStreamWatchdog.getSilentWatchdogGeneration() != expectedGeneration) return;
            Log.w(TAG, "Silent BLE Bike Power connection on " + getAddress()
                    + " (" + mPowerStreamWatchdog.getSilentWatchdogTimeoutMs() + "ms without 0x2A63); re-enabling 0x2A63 CCCD");
            reenablePowerCccdNotifications(mBluetoothGatt);
            scheduleSilentWatchdogTimer(expectedGeneration, mPowerStreamWatchdog.getSilentWatchdogTimeoutMs());
        } else if (action == BleHrmSilentConnectionWatchdog.Action.DISCONNECT_AND_RECONNECT) {
            Log.w(TAG, "Persistent silent BLE Bike Power connection on " + getAddress()
                    + " after 0x2A63 CCCD re-enable; disconnecting and reconnecting");
            mSilentWatchdogRunnable.compareAndSet(self, null);
            cancelStreamWatchdogs();
            triggerSilentConnectionReconnect();
        }
    }

    private void cancelPendingRunnable(AtomicReference<Runnable> slot) {
        Runnable previous = slot.getAndSet(null);
        if (previous != null && mHandler != null) mHandler.removeCallbacks(previous);
    }

    private void cancelStreamWatchdogs() {
        mPowerStreamWatchdog.reset();
        cancelPendingRunnable(mStalenessRunnable);
        cancelPendingRunnable(mSilentWatchdogRunnable);
    }

    @VisibleForTesting public void setClockMsForTesting(@NonNull LongSupplier clockMs) { mClockMs = clockMs; }
    @VisibleForTesting public void setStalenessTimeoutMsForTesting(long timeoutMs) { mPowerStreamWatchdog.setStalenessTimeoutMs(timeoutMs); }
    @VisibleForTesting public void setSilentWatchdogTimeoutMsForTesting(long timeoutMs) { mPowerStreamWatchdog.setSilentWatchdogTimeoutMs(timeoutMs); }
    @VisibleForTesting @Nullable public Runnable getStalenessRunnableForTesting() { return mStalenessRunnable.get(); }
    @VisibleForTesting @Nullable public Runnable getSilentWatchdogRunnableForTesting() { return mSilentWatchdogRunnable.get(); }
    @VisibleForTesting public BleHrmSilentConnectionWatchdog.State getSilentWatchdogStateForTesting() { return mPowerStreamWatchdog.getSilentWatchdogState(); }

    @Override protected void unregisterSensors() { cancelStreamWatchdogs(); super.unregisterSensors(); mCscRevolutionTracker.reset(); }
    @Override protected void onGattTeardownCleanup() { cancelStreamWatchdogs(); super.onGattTeardownCleanup(); }
    @Override public void pauseGattOperations() { super.pauseGattOperations(); cancelStreamWatchdogs(); }
    @Override public void shutDown() { super.shutDown(); cancelStreamWatchdogs(); }

    // TODO: also check whether the corresponding features are supported
    @Override
    protected void measurementCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        if (characteristic == null) {
            return;
        }
        byte[] value = characteristic.getValue();
        if (value == null || value.length < FLAGS_WIDTH + INSTANTANEOUS_POWER_WIDTH) {
            if (DEBUG) Log.w(TAG, "measurementCharacteristicUpdate: packet too short or null");
            return;
        }

        try {
            Integer flags = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, 0);
            if (flags == null) {
                return;
            }
            int offset = FLAGS_WIDTH;

            Integer power = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_SINT16, offset);
            if (power == null) {
                return;
            }
            if (DEBUG) Log.i(TAG, "got new power value: " + power);
            if (mPowerSensor != null) {
                mPowerSensor.newValue(power);
            }
            handleValidPowerMeasurement(mClockMs.getAsLong());
            offset += INSTANTANEOUS_POWER_WIDTH;

            if (isPowerBalancePresent(flags)) {
                if (DEBUG) Log.i(TAG, "Power Balance present");

                if (value.length >= offset + PEDAL_POWER_BALANCE_WIDTH) {
                    if (mIsPowerBalanceSupported) {
                        Integer rawBalance = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, offset);
                        if (rawBalance != null) {
                            double balanceValue = rawBalance / 2.0; // according to the BLE CPS specification, resolution is 0.5%
                            if ((flags & PEDAL_POWER_BALANCE_REFERENCE_MASK) != 0) {
                                // Bit 1 == 1 denotes Left pedal reference per Bluetooth SIG CPS; invert to Right pedal percentage (REQ-CON-022.1, REQ-UI-377.1)
                                balanceValue = 100.0 - balanceValue;
                            }
                            mPowerBalanceSensor.newValue(balanceValue);
                        }
                    } else {
                        Log.d(TAG, "WTF: BTLE Power Profile not properly implemented: Power Balance present but was not supported");
                    }
                    offset += PEDAL_POWER_BALANCE_WIDTH;
                } else {
                    Log.w(TAG, "Power Balance present in flags but packet truncated: length=" + value.length + ", offset=" + offset);
                    return;
                }
            }

            if (isAccumulatedTorquePresent(flags)) {
                if (DEBUG) Log.i(TAG, "Accumulated Torque present (but currently not used)");

                if (value.length >= offset + ACCUMULATED_TORQUE_WIDTH) {
                    // TODO: do something with this???
                    offset += ACCUMULATED_TORQUE_WIDTH;
                } else {
                    Log.w(TAG, "Accumulated Torque present in flags but packet truncated: length=" + value.length + ", offset=" + offset);
                    return;
                }
            }

            if (isWheelRevolutionDataPresent(flags)) {
                if (DEBUG) Log.i(TAG, "wheelRevolutionDataPresent");

                int wheelDataWidth = WHEEL_REVOLUTION_DATA__CUMULATIVE_WHEEL_REVOLUTIONS_WIDTH + WHEEL_REVOLUTION_DATA__LAST_WHEEL_EVENT_TIME_WIDTH;
                if (value.length >= offset + wheelDataWidth) {
                    if (mIsWheelRevolutionDataSupported) {
                        Integer cumulativeWheelRevolutionsInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT32, offset);
                        Integer wheelEventTimeInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, offset + WHEEL_REVOLUTION_DATA__CUMULATIVE_WHEEL_REVOLUTIONS_WIDTH);

                        if (cumulativeWheelRevolutionsInt != null && wheelEventTimeInt != null) {
                            long cumulativeWheelRevolutions = cumulativeWheelRevolutionsInt.longValue() & 0xFFFFFFFFL;
                            long wheelEventTime = wheelEventTimeInt.longValue() & 0xFFFFL;

                            if (DEBUG)
                                Log.i(TAG, "revolutions: " + cumulativeWheelRevolutions + ", time: " + wheelEventTime);

                            BTLEBikeDevice.applyWheelSample(
                                    mCscRevolutionTracker,
                                    cumulativeWheelRevolutions,
                                    wheelEventTime,
                                    mCalibrationFactor,
                                    mClockMs.getAsLong(),
                                    mSpeedSensor,
                                    mPaceSensor,
                                    mDistanceSensor,
                                    mLapDistanceSensor,
                                    null,
                                    mMySensorManager,
                                    TAG,
                                    DEBUG);
                        }
                    } else {
                        Log.d(TAG, "WTF: BTLE Power Profile not properly implemented: Wheel Revolution Data present but was not supported");
                    }
                    offset += wheelDataWidth;
                } else {
                    Log.w(TAG, "Wheel Revolution Data present in flags but packet truncated: length=" + value.length + ", offset=" + offset);
                    return;
                }
            }

            if (isCrankRevolutionDataPresent(flags)) {
                if (DEBUG) Log.i(TAG, "crankRevolutionDataPresent");

                int crankDataWidth = CRANK_REVOLUTION_DATA__CUMULATIVE_CRANK_REVOLUTIONS_WIDTH + CRANK_REVOLUTION_DATA__LAST_CRANK_EVENT_TIME_WIDTH;
                if (value.length >= offset + crankDataWidth) {
                    if (mIsCrankRevolutionDataSupported) {
                        Integer cumulativeCrankRevolutionsInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, offset);
                        Integer crankEventTimeInt = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT16, offset + CRANK_REVOLUTION_DATA__CUMULATIVE_CRANK_REVOLUTIONS_WIDTH);

                        if (cumulativeCrankRevolutionsInt != null && crankEventTimeInt != null) {
                            long cumulativeCrankRevolutions = cumulativeCrankRevolutionsInt.longValue() & 0xFFFFL;
                            long crankEventTime = crankEventTimeInt.longValue() & 0xFFFFL;

                            if (DEBUG)
                                Log.i(TAG, "revolutions: " + cumulativeCrankRevolutions + ", time: " + crankEventTime);

                            BTLEBikeDevice.applyCrankSample(
                                    mCscRevolutionTracker,
                                    cumulativeCrankRevolutions,
                                    crankEventTime,
                                    mCadenceSensor,
                                    TAG,
                                    DEBUG);
                        }
                    } else {
                        Log.d(TAG, "WTF: BTLE Power Profile not properly implemented: Crank Revolution Data present but was not supported");
                    }
                    offset += crankDataWidth;
                } else {
                    Log.w(TAG, "Crank Revolution Data present in flags but packet truncated: length=" + value.length + ", offset=" + offset);
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Error parsing Cycling Power characteristic notification", e);
        }
    }
}
