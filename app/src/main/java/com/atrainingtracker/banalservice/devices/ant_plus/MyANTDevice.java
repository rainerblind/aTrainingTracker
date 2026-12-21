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

package com.atrainingtracker.banalservice.devices.ant_plus;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.devices.DeviceType;
import com.atrainingtracker.banalservice.devices.Manufacturer;
import com.atrainingtracker.banalservice.devices.MyRemoteDevice;
import com.atrainingtracker.banalservice.Protocol;
import com.atrainingtracker.banalservice.sensor.MySensorManager;
import com.atrainingtracker.banalservice.helpers.BatteryStatusHelper;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.dsi.ant.plugins.antplus.pcc.defines.BatteryStatus;
import com.dsi.ant.plugins.antplus.pcc.defines.DeviceState;
import com.dsi.ant.plugins.antplus.pcc.defines.EventFlag;
import com.dsi.ant.plugins.antplus.pcc.defines.RequestAccessResult;
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc;
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc.IDeviceStateChangeReceiver;
import com.dsi.ant.plugins.antplus.pccbase.AntPluginPcc.IPluginAccessResultReceiver;
import com.dsi.ant.plugins.antplus.pccbase.AntPlusBikeSpdCadCommonPcc;
import com.dsi.ant.plugins.antplus.pccbase.AntPlusCommonPcc;
import com.dsi.ant.plugins.antplus.pccbase.AntPlusCommonPcc.IBatteryStatusReceiver;
import com.dsi.ant.plugins.antplus.pccbase.AntPlusCommonPcc.IManufacturerIdentificationReceiver;
import com.dsi.ant.plugins.antplus.pccbase.AntPlusLegacyCommonPcc;
import com.dsi.ant.plugins.antplus.pccbase.AntPlusLegacyCommonPcc.IManufacturerAndSerialReceiver;
import com.dsi.ant.plugins.antplus.pccbase.PccReleaseHandle;

import java.math.BigDecimal;
import java.util.EnumSet;

// TODO: where/when to register and unregister the sensors

public abstract class MyANTDevice extends MyRemoteDevice {
    private static final boolean DEBUG = BANALService.getDebug(true);
    protected int mAntDeviceNumber;
    /**
     * The state of the device/channel
     **/
    protected volatile DeviceState mDeviceState = null;  // TODO: rename to mANTDeviceState
    private final String TAG = "MyANTDevice";
    private final Object mPccLock = new Object();
    private volatile boolean mIsShutDown = false;
    private AntPlusLegacyCommonPcc mLegacyCommonPcc = null;
    private AntPlusCommonPcc mCommonPcc = null;
    private PccReleaseHandle pccReleaseHandle = null;

    /**
     * constructor
     */
    public MyANTDevice(Context context, MySensorManager mySensorManager, DeviceType deviceType, long deviceId, int antDeviceNumber) {
        super(context, mySensorManager, deviceType, deviceId);

        mAntDeviceNumber = antDeviceNumber;
    }

    @Override
    public Protocol getProtocol() {
        return Protocol.ANT_PLUS;
    }

    @Override
    protected void onNewCalibrationFactor() {
        // TODO: more specific?
        subscribeSpecificEvents();
    }

    /**
     * Initiates search for the ANT+ device on a Looper thread (re-dispatching to the Main Looper
     * when invoked off-Looper, {@code REQ-CON-075.3}), safely releasing any prior {@link PccReleaseHandle}
     * before {@link #requestAccess()} ({@code REQ-CON-020.4}).
     */
    @Override
    public void startSearching() {
        if (mIsShutDown) return;
        Looper mainLooper = resolveMainLooperIfOffLooper();
        if (mainLooper != null) {
            new Handler(mainLooper).post(() -> { if (!mIsShutDown) startSearching(); });
            return;
        }
        if (AntAdapterAvailabilityTracker.isAdapterAbsent()) {
            myLog("startSearching() suppressed: ANT+ adapter absent in current session");
            releaseAccess();
            notifySearchResult(false);
            return;
        }
        myLog("startSearching()");
        super.notifyStartSearching();

        releaseAccess();
        if (mIsShutDown) {
            notifyStopSearching(false);
            return;
        }
        PccReleaseHandle newHandle = requestAccess();
        boolean closeLateHandle = false;
        synchronized (mPccLock) {
            if (mIsShutDown) {
                closeLateHandle = (newHandle != null);
            } else {
                pccReleaseHandle = newHandle;
            }
        }
        if (closeLateHandle) {
            closePccReleaseHandleSafely(newHandle);
        }
    }

    private static Looper resolveMainLooperIfOffLooper() {
        try { return Looper.myLooper() == null ? Looper.getMainLooper() : null; } catch (RuntimeException ignored) { return null; }
    }

    @Override
    public boolean isReceivingData() {
        return mDeviceState == DeviceState.TRACKING || mDeviceState == DeviceState.PROCESSING_REQUEST;
    }

    /** Transient link loss ({@code SEARCHING}/{@code CLOSED}): abort pending commands, keep PCC ({@code REQ-CON-083.1}). */
    protected void onAntLinkTemporarilyLost() {}

    /** Permanent link release ({@code DEAD}/{@code releaseAccess}/{@code shutDown}): clear PCC ({@code REQ-CON-083.1}). */
    protected void onAntLinkLostOrReleased() {}

    /** Link restored ({@code TRACKING}): re-attach retained PCC for outbound commands ({@code REQ-CON-083.1}). */
    protected void onAntLinkRestored() {}

    protected int getANTDeviceNumber() {
        return mAntDeviceNumber;
    }

    @Override
    public void shutDown() {
        synchronized (mPccLock) {
            mIsShutDown = true;
        }
        releaseAccess();
        super.shutDown();
    }

    protected void onDeviceStateChangeHandler(DeviceState newDeviceState) {
        myLog("onDeviceStateChangedHandler: " + newDeviceState);
        if (mIsShutDown) {
            mDeviceState = newDeviceState;
            return;
        }

        if (isSearching() && newDeviceState != DeviceState.SEARCHING) {
            if (DEBUG) Log.i(TAG, "stopped searching");
            boolean success = newDeviceState == DeviceState.TRACKING || newDeviceState == DeviceState.PROCESSING_REQUEST;
            notifyStopSearching(success);
        } else if (!isSearching() && newDeviceState == DeviceState.SEARCHING) {
            notifyStartSearching();
        }

        mDeviceState = newDeviceState;

        switch (newDeviceState) {
            case CLOSED: // The device is not connected and not trying to connect but will still respond to commands.
                onAntLinkTemporarilyLost();
                unregisterSensors();
                break;

            case DEAD: //  The device is no longer usable and will not respond to commands.
                unregisterSensors();
                releaseAccess();
                break;

            case PROCESSING_REQUEST: //  The plugin is currently processing a command request from a client.
                // Keep sensors registered and connection alive during outbound PCC command execution (REQ-CON-083.1).
                break;

            case SEARCHING: // The device is attempting to establish a connection.
                onAntLinkTemporarilyLost();
                unregisterSensors();
                break;

            case TRACKING: // The device has an open connection, and can receive and transmit data.
                markConnectedInSession();
                setLastActive();

                registerSensors();
                onAntLinkRestored();
                break;

            default:
                myLog("onDeviceStateChangedHandler: unknown case");
        }
    }

//    protected void onResultReceivedHandler(RequestAccessResult resultCode, DeviceState initialDeviceState)
//    {
//    	myLog("onResultReceivedHandler: resultCode=" + resultCode + ", initialDeviceStat=" + initialDeviceState);
//    	
//    	switch(resultCode)
//    	{
//    	// case AntPluginMsgDefines.MSG_REQACC_RESULT_whatSUCCESS:
//    	// should be handled by calling class???
//    	case CHANNEL_NOT_AVAILABLE:
//    		myLog("onResultReceivedHandler: channel not available");
//    		break;
//    		
//    	case OTHER_FAILURE:
//    		myLog("onResultReceivedHandler: other failure");
//    		break;
//    		
//    	case DEPENDENCY_NOT_INSTALLED:
//    		myLog("onResultReceivedHandler: dependency not installed");
//    		dependencyNotInstalled();    		
//    		break;
//    		
//    	case USER_CANCELLED:
//    		myLog("onResultReceiverHandler: user cancelled");
//    		break;
//    		
//    	default:
//    		myLog("onResultReceivedHandler: unknown case: RequestAccessResult=" + resultCode + ", DeviceState=" + initialDeviceState);
//    		break;
//    	} 
//    }

    private void sendBroadcast(String intentAction) {
        myLog("dependencyNotInstalled()");

        if (mContext == null) {
            Log.d(TAG, "WTF: mContext == null");
            return;
        }

        // Since we can not show a dialog here, we notify the app via a broadcast
        Intent intent = new Intent(intentAction);
        intent.setPackage(mContext.getPackageName());
        intent.putExtra("dependency_name", AntPluginPcc.getMissingDependencyName());
        intent.putExtra("package_name", AntPluginPcc.getMissingDependencyPackageName());
        mContext.sendBroadcast(intent);
    }

    protected void onNewLegacyCommonPccFound(final AntPlusLegacyCommonPcc legacyCommonPcc) {
        if (legacyCommonPcc == null) return;
        myLog("onNewLegacyCommonPccFound() " + legacyCommonPcc.getDeviceName());

        final AntPlusLegacyCommonPcc toRelease;
        final boolean aborted;
        synchronized (mPccLock) {
            if (mIsShutDown) {
                aborted = true;
                toRelease = legacyCommonPcc;
            } else {
                aborted = false;
                toRelease = (mLegacyCommonPcc != legacyCommonPcc) ? mLegacyCommonPcc : null;
                mLegacyCommonPcc = legacyCommonPcc;
            }
        }
        if (toRelease != null) releasePluginPccSafely(toRelease, "mLegacyCommonPcc");
        if (aborted) return;

//    	myLog("before subscribeCumulativeOperatingTimeEvent");
//    	legacyCommonPcc.subscribeCumulativeOperatingTimeEvent(new ICumulativeOperatingTimeReceiver(){
//
//			@Override
//			public void onNewCumulativeOperatingTime(long estTimestamp, java.util.EnumSet<EventFlag> eventFlags, long cumulativeOperatingTime) 
//			{
//				mCumulativeOperatingTime = cumulativeOperatingTime;				
//			}});

        myLog("before subscribeManufacturerAndSerialEvent");
        if (getManufacturerName() == null) {
            legacyCommonPcc.subscribeManufacturerAndSerialEvent(new IManufacturerAndSerialReceiver() {

                @Override
                public void onNewManufacturerAndSerial(long estTimestamp, java.util.EnumSet<EventFlag> eventFlags, int manufacturerID, int serialNumber) {
                    String manufacturerName = Manufacturer.getName(manufacturerID);
                    setManufacturerName(manufacturerName);
                    // 		mSerialNumber = serialNumber;

                    // now, that we have the manufacturer name, we can unsubscribe
                    myLog("got manufacturer name, now unsubscribe");
                    legacyCommonPcc.subscribeManufacturerAndSerialEvent(null);
                }
            });

        }

//    	myLog("before subscribeVersionAndModelEvent");
//    	legacyCommonPcc.subscribeVersionAndModelEvent(new IVersionAndModelReceiver(){
//
//			@Override
//			public void onNewVersionAndModel(long estTimestamp,
//                    java.util.EnumSet<EventFlag> eventFlags,
//                    int hardwareVersion,
//                    int softwareVersion,
//                    int modelNumber) 
//			{
//				mHardwareVersion = hardwareVersion;
//				mSoftwareVersion = softwareVersion;
//				mModelNumber     = modelNumber;
//			}});
    }

    protected void onNewBikeSpdCadCommonPccFound(AntPlusBikeSpdCadCommonPcc bikeSpdCadCommonPcc) {
        // first of all, handle super class
        onNewLegacyCommonPccFound(bikeSpdCadCommonPcc);
        if (mIsShutDown || bikeSpdCadCommonPcc == null) return;

        bikeSpdCadCommonPcc.subscribeBatteryStatusEvent(new AntPlusBikeSpdCadCommonPcc.IBatteryStatusReceiver() {

            @Override
            public void onNewBatteryStatus(long estTimestamp, EnumSet<EventFlag> eventFlags, BigDecimal batteryVoltage, BatteryStatus batteryStatus) {
                myLog("got new battery status: " + batteryStatus);
                setBatteryPercentage(BatteryStatusHelper.getBatterPercentage(batteryStatus));
            }
        });

    }

    protected void onNewCommonPccFound(final AntPlusCommonPcc commonPcc) {
        if (commonPcc == null) return;
        myLog("onNewCommonPccFound() " + commonPcc.getDeviceName() + "class: " + commonPcc.getClass().getName());

        final AntPlusCommonPcc toRelease;
        final boolean aborted;
        synchronized (mPccLock) {
            if (mIsShutDown) {
                aborted = true;
                toRelease = commonPcc;
            } else {
                aborted = false;
                toRelease = (mCommonPcc != commonPcc) ? mCommonPcc : null;
                mCommonPcc = commonPcc;
            }
        }
        if (toRelease != null) releasePluginPccSafely(toRelease, "mCommonPcc");
        if (aborted) return;

        if (getManufacturerName() == null) {
            commonPcc.subscribeManufacturerIdentificationEvent(new IManufacturerIdentificationReceiver() {
                @Override
                public void onNewManufacturerIdentification(long estTimestamp, java.util.EnumSet<EventFlag> eventFlags, int hardwareRevision, int manufacturerID, int modelNumber) {
                    // mHardwareRevision = hardwareRevision;
                    // mModelNumber      = modelNumber;
                    String manufacturer = Manufacturer.getName(manufacturerID);
                    setManufacturerName(manufacturer);
                    // now, that we have the manufacturer, we unsubscribe
                    commonPcc.subscribeManufacturerIdentificationEvent(null);
                }
            });
        }

        myLog("before subscribeBatteryStatusEvent");
        commonPcc.subscribeBatteryStatusEvent(new IBatteryStatusReceiver() {
            @Override
            public void onNewBatteryStatus(long estTimestamp,
                                           java.util.EnumSet<EventFlag> eventFlags,
                                           long cumulativeOperatingTime,
                                           java.math.BigDecimal batteryVoltage,
                                           BatteryStatus batteryStatus,
                                           int cumulativeOperatingTimeResolution,
                                           int numberOfBatteries,
                                           int batteryIdentifier) {
                myLog("got new battery status: " + batteryStatus);
                setBatteryPercentage(BatteryStatusHelper.getBatterPercentage(batteryStatus));
                // mCumulativeOperatingTime = cumulativeOperatingTime;
            }
        });

//    	myLog("before subscribeProductInformationEvent");
//    	commonPcc.subscribeProductInformationEvent(new IProductInformationReceiver()
//    	{
//    		@Override
//    		public void onNewProductInformation(long estTimestamp, java.util.EnumSet<EventFlag> eventFlags, int mainSoftwareRevision, int supplementalSoftwareRevision, long serialNumber)
//    		{
//    			mSoftwareRevision = mainSoftwareRevision;
//    			mSerialNumber     = serialNumber;
//            }});
    }

    /**
     * will be called when a new Pcc is found
     */
    final protected void onNewPluginPccFound(AntPluginPcc antPluginPcc) {
        myLog("onNewPluginPccFound()");

        myLog("AntPluginPcc class name: " + antPluginPcc.getClass().getName());

        setSpecificPcc(antPluginPcc);

        subscribeSpecificEvents();

        subscribeCommonEvents();
    }

    abstract protected void setSpecificPcc(AntPluginPcc antPluginPcc);

    abstract protected void subscribeSpecificEvents();
    abstract protected void subscribeCommonEvents();

    /**
     * start searching for this Device
     */
    protected abstract PccReleaseHandle requestAccess();

    protected void releaseAccess() {
        myLog("releaseAccess()");
        onAntLinkLostOrReleased();

        final PccReleaseHandle handleToClose;
        final AntPlusLegacyCommonPcc legacyToRelease;
        final AntPlusCommonPcc commonToRelease;
        synchronized (mPccLock) {
            handleToClose = pccReleaseHandle;
            pccReleaseHandle = null;
            legacyToRelease = mLegacyCommonPcc;
            mLegacyCommonPcc = null;
            commonToRelease = mCommonPcc;
            mCommonPcc = null;
        }
        if (handleToClose != null) closePccReleaseHandleSafely(handleToClose);
        if (legacyToRelease != null) releasePluginPccSafely(legacyToRelease, "mLegacyCommonPcc");
        if (commonToRelease != null) releasePluginPccSafely(commonToRelease, "mCommonPcc");
    }

    private void closePccReleaseHandleSafely(PccReleaseHandle handle) {
        try { handle.close(); } catch (Exception e) { Log.w(TAG, "Error closing pccReleaseHandle", e); }
    }

    private void releasePluginPccSafely(AntPluginPcc pcc, String label) {
        try { pcc.releaseAccess(); } catch (Exception e) { Log.w(TAG, "Error releasing " + label, e); }
    }

    PccReleaseHandle getPccReleaseHandle() {
        synchronized (mPccLock) { return pccReleaseHandle; }
    }

    void setPccReleaseHandleForTesting(PccReleaseHandle handle) {
        synchronized (mPccLock) { this.pccReleaseHandle = handle; }
    }

    protected class MyDeviceStateChangeReceiver implements IDeviceStateChangeReceiver {
        @Override
        public void onDeviceStateChange(DeviceState newDeviceState) {
            myLog("onDeviceStatChange: " + newDeviceState);

            MyANTDevice.this.onDeviceStateChangeHandler(newDeviceState);
        }
    }

    protected class MyResultReceiver<T extends AntPluginPcc> implements IPluginAccessResultReceiver<T> {
        //Handle the result, connecting to events on success or reporting failure to user.
        @Override
        public void onResultReceived(T pluginPcc, RequestAccessResult resultCode, DeviceState initialDeviceState) {
            myLog("onResultReceived: resultCode=" + resultCode + ", initialDeviceState=" + initialDeviceState);
            if (mIsShutDown) {
                if (pluginPcc != null) releasePluginPccSafely(pluginPcc, "late post-shutdown pluginPcc");
                return;
            }

            boolean shouldBroadcastAdapterNotDetected = false;
            if (resultCode == RequestAccessResult.ADAPTER_NOT_DETECTED) {
                shouldBroadcastAdapterNotDetected = AntAdapterAvailabilityTracker.onAdapterNotDetected();
            } else if (resultCode == RequestAccessResult.SUCCESS) {
                AntAdapterAvailabilityTracker.onAdapterAvailable();
            }

            onDeviceStateChangeHandler(initialDeviceState);  // TODO: correct to do this at the beginning?

            switch (resultCode) {
                case SUCCESS:
                    onNewPluginPccFound(pluginPcc);
                    break;

                case DEPENDENCY_NOT_INSTALLED:
                    sendBroadcast("com.atrainingtracker.ANT_DEPENDENCY_MISSING");
                    break;

                case CHANNEL_NOT_AVAILABLE:
                    break;
                case OTHER_FAILURE:
                    break;
                case USER_CANCELLED:
                    break;
                case ADAPTER_NOT_DETECTED:
                    if (shouldBroadcastAdapterNotDetected) {
                        sendBroadcast("com.atrainingtracker.ADAPTER_NOT_DETECTED");
                    }
                    break;
                case ALREADY_SUBSCRIBED:
                    break;
                case BAD_PARAMS:
                    break;
                case DEVICE_ALREADY_IN_USE:
                    break;
                case SEARCH_TIMEOUT:
                    break;
                case UNRECOGNIZED:
                    break;
            }
        }
    }

}
