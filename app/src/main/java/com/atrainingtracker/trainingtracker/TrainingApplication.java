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

package com.atrainingtracker.trainingtracker;

import android.annotation.SuppressLint;
import android.app.Application;
import android.app.Notification;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.preference.PreferenceManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.util.LifecycleUtils;

import com.atrainingtracker.trainingtracker.TrainingLegacyPrefsDelegate.StravaSyncPref;
import com.atrainingtracker.trainingtracker.ui.theme.CockpitThemeMode;
import com.atrainingtracker.trainingtracker.batterysaver.DisplayBrightnessMode;

import android.util.Log;

import com.atrainingtracker.BuildConfig;
import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.sensor.SensorData;
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter;
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter;
import com.atrainingtracker.trainingtracker.exporter.FileFormat;
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository;
import com.atrainingtracker.trainingtracker.tracker.TrackerService;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager;
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore;
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents;
import com.dropbox.core.oauth.DbxCredential;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class TrainingApplication extends Application {
    private static final boolean DEBUG = BuildConfig.DEBUG;
    // some Strings to handle tracking globally
    public static final String REQUEST_START_TRACKING = "com.atrainingtracker.trainingapplication.REQUEST_START_TRACKING";
    public static final String REQUEST_PAUSE_TRACKING = "com.atrainingtracker.trainingapplication.REQUEST_PAUSE_TRACKING";
    public static final String EXTRA_IS_AUTO_PAUSE = "com.atrainingtracker.trainingapplication.EXTRA_IS_AUTO_PAUSE";
    public static final String EXTRA_WAS_AUTO_PAUSED = "com.atrainingtracker.trainingapplication.EXTRA_WAS_AUTO_PAUSED";
    public static final String SP_MANUAL_PAUSE_LOCK = "manual_pause_lock";
    public static final String SP_IS_AUTO_PAUSED = "is_auto_paused";
    public static final String REQUEST_RESUME_FROM_PAUSED = "com.atrainingtracker.trainingapplication.REQUEST_RESUME_FROM_PAUSED";
    public static final String EXTRA_IS_AUTO_RESUME = "com.atrainingtracker.trainingapplication.EXTRA_IS_AUTO_RESUME";
    public static final String REQUEST_STOP_TRACKING = "com.atrainingtracker.trainingapplication.REQUEST_STOP_TRACKING";
    public static final String TRACKING_STATE_CHANGED = "com.atrainingtracker.trainingapplication.TRACKING_STATE_CHANGED";
    public static final String REQUEST_NEW_LAP = "com.atrainingtracker.trainingapplication.REQUEST_NEW_LAP";
    public static final String REQUEST_START_SEARCH_FOR_PAIRED_DEVICES = "com.atrainingtracker.trainingapplication.REQUEST_START_SEARCH_FOR_PAIRED_DEVICES";
    public static final String REQUEST_CHANGE_SPORT_TYPE = "com.atrainingtracker.trainingapplication.REQUEST_CHANGE_SPORT_TYPE";
    public static final String SPORT_TYPE_ID = "com.atrainingtracker.trainingapplication.SPORT_TYPE_ID";
    // TODO: also move these Strings to string.xml???
    public static final String SP_DISPLAY_OPTIONS = "pref_display_options";
    public static final Set<String> DEFAULT_DISPLAY_OPTIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "forcePortrait",
            "keepScreenOn",
            "noUnlocking",
            "volumeKeysSwitchCockpitTabs"
    )));
    public static final String SP_COCKPIT_THEME_MODE = "cockpit_theme_mode";
    public static final String DEFAULT_COCKPIT_THEME_MODE = "system";
    public static final String SP_UNITS = "listUnits";

    // configure search behaviour
    public static final String SP_NUMBER_OF_SEARCH_TRIES_INT = "numberOfSearchTriesInt";
    private static final int DEFAULT_NUMBER_OF_SEARCH_TRIES = 3;
    public static final String SP_BTLE_SEARCH_PERIOD_SEC = "btleSearchPeriodSec";
    public static final int DEFAULT_BTLE_SEARCH_PERIOD_SEC = 5;
    public static final int MIN_BTLE_SEARCH_PERIOD_SEC = 3;
    public static final int MAX_BTLE_SEARCH_PERIOD_SEC = 15;

    public static final String CLOUD_UPLOAD = "cloudUpload";
    //    protected static final String SP_DROPBOX_KEY       = "dropboxKey";
//    protected static final String SP_DROPBOX_SECRET    = "dropboxSecret";
    public static final String SP_UPLOAD_TO_DROPBOX = "uploadToDropbox";
    public static final String SP_UPLOAD_WORKOUTS_TO_DROPBOX = "uploadWorkoutsToDropbox";
    public static final String SP_UPLOAD_BACKUP_TO_DROPBOX = "uploadBackupToDropbox";
    public static final String SP_DROPBOX_ONLY_WIFI = "dropboxOnlyWifi";
    public static final String SP_DROPBOX_LAST_SYNC = "dropboxLastSync";
    public static final String SP_UPLOAD_TO_GOOGLE_DRIVE = "uploadToGoogleDrive";
    public static final String SP_UPLOAD_WORKOUTS_TO_GOOGLE_DRIVE = "uploadWorkoutsToGoogleDrive";
    public static final String SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE = "uploadBackupToGoogleDrive";
    public static final String SP_GOOGLE_DRIVE_ONLY_WIFI = "googleDriveOnlyWifi";
    public static final String SP_GOOGLE_DRIVE_ACCOUNT_EMAIL = "googleDriveAccountEmail";
    public static final String SP_GOOGLE_DRIVE_AUTH_TOKEN = "googleDriveAuthToken";
    public static final String SP_GOOGLE_DRIVE_LAST_SYNC = "googleDriveLastSync";
    public static final String SP_GOOGLE_DRIVE_LAST_SYNC_STATUS = "googleDriveLastSyncStatus";
    public static final String SP_AUTO_IMPORT_ENABLED = "auto_import_enabled";
    public static final String SP_AUTO_IMPORT_DROPBOX = "auto_import_dropbox";
    public static final String SP_AUTO_IMPORT_GOOGLE_DRIVE = "auto_import_google_drive";
    public static final String SP_AUTO_IMPORT_FORMAT = "auto_import_format";
    public static final String SP_SYNC_IMPORTED_WORKOUTS_TO_HEALTH_CONNECT = "sync_imported_workouts_to_health_connect";
    public static final String SP_AUTO_IMPORT_LAST_SYNC_TIME = "auto_import_last_sync_time";
    public static final String SP_AUTO_IMPORT_LAST_SYNC_RESULT = "auto_import_last_sync_result";
    public static final String SP_SYNC_TO_HEALTH_CONNECT = "syncToHealthConnect";
    public static final String SP_HEALTH_CONNECT_LAST_SYNC = "healthConnectLastSync";
    public static final String SP_IMPORT_HRV_FROM_HEALTH_CONNECT = "importHrvFromHealthConnect";
    public static final String PREFERENCE_SCREEN_STRAVA = "psUploadToStrava";
    public static final String SP_UPLOAD_TO_STRAVA = "uploadToStrava";
    public static final String SP_IMPORT_TCX_UPLOAD_TO_STRAVA = "import_tcx_upload_to_strava";
    public static final String SP_STRAVA_TOKEN = "stravaToken";
    public static final String SP_STRAVA_REFRESH_TOKEN = "stravaRefreshToken";
    public static final String SP_STRAVA_TOKEN_EXPIRES_AT = "stravaTokenExpiresAt";
    public static final String SP_STRAVA_IS_SUBSCRIBER = "SP_STRAVA_IS_SUBSCRIBER";
    public static final String SP_STRAVA_OAUTH_STATE = "SP_STRAVA_OAUTH_STATE";
    public static final String SP_STRAVA_OAUTH_STATE_TIMESTAMP = "SP_STRAVA_OAUTH_STATE_TIMESTAMP";
    public static final String SP_STRAVA_DEMO_MODE = "stravaDemoMode";
    public static final String SP_CLUSTER_TOL_ENDPOINTS = "clusterTolEndpoints";
    public static final String SP_CLUSTER_TOL_APEX = "clusterTolApex";
    public static final String SP_CLUSTER_TOL_DISTANCE = "clusterTolDistance";
    public static final String SP_CLUSTER_USE_SPORT_TYPE = "clusterUseSportType";
    public static final String SP_CLUSTER_USE_ALTITUDE_POS = "clusterUseAltitudePos";
    public static final String SP_CLUSTER_TOL_ALTITUDE_POS = "clusterTolAltitudePos";
    public static final String SP_CLUSTER_SCORE_THRESHOLD = "cluster_score_threshold";
    public static final String SP_CLUSTER_ASK_ON_NEW_DURING_IMPORT = "cluster_ask_on_new_during_import";
    public static final String UPDATE_STRAVA_EQUIPMENT = "updateStravaEquipment";
    public static final String SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT = "lastUpdateTimeOfStravaEquipment";
    public static final String UPDATE_STRAVA_ROUTES = "updateStravaRoutes";
    public static final String SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES = "lastUpdateTimeOfStravaRoutes";
    public static final String UPDATE_STRAVA_SEGMENTS = "updateStravaSegments";
    public static final String SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS = "lastUpdateTimeOfStravaSegments";
    public static final String SP_AUTOMATED_STRAVA_SEGMENTS_SYNC = "automated_strava_segments_sync";
    public static final String SP_STRAVA_SEGMENTS_SYNC_INTERVAL_DAYS = "strava_segments_sync_interval_days";
    public static final String SP_AUTOMATED_STRAVA_ROUTES_SYNC = "automated_strava_routes_sync";
    public static final String SP_STRAVA_ROUTES_SYNC_INTERVAL_DAYS = "strava_routes_sync_interval_days";
    public static final String SP_AUTOMATED_STRAVA_EQUIPMENT_SYNC = "automated_strava_equipment_sync";
    public static final String SP_STRAVA_EQUIPMENT_SYNC_INTERVAL_DAYS = "strava_equipment_sync_interval_days";
    public static final String SP_STRAVA_ATHLETE_ID = "stravaAthleteId";
    // public static final String SP_DISPLAY_UPDATE_TIME     = "displayUpdateTime";
    public static final String SP_EXPORT_TCX = "export_tcx";
    public static final String SP_EXPORT_GPX = "export_gpx";
    public static final String SP_EXPORT_CSV = "export_csv";
    public static final String SP_EXPORT_GC_JSON = "export_gcjson";
    public static final String SP_EXPORT_FIT = "export_fit";
    public static final String SP_EXPORT_RAW_SENSOR = "export_raw_sensor";
    public static final String SP_CHECK_ANT_INSTALLATION = "checkANTInstallation";
    public static final String MIN_WALK_SPEED = "minWalkSpeed";
    public static final String MAX_WALK_SPEED = "maxWalkSpeed";
    public static final String MAX_RUN_SPEED = "maxRunSpeed";
    public static final String MAX_MTB_SPEED = "maxMTBSpeed";
    public static final String SPORT = "sport";
    public static final String SENSOR_NAMES = "sensorNames";
    public static final String GC_SENSORS = "GCSensors";

    protected static final String NOTIFICATION_CHANNEL__TRACKING = "NOTIFICATION_CHANNEL__TRACKING";
    public static final String NOTIFICATION_CHANNEL__TRACKING_2 = "NOTIFICATION_CHANNEL__TRACKING_2";
    public static final String NOTIFICATION_CHANNEL__EXPORT = "NOTIFICATION_CHANNEL__EXPORT";
    public static final String NOTIFICATION_CHANNEL__SENSOR_BATTERY = "NOTIFICATION_CHANNEL__SENSOR_BATTERY";
    public static final int TRACKING_NOTIFICATION_ID = 1;

    public static final double DISTANCE_TO_MAX_THRESHOLD_FOR_TRAINER = 200;
    public static final double DISTANCE_TO_MAX_RATIO_FOR_COMMUTE = Math.PI / 2; // probably the best value ;-)
    protected static final String SP_DROPBOX_CREDENTIAL = "dropboxCredential";
    private static final String TAG = "TrainingApplication";
    private static final String SP_PLAY_SERVICE_INSTALLATION_TRIES = "playServiceInstallationTries";
    private static final int MAX_PLAY_SERVICE_INSTALLATION_TRIES = 10;
    private static final String SP_START_SEARCH_WHEN_APP_STARTS = "startSearchWhenAppStarts";
    private static final boolean START_SEARCH_WHEN_APP_STARTS_DEFAULT = true;
    private static final String SP_START_SEARCH_WHEN_TRACKING_STARTS = "startSearchWhenTrackingStarts";
    private static final boolean START_SEARCH_WHEN_TRACKING_STARTS_DEFAULT = false;
    private static final String SP_START_SEARCH_WHEN_RESUME_FROM_PAUSED = "startSearchWhenResumeFromPaused";
    private static final boolean START_SEARCH_WHEN_RESUME_FROM_PAUSED_DEFAULT = true;
    private static final String SP_START_SEARCH_WHEN_NEW_LAP = "startSearchWhenNewLap";
    private static final boolean START_SEARCH_WHEN_NEW_LAP_DEFAULT = false;
    private static final String SP_START_SEARCH_WHEN_USER_CHANGES_SPORT = "startSearchWhenUserChangesSport";
    private static final boolean START_SEARCH_WHEN_USER_CHANGES_SPORT_DEFAULT = true;
    private static final String SP_CHANGE_SPORT_WHEN_DEVICE_GETS_LOST = "changeSportWhenDeviceGetsLost";
    private static final boolean CHANGE_SPORT_WHEN_DEVICE_GETS_LOST_DEFAULT = true;
    private static final String SP_SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES = "searchOnlyForSportSpecificDevices";
    private static final boolean SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES_DEFAULT = true;
    private static final String SP_UPLOAD_STRAVA_GPS = "uploadStravaGPS";
    private static final String SP_UPLOAD_STRAVA_ALTITUDE = "uploadStravaAltitude";
    private static final String SP_UPLOAD_STRAVA_HR = "uploadStravaHR";
    private static final String SP_UPLOAD_STRAVA_POWER = "uploadStravaPower";
    private static final String SP_UPLOAD_STRAVA_CADENCE = "uploadStravaCadence";
    private static final String SP_UPLOAD_STRAVA_RADAR_SUMMARY = "uploadStravaRadarSummary";
    private static final double DEFAULT_MIN_WALK_SPEED_mps = 0.1;
    private static final double DEFAULT_MAX_WALK_SPEED_mps = 2;
    private static final double DEFAULT_MAX_RUN_SPEED_mps = 4;
    private static final double DEFAULT_MAX_MTB_SPEED_mps = 5.5;
    protected static Context cAppContext;
    @NonNull
    protected static volatile TrackingMode cTrackingMode = TrackingMode.READY;
    private static final AtomicBoolean mManualPauseLock = new AtomicBoolean(false);
    private static final AtomicBoolean mIsAutoPaused = new AtomicBoolean(false);
    private static final AtomicBoolean mWasAutoPaused = new AtomicBoolean(false);
    private static final AtomicBoolean sIsStoppingWorkout = new AtomicBoolean(false);
    protected static volatile boolean cResumeFromCrash = false;
    private static SharedPreferences cSharedPreferences;
    private final IntentFilter mSearchingFinishedFilter = new IntentFilter(BANALService.SEARCHING_FINISHED_FOR_ALL_INTENT);
    private final IntentFilter mSearchingStartedFilter = new IntentFilter(BANALService.SEARCHING_STARTED_FOR_ONE_INTENT);
    private long mWorkoutID = -1;
    private static volatile long sActiveWorkoutId = -1;
    protected final BroadcastReceiver mTrackingStartedReceiver = new BroadcastReceiver() {
        public void onReceive(Context context, @NonNull Intent intent) {
            setWorkoutID(intent.getLongExtra(WorkoutSummariesDatabaseManager.WorkoutSummaries.WORKOUT_ID, -1));
        }
    };
    protected final BroadcastReceiver mTrackingStoppedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            trackingStopped();
        }
    };
    private NotificationManagerCompat mNotificationManager;
    private NotificationCompat.Builder mTrackingAndSearchingNotificationBuilder;
    @NonNull
    private String mNotificationSummary = "searching";
    private final DistanceFormatter mDistanceFormatter = new DistanceFormatter();
    private final TimeFormatter mTimeFormatter = new TimeFormatter();
    @Nullable
    private String mDeviceCurrentlySearchingFor = null;
    /***********************************************************************************************/

    public static boolean getDebug(boolean defaultVal) {
        return DEBUG && defaultVal;
    }

    protected final BroadcastReceiver mStartTrackingReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            startTracking();
        }
    };
    protected final BroadcastReceiver mStopTrackingReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            stopTracking();
        }
    };
    protected final BroadcastReceiver mPauseTrackingReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            boolean isAutoPause = (intent != null) && intent.getBooleanExtra(EXTRA_IS_AUTO_PAUSE, false);
            pauseTracking(isAutoPause);
        }
    };
    protected final BroadcastReceiver mResumeFromPaused = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            resumeFromPaused(intent != null && intent.getBooleanExtra(EXTRA_IS_AUTO_RESUME, false));
        }
    };
    private final BroadcastReceiver mSearchingFinishedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            notifySearchingFinished();
        }
    };
    private final BroadcastReceiver mSearchingStartedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, @NonNull Intent intent) {
            notifySearchingStartedFor(intent.getStringExtra(BANALService.DEVICE_NAME));
        }
    };

    public static boolean havePermission(@NonNull String permission) {
        Context context = cAppContext;
        if (context == null) {
            return false;
        }
        return ActivityCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean isAppInstalled(@NonNull String uri) {
        PackageManager pm = cAppContext.getPackageManager();
        try {
            pm.getPackageInfo(uri, PackageManager.GET_ACTIVITIES);
            if (DEBUG) Log.i(TAG, uri + " is installed");
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            if (DEBUG) Log.i(TAG, uri + " is NOT installed", e);
            return false;
        }
    }

    public static Context getAppContext() {
        return cAppContext;
    }

    @VisibleForTesting
    public static void setAppContextForTesting(Context context) {
        cAppContext = context;
    }

    @VisibleForTesting
    public static void setSharedPreferencesForTesting(SharedPreferences preferences) {
        cSharedPreferences = preferences;
    }

    public static boolean showInstallPlayServicesDialog() {
        return TrainingLegacyPrefsDelegate.showInstallPlayServicesDialog(
                cSharedPreferences, SP_PLAY_SERVICE_INSTALLATION_TRIES, MAX_PLAY_SERVICE_INSTALLATION_TRIES
        );
    }

    public static int getNumberOfSearchTries() {
        return cSharedPreferences.getInt(SP_NUMBER_OF_SEARCH_TRIES_INT, DEFAULT_NUMBER_OF_SEARCH_TRIES);
    }

    public static int getBtleSearchPeriodSec() {
        return TrainingLegacyPrefsDelegate.getBtleSearchPeriodSec(cSharedPreferences);
    }

    public static void setBtleSearchPeriodSec(int seconds) {
        TrainingLegacyPrefsDelegate.setBtleSearchPeriodSec(cSharedPreferences, seconds);
    }

    public static long getBtleSearchPeriodMs() {
        return (long) getBtleSearchPeriodSec() * 1000L;
    }

    public static boolean startSearchWhenAppStarts() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_START_SEARCH_WHEN_APP_STARTS, START_SEARCH_WHEN_APP_STARTS_DEFAULT);
    }

    public static boolean startSearchWhenTrackingStarts() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_START_SEARCH_WHEN_TRACKING_STARTS, START_SEARCH_WHEN_TRACKING_STARTS_DEFAULT);
    }

    public static boolean startSearchWhenResumeFromPaused() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_START_SEARCH_WHEN_RESUME_FROM_PAUSED, START_SEARCH_WHEN_RESUME_FROM_PAUSED_DEFAULT);
    }

    public static boolean startSearchWhenNewLap() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_START_SEARCH_WHEN_NEW_LAP, START_SEARCH_WHEN_NEW_LAP_DEFAULT);
    }

    public static boolean startSearchWhenUserChangesSport() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_START_SEARCH_WHEN_USER_CHANGES_SPORT, START_SEARCH_WHEN_USER_CHANGES_SPORT_DEFAULT);
    }

    public static boolean changeSportWhenDeviceGetsLost() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_CHANGE_SPORT_WHEN_DEVICE_GETS_LOST, CHANGE_SPORT_WHEN_DEVICE_GETS_LOST_DEFAULT);
    }

    public static boolean searchOnlyForSportSpecificDevices() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES, SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES_DEFAULT);
    }

    public static boolean checkANTInstallation() {
        return cSharedPreferences.getBoolean(SP_CHECK_ANT_INSTALLATION, true);
    }

    public static void setCheckANTInstallation(boolean value) {
        cSharedPreferences.edit().putBoolean(SP_CHECK_ANT_INSTALLATION, value).apply();
    }

    public static boolean trackLocation() {
        return TrainingLegacyPrefsDelegate.trackLocation(getAppContext());
    }

    private static MyUnits sTestUnit = null;

    @androidx.annotation.VisibleForTesting
    public static void setUnitForTesting(@androidx.annotation.Nullable MyUnits unit) {
        sTestUnit = unit;
    }

    @NonNull
    public static MyUnits getUnit() {
        if (sTestUnit != null) {
            return sTestUnit;
        }
        if (cSharedPreferences == null) {
            return MyUnits.METRIC;
        }
        return EnumUtils.safeValueOf(MyUnits.class, cSharedPreferences.getString(SP_UNITS, MyUnits.METRIC.name()), MyUnits.METRIC, TAG);
    }

    // -- Display options
    @NonNull
    public static Set<String> getDefaultDisplayOptions() {
        return DEFAULT_DISPLAY_OPTIONS;
    }

    @NonNull
    public static Set<String> getDisplayOptions() {
        Set<String> options = cSharedPreferences.getStringSet(SP_DISPLAY_OPTIONS, DEFAULT_DISPLAY_OPTIONS);
        return options != null ? options : DEFAULT_DISPLAY_OPTIONS;
    }

    public static void setDisplayOptions(@NonNull Set<String> options) {
        cSharedPreferences.edit().putStringSet(SP_DISPLAY_OPTIONS, new HashSet<>(options)).apply();
    }

    public static boolean forcePortrait() {
        return getDisplayOptions().contains("forcePortrait");
    }

    public static boolean keepScreenOn() {
        return getDisplayOptions().contains("keepScreenOn");
    }

    public static boolean NoUnlocking() {
        return getDisplayOptions().contains("noUnlocking");
    }

    public static boolean volumeKeysSwitchCockpitTabs() {
        return getDisplayOptions().contains("volumeKeysSwitchCockpitTabs");
    }

    @NonNull
    public static CockpitThemeMode getCockpitThemeMode() {
        String modeId = cSharedPreferences.getString(SP_COCKPIT_THEME_MODE, DEFAULT_COCKPIT_THEME_MODE);
        return CockpitThemeMode.Companion.fromId(modeId);
    }

    public static void setCockpitThemeMode(@NonNull CockpitThemeMode mode) {
        cSharedPreferences.edit().putString(SP_COCKPIT_THEME_MODE, mode.getId()).apply();
        notifyDisplaySettingsChanged();
    }

    public static final String SP_LIEBLINGSORT_COCKPIT_FEEDBACK = "lieblingsortCockpitFeedback";
    public static final boolean DEFAULT_LIEBLINGSORT_COCKPIT_FEEDBACK = true;

    public static boolean isLieblingsortCockpitFeedbackEnabled() {
        return cSharedPreferences.getBoolean(SP_LIEBLINGSORT_COCKPIT_FEEDBACK, DEFAULT_LIEBLINGSORT_COCKPIT_FEEDBACK);
    }

    public static void setLieblingsortCockpitFeedbackEnabled(boolean enabled) {
        cSharedPreferences.edit().putBoolean(SP_LIEBLINGSORT_COCKPIT_FEEDBACK, enabled).apply();
        notifyDisplaySettingsChanged();
    }

    public static final String SP_HRV_LAST_POSTURE = "hrvLastPosture";
    public static final String DEFAULT_HRV_LAST_POSTURE = "SUPINE";
    public static final String SP_HRV_PROTOCOL_HINT_DISMISSED = "hrvProtocolHintDismissed";

    public static boolean isHrvProtocolHintDismissed() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_HRV_PROTOCOL_HINT_DISMISSED, false);
    }

    public static void setHrvProtocolHintDismissed(boolean dismissed) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_HRV_PROTOCOL_HINT_DISMISSED, dismissed);
    }

    @NonNull
    public static String getLastHrvPosture() {
        return TrainingLegacyPrefsDelegate.getNonNullString(cSharedPreferences, SP_HRV_LAST_POSTURE, DEFAULT_HRV_LAST_POSTURE);
    }

    public static void setLastHrvPosture(@NonNull String posture) {
        TrainingLegacyPrefsDelegate.putString(cSharedPreferences, SP_HRV_LAST_POSTURE, posture);
    }

    public interface OnDisplaySettingsChangeListener {
        void onDisplaySettingsChanged();
    }
    private static final java.util.List<OnDisplaySettingsChangeListener> cDisplaySettingsChangeListeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void addDisplaySettingsChangeListener(@NonNull OnDisplaySettingsChangeListener listener) {
        if (!cDisplaySettingsChangeListeners.contains(listener)) {
            cDisplaySettingsChangeListeners.add(listener);
        }
    }

    public static void removeDisplaySettingsChangeListener(@NonNull OnDisplaySettingsChangeListener listener) {
        cDisplaySettingsChangeListeners.remove(listener);
    }

    public static void notifyDisplaySettingsChanged() {
        for (OnDisplaySettingsChangeListener listener : cDisplaySettingsChangeListeners) {
            listener.onDisplaySettingsChanged();
        }
    }

    public static final String SP_BATTERY_SAVER = "battery_saver";
    public static final boolean DEFAULT_BATTERY_SAVER = true;

    public static final String SP_DISPLAY_BRIGHTNESS_MODE = "display_brightness_mode";
    public static final String DEFAULT_DISPLAY_BRIGHTNESS_MODE = DisplayBrightnessMode.AUTO.getId();

    public static final String SP_CUSTOM_DISPLAY_BRIGHTNESS = "custom_display_brightness";
    public static final float DEFAULT_CUSTOM_DISPLAY_BRIGHTNESS = 0.30f;

    @NonNull
    public static DisplayBrightnessMode getDisplayBrightnessMode() {
        return TrainingLegacyPrefsDelegate.getDisplayBrightnessMode(cSharedPreferences);
    }

    public static void setDisplayBrightnessMode(@NonNull DisplayBrightnessMode mode) {
        TrainingLegacyPrefsDelegate.setDisplayBrightnessMode(cSharedPreferences, mode);
        notifyDisplaySettingsChanged();
    }

    public static float getCustomDisplayBrightness() {
        return TrainingLegacyPrefsDelegate.getFloat(
                cSharedPreferences,
                SP_CUSTOM_DISPLAY_BRIGHTNESS,
                DEFAULT_CUSTOM_DISPLAY_BRIGHTNESS
        );
    }

    public static void setCustomDisplayBrightness(float brightness) {
        TrainingLegacyPrefsDelegate.setCustomDisplayBrightness(cSharedPreferences, brightness);
        notifyDisplaySettingsChanged();
    }

    public static void setDisplayBrightnessSettings(@NonNull DisplayBrightnessMode mode, float customBrightness) {
        TrainingLegacyPrefsDelegate.setDisplayBrightnessSettings(cSharedPreferences, mode, customBrightness);
        notifyDisplaySettingsChanged();
    }

    public static boolean isBatterySaverEnabled() {
        return getDisplayBrightnessMode() == DisplayBrightnessMode.AUTO;
    }

    public static void setBatterySaverEnabled(boolean enabled) {
        setDisplayBrightnessMode(enabled ? DisplayBrightnessMode.AUTO : DisplayBrightnessMode.SYSTEM);
    }

    @NonNull
    public static String getAppName() {
        return cAppContext.getString(R.string.application_name);
    }

    public static double getMinWalkSpeed_UserUnits() {
        return TrainingLegacyPrefsDelegate.getSpeedUserUnits(cSharedPreferences, MIN_WALK_SPEED, DEFAULT_MIN_WALK_SPEED_mps);
    }

    public static double getMaxWalkSpeed_UserUnits() {
        return TrainingLegacyPrefsDelegate.getSpeedUserUnits(cSharedPreferences, MAX_WALK_SPEED, DEFAULT_MAX_WALK_SPEED_mps);
    }

    public static double getMaxRunSpeed_UserUnits() {
        return TrainingLegacyPrefsDelegate.getSpeedUserUnits(cSharedPreferences, MAX_RUN_SPEED, DEFAULT_MAX_RUN_SPEED_mps);
    }

    public static double getMaxMTBSpeed_UserUnits() {
        return TrainingLegacyPrefsDelegate.getSpeedUserUnits(cSharedPreferences, MAX_MTB_SPEED, DEFAULT_MAX_MTB_SPEED_mps);
    }

    public static double getMinWalkSpeed_mps() {
        return MyHelper.UserUnit2mps(getMinWalkSpeed_UserUnits());
    }

    // public void setTracking(boolean tracking) {	cTracking = tracking; }  // TODO: in TrackerService???

    public static double getMaxWalkSpeed_mps() {
        return MyHelper.UserUnit2mps(getMaxWalkSpeed_UserUnits());
    }

    public static double getMaxRunSpeed_mps() {
        return MyHelper.UserUnit2mps(getMaxRunSpeed_UserUnits());
    }

    public static double getMaxMTBSpeed_mps() {
        return MyHelper.UserUnit2mps(getMaxMTBSpeed_UserUnits());
    }

    public static double getMaxBikeSpeed_mps() {
        return 12.0;
    }

    // Dropbox helpers
    public static boolean uploadToDropbox() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_TO_DROPBOX, false);
    }
    public static void setUploadToDropbox(boolean value) {
        TrainingLegacyPrefsDelegate.setUploadToDropbox(cAppContext, cSharedPreferences, value);
    }
    public static boolean uploadWorkoutsToDropbox() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_UPLOAD_WORKOUTS_TO_DROPBOX, true);
    }
    public static void setUploadWorkoutsToDropbox(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_UPLOAD_WORKOUTS_TO_DROPBOX, value);
    }
    public static boolean uploadBackupToDropbox() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_UPLOAD_BACKUP_TO_DROPBOX, true);
    }
    public static void setUploadBackupToDropbox(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_UPLOAD_BACKUP_TO_DROPBOX, value);
    }
    public static boolean uploadToDropboxOnlyOnWifi() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_DROPBOX_ONLY_WIFI, true);
    }
    public static void setUploadToDropboxOnlyOnWifi(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_DROPBOX_ONLY_WIFI, value);
    }
    public static long getDropboxLastSyncTimestamp() {
        return TrainingLegacyPrefsDelegate.getLong(cSharedPreferences, SP_DROPBOX_LAST_SYNC, 0L);
    }
    public static void setDropboxLastSyncTimestamp(long timestamp) {
        TrainingLegacyPrefsDelegate.putLong(cSharedPreferences, SP_DROPBOX_LAST_SYNC, timestamp);
    }
    public static String getDropboxAccountEmail() {
        return cAppContext != null ? AuthCredentialsStore.getDropboxAccountEmail(cAppContext) : null;
    }
    public static void setDropboxAccountEmail(String email) {
        if (cAppContext != null) {
            AuthCredentialsStore.storeDropboxAccountEmail(cAppContext, email);
        }
    }
    public static void storeDropboxCredential(DbxCredential dbxCredential) {
        TrainingLegacyPrefsDelegate.storeDropboxCredential(cAppContext, cSharedPreferences, dbxCredential);
    }
    public static DbxCredential readDropboxCredential() {
        return TrainingLegacyPrefsDelegate.readDropboxCredential(cAppContext, cSharedPreferences);
    }
    public static void deleteDropboxCredential() {
        TrainingLegacyPrefsDelegate.deleteDropboxCredential(cAppContext, cSharedPreferences);
    }

    // Google Drive helpers
    public static boolean uploadToGoogleDrive() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_TO_GOOGLE_DRIVE, false);
    }
    public static void setUploadToGoogleDrive(boolean value) {
        TrainingLegacyPrefsDelegate.setUploadToGoogleDrive(cAppContext, cSharedPreferences, value);
    }
    public static boolean uploadWorkoutsToGoogleDrive() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_UPLOAD_WORKOUTS_TO_GOOGLE_DRIVE, true);
    }
    public static void setUploadWorkoutsToGoogleDrive(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_UPLOAD_WORKOUTS_TO_GOOGLE_DRIVE, value);
    }
    public static boolean uploadBackupToGoogleDrive() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true);
    }
    public static void setUploadBackupToGoogleDrive(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, value);
    }
    public static boolean uploadToGoogleDriveOnlyOnWifi() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_GOOGLE_DRIVE_ONLY_WIFI, true);
    }
    public static void setUploadToGoogleDriveOnlyOnWifi(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_GOOGLE_DRIVE_ONLY_WIFI, value);
    }
    public static void storeGoogleDriveCredential(String email, String token) {
        TrainingLegacyPrefsDelegate.storeGoogleDriveCredential(cAppContext, cSharedPreferences, email, token);
    }
    public static String getGoogleDriveAccountEmail() {
        return TrainingLegacyPrefsDelegate.getGoogleDriveAccountEmail(cAppContext, cSharedPreferences);
    }
    public static String getGoogleDriveAuthToken() {
        return TrainingLegacyPrefsDelegate.getGoogleDriveAuthToken(cAppContext, cSharedPreferences);
    }
    public static void deleteGoogleDriveCredential() {
        TrainingLegacyPrefsDelegate.deleteGoogleDriveCredential(cAppContext, cSharedPreferences);
    }
    public static long getGoogleDriveLastSyncTimestamp() {
        return TrainingLegacyPrefsDelegate.getLong(cSharedPreferences, SP_GOOGLE_DRIVE_LAST_SYNC, 0L);
    }
    public static void setGoogleDriveLastSyncTimestamp(long timestamp) {
        TrainingLegacyPrefsDelegate.putLong(cSharedPreferences, SP_GOOGLE_DRIVE_LAST_SYNC, timestamp);
    }
    public static String getGoogleDriveLastSyncStatus() {
        return TrainingLegacyPrefsDelegate.getString(cSharedPreferences, SP_GOOGLE_DRIVE_LAST_SYNC_STATUS, null);
    }
    public static void setGoogleDriveLastSyncStatus(String status) {
        TrainingLegacyPrefsDelegate.putString(cSharedPreferences, SP_GOOGLE_DRIVE_LAST_SYNC_STATUS, status);
    }

    // Health Connect & HRV Import helpers (ATT-3052 / ATT-4981)
    public static boolean syncToHealthConnect() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_SYNC_TO_HEALTH_CONNECT, false);
    }
    public static void setSyncToHealthConnect(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_SYNC_TO_HEALTH_CONNECT, value);
    }
    public static long getHealthConnectLastSyncTimestamp() {
        return TrainingLegacyPrefsDelegate.getLong(cSharedPreferences, SP_HEALTH_CONNECT_LAST_SYNC, 0L);
    }
    public static void setHealthConnectLastSyncTimestamp(long timestamp) {
        TrainingLegacyPrefsDelegate.putLong(cSharedPreferences, SP_HEALTH_CONNECT_LAST_SYNC, timestamp);
    }
    public static boolean isHealthConnectHrvImportEnabled() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_IMPORT_HRV_FROM_HEALTH_CONNECT, false);
    }
    public static void setHealthConnectHrvImportEnabled(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_IMPORT_HRV_FROM_HEALTH_CONNECT, value);
    }

    // Cloud Auto-Import helpers (ATT-7748 / REQ-MIG-052)
    public static boolean isAutoImportEnabled() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_AUTO_IMPORT_ENABLED, false);
    }
    public static void setAutoImportEnabled(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_AUTO_IMPORT_ENABLED, value);
    }
    public static boolean isAutoImportDropboxEnabled() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_AUTO_IMPORT_DROPBOX, false);
    }
    public static void setAutoImportDropboxEnabled(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_AUTO_IMPORT_DROPBOX, value);
    }
    public static boolean isAutoImportGoogleDriveEnabled() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_AUTO_IMPORT_GOOGLE_DRIVE, false);
    }
    public static void setAutoImportGoogleDriveEnabled(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_AUTO_IMPORT_GOOGLE_DRIVE, value);
    }
    @NonNull
    public static String getAutoImportFormat() {
        return TrainingLegacyPrefsDelegate.getNonNullString(cSharedPreferences, SP_AUTO_IMPORT_FORMAT, "fit");
    }
    public static void setAutoImportFormat(@Nullable String format) {
        TrainingLegacyPrefsDelegate.setAutoImportFormat(cAppContext, cSharedPreferences, format);
    }
    public static boolean isSyncImportedWorkoutsToHealthConnect() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_SYNC_IMPORTED_WORKOUTS_TO_HEALTH_CONNECT, false);
    }
    public static void setSyncImportedWorkoutsToHealthConnect(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_SYNC_IMPORTED_WORKOUTS_TO_HEALTH_CONNECT, value);
    }
    public static long getAutoImportLastSyncTime() {
        return TrainingLegacyPrefsDelegate.getLong(cSharedPreferences, SP_AUTO_IMPORT_LAST_SYNC_TIME, 0L);
    }
    public static void setAutoImportLastSyncTime(long timestamp) {
        TrainingLegacyPrefsDelegate.putLong(cSharedPreferences, SP_AUTO_IMPORT_LAST_SYNC_TIME, timestamp);
    }
    @NonNull
    public static String getAutoImportLastSyncResult() {
        return TrainingLegacyPrefsDelegate.getNonNullString(cSharedPreferences, SP_AUTO_IMPORT_LAST_SYNC_RESULT, "");
    }
    public static void setAutoImportLastSyncResult(@Nullable String result) {
        TrainingLegacyPrefsDelegate.putString(cSharedPreferences, SP_AUTO_IMPORT_LAST_SYNC_RESULT, result != null ? result : "");
    }

    // Strava helpers
    public static boolean uploadToStrava() {
        return getStravaAccessToken() != null;
    }
    public static boolean hasStravaAccessToken() {
        return getStravaAccessToken() != null;
    }
    public static void setUploadToStrava(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_UPLOAD_TO_STRAVA, value);
    }
    public static boolean uploadImportedWorkoutsToStrava() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_IMPORT_TCX_UPLOAD_TO_STRAVA, false);
    }
    public static void setUploadImportedWorkoutsToStrava(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_IMPORT_TCX_UPLOAD_TO_STRAVA, value);
    }
    @Nullable
    public static String getStravaAccessToken() {
        return TrainingLegacyPrefsDelegate.getStravaAccessToken(cAppContext, cSharedPreferences);
    }
    public static void setStravaAccessToken(String token) {
        TrainingLegacyPrefsDelegate.setStravaAccessToken(cAppContext, cSharedPreferences, token);
    }
    public static void setStravaRefreshToken(String refreshToken) {
        TrainingLegacyPrefsDelegate.setStravaRefreshToken(cAppContext, cSharedPreferences, refreshToken);
    }
    @Nullable
    public static String getStravaRefreshToken() {
        return TrainingLegacyPrefsDelegate.getStravaRefreshToken(cAppContext, cSharedPreferences);
    }
    public static void setStravaTokenExpiresAt(int expiresAt) {
        TrainingLegacyPrefsDelegate.setStravaTokenExpiresAt(cAppContext, cSharedPreferences, expiresAt);
    }
    public static int getStravaTokenExpiresAt() {
        return TrainingLegacyPrefsDelegate.getStravaTokenExpiresAt(cAppContext, cSharedPreferences);
    }
    public static void deleteStravaToken() {
        if (DEBUG) Log.i(TAG, "deleteStravaToken");
        TrainingLegacyPrefsDelegate.deleteStravaToken(cAppContext, cSharedPreferences);
        if (DEBUG) Log.i(TAG, "end of deleteStravaToken");
    }
    public static boolean isStravaDemoMode() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_STRAVA_DEMO_MODE, false);
    }
    public static boolean isStravaSubscriber() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_STRAVA_IS_SUBSCRIBER, false);
    }
    public static void setStravaSubscriber(boolean isSubscriber) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_STRAVA_IS_SUBSCRIBER, isSubscriber);
    }
    public static void injectMockStravaAccount() {
        TrainingLegacyPrefsDelegate.injectMockStravaAccount(cAppContext, cSharedPreferences);
    }

    // Cluster tuning lookups
    public static float getClusterTolEndpoints() {
        return TrainingLegacyPrefsDelegate.getClusterTolEndpoints(cAppContext, cSharedPreferences);
    }
    public static float getClusterTolApex() {
        return TrainingLegacyPrefsDelegate.getClusterTolApex(cAppContext, cSharedPreferences);
    }
    public static float getClusterTolDistance() {
        return TrainingLegacyPrefsDelegate.getClusterTolDistance(cAppContext, cSharedPreferences);
    }
    public static boolean useSportTypeForClustering() {
        return TrainingLegacyPrefsDelegate.useSportTypeForClustering(cAppContext, cSharedPreferences);
    }
    public static boolean useAltitudePosForClustering() {
        return TrainingLegacyPrefsDelegate.useAltitudePosForClustering(cAppContext, cSharedPreferences);
    }
    public static float getClusterTolAltitudePos() {
        return TrainingLegacyPrefsDelegate.getClusterTolAltitudePos(cAppContext, cSharedPreferences);
    }
    public static float getClusterScoreThreshold() {
        return TrainingLegacyPrefsDelegate.getClusterScoreThreshold(cAppContext, cSharedPreferences);
    }
    public static boolean askOnNewClusterDuringImport() {
        return TrainingLegacyPrefsDelegate.askOnNewClusterDuringImport(cAppContext, cSharedPreferences);
    }

    // Strava sync schedule helpers
    @NonNull
    public static String getLastUpdateTimeOfStravaEquipment() {
        return TrainingLegacyPrefsDelegate.getStravaLastUpdateTime(cAppContext, cSharedPreferences, StravaSyncPref.EQUIPMENT);
    }
    public static void setLastUpdateTimeOfStravaEquipment(String updateTime) {
        TrainingLegacyPrefsDelegate.setStravaLastUpdateTime(cSharedPreferences, StravaSyncPref.EQUIPMENT, updateTime);
    }
    public static boolean isAutomatedStravaEquipmentSyncEnabled() {
        return TrainingLegacyPrefsDelegate.isAutomatedStravaSyncEnabled(cSharedPreferences, StravaSyncPref.EQUIPMENT);
    }
    public static void setAutomatedStravaEquipmentSyncEnabled(boolean enabled) {
        TrainingLegacyPrefsDelegate.setAutomatedStravaSyncEnabled(cSharedPreferences, StravaSyncPref.EQUIPMENT, enabled);
    }
    @NonNull
    public static String getStravaEquipmentSyncIntervalDays() {
        return TrainingLegacyPrefsDelegate.getStravaSyncIntervalDays(cSharedPreferences, StravaSyncPref.EQUIPMENT);
    }
    public static void setStravaEquipmentSyncIntervalDays(String intervalDays) {
        TrainingLegacyPrefsDelegate.setStravaSyncIntervalDays(cSharedPreferences, StravaSyncPref.EQUIPMENT, intervalDays);
    }
    @NonNull
    public static String getLastUpdateTimeOfStravaRoutes() {
        return TrainingLegacyPrefsDelegate.getStravaLastUpdateTime(cAppContext, cSharedPreferences, StravaSyncPref.ROUTES);
    }
    public static void setLastUpdateTimeOfStravaRoutes(String updateTime) {
        TrainingLegacyPrefsDelegate.setStravaLastUpdateTime(cSharedPreferences, StravaSyncPref.ROUTES, updateTime);
    }
    public static boolean isAutomatedStravaRoutesSyncEnabled() {
        return TrainingLegacyPrefsDelegate.isAutomatedStravaSyncEnabled(cSharedPreferences, StravaSyncPref.ROUTES);
    }
    public static void setAutomatedStravaRoutesSyncEnabled(boolean enabled) {
        TrainingLegacyPrefsDelegate.setAutomatedStravaSyncEnabled(cSharedPreferences, StravaSyncPref.ROUTES, enabled);
    }
    @NonNull
    public static String getStravaRoutesSyncIntervalDays() {
        return TrainingLegacyPrefsDelegate.getStravaSyncIntervalDays(cSharedPreferences, StravaSyncPref.ROUTES);
    }
    public static void setStravaRoutesSyncIntervalDays(String intervalDays) {
        TrainingLegacyPrefsDelegate.setStravaSyncIntervalDays(cSharedPreferences, StravaSyncPref.ROUTES, intervalDays);
    }
    @NonNull
    public static String getLastUpdateTimeOfStravaSegments() {
        return TrainingLegacyPrefsDelegate.getStravaLastUpdateTime(cAppContext, cSharedPreferences, StravaSyncPref.SEGMENTS);
    }
    public static void setLastUpdateTimeOfStravaSegments(String updateTime) {
        TrainingLegacyPrefsDelegate.setStravaLastUpdateTime(cSharedPreferences, StravaSyncPref.SEGMENTS, updateTime);
    }
    public static boolean isAutomatedStravaSegmentsSyncEnabled() {
        return TrainingLegacyPrefsDelegate.isAutomatedStravaSyncEnabled(cSharedPreferences, StravaSyncPref.SEGMENTS);
    }
    public static void setAutomatedStravaSegmentsSyncEnabled(boolean enabled) {
        TrainingLegacyPrefsDelegate.setAutomatedStravaSyncEnabled(cSharedPreferences, StravaSyncPref.SEGMENTS, enabled);
    }
    @NonNull
    public static String getStravaSegmentsSyncIntervalDays() {
        return TrainingLegacyPrefsDelegate.getStravaSyncIntervalDays(cSharedPreferences, StravaSyncPref.SEGMENTS);
    }
    public static void setStravaSegmentsSyncIntervalDays(String intervalDays) {
        TrainingLegacyPrefsDelegate.setStravaSyncIntervalDays(cSharedPreferences, StravaSyncPref.SEGMENTS, intervalDays);
    }
    public static int getStravaAthleteId() {
        return TrainingLegacyPrefsDelegate.getStravaAthleteId(cAppContext, cSharedPreferences);
    }
    public static void setStravaAthleteId(int stravaAthleteId) {
        TrainingLegacyPrefsDelegate.setStravaAthleteId(cAppContext, cSharedPreferences, stravaAthleteId);
    }
    public static boolean uploadStravaGPS() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_GPS, true);
    }
    public static boolean uploadStravaAltitude() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_ALTITUDE, true);
    }
    public static boolean uploadStravaHR() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_HR, true);
    }
    public static boolean uploadStravaPower() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_POWER, true);
    }
    public static boolean uploadStravaCadence() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_CADENCE, true);
    }
    public static boolean uploadStravaRadarSummary() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_RADAR_SUMMARY, false);
    }
    public static void setUploadStravaRadarSummary(boolean enabled) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_UPLOAD_STRAVA_RADAR_SUMMARY, enabled);
    }
    @Deprecated
    public static boolean defaultToPrivate() {
        return false;
    }

    // File exports
    public static boolean exportToTCX() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_EXPORT_TCX, true);
    }
    public static void setExportToTCX(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_EXPORT_TCX, value);
    }
    public static boolean exportToGPX() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_EXPORT_GPX, false);
    }
    public static void setExportToGPX(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_EXPORT_GPX, value);
    }
    public static boolean exportToCSV() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_EXPORT_CSV, false);
    }
    public static void setExportToCSV(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_EXPORT_CSV, value);
    }
    public static boolean exportToGCJson() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_EXPORT_GC_JSON, false);
    }
    public static void setExportToGCJson(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_EXPORT_GC_JSON, value);
    }
    public static boolean exportToFIT() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_EXPORT_FIT, false);
    }
    public static void setExportToFIT(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_EXPORT_FIT, value);
    }
    public static boolean exportToRawSensor() {
        return TrainingLegacyPrefsDelegate.getBoolean(cSharedPreferences, SP_EXPORT_RAW_SENSOR, false);
    }
    public static void setExportToRawSensor(boolean value) {
        TrainingLegacyPrefsDelegate.putBoolean(cSharedPreferences, SP_EXPORT_RAW_SENSOR, value);
    }
    public static boolean exportToFile(@NonNull FileFormat fileFormat) {
        return TrainingLegacyPrefsDelegate.exportToFile(fileFormat);
    }
    public static boolean uploadToCommunity(@NonNull FileFormat fileFormat) {
        return TrainingLegacyPrefsDelegate.uploadToCommunity(fileFormat);
    }

    /***********************************************************************************************/

    public static boolean isPaused() {
        return cTrackingMode != TrackingMode.TRACKING;
    }

    public static boolean isManualPauseLocked() {
        return mManualPauseLock.get();
    }

    public static void setManualPauseLock(boolean locked, Context context) {
        mManualPauseLock.set(locked);
        SharedPreferences prefs = cSharedPreferences != null ? cSharedPreferences
                : (context != null ? PreferenceManager.getDefaultSharedPreferences(context) : null);
        if (prefs != null) {
            prefs.edit()
                    .putBoolean(SP_MANUAL_PAUSE_LOCK, locked)
                    .apply();
        }
    }

    public static boolean isAutoPaused() {
        return mIsAutoPaused.get();
    }

    /**
     * Returns true if the most recent resumption to {@link TrackingMode#TRACKING} originated
     * from an auto-pause state (REQ-UI-163).
     */
    public static boolean wasAutoPaused() {
        return mWasAutoPaused.get();
    }

    public static void setAutoPaused(boolean autoPaused, Context context) {
        mIsAutoPaused.set(autoPaused);
        SharedPreferences prefs = cSharedPreferences != null ? cSharedPreferences
                : (context != null ? PreferenceManager.getDefaultSharedPreferences(context) : null);
        if (prefs != null) {
            prefs.edit()
                    .putBoolean(SP_IS_AUTO_PAUSED, autoPaused)
                    .apply();
        }
    }

    public static boolean isRecordingSuspended() {
        return isPaused() || isAutoPaused();
    }

    public static boolean isTracking() {
        return cTrackingMode != TrackingMode.READY;
    }  // correct?

    public static long getActiveWorkoutID() {
        return sActiveWorkoutId;
    }

    public static boolean isActivelyTracked(long workoutId) {
        return isTracking() && workoutId > 0 && workoutId == sActiveWorkoutId;
    }

    public static void setActiveWorkoutIdForTesting(long workoutId) {
        sActiveWorkoutId = workoutId;
    }

    public static void setTrackingModeForTesting(@NonNull TrackingMode trackingMode) {
        cTrackingMode = trackingMode;
    }

    @NonNull
    public static TrackingMode getTrackingMode() {
        return cTrackingMode;
    }

    public static void setResumeFromCrash(boolean resumeFromCrash) {
        cResumeFromCrash = resumeFromCrash;
    }

    public static boolean isResumeFromCrash() {
        return cResumeFromCrash;
    }

    private static boolean sWorkManagerAvailable = false;

    public static boolean isWorkManagerAvailable() {
        return sWorkManagerAvailable;
    }

    public static void setWorkManagerAvailableForTesting(boolean available) {
        sWorkManagerAvailable = available;
    }

    private void initWorkManager() {
        sWorkManagerAvailable = AppBootstrapCoordinator.initWorkManager(this);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (DEBUG) Log.i(TAG, "onCreate");

        cAppContext = getApplicationContext();

        PreferenceManager.setDefaultValues(this, R.xml.prefs_search, false);
        PreferenceManager.setDefaultValues(this, R.xml.prefs_strava, false);
        PreferenceManager.setDefaultValues(this, R.xml.prefs_dropbox, false);
        cSharedPreferences = PreferenceManager.getDefaultSharedPreferences(this);
        mManualPauseLock.set(cSharedPreferences.getBoolean(SP_MANUAL_PAUSE_LOCK, false));
        mIsAutoPaused.set(cSharedPreferences.getBoolean(SP_IS_AUTO_PAUSED, false));

        AppBootstrapCoordinator.initializeCoreComponents(this);

        initWorkManager();
        AppBootstrapCoordinator.scheduleBackgroundWorkers(this, sWorkManagerAvailable);

        mNotificationSummary = getString(R.string.searching);
        AppBootstrapCoordinator.createNotificationChannels(this);
        mNotificationManager = NotificationManagerCompat.from(this);
        mTrackingAndSearchingNotificationBuilder = getNewNotificationBuilder();
        addActionsToNotificationBuilder();

        registerTrackingReceivers();
        AppBootstrapCoordinator.initializeDeferredSubsystems(this, cSharedPreferences);
    }

    private void registerTrackingReceivers() {
        ContextCompat.registerReceiver(this, mSearchingFinishedReceiver, mSearchingFinishedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mSearchingStartedReceiver, mSearchingStartedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mStartTrackingReceiver, new IntentFilter(REQUEST_START_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mTrackingStartedReceiver, new IntentFilter(TrackerService.TRACKING_STARTED_INTENT), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mStopTrackingReceiver, new IntentFilter(REQUEST_STOP_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mTrackingStoppedReceiver, new IntentFilter(TrackerService.TRACKING_FINISHED_INTENT), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mPauseTrackingReceiver, new IntentFilter(REQUEST_PAUSE_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mResumeFromPaused, new IntentFilter(REQUEST_RESUME_FROM_PAUSED), ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    /** Executes one-time resumable workout cluster history migration when pending (`REQ-STB-062.3`). */
    @VisibleForTesting
    protected boolean executeWorkoutClusterMigrationIfPending() {
        return AppBootstrapCoordinator.executeWorkoutClusterMigrationIfPending(this, cSharedPreferences);
    }

    @NonNull
    protected NotificationCompat.Builder getNewNotificationBuilder() {
        return AppBootstrapCoordinator.buildTrackingNotificationBuilder(this);
    }

    @SuppressLint("RestrictedApi")
    protected void addActionsToNotificationBuilder() {
        if (DEBUG) Log.i(TAG, "addActionsToNotificationBuilder");
        AppBootstrapCoordinator.populateTrackingNotificationActions(
                this, mTrackingAndSearchingNotificationBuilder, BANALService.isSearching(), isPaused()
        );
    }

    public void updateTimeAndDistanceToNotification(@Nullable SensorData<Integer> time, @Nullable SensorData<Number> distance, String sportType) {
        if (!isTracking()) {
            return;
        }
        if (DEBUG) Log.i(TAG, "updateTimeAndDistanceToNotification(" + time + ", " + distance);
        if (mNotificationManager.areNotificationsEnabled()) {
            String sTime = mTimeFormatter.format_with_units(time == null ? null : time.getValue());
            String sDistance = mDistanceFormatter.format_with_units(distance == null ? null : distance.getValue());
            mTrackingAndSearchingNotificationBuilder.setStyle(new NotificationCompat.BigTextStyle()
                    .bigText(getString(R.string.tracking_details_format, mNotificationSummary, sDistance, sportType, sTime)));
            mNotificationManager.notify(TRACKING_NOTIFICATION_ID, mTrackingAndSearchingNotificationBuilder.build());
        }
    }

    private void updateNotificationSummary() {
        mNotificationSummary = AppBootstrapCoordinator.resolveNotificationSummary(this, mDeviceCurrentlySearchingFor, isPaused());
        mTrackingAndSearchingNotificationBuilder.setContentText(mNotificationSummary);
    }

    /***********************************************************************************************/
    /* Worker methods for handling tracking                                                        */
    private void notifySearchingStartedFor(String deviceName) {
        mDeviceCurrentlySearchingFor = deviceName;
        updateNotificationSummary();

        if (isTracking()) {
            addActionsToNotificationBuilder();
            // showNotification();
        }
    }

    private void notifySearchingFinished() {
        mDeviceCurrentlySearchingFor = null;
        updateNotificationSummary();

        if (isTracking()) {
            addActionsToNotificationBuilder();
            //  showNotification();
        }
    }

    /**
     * only used in emulated environment, never in real life!
     */
    @Override
    public void onTerminate() {
        super.onTerminate();
        if (DEBUG) Log.i(TAG, "onTerminated");

        LifecycleUtils.safeUnregisterReceiver(this, mStopTrackingReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(this, mStartTrackingReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(this, mTrackingStartedReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(this, mTrackingStoppedReceiver, TAG);

        LifecycleUtils.safeUnregisterReceiver(this, mSearchingFinishedReceiver, TAG);
        LifecycleUtils.safeUnregisterReceiver(this, mSearchingStartedReceiver, TAG);

    }

    @NonNull
    public Notification getSearchingAndTrackingNotification() {
        return mTrackingAndSearchingNotificationBuilder.build();
    }

    public long getWorkoutID() {
        return mWorkoutID;
    }

    public void setWorkoutID(long workoutID) {
        mWorkoutID = workoutID;
        sActiveWorkoutId = workoutID;
    }

    public void setTracking() {
        mWasAutoPaused.set(false);
        cTrackingMode = TrackingMode.TRACKING;
        com.atrainingtracker.banalservice.devices.radar.RadarLightController.onWorkoutResumed(this);
        notifyTrackingStateChanged();
    }


    /***********************************************************************************************/
    /*  Broadcast Receivers for handling the tracking state                                        */
    protected void startTracking() {
        sIsStoppingWorkout.set(false);
        mWasAutoPaused.set(false);
        // ATT-3045: Ensure location devices are checked/initialized defensively when starting tracking
        BANALService.checkOrInitializeLocationDevices();

        if (!cResumeFromCrash) {
            sendBroadcast(createResetAccumulatorsIntent(this, false));
            BANALServiceRepository.Companion.getInstance(this).clearBreadcrumbs();
            BANALServiceRepository.Companion.getInstance(this).discardPendingItpmsSnapshot();
        }

        if (startSearchWhenTrackingStarts()) {
            sendBroadcast(new Intent(REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .setPackage(getPackageName()));
        }

        Intent intent = new Intent(this, TrackerService.class);
        if (cResumeFromCrash) {
            intent.putExtra(TrackerService.START_TYPE, TrackerService.StartType.RESUME_BY_USER.name());
            cResumeFromCrash = false;
        } else {
            intent.putExtra(TrackerService.START_TYPE, TrackerService.StartType.START_NORMAL.name());
        }
        try {
            ContextCompat.startForegroundService(this, intent);
            TrackerService.markForegroundStartRequested();
            if (AppBootstrapCoordinator.shouldStartInAutoPause(this)) {
                pauseTracking(true);
            } else {
                cTrackingMode = TrackingMode.TRACKING;
                notifyTrackingStateChanged();
            }
        } catch (IllegalStateException | SecurityException e) {
            Log.e(TAG, "Failed to start TrackerService: app in background or permission denied: " + e.getMessage(), e);
            cTrackingMode = TrackingMode.READY;
            notifyTrackingStateChanged();
            TrackerService.showTrackingInterruptedNotification(this);
        }
    }

    /**
     * Pauses the active tracking session without splitting or creating laps.
     *
     * <p>Functional Description: Transitions the tracking state to {@link TrackingMode#PAUSED}
     * and notifies registered listeners. Accumulators in {@code BANALService} and {@code ClockDevice}
     * halt metric accumulation via {@link #isPaused()}.
     *
     * <p>Implementation Logic: In accordance with {@code REQ-TRK-002}, pausing is an interruption
     * of tracking rather than an athletic lap split. No {@link #REQUEST_NEW_LAP} broadcast is sent,
     * ensuring the active lap remains open across pauses.
     */
    public void pauseTracking() {
        pauseTracking(false);
    }

    public void pauseTracking(boolean isAutoPause) {
        if (DEBUG) Log.d(TAG, "pause tracking (isAutoPause=" + isAutoPause + ")");

        mWasAutoPaused.set(false);

        if (isAutoPause) {
            setAutoPaused(true, this);
        } else {
            setManualPauseLock(true, this);
            setAutoPaused(false, this);
        }

        cTrackingMode = TrackingMode.PAUSED;
        com.atrainingtracker.banalservice.devices.radar.RadarLightController.onWorkoutPaused();
        notifyTrackingStateChanged();
    }

    /**
     * Resumes an active tracking session from a paused state.
     *
     * <p>Functional Description: Re-engages active tracking, triggers device discovery if configured,
     * transitions the state to {@link TrackingMode#TRACKING}, and notifies registered observers.
     *
     * <p>Implementation Logic: In accordance with {@code REQ-TRK-002}, resuming continues the
     * active lap seamlessly without sending {@link #REQUEST_NEW_LAP}.
     */
    public void resumeFromPaused() {
        resumeFromPaused(false);
    }

    public void resumeFromPaused(boolean isAutoResume) {
        if (DEBUG) Log.d(TAG, "resume tracking (auto=" + isAutoResume + ")");

        boolean wasAuto = isAutoResume || mIsAutoPaused.get();
        mWasAutoPaused.set(wasAuto);

        setManualPauseLock(false, this);
        setAutoPaused(false, this);
        if (!isAutoResume) {
            TrackerService.notifyManualResume();
        }

        if (!wasAuto && TrainingApplication.startSearchWhenResumeFromPaused()) {
            sendBroadcast(new Intent(REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .setAction(REQUEST_START_SEARCH_FOR_PAIRED_DEVICES).setPackage(getPackageName()));
        }

        cTrackingMode = TrackingMode.TRACKING;
        com.atrainingtracker.banalservice.devices.radar.RadarLightController.onWorkoutResumed(this);
        notifyTrackingStateChanged();
    }

    private static void resetPauseLocks(@Nullable Context context) {
        mWasAutoPaused.set(false);
        setManualPauseLock(false, context);
        setAutoPaused(false, context);
    }

    private static Intent createResetAccumulatorsIntent(@NonNull Context context, boolean clearUserSportSelection) {
        Intent intent = new Intent(BANALService.RESET_ACCUMULATORS_INTENT)
                .setAction(BANALService.RESET_ACCUMULATORS_INTENT)
                .setPackage(context.getPackageName());
        if (clearUserSportSelection) {
            intent.putExtra(BANALService.EXTRA_CLEAR_USER_SPORT_SELECTION, true);
        }
        return intent;
    }

    private static void resetActiveTrackingState(
            @Nullable Context context,
            boolean broadcastResetAccumulators,
            boolean discardPendingItpmsSnapshot) {
        cTrackingMode = TrackingMode.READY;
        sActiveWorkoutId = -1;
        if (context != null) {
            if (broadcastResetAccumulators) {
                context.sendBroadcast(createResetAccumulatorsIntent(context, true));
            }
            BANALServiceRepository.Companion.getInstance(context).clearBreadcrumbs();
            if (discardPendingItpmsSnapshot) {
                BANALServiceRepository.Companion.getInstance(context).discardPendingItpmsSnapshot();
            }
        }
    }

    protected void stopTracking() {
        resetPauseLocks(this);

        com.atrainingtracker.banalservice.devices.radar.RadarSnoozeController.reset();

        final boolean trackerWasRunning = TrackerService.isRunning();
        sIsStoppingWorkout.set(trackerWasRunning);
        if (trackerWasRunning) {
            Intent stopIntent = new Intent(this, TrackerService.class);
            stopIntent.setAction(TrackerService.ACTION_STOP);
            LifecycleUtils.safeStartService(this, stopIntent, TAG);
        } else {
            com.atrainingtracker.banalservice.devices.radar.RadarLightController.onWorkoutStopped(this);
            if (!TrackerService.requestStopIfForegroundStartPending()) {
                stopService(new Intent(this, TrackerService.class));
            }
        }

        resetActiveTrackingState(this, !trackerWasRunning, !trackerWasRunning);
        notifyTrackingStateChanged();
    }

    /**
     * Resets the static tracking state flags ({@link #cTrackingMode}, {@link #mManualPauseLock},
     * {@link #mIsAutoPaused}, and {@link #sActiveWorkoutId}) to their idle defaults when
     * asynchronous workout initialization aborts before tracking can begin ({@code REQ-TRK-033.3}).
     *
     * <p>Threading: Safe to invoke from any thread; all mutated fields are {@code volatile} or
     * backed by {@link AtomicBoolean}.
     */
    public static boolean isStoppingWorkout() {
        return sIsStoppingWorkout.get();
    }

    public static void markStoppingWorkoutRequested() {
        sIsStoppingWorkout.set(true);
    }

    public static void clearStoppingWorkoutState() {
        sIsStoppingWorkout.set(false);
    }

    public static void resetTrackingStateOnAbort() {
        sIsStoppingWorkout.set(false);
        resetPauseLocks(cAppContext);
        resetActiveTrackingState(cAppContext, true, true);
    }

    /**
     * Restores the application tracking state to {@link TrackingMode#READY}, clears pause locks,
     * cancels the active tracking notification, and broadcasts {@link #TRACKING_STATE_CHANGED}
     * when {@link TrackerService} aborts during asynchronous database initialization
     * ({@code REQ-TRK-033.3}).
     */
    public void onTrackingAborted() {
        sIsStoppingWorkout.set(false);
        BANALServiceRepository.onTrackingAbortedIfInitialized();
        if (DEBUG) Log.w(TAG, "onTrackingAborted: resetting tracking state to READY");
        resetPauseLocks(this);

        mWorkoutID = -1;

        if (mNotificationManager != null) {
            mNotificationManager.cancel(TRACKING_NOTIFICATION_ID);
        }

        resetActiveTrackingState(this, true, true);
        notifyTrackingStateChanged();
    }

    protected void trackingStopped() {
        sIsStoppingWorkout.set(false);
        // send broadcast to reset accumulators and release session-scoped sport lock (REQ-SEN-043.1)
        sendBroadcast(createResetAccumulatorsIntent(this, true));
        BANALServiceRepository banalRepo = BANALServiceRepository.Companion.getInstance(this);
        banalRepo.clearBreadcrumbs();
        banalRepo.onTrackingFinished();

        // start EditWorkoutActivity
        // startEditWorkoutActivity(mWorkoutID, true); // here, the EditWorkoutActivity shall show the details, extrema values and the map.
        // startEditWorkoutActivity(mWorkoutID, false); // although, the user might want to see the statistics as early as possible, showing them here leads to an inconsistency.  Thus, we deactivate this feature.
        WorkoutNavigationEvents.triggerEdit(mWorkoutID);
        mNotificationManager.cancel(TRACKING_NOTIFICATION_ID);
    }

    protected void notifyTrackingStateChanged() {
        if (DEBUG) Log.i(TAG, "notifyTrackingStateChanged");
        addActionsToNotificationBuilder();
        updateNotificationSummary();

        sendBroadcast(new Intent(TRACKING_STATE_CHANGED)
                .putExtra(EXTRA_WAS_AUTO_PAUSED, mWasAutoPaused.get())
                .setPackage(getPackageName()));
    }


    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        com.atrainingtracker.trainingtracker.ui.map.MapMemoryTrimHelper.trimMemory(level);
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        com.atrainingtracker.trainingtracker.ui.map.MapMemoryTrimHelper.onLowMemory();
    }
}