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
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.util.LifecycleUtils;
import com.atrainingtracker.banalservice.devices.BikePowerSensorsHelper;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.power.DefaultPowerMeterTimeoutScheduler;
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationCallback;
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationClient;
import com.atrainingtracker.banalservice.devices.power.PowerMeterCalibrationError;
import com.atrainingtracker.banalservice.devices.power.PowerMeterControlSnapshot;
import com.atrainingtracker.banalservice.devices.power.PowerMeterCrankLengthCallback;
import com.atrainingtracker.banalservice.devices.power.PowerMeterSnapshotListener;
import com.atrainingtracker.banalservice.sensor.MyDoubleAccumulatorSensor;
import com.atrainingtracker.banalservice.sensor.MySensor;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;

import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

public class BTLEBikePowerDevice extends MyBTLEDevice implements PowerMeterCalibrationClient {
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
    private static final int OFFSET_COMPENSATION_SUPPORTED_MASK = 1 << 9;
    private static final int CRANK_LENGTH_ADJUSTMENT_SUPPORTED_MASK = 1 << 12;
    private static final int ENHANCED_OFFSET_COMPENSATION_SUPPORTED_MASK = 1 << 19;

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
    private volatile BluetoothGattCharacteristic mControlPointCharacteristic;
    private final BleCyclingPowerControlPointController mControlPointController;
    private final BlePowerBalanceDecoder mBalanceDecoder = new BlePowerBalanceDecoder();
    private volatile BlePowerBalanceScaleMode mBalanceScaleMode = BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT;
    private final AtomicLong mBalanceScalePersistenceGen = new AtomicLong(0L);
    private final Object mBalanceDbExecutorLock = new Object();
    private volatile ExecutorService mOwnedBalanceDbExecutor = null;
    private volatile Executor mBalanceDbExecutorOverride = null;
    private final BroadcastReceiver mBalanceScaleChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            long targetDeviceId = intent.getLongExtra(BANALService.DEVICE_ID, -1L);
            if (targetDeviceId != getDeviceId()) return;
            int rawCode = intent.getIntExtra(
                    BikePowerSensorsHelper.EXTRA_POWER_BALANCE_SCALE_MODE,
                    BlePowerBalanceScaleMode.STANDARD_HALF_PERCENT.getStorageCode()
            );
            BlePowerBalanceScaleMode nextMode = BlePowerBalanceScaleMode.fromStorageCode(rawCode);
            mBalanceScalePersistenceGen.incrementAndGet();
            mBalanceScaleMode = nextMode;
            mBalanceDecoder.resetSession();
            Log.i(TAG, "Updated BLE pedal power balance scale mode live for deviceId="
                    + getDeviceId() + " to " + nextMode);
        }
    };


    /**
     * constructor
     **/
    public BTLEBikePowerDevice(Context context, MySensorManager mySensorManager, long deviceID, String address) {
        super(context, mySensorManager, DeviceType.BIKE_POWER, deviceID, address);
        mControlPointController = new BleCyclingPowerControlPointController(
                deviceID,
                (requestId, payload) -> {
                    enqueueControlPointWrite(requestId, payload);
                    return kotlin.Unit.INSTANCE;
                },
                DefaultPowerMeterTimeoutScheduler.INSTANCE,
                System::currentTimeMillis
        );
        ContextCompat.registerReceiver(
                context,
                mBalanceScaleChangedReceiver,
                new IntentFilter(BikePowerSensorsHelper.ACTION_POWER_BALANCE_SCALE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );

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
        if (isFeatureSupported(feature, OFFSET_COMPENSATION_SUPPORTED_MASK)) {
            sensorFlags = BikePowerSensorsHelper.addOffsetCompensationFlag(sensorFlags);
        }
        if (isFeatureSupported(feature, CRANK_LENGTH_ADJUSTMENT_SUPPORTED_MASK)) {
            sensorFlags = BikePowerSensorsHelper.addCrankLengthAdjustmentFlag(sensorFlags);
        }
        if (isFeatureSupported(feature, ENHANCED_OFFSET_COMPENSATION_SUPPORTED_MASK)) {
            sensorFlags = BikePowerSensorsHelper.addEnhancedOffsetCompensationFlag(sensorFlags);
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
        mBalanceScaleMode = BikePowerSensorsHelper.getPowerBalanceScaleMode(sensorFlags);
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
            BANALService.getPowerMeterControlBridge().registerClient(getDeviceId(), this);
            configureControlPointAndFeatures(gatt);
        }
    }

    @SuppressLint("MissingPermission")
    private void configureControlPointAndFeatures(@Nullable BluetoothGatt gatt) {
        if (gatt == null || mIsShutDown) return;
        BluetoothGattService powerService = gatt.getService(BluetoothConstants.getServiceUUID(DeviceType.BIKE_POWER));
        if (powerService == null) {
            mControlPointCharacteristic = null;
            runOnControlHandler(() -> mControlPointController.onServiceConfigured(false, false));
            return;
        }
        BluetoothGattCharacteristic featureChar =
                powerService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE);
        if (featureChar != null) {
            enqueueReadCharacteristic(featureChar);
        }
        BluetoothGattCharacteristic cpChar =
                powerService.getCharacteristic(BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT);
        mControlPointCharacteristic = cpChar;
        if (cpChar == null) {
            runOnControlHandler(() -> mControlPointController.onServiceConfigured(false, false));
            return;
        }
        boolean notifySet = false;
        try {
            notifySet = gatt.setCharacteristicNotification(cpChar, true);
        } catch (SecurityException e) {
            Log.w(TAG, "Missing BLUETOOTH_CONNECT permission enabling 0x2A66 indications", e);
        }
        BluetoothGattDescriptor cccd = cpChar.getDescriptor(BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG);
        if (!notifySet || cccd == null) {
            runOnControlHandler(() -> mControlPointController.onServiceConfigured(true, false));
            return;
        }
        runOnControlHandler(() -> mControlPointController.onServiceConfigured(true, true));
        final WriteDescriptorOp delegate = new WriteDescriptorOp(cccd, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE);
        enqueueGattOperation(activeGatt -> {
            boolean ok = delegate.execute(activeGatt);
            if (!ok) {
                runOnControlHandler(() -> mControlPointController.onCccdWriteResult(false));
            }
            return ok;
        });
    }

    private void enqueueControlPointWrite(final long requestId, final byte[] payload) {
        final BluetoothGattCharacteristic cpChar = mControlPointCharacteristic;
        if (cpChar == null || mIsShutDown || isGattPaused()
                || !BANALService.hasBluetoothConnectPermission(mContext, getBuildVersionSdkInt())) {
            runOnControlHandler(() -> mControlPointController.onWriteFailed(requestId));
            return;
        }
        enqueueGattOperation(activeGatt -> {
            if (activeGatt == null || mIsShutDown || isGattPaused()) {
                runOnControlHandler(() -> mControlPointController.onWriteFailed(requestId));
                return false;
            }
            cpChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            cpChar.setValue(payload);
            boolean ok;
            try {
                ok = activeGatt.writeCharacteristic(cpChar);
            } catch (SecurityException e) {
                Log.w(TAG, "Missing BLUETOOTH_CONNECT permission writing 0x2A66 control point", e);
                ok = false;
            }
            if (!ok) {
                runOnControlHandler(() -> mControlPointController.onWriteFailed(requestId));
            }
            return ok;
        });
    }

    private void runOnControlHandler(@NonNull Runnable task) {
        if (mHandler == null) {
            task.run();
            return;
        }
        Looper handlerLooper;
        try {
            handlerLooper = mHandler.getLooper();
        } catch (RuntimeException e) {
            task.run();
            return;
        }
        if (handlerLooper == null || Looper.myLooper() == handlerLooper) {
            task.run();
        } else {
            mHandler.post(task);
        }
    }

    @NonNull
    @Override
    public PowerMeterControlSnapshot getControlSnapshot() {
        return mControlPointController.getSnapshot();
    }

    @Override
    public void setSnapshotListener(@Nullable PowerMeterSnapshotListener listener) {
        runOnControlHandler(() -> mControlPointController.setSnapshotListener(listener));
    }

    @Override
    public void requestManualZeroOffset(@Nullable PowerMeterCalibrationCallback callback) {
        runOnControlHandler(() -> mControlPointController.requestManualZeroOffset(callback));
    }

    @Override
    public void requestCrankLength(@Nullable PowerMeterCrankLengthCallback callback) {
        runOnControlHandler(() -> mControlPointController.requestCrankLength(callback));
    }

    @Override
    public void setCrankLength(double crankLengthMm, @Nullable PowerMeterCrankLengthCallback callback) {
        runOnControlHandler(() -> mControlPointController.setCrankLength(crankLengthMm, callback));
    }

    @Override
    public void cancelPendingRequests(@NonNull PowerMeterCalibrationError reason) {
        runOnControlHandler(() -> mControlPointController.cancelPendingRequests(reason));
    }

    @Override
    protected void onOtherCharacteristicUpdate(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
        if (mIsShutDown || isGattPaused() || gatt == null || gatt != mBluetoothGatt || characteristic == null) {
            return;
        }
        byte[] value = characteristic.getValue();
        if (value == null) return;
        final byte[] snapshotBytes = value.clone();
        if (BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_FEATURE.equals(characteristic.getUuid())) {
            runOnControlHandler(() -> {
                if (mIsShutDown || isGattPaused() || gatt != mBluetoothGatt) return;
                CyclingPowerFeatureCapabilities caps = BleCyclingPowerControlPointCodec.decodeFeatureFlags(snapshotBytes);
                if (caps == null) return;
                synchronized (BikePowerSensorsHelper.BIKE_POWER_SENSOR_FLAGS_LOCK) {
                    int merged = DevicesDatabaseManager.getInstance(mContext).getBikePowerSensorFlags(getDeviceId())
                            | btFeature2BikePowerSensorFlags(caps.getRawBitmask());
                    DevicesDatabaseManager.getInstance(mContext).putBikePowerSensorFlags(getDeviceId(), merged);
                }
                mControlPointController.onFeaturesRead(caps);
            });
        } else if (BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT.equals(characteristic.getUuid())) {
            runOnControlHandler(() -> {
                if (mIsShutDown || isGattPaused() || gatt != mBluetoothGatt) return;
                mControlPointController.onIndicationReceived(snapshotBytes);
            });
        }
    }

    @Override
    protected void onCharacteristicWriteCompleted(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, int status) {
        if (mIsShutDown || isGattPaused() || gatt == null || gatt != mBluetoothGatt || characteristic == null) {
            return;
        }
        if (BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT.equals(characteristic.getUuid())
                && status != BluetoothGatt.GATT_SUCCESS) {
            runOnControlHandler(() -> {
                if (mIsShutDown || gatt != mBluetoothGatt) return;
                mControlPointController.onWriteFailed(null);
            });
        }
    }

    @Override
    protected void onDescriptorWriteCompleted(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        if (mIsShutDown || isGattPaused() || gatt == null || gatt != mBluetoothGatt || descriptor == null) {
            return;
        }
        BluetoothGattCharacteristic parentChar = descriptor.getCharacteristic();
        if (parentChar != null
                && BluetoothConstants.UUID_CHARACTERISTIC_CLIENT_CONFIG.equals(descriptor.getUuid())
                && BluetoothConstants.UUID_CHARACTERISTIC_CYCLING_POWER_CONTROL_POINT.equals(parentChar.getUuid())) {
            final boolean success = status == BluetoothGatt.GATT_SUCCESS;
            runOnControlHandler(() -> {
                if (mIsShutDown || gatt != mBluetoothGatt) return;
                mControlPointController.onCccdWriteResult(success);
            });
            return;
        }
        if (status == BluetoothGatt.GATT_SUCCESS) {
            return;
        }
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

    private void resetControlPointOnDisconnect() {
        mControlPointCharacteristic = null;
        runOnControlHandler(() -> mControlPointController.onDisconnected(PowerMeterCalibrationError.DISCONNECTED));
    }

    @VisibleForTesting
    public void setBalanceDbExecutorForTesting(@Nullable Executor executor) {
        mBalanceDbExecutorOverride = executor;
    }

    @Nullable
    private Executor resolveBalanceDbExecutor() {
        Executor override = mBalanceDbExecutorOverride;
        if (override != null) return override;
        if (mIsShutDown) return null;
        synchronized (mBalanceDbExecutorLock) {
            if (mIsShutDown) return null;
            ExecutorService exec = mOwnedBalanceDbExecutor;
            if (exec == null || exec.isShutdown()) {
                exec = Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "BTLEPowerBalance-DB-IO");
                    t.setDaemon(true);
                    return t;
                });
                mOwnedBalanceDbExecutor = exec;
            }
            return exec;
        }
    }

    private void persistBalanceScaleModeAsync(@NonNull final BlePowerBalanceScaleMode targetMode, final long expectedGen) {
        final long deviceId = getDeviceId();
        if (mIsShutDown || deviceId <= 0) return;
        final Executor exec = resolveBalanceDbExecutor();
        if (exec == null) return;
        try {
            exec.execute(() -> {
                if (mIsShutDown || mBalanceScalePersistenceGen.get() != expectedGen) return;
                try {
                    final int mergedFlags;
                    synchronized (BikePowerSensorsHelper.BIKE_POWER_SENSOR_FLAGS_LOCK) {
                        if (mIsShutDown || mBalanceScalePersistenceGen.get() != expectedGen) return;
                        int freshFlags = mDevicesDatabaseManager.getBikePowerSensorFlags(deviceId);
                        mergedFlags = BikePowerSensorsHelper.withPowerBalanceScaleMode(freshFlags, targetMode);
                        if (mIsShutDown || mBalanceScalePersistenceGen.get() != expectedGen) return;
                        mDevicesDatabaseManager.putBikePowerSensorFlags(deviceId, mergedFlags);
                    }
                    BikePowerSensorsHelper.notifyPowerBalanceScalePersisted(deviceId, mergedFlags);
                } catch (Exception e) {
                    Log.w(TAG, "Failed to persist BLE pedal power balance scale mode for deviceId=" + deviceId, e);
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "Rejected async BLE pedal power balance scale persistence for deviceId=" + deviceId, e);
        }
    }

    @VisibleForTesting @NonNull public BlePowerBalanceScaleMode getBalanceScaleModeForTesting() { return mBalanceScaleMode; }
    @VisibleForTesting public void setBalanceScaleModeForTesting(@NonNull BlePowerBalanceScaleMode mode) {
        mBalanceScalePersistenceGen.incrementAndGet();
        mBalanceScaleMode = mode;
        mBalanceDecoder.resetSession();
    }
    @VisibleForTesting public boolean hasObservedHalfPercentBalanceEvidenceForTesting() { return mBalanceDecoder.hasObservedHalfPercentEvidence(); }

    @Override
    protected void unregisterSensors() {
        cancelStreamWatchdogs();
        mBalanceDecoder.resetSession();
        resetControlPointOnDisconnect();
        super.unregisterSensors();
        mCscRevolutionTracker.reset();
    }

    @Override
    protected void onGattTeardownCleanup() {
        cancelStreamWatchdogs();
        mBalanceDecoder.resetSession();
        resetControlPointOnDisconnect();
        super.onGattTeardownCleanup();
    }

    @Override
    public void pauseGattOperations() {
        super.pauseGattOperations();
        cancelStreamWatchdogs();
        mBalanceDecoder.resetSession();
        resetControlPointOnDisconnect();
    }

    @Override
    public void shutDown() {
        mBalanceScalePersistenceGen.incrementAndGet();
        LifecycleUtils.safeUnregisterReceiver(mContext, mBalanceScaleChangedReceiver, TAG);
        BANALService.getPowerMeterControlBridge().unregisterClient(getDeviceId(), this);
        super.shutDown();
        ExecutorService ownedExec;
        synchronized (mBalanceDbExecutorLock) {
            ownedExec = mOwnedBalanceDbExecutor;
            mOwnedBalanceDbExecutor = null;
        }
        if (ownedExec != null) {
            ownedExec.shutdownNow();
        }
        cancelStreamWatchdogs();
        mBalanceDecoder.resetSession();
        resetControlPointOnDisconnect();
    }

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
                    if (mIsPowerBalanceSupported && mPowerBalanceSensor != null) {
                        Integer rawBalance = characteristic.getIntValue(BluetoothGattCharacteristic.FORMAT_UINT8, offset);
                        if (rawBalance != null) {
                            BlePowerBalanceScaleMode activeMode = mBalanceScaleMode;
                            BlePowerBalanceDecodeResult decoded = mBalanceDecoder.decode(
                                    flags,
                                    power,
                                    rawBalance,
                                    activeMode
                            );
                            if (decoded != null) {
                                BlePowerBalanceScaleMode transitionedMode = decoded.getPersistedModeTransition();
                                BlePowerBalanceScaleMode effectiveMode = activeMode;
                                if (transitionedMode != null) {
                                    long expectedGen = mBalanceScalePersistenceGen.incrementAndGet();
                                    mBalanceScaleMode = transitionedMode;
                                    effectiveMode = transitionedMode;
                                    persistBalanceScaleModeAsync(transitionedMode, expectedGen);
                                }
                                if (decoded.getShouldLogDiagnostic()) {
                                    Log.i(TAG, String.format(
                                            Locale.US,
                                            "BLE 0x2A63 balance [%s]: deviceId=%d flags=0x%04X leftRef=%b power=%d raw=%d mode=%s res=%s -> right=%.1f%%",
                                            decoded.getDiagnosticReason(),
                                            getDeviceId(),
                                            flags & 0xFFFF,
                                            decoded.isLeftReference(),
                                            power,
                                            rawBalance,
                                            effectiveMode.name(),
                                            decoded.getEffectiveResolution().name(),
                                            decoded.getRightPedalPercentage()
                                    ));
                                }
                                mPowerBalanceSensor.newValue(decoded.getRightPedalPercentage());
                            }
                        }
                    } else if (!mIsPowerBalanceSupported) {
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
