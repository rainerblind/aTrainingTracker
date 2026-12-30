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
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.preference.PreferenceManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import com.atrainingtracker.util.EnumUtils;
import com.atrainingtracker.util.LifecycleUtils;

import com.atrainingtracker.trainingtracker.ui.theme.CockpitThemeMode;
import com.atrainingtracker.trainingtracker.batterysaver.DisplayBrightnessMode;
import com.atrainingtracker.trainingtracker.batterysaver.DimmingLevel;

import android.util.Log;
import android.widget.Toast;

import com.atrainingtracker.BuildConfig;
import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.BANALService;
import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.banalservice.sensor.SensorData;
import com.atrainingtracker.trainingtracker.settings.SettingsDataStoreJavaHelper;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseConfig;
import com.atrainingtracker.trainingtracker.tracker.autopause.AutoPauseManager;
import com.atrainingtracker.banalservice.sensor.formater.DistanceFormatter;
import com.atrainingtracker.banalservice.sensor.formater.TimeFormatter;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;
import com.atrainingtracker.trainingtracker.activities.MainActivityWithNavigation;
import com.atrainingtracker.trainingtracker.exporter.FileFormat;
import com.atrainingtracker.trainingtracker.repositories.BANALServiceRepository;
import com.atrainingtracker.trainingtracker.tracker.TrackerService;
import com.atrainingtracker.trainingtracker.database.KnownLocationsDatabaseManager;
import com.atrainingtracker.trainingtracker.database.WorkoutClusterEngine;
import com.atrainingtracker.trainingtracker.database.WorkoutSummariesDatabaseManager;
import com.atrainingtracker.trainingtracker.ui.WorkoutNavigationEvents;
import com.dropbox.core.json.JsonReadException;
import com.dropbox.core.oauth.DbxCredential;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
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
    //public static final int UPLOAD_PROGRESS_NOTIFICATION_ID       = 3;

    // public static final int UPLOAD_RESULT_BASE_NOTIFICATION_ID    = 8;
    private static final double DEFAULT_MIN_WALK_SPEED_mps = 0.1;
    private static final double DEFAULT_MAX_WALK_SPEED_mps = 2;
    private static final double DEFAULT_MAX_RUN_SPEED_mps = 4;
    private static final double DEFAULT_MAX_MTB_SPEED_mps = 5.5;
    private static final String APPLICATION_NAME = TAG;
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

    // protected void showNotification()
    // {
    //     mNotificationManager.notify(TRACKING_NOTIFICATION_ID, mTrackingAndSearchingNotificationBuilder.getNotification());
    // }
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
            if (DEBUG) Log.i(TAG, uri + "is installed");
            return true;
        } catch (PackageManager.NameNotFoundException e) {
        }

        if (DEBUG) Log.i(TAG, uri + "is NOT installed");
        return false;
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
        int tries = cSharedPreferences.getInt(SP_PLAY_SERVICE_INSTALLATION_TRIES, 0);

        // increase this value by one
        SharedPreferences.Editor editor = cSharedPreferences.edit();
        editor.putInt(SP_PLAY_SERVICE_INSTALLATION_TRIES, tries + 1);
        editor.apply();

        return (tries < MAX_PLAY_SERVICE_INSTALLATION_TRIES);
    }

    public static int getNumberOfSearchTries() {
        return cSharedPreferences.getInt(SP_NUMBER_OF_SEARCH_TRIES_INT, DEFAULT_NUMBER_OF_SEARCH_TRIES);
    }

    public static int getBtleSearchPeriodSec() {
        if (cSharedPreferences == null) {
            return DEFAULT_BTLE_SEARCH_PERIOD_SEC;
        }
        int sec = cSharedPreferences.getInt(SP_BTLE_SEARCH_PERIOD_SEC, DEFAULT_BTLE_SEARCH_PERIOD_SEC);
        if (sec < MIN_BTLE_SEARCH_PERIOD_SEC || sec > MAX_BTLE_SEARCH_PERIOD_SEC) {
            return Math.max(MIN_BTLE_SEARCH_PERIOD_SEC, Math.min(MAX_BTLE_SEARCH_PERIOD_SEC, sec));
        }
        return sec;
    }

    public static void setBtleSearchPeriodSec(int seconds) {
        if (cSharedPreferences == null) {
            return;
        }
        int clamped = Math.max(MIN_BTLE_SEARCH_PERIOD_SEC, Math.min(MAX_BTLE_SEARCH_PERIOD_SEC, seconds));
        cSharedPreferences.edit().putInt(SP_BTLE_SEARCH_PERIOD_SEC, clamped).apply();
    }

    public static long getBtleSearchPeriodMs() {
        return (long) getBtleSearchPeriodSec() * 1000L;
    }

    public static boolean startSearchWhenAppStarts() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_START_SEARCH_WHEN_APP_STARTS, START_SEARCH_WHEN_APP_STARTS_DEFAULT) : START_SEARCH_WHEN_APP_STARTS_DEFAULT;
    }

    public static boolean startSearchWhenTrackingStarts() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_START_SEARCH_WHEN_TRACKING_STARTS, START_SEARCH_WHEN_TRACKING_STARTS_DEFAULT) : START_SEARCH_WHEN_TRACKING_STARTS_DEFAULT;
    }

    public static boolean startSearchWhenResumeFromPaused() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_START_SEARCH_WHEN_RESUME_FROM_PAUSED, START_SEARCH_WHEN_RESUME_FROM_PAUSED_DEFAULT) : START_SEARCH_WHEN_RESUME_FROM_PAUSED_DEFAULT;
    }

    public static boolean startSearchWhenNewLap() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_START_SEARCH_WHEN_NEW_LAP, START_SEARCH_WHEN_NEW_LAP_DEFAULT) : START_SEARCH_WHEN_NEW_LAP_DEFAULT;
    }

    public static boolean startSearchWhenUserChangesSport() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_START_SEARCH_WHEN_USER_CHANGES_SPORT, START_SEARCH_WHEN_USER_CHANGES_SPORT_DEFAULT) : START_SEARCH_WHEN_USER_CHANGES_SPORT_DEFAULT;
    }

    public static boolean changeSportWhenDeviceGetsLost() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_CHANGE_SPORT_WHEN_DEVICE_GETS_LOST, CHANGE_SPORT_WHEN_DEVICE_GETS_LOST_DEFAULT) : CHANGE_SPORT_WHEN_DEVICE_GETS_LOST_DEFAULT;
    }

    public static boolean searchOnlyForSportSpecificDevices() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES, SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES_DEFAULT) : SEARCH_ONLY_FOR_SPORT_SPECIFIC_DEVICES_DEFAULT;
    }

    public static boolean checkANTInstallation() {
        return cSharedPreferences.getBoolean(SP_CHECK_ANT_INSTALLATION, true);
    }

    public static void setCheckANTInstallation(boolean value) {
        cSharedPreferences.edit().putBoolean(SP_CHECK_ANT_INSTALLATION, value).apply();
    }

    public static boolean trackLocation() {
        // check the database if there is a location device paired.
        DevicesDatabaseManager devicesDatabaseManager = DevicesDatabaseManager.getInstance(getAppContext());
        long gpsDeviceId = devicesDatabaseManager.getSpeedAndLocationGPSDeviceId();
        if (devicesDatabaseManager.isPaired(gpsDeviceId)) {
            return true;
        }
        long googleFusedDeviceId = devicesDatabaseManager.getSpeedAndLocationGoogleFusedDeviceId();
        if (devicesDatabaseManager.isPaired(googleFusedDeviceId)) {
            return true;
        }

        return false;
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

    @NonNull
    public static String getLastHrvPosture() {
        if (cSharedPreferences == null) {
            return DEFAULT_HRV_LAST_POSTURE;
        }
        return cSharedPreferences.getString(SP_HRV_LAST_POSTURE, DEFAULT_HRV_LAST_POSTURE);
    }

    public static void setLastHrvPosture(@NonNull String posture) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putString(SP_HRV_LAST_POSTURE, posture).apply();
        }
    }

    public static boolean isHrvProtocolHintDismissed() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_HRV_PROTOCOL_HINT_DISMISSED, false);
    }

    public static void setHrvProtocolHintDismissed(boolean dismissed) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putBoolean(SP_HRV_PROTOCOL_HINT_DISMISSED, dismissed).apply();
        }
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
        String modeId = cSharedPreferences.getString(SP_DISPLAY_BRIGHTNESS_MODE, null);
        if (modeId != null) {
            return DisplayBrightnessMode.Companion.fromId(modeId);
        }
        if (cSharedPreferences.contains(SP_BATTERY_SAVER)) {
            boolean legacyEnabled = cSharedPreferences.getBoolean(SP_BATTERY_SAVER, DEFAULT_BATTERY_SAVER);
            return legacyEnabled ? DisplayBrightnessMode.AUTO : DisplayBrightnessMode.SYSTEM;
        }
        return DisplayBrightnessMode.AUTO;
    }

    public static void setDisplayBrightnessMode(@NonNull DisplayBrightnessMode mode) {
        cSharedPreferences.edit()
                .putString(SP_DISPLAY_BRIGHTNESS_MODE, mode.getId())
                .putBoolean(SP_BATTERY_SAVER, mode == DisplayBrightnessMode.AUTO)
                .apply();
        notifyDisplaySettingsChanged();
    }

    public static float getCustomDisplayBrightness() {
        return cSharedPreferences.getFloat(SP_CUSTOM_DISPLAY_BRIGHTNESS, DEFAULT_CUSTOM_DISPLAY_BRIGHTNESS);
    }

    public static void setCustomDisplayBrightness(float brightness) {
        float clamped = Math.max(DimmingLevel.SAFETY_FLOOR, Math.min(1.0f, brightness));
        cSharedPreferences.edit().putFloat(SP_CUSTOM_DISPLAY_BRIGHTNESS, clamped).apply();
        notifyDisplaySettingsChanged();
    }

    public static void setDisplayBrightnessSettings(@NonNull DisplayBrightnessMode mode, float customBrightness) {
        float clamped = Math.max(DimmingLevel.SAFETY_FLOOR, Math.min(1.0f, customBrightness));
        cSharedPreferences.edit()
                .putString(SP_DISPLAY_BRIGHTNESS_MODE, mode.getId())
                .putBoolean(SP_BATTERY_SAVER, mode == DisplayBrightnessMode.AUTO)
                .putFloat(SP_CUSTOM_DISPLAY_BRIGHTNESS, clamped)
                .apply();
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
        return MyHelper.string2Double(cSharedPreferences.getString(MIN_WALK_SPEED, String.format(Locale.getDefault(), "%f", MyHelper.mps2userUnit(DEFAULT_MIN_WALK_SPEED_mps))));
    }

    public static double getMaxWalkSpeed_UserUnits() {
        return MyHelper.string2Double(cSharedPreferences.getString(MAX_WALK_SPEED, String.format(Locale.getDefault(), "%f", MyHelper.mps2userUnit(DEFAULT_MAX_WALK_SPEED_mps))));
    }

    public static double getMaxRunSpeed_UserUnits() {
        return MyHelper.string2Double(cSharedPreferences.getString(MAX_RUN_SPEED, String.format(Locale.getDefault(), "%f", MyHelper.mps2userUnit(DEFAULT_MAX_RUN_SPEED_mps))));
    }

    public static double getMaxMTBSpeed_UserUnits() {
        return MyHelper.string2Double(cSharedPreferences.getString(MAX_MTB_SPEED, String.format(Locale.getDefault(), "%f", MyHelper.mps2userUnit(DEFAULT_MAX_MTB_SPEED_mps))));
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

    /*
     * Dropbox helpers
     */
    public static boolean uploadToDropbox() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_UPLOAD_TO_DROPBOX, false);
    }

    public static void setUploadToDropbox(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_TO_DROPBOX, value).apply();
        if (!value && cAppContext != null) com.atrainingtracker.trainingtracker.migration.AutoImportManager.invalidateDropboxState(cAppContext);
    }

    public static boolean uploadWorkoutsToDropbox() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_UPLOAD_WORKOUTS_TO_DROPBOX, true);
    }

    public static void setUploadWorkoutsToDropbox(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_WORKOUTS_TO_DROPBOX, value).apply();
    }

    public static boolean uploadBackupToDropbox() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_UPLOAD_BACKUP_TO_DROPBOX, true);
    }

    public static void setUploadBackupToDropbox(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_BACKUP_TO_DROPBOX, value).apply();
    }

    public static boolean uploadToDropboxOnlyOnWifi() {
        if (cSharedPreferences == null) return true;
        return cSharedPreferences.getBoolean(SP_DROPBOX_ONLY_WIFI, true);
    }

    public static void setUploadToDropboxOnlyOnWifi(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_DROPBOX_ONLY_WIFI, value).apply();
    }

    public static long getDropboxLastSyncTimestamp() {
        if (cSharedPreferences == null) return 0L;
        return cSharedPreferences.getLong(SP_DROPBOX_LAST_SYNC, 0L);
    }

    public static void setDropboxLastSyncTimestamp(long timestamp) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putLong(SP_DROPBOX_LAST_SYNC, timestamp).apply();
    }

    public static String getDropboxAccountEmail() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getDropboxAccountEmail(cAppContext);
        }
        return null;
    }

    public static void setDropboxAccountEmail(String email) {
        if (cAppContext != null) {
            AuthCredentialsStore.storeDropboxAccountEmail(cAppContext, email);
        }
    }

    public static void storeDropboxCredential(DbxCredential dbxCredential) {
        String credentialString = (dbxCredential != null) ? DbxCredential.Writer.writeToString(dbxCredential) : null;
        if (cAppContext != null) {
            AuthCredentialsStore.storeDropboxCredential(cAppContext, credentialString);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().remove(SP_DROPBOX_CREDENTIAL).apply();
        }
    }

    public static DbxCredential readDropboxCredential() {
        String credential = (cAppContext != null)
                ? AuthCredentialsStore.readDropboxCredential(cAppContext)
                : (cSharedPreferences != null ? cSharedPreferences.getString(SP_DROPBOX_CREDENTIAL, null) : null);
        if (credential == null || credential.trim().isEmpty()) {
            return null;
        }
        DbxCredential dbxCredential = null;
        try {
            dbxCredential = DbxCredential.Reader.readFully(credential);
        } catch (Exception e) {
            Log.e(TAG, "Error reading dropbox credential: " + e.getMessage());
        }
        return dbxCredential;
    }

    public static void deleteDropboxCredential() {
        if (cAppContext != null) {
            AuthCredentialsStore.deleteDropboxCredential(cAppContext);
            AuthCredentialsStore.deleteDropboxAccountEmail(cAppContext);
            com.atrainingtracker.trainingtracker.migration.AutoImportManager.invalidateDropboxState(cAppContext);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().remove(SP_DROPBOX_CREDENTIAL).apply();
        }
    }

    /*
     * Google Drive helpers
     */
    public static boolean uploadToGoogleDrive() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_UPLOAD_TO_GOOGLE_DRIVE, false);
    }

    public static void setUploadToGoogleDrive(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_TO_GOOGLE_DRIVE, value).apply();
        if (!value && cAppContext != null) com.atrainingtracker.trainingtracker.migration.AutoImportManager.invalidateGoogleDriveState(cAppContext);
    }

    public static boolean uploadWorkoutsToGoogleDrive() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_UPLOAD_WORKOUTS_TO_GOOGLE_DRIVE, true);
    }

    public static void setUploadWorkoutsToGoogleDrive(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_WORKOUTS_TO_GOOGLE_DRIVE, value).apply();
    }

    public static boolean uploadBackupToGoogleDrive() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, true);
    }

    public static void setUploadBackupToGoogleDrive(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_BACKUP_TO_GOOGLE_DRIVE, value).apply();
    }

    public static boolean uploadToGoogleDriveOnlyOnWifi() {
        if (cSharedPreferences == null) return true;
        return cSharedPreferences.getBoolean(SP_GOOGLE_DRIVE_ONLY_WIFI, true);
    }

    public static void setUploadToGoogleDriveOnlyOnWifi(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_GOOGLE_DRIVE_ONLY_WIFI, value).apply();
    }

    public static void storeGoogleDriveCredential(String email, String token) {
        if (cAppContext != null) {
            AuthCredentialsStore.storeGoogleDriveCredential(cAppContext, email, token);
            if (cSharedPreferences != null) {
                cSharedPreferences.edit()
                        .remove(SP_GOOGLE_DRIVE_ACCOUNT_EMAIL)
                        .remove(SP_GOOGLE_DRIVE_AUTH_TOKEN)
                        .putBoolean(SP_UPLOAD_TO_GOOGLE_DRIVE, true)
                        .apply();
            }
        } else if (cSharedPreferences != null) {
            cSharedPreferences.edit()
                    .putString(SP_GOOGLE_DRIVE_ACCOUNT_EMAIL, email)
                    .putString(SP_GOOGLE_DRIVE_AUTH_TOKEN, token)
                    .putBoolean(SP_UPLOAD_TO_GOOGLE_DRIVE, true)
                    .apply();
        }
    }

    public static String getGoogleDriveAccountEmail() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getGoogleDriveAccountEmail(cAppContext);
        }
        if (cSharedPreferences == null) return null;
        String email = cSharedPreferences.getString(SP_GOOGLE_DRIVE_ACCOUNT_EMAIL, null);
        return (email == null || email.trim().isEmpty()) ? null : email;
    }

    public static String getGoogleDriveAuthToken() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getGoogleDriveAuthToken(cAppContext);
        }
        if (cSharedPreferences == null) return null;
        String token = cSharedPreferences.getString(SP_GOOGLE_DRIVE_AUTH_TOKEN, null);
        return (token == null || token.trim().isEmpty()) ? null : token;
    }

    public static void deleteGoogleDriveCredential() {
        if (cAppContext != null) {
            AuthCredentialsStore.deleteGoogleDriveCredential(cAppContext);
            com.atrainingtracker.trainingtracker.migration.AutoImportManager.invalidateGoogleDriveState(cAppContext);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit()
                    .remove(SP_GOOGLE_DRIVE_ACCOUNT_EMAIL)
                    .remove(SP_GOOGLE_DRIVE_AUTH_TOKEN)
                    .putBoolean(SP_UPLOAD_TO_GOOGLE_DRIVE, false)
                    .apply();
        }
    }

    public static long getGoogleDriveLastSyncTimestamp() {
        if (cSharedPreferences == null) return 0L;
        return cSharedPreferences.getLong(SP_GOOGLE_DRIVE_LAST_SYNC, 0L);
    }

    public static void setGoogleDriveLastSyncTimestamp(long timestamp) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putLong(SP_GOOGLE_DRIVE_LAST_SYNC, timestamp).apply();
    }

    public static String getGoogleDriveLastSyncStatus() {
        if (cSharedPreferences == null) return null;
        return cSharedPreferences.getString(SP_GOOGLE_DRIVE_LAST_SYNC_STATUS, null);
    }

    public static void setGoogleDriveLastSyncStatus(String status) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putString(SP_GOOGLE_DRIVE_LAST_SYNC_STATUS, status).apply();
    }

    /*
     * Health Connect helpers (ATT-3052 / REQ-SET-100..103)
     */
    public static boolean syncToHealthConnect() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_SYNC_TO_HEALTH_CONNECT, false);
    }

    public static void setSyncToHealthConnect(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_SYNC_TO_HEALTH_CONNECT, value).apply();
    }

    public static long getHealthConnectLastSyncTimestamp() {
        if (cSharedPreferences == null) return 0L;
        return cSharedPreferences.getLong(SP_HEALTH_CONNECT_LAST_SYNC, 0L);
    }

    public static void setHealthConnectLastSyncTimestamp(long timestamp) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putLong(SP_HEALTH_CONNECT_LAST_SYNC, timestamp).apply();
    }

    /*
     * Health Connect Resting HRV Import helpers (ATT-4981 / REQ-PER-031)
     */
    public static boolean isHealthConnectHrvImportEnabled() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_IMPORT_HRV_FROM_HEALTH_CONNECT, false);
    }

    public static void setHealthConnectHrvImportEnabled(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_IMPORT_HRV_FROM_HEALTH_CONNECT, value).apply();
    }

    /*
     * Cloud Auto-Import helpers (ATT-7748 / REQ-MIG-052)
     */
    public static boolean isAutoImportEnabled() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_AUTO_IMPORT_ENABLED, false);
    }

    public static void setAutoImportEnabled(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_AUTO_IMPORT_ENABLED, value).apply();
    }

    public static boolean isAutoImportDropboxEnabled() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_AUTO_IMPORT_DROPBOX, false);
    }

    public static void setAutoImportDropboxEnabled(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_AUTO_IMPORT_DROPBOX, value).apply();
    }

    public static boolean isAutoImportGoogleDriveEnabled() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_AUTO_IMPORT_GOOGLE_DRIVE, false);
    }

    public static void setAutoImportGoogleDriveEnabled(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_AUTO_IMPORT_GOOGLE_DRIVE, value).apply();
    }

    @NonNull
    public static String getAutoImportFormat() {
        if (cSharedPreferences == null) return "fit";
        return cSharedPreferences.getString(SP_AUTO_IMPORT_FORMAT, "fit");
    }

    public static void setAutoImportFormat(@Nullable String format) {
        if (cSharedPreferences == null) return;
        String prev = cSharedPreferences.getString(SP_AUTO_IMPORT_FORMAT, "fit"), next = format != null ? format : "fit";
        cSharedPreferences.edit().putString(SP_AUTO_IMPORT_FORMAT, next).apply();
        if (cAppContext != null && !next.equalsIgnoreCase(prev)) com.atrainingtracker.trainingtracker.migration.AutoImportManager.invalidateAllState(cAppContext);
    }

    public static boolean isSyncImportedWorkoutsToHealthConnect() {
        if (cSharedPreferences == null) return false;
        return cSharedPreferences.getBoolean(SP_SYNC_IMPORTED_WORKOUTS_TO_HEALTH_CONNECT, false);
    }

    public static void setSyncImportedWorkoutsToHealthConnect(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_SYNC_IMPORTED_WORKOUTS_TO_HEALTH_CONNECT, value).apply();
    }

    public static long getAutoImportLastSyncTime() {
        if (cSharedPreferences == null) return 0L;
        return cSharedPreferences.getLong(SP_AUTO_IMPORT_LAST_SYNC_TIME, 0L);
    }

    public static void setAutoImportLastSyncTime(long timestamp) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putLong(SP_AUTO_IMPORT_LAST_SYNC_TIME, timestamp).apply();
    }

    @NonNull
    public static String getAutoImportLastSyncResult() {
        if (cSharedPreferences == null) return "";
        return cSharedPreferences.getString(SP_AUTO_IMPORT_LAST_SYNC_RESULT, "");
    }

    public static void setAutoImportLastSyncResult(@Nullable String result) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putString(SP_AUTO_IMPORT_LAST_SYNC_RESULT, result != null ? result : "").apply();
    }

    /*
     * Strava helpers
     */
    public static boolean uploadToStrava() {
        return getStravaAccessToken() != null;
    }

    public static boolean hasStravaAccessToken() {
        return getStravaAccessToken() != null;
    }

    public static void setUploadToStrava(boolean value) {
        // Since we now use the presence of the access token as the source of truth,
        // we keep this for legacy compatibility but the logic is handled by token presence.
        cSharedPreferences.edit().putBoolean(SP_UPLOAD_TO_STRAVA, value).apply();
    }

    public static boolean uploadImportedWorkoutsToStrava() {
        if (cSharedPreferences == null) {
            return false;
        }
        return cSharedPreferences.getBoolean(SP_IMPORT_TCX_UPLOAD_TO_STRAVA, false);
    }

    public static void setUploadImportedWorkoutsToStrava(boolean value) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putBoolean(SP_IMPORT_TCX_UPLOAD_TO_STRAVA, value).apply();
        }
    }

    @Nullable
    public static String getStravaAccessToken() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getStravaAccessToken(cAppContext);
        }
        if (cSharedPreferences == null) {
            return null;
        }
        String token = cSharedPreferences.getString(SP_STRAVA_TOKEN, null);
        return (token == null || token.isEmpty()) ? null : token;
    }

    public static void setStravaAccessToken(String token) {
        if (cAppContext != null) {
            AuthCredentialsStore.setStravaAccessToken(cAppContext, token);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().remove(SP_STRAVA_TOKEN).apply();
        }
    }

    public static void setStravaRefreshToken(String refreshToken) {
        if (cAppContext != null) {
            AuthCredentialsStore.setStravaRefreshToken(cAppContext, refreshToken);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().remove(SP_STRAVA_REFRESH_TOKEN).apply();
        }
    }
    @Nullable
    public static String getStravaRefreshToken() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getStravaRefreshToken(cAppContext);
        }
        if (cSharedPreferences == null) {
            return null;
        }
        return cSharedPreferences.getString(SP_STRAVA_REFRESH_TOKEN, null);
    }

    public static void setStravaTokenExpiresAt(int expiresAt) {
        if (cAppContext != null) {
            AuthCredentialsStore.setStravaTokenExpiresAt(cAppContext, expiresAt);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().remove(SP_STRAVA_TOKEN_EXPIRES_AT).apply();
        }
    }
    public static int getStravaTokenExpiresAt() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getStravaTokenExpiresAt(cAppContext);
        }
        if (cSharedPreferences == null) {
            return 0;
        }
        return cSharedPreferences.getInt(SP_STRAVA_TOKEN_EXPIRES_AT, 0);
    }

    public static void deleteStravaToken() {
        if (DEBUG) Log.i(TAG, "deleteStravaToken");
        if (cAppContext != null) {
            AuthCredentialsStore.clearStravaCredentials(cAppContext);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit()
                    .remove(SP_STRAVA_TOKEN)
                    .remove(SP_STRAVA_REFRESH_TOKEN)
                    .remove(SP_STRAVA_TOKEN_EXPIRES_AT)
                    .remove(SP_STRAVA_ATHLETE_ID)
                    .remove(SP_STRAVA_IS_SUBSCRIBER)
                    .remove(SP_STRAVA_OAUTH_STATE)
                    .remove(SP_STRAVA_OAUTH_STATE_TIMESTAMP)
                    .putBoolean(SP_UPLOAD_TO_STRAVA, false)
                    .putBoolean(SP_STRAVA_DEMO_MODE, false)
                    .remove(SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT)
                    .remove(SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES)
                    .remove(SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS)
                    .apply();
        }
        if (DEBUG) Log.i(TAG, "end of deleteStravaToken");
    }

    public static boolean isStravaDemoMode() {
        return cSharedPreferences.getBoolean(SP_STRAVA_DEMO_MODE, false);
    }

    /**
     * Returns whether the connected Strava athlete has an active Pro subscription (summit or premium) (REQ-SET-088.1 / ATT-5570).
     * Rule 75 null-safety guard applied.
     */
    public static boolean isStravaSubscriber() {
        if (cSharedPreferences == null) {
            return false;
        }
        return cSharedPreferences.getBoolean(SP_STRAVA_IS_SUBSCRIBER, false);
    }

    /**
     * Persists whether the connected Strava athlete has an active Pro subscription (summit or premium) (REQ-SET-088.1 / ATT-5570).
     * Rule 75 null-safety guard applied.
     */
    public static void setStravaSubscriber(boolean isSubscriber) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit()
                    .putBoolean(SP_STRAVA_IS_SUBSCRIBER, isSubscriber)
                    .apply();
        }
    }

    public static void injectMockStravaAccount() {
        if (cAppContext != null) {
            AuthCredentialsStore.setStravaAccessToken(cAppContext, "mock_access_token");
            AuthCredentialsStore.setStravaRefreshToken(cAppContext, "mock_refresh_token");
            AuthCredentialsStore.setStravaTokenExpiresAt(cAppContext, (int) (System.currentTimeMillis() / 1000 + 3600));
            AuthCredentialsStore.setStravaAthleteId(cAppContext, 12345);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit()
                    .remove(SP_STRAVA_TOKEN)
                    .remove(SP_STRAVA_REFRESH_TOKEN)
                    .remove(SP_STRAVA_TOKEN_EXPIRES_AT)
                    .remove(SP_STRAVA_ATHLETE_ID)
                    .putBoolean(SP_UPLOAD_TO_STRAVA, true)
                    .putBoolean(SP_STRAVA_DEMO_MODE, true)
                    .apply();
        }
    }

    private static com.atrainingtracker.trainingtracker.settings.TuningConfig getTuningConfigOrNull() {
        return (com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.hasInitializedInstance() && cAppContext != null)
                ? com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore.getInstance(cAppContext).getTuningConfig() : null;
    }

    public static float getClusterTolEndpoints() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterTolEndpoints() : (cSharedPreferences != null ? cSharedPreferences.getFloat(SP_CLUSTER_TOL_ENDPOINTS, 200f) : 200f); }
    public static float getClusterTolApex() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterTolApex() : (cSharedPreferences != null ? cSharedPreferences.getFloat(SP_CLUSTER_TOL_APEX, 400f) : 400f); }
    public static float getClusterTolDistance() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterTolDistance() : (cSharedPreferences != null ? cSharedPreferences.getFloat(SP_CLUSTER_TOL_DISTANCE, 0.20f) : 0.20f); }
    public static boolean useSportTypeForClustering() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterUseSportType() : (cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_CLUSTER_USE_SPORT_TYPE, true) : true); }
    public static boolean useAltitudePosForClustering() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterUseAltitudePos() : (cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_CLUSTER_USE_ALTITUDE_POS, true) : true); }
    public static float getClusterTolAltitudePos() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterTolAltitudePos() : (cSharedPreferences != null ? cSharedPreferences.getFloat(SP_CLUSTER_TOL_ALTITUDE_POS, 400f) : 400f); }
    public static float getClusterScoreThreshold() { var c = getTuningConfigOrNull(); return c != null ? c.getClusterScoreThreshold() : (cSharedPreferences != null ? cSharedPreferences.getFloat(SP_CLUSTER_SCORE_THRESHOLD, 1.2f) : 1.2f); }
    public static boolean askOnNewClusterDuringImport() { var c = getTuningConfigOrNull(); return c != null ? c.getAskOnNewClusterDuringImport() : (cSharedPreferences != null && cSharedPreferences.getBoolean(SP_CLUSTER_ASK_ON_NEW_DURING_IMPORT, false)); }

    private enum StravaSyncPref {
        EQUIPMENT(SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT, R.string.lastUpdateOfEquipmentNever, SP_AUTOMATED_STRAVA_EQUIPMENT_SYNC, SP_STRAVA_EQUIPMENT_SYNC_INTERVAL_DAYS),
        ROUTES(SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES, R.string.lastUpdateOfRoutesNever, SP_AUTOMATED_STRAVA_ROUTES_SYNC, SP_STRAVA_ROUTES_SYNC_INTERVAL_DAYS),
        SEGMENTS(SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS, R.string.lastUpdateOfSegmentsNever, SP_AUTOMATED_STRAVA_SEGMENTS_SYNC, SP_STRAVA_SEGMENTS_SYNC_INTERVAL_DAYS);

        final String lastUpdateKey;
        final int neverStringResId;
        final String automatedKey;
        final String intervalKey;

        StravaSyncPref(String lastUpdateKey, int neverStringResId, String automatedKey, String intervalKey) {
            this.lastUpdateKey = lastUpdateKey;
            this.neverStringResId = neverStringResId;
            this.automatedKey = automatedKey;
            this.intervalKey = intervalKey;
        }
    }

    @NonNull
    private static String getStravaLastUpdateTime(@NonNull StravaSyncPref pref) {
        String fallback = cAppContext != null ? cAppContext.getString(pref.neverStringResId) : "";
        if (cSharedPreferences == null) {
            return fallback;
        }
        String value = cSharedPreferences.getString(pref.lastUpdateKey, fallback);
        return value != null ? value : fallback;
    }

    private static void setStravaLastUpdateTime(@NonNull StravaSyncPref pref, String updateTime) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putString(pref.lastUpdateKey, updateTime).apply();
        }
    }

    private static boolean isAutomatedStravaSyncEnabled(@NonNull StravaSyncPref pref) {
        return cSharedPreferences == null || cSharedPreferences.getBoolean(pref.automatedKey, true);
    }

    private static void setAutomatedStravaSyncEnabled(@NonNull StravaSyncPref pref, boolean enabled) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putBoolean(pref.automatedKey, enabled).apply();
        }
    }

    @NonNull
    private static String getStravaSyncIntervalDays(@NonNull StravaSyncPref pref) {
        if (cSharedPreferences == null) {
            return "1";
        }
        String value = cSharedPreferences.getString(pref.intervalKey, "1");
        return value != null ? value : "1";
    }

    private static void setStravaSyncIntervalDays(@NonNull StravaSyncPref pref, String intervalDays) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putString(pref.intervalKey, intervalDays).apply();
        }
    }

    @NonNull
    public static String getLastUpdateTimeOfStravaEquipment() { return getStravaLastUpdateTime(StravaSyncPref.EQUIPMENT); }
    public static void setLastUpdateTimeOfStravaEquipment(String updateTime) { setStravaLastUpdateTime(StravaSyncPref.EQUIPMENT, updateTime); }
    public static boolean isAutomatedStravaEquipmentSyncEnabled() { return isAutomatedStravaSyncEnabled(StravaSyncPref.EQUIPMENT); }
    public static void setAutomatedStravaEquipmentSyncEnabled(boolean enabled) { setAutomatedStravaSyncEnabled(StravaSyncPref.EQUIPMENT, enabled); }
    @NonNull
    public static String getStravaEquipmentSyncIntervalDays() { return getStravaSyncIntervalDays(StravaSyncPref.EQUIPMENT); }
    public static void setStravaEquipmentSyncIntervalDays(String intervalDays) { setStravaSyncIntervalDays(StravaSyncPref.EQUIPMENT, intervalDays); }

    @NonNull
    public static String getLastUpdateTimeOfStravaRoutes() { return getStravaLastUpdateTime(StravaSyncPref.ROUTES); }
    public static void setLastUpdateTimeOfStravaRoutes(String updateTime) { setStravaLastUpdateTime(StravaSyncPref.ROUTES, updateTime); }
    public static boolean isAutomatedStravaRoutesSyncEnabled() { return isAutomatedStravaSyncEnabled(StravaSyncPref.ROUTES); }
    public static void setAutomatedStravaRoutesSyncEnabled(boolean enabled) { setAutomatedStravaSyncEnabled(StravaSyncPref.ROUTES, enabled); }
    @NonNull
    public static String getStravaRoutesSyncIntervalDays() { return getStravaSyncIntervalDays(StravaSyncPref.ROUTES); }
    public static void setStravaRoutesSyncIntervalDays(String intervalDays) { setStravaSyncIntervalDays(StravaSyncPref.ROUTES, intervalDays); }

    @NonNull
    public static String getLastUpdateTimeOfStravaSegments() { return getStravaLastUpdateTime(StravaSyncPref.SEGMENTS); }
    public static void setLastUpdateTimeOfStravaSegments(String updateTime) { setStravaLastUpdateTime(StravaSyncPref.SEGMENTS, updateTime); }
    public static boolean isAutomatedStravaSegmentsSyncEnabled() { return isAutomatedStravaSyncEnabled(StravaSyncPref.SEGMENTS); }
    public static void setAutomatedStravaSegmentsSyncEnabled(boolean enabled) { setAutomatedStravaSyncEnabled(StravaSyncPref.SEGMENTS, enabled); }
    @NonNull
    public static String getStravaSegmentsSyncIntervalDays() { return getStravaSyncIntervalDays(StravaSyncPref.SEGMENTS); }
    public static void setStravaSegmentsSyncIntervalDays(String intervalDays) { setStravaSyncIntervalDays(StravaSyncPref.SEGMENTS, intervalDays); }

    public static int getStravaAthleteId() {
        if (cAppContext != null) {
            return AuthCredentialsStore.getStravaAthleteId(cAppContext);
        }
        if (cSharedPreferences == null) {
            return 0;
        }
        return cSharedPreferences.getInt(SP_STRAVA_ATHLETE_ID, 0);
    }

    public static void setStravaAthleteId(int stravaAthleteId) {
        if (cAppContext != null) {
            AuthCredentialsStore.setStravaAthleteId(cAppContext, stravaAthleteId);
        }
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().remove(SP_STRAVA_ATHLETE_ID).apply();
        }
    }

    public static boolean uploadStravaGPS() {
        return cSharedPreferences.getBoolean(SP_UPLOAD_STRAVA_GPS, true);
    }

    public static boolean uploadStravaAltitude() {
        return cSharedPreferences.getBoolean(SP_UPLOAD_STRAVA_ALTITUDE, true);
    }

    public static boolean uploadStravaHR() {
        return cSharedPreferences.getBoolean(SP_UPLOAD_STRAVA_HR, true);
    }

    public static boolean uploadStravaPower() {
        return cSharedPreferences.getBoolean(SP_UPLOAD_STRAVA_POWER, true);
    }

    public static boolean uploadStravaCadence() {
        return cSharedPreferences.getBoolean(SP_UPLOAD_STRAVA_CADENCE, true);
    }

    public static boolean uploadStravaRadarSummary() {
        return cSharedPreferences != null ? cSharedPreferences.getBoolean(SP_UPLOAD_STRAVA_RADAR_SUMMARY, false) : false;
    }

    public static void setUploadStravaRadarSummary(boolean enabled) {
        if (cSharedPreferences != null) {
            cSharedPreferences.edit().putBoolean(SP_UPLOAD_STRAVA_RADAR_SUMMARY, enabled).apply();
        }
    }

    @Deprecated
    public static boolean defaultToPrivate() {  // in the past, it was possible to mark activities in Strava as private via the API.  Unfortunately, this is no longer possible.
        return false;
        // cSharedPreferences.getBoolean(SP_DEFAULT_TO_PRIVATE, false);
    }

    // File exports
    public static boolean exportToTCX() {
        return cSharedPreferences == null || cSharedPreferences.getBoolean(SP_EXPORT_TCX, true); // by default, we export to TCX.
    }

    public static void setExportToTCX(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_EXPORT_TCX, value).apply();
    }

    public static boolean exportToGPX() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_EXPORT_GPX, false);
    }

    public static void setExportToGPX(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_EXPORT_GPX, value).apply();
    }

    public static boolean exportToCSV() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_EXPORT_CSV, false);
    }

    public static void setExportToCSV(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_EXPORT_CSV, value).apply();
    }

    public static boolean exportToGCJson() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_EXPORT_GC_JSON, false);
    }

    public static void setExportToGCJson(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_EXPORT_GC_JSON, value).apply();
    }

    public static boolean exportToFIT() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_EXPORT_FIT, false);
    }

    public static void setExportToFIT(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_EXPORT_FIT, value).apply();
    }

    public static boolean exportToRawSensor() {
        return cSharedPreferences != null && cSharedPreferences.getBoolean(SP_EXPORT_RAW_SENSOR, false);
    }

    public static void setExportToRawSensor(boolean value) {
        if (cSharedPreferences == null) return;
        cSharedPreferences.edit().putBoolean(SP_EXPORT_RAW_SENSOR, value).apply();
    }

    //////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////////

    public static boolean exportToFile(@NonNull FileFormat fileFormat) {
        return switch (fileFormat) {
            case CSV -> exportToCSV();
            case GC -> exportToGCJson();
            case TCX -> exportToTCX();
            case GPX -> exportToGPX();
            case FIT -> exportToFIT();
            case RAW_SENSOR -> exportToRawSensor();
            case STRAVA -> uploadToStrava();
            case HEALTH_CONNECT -> false;
        };
    }

    public static boolean uploadToCommunity(@NonNull FileFormat fileFormat) {
        switch (fileFormat) {
            case STRAVA:
                return uploadToStrava();
            case HEALTH_CONNECT:
                return syncToHealthConnect();
            default:
                return false;
        }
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
        try {
            androidx.work.Configuration config = new androidx.work.Configuration.Builder().build();
            try {
                WorkManager.initialize(this, config);
            } catch (IllegalStateException e) {
                if (DEBUG) Log.w(TAG, "WorkManager already initialized: " + e.getMessage());
            }
            WorkManager.getInstance(this);
            sWorkManagerAvailable = true;
            if (DEBUG) Log.i(TAG, "WorkManager initialized successfully");
        } catch (Throwable t) {
            sWorkManagerAvailable = false;
            Log.e(TAG, "WorkManager failed to initialize (non-standard platform JobScheduler)", t);
        }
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
        // ATT-4023 / REQ-DAT-032.1: Migrate legacy credentials to isolated auth_credentials_prefs
        AuthCredentialsStore.migrateLegacyCredentials(this);
        com.atrainingtracker.banalservice.devices.bluetooth_le.polar.PolarOfflineGattCoordinator
                .setBackfillPersistencePort(com.atrainingtracker.trainingtracker.repositories.WorkoutPolarBackfillAdapter.INSTANCE);
        com.atrainingtracker.trainingtracker.repositories.PersistencePortBootstrap.install();
        mManualPauseLock.set(cSharedPreferences.getBoolean(SP_MANUAL_PAUSE_LOCK, false));
        mIsAutoPaused.set(cSharedPreferences.getBoolean(SP_IS_AUTO_PAUSED, false));

        // ATT-3163 / REQ-UI-342: Intercept missing platform SelectGesture on Android 14+ OEM devices
        com.atrainingtracker.trainingtracker.ui.common.ComposeHandwritingResilience.install();

        // ATT-3989 / REQ-MIG-041 / ATT-9893 / REQ-STB-033.3: Transactional restore recovery for interrupted
        // operations (executes emergency rollback before performing the single stale-staging purge).
        com.atrainingtracker.trainingtracker.migration.RestoreJournalManager.recoverInterruptedRestoreIfNecessary(this);
        // ATT-10859 / REQ-MIG-070.5: Cooldown-throttled foreground-resume cloud Auto-Import trigger
        com.atrainingtracker.trainingtracker.migration.AutoImportForegroundObserver.attachGlobal(this);

        // ATT-1406 / REQ-UI-445: Initialize dynamic launcher icon manager with deferred lifecycle observer
        com.atrainingtracker.trainingtracker.ui.branding.LauncherIconManager.Companion.getInstance(this).init();

        // ATT-3983 / REQ-SEC-041: Security migration for fresh Strava re-authentication
        com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaSecurityMigration.runMigrationIfRequired(this);

        initWorkManager();
        if (sWorkManagerAvailable) {
            com.atrainingtracker.trainingtracker.migration.BackupWorker.Companion.schedule(this);
            com.atrainingtracker.trainingtracker.segments.StravaSegmentsSyncWorker.Companion.schedule(this);
            com.atrainingtracker.trainingtracker.routes.StravaRoutesSyncWorker.Companion.schedule(this);
            com.atrainingtracker.trainingtracker.onlinecommunities.strava.StravaEquipmentSyncWorker.Companion.schedule(this);
        } else {
            Log.w(TAG, "Skipping BackupWorker scheduling because WorkManager is unavailable on this device.");
        }

        mNotificationSummary = getString(R.string.searching);
        // cSharedPreferences.registerOnSharedPreferenceChangeListener(mSharedPreferencesChangeListener);
        // setPowerSmoothing(0.5);

        createNotificationChannel();
        mNotificationManager = NotificationManagerCompat.from(this);
        mTrackingAndSearchingNotificationBuilder = getNewNotificationBuilder();
        addActionsToNotificationBuilder();

        ContextCompat.registerReceiver(this, mSearchingFinishedReceiver, mSearchingFinishedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mSearchingStartedReceiver, mSearchingStartedFilter, ContextCompat.RECEIVER_NOT_EXPORTED);

        ContextCompat.registerReceiver(this, mStartTrackingReceiver, new IntentFilter(REQUEST_START_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mTrackingStartedReceiver, new IntentFilter(TrackerService.TRACKING_STARTED_INTENT), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mStopTrackingReceiver, new IntentFilter(REQUEST_STOP_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mTrackingStoppedReceiver, new IntentFilter(TrackerService.TRACKING_FINISHED_INTENT), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mPauseTrackingReceiver, new IntentFilter(REQUEST_PAUSE_TRACKING), ContextCompat.RECEIVER_NOT_EXPORTED);
        ContextCompat.registerReceiver(this, mResumeFromPaused, new IntentFilter(REQUEST_RESUME_FROM_PAUSED), ContextCompat.RECEIVER_NOT_EXPORTED);

        // ATT-9903 / REQ-STB-031.2: Pre-warm external/cache dirs off main thread before deferred MapsInitializer
        com.atrainingtracker.trainingtracker.ui.map.GoogleMapsAvailabilityGuard.prewarmAndInitializeAsync(this);
        // ATT-8175 / REQ-MAP-071.1: Safe Mapsforge AndroidGraphicFactory bootstrap (SDK_INT == 0 guarded)
        com.atrainingtracker.trainingtracker.ui.map.offline.OfflineMapGraphicInitializer.initialize(this);

        runWorkoutClusterMigration();
        KnownLocationsDatabaseManager.getInstance(this).healLegacyLocationsAsync();
        if (com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager.hasPendingEquipmentReconciliation(this)) {
            com.atrainingtracker.trainingtracker.database.DatabaseBackfillManager.reconcileEquipmentDuplicatesAsync(this);
        }
        if (cSharedPreferences != null && !cSharedPreferences.getBoolean(
                com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository.PREF_PERIOD_SUMMARIES_DB_DECOMMISSIONED_CLEANED,
                false)) {
            com.atrainingtracker.trainingtracker.ui.aftermath.periodlist.PeriodsRepository.cleanupObsoletePeriodDatabasesAsync(this);
        }
    }

    private static final String SP_MIGRATION_WORKOUT_CLUSTERS = "migration_workout_clusters_v2";

    private void runWorkoutClusterMigration() {
        final SharedPreferences prefs = cSharedPreferences;
        if (prefs == null || prefs.getBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, false)) {
            return;
        }
        if (!getDatabasePath(WorkoutSummariesDatabaseManager.WorkoutSummariesDbHelper.DB_NAME).exists()
                && !getDatabasePath(com.atrainingtracker.trainingtracker.database.RoutesDatabaseManager.RoutesDbHelper.DB_NAME).exists()) {
            prefs.edit().putBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, true).apply();
            return;
        }
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            executeWorkoutClusterMigrationIfPending();
        }, "WorkoutClusterMigration").start();
    }

    /** Executes one-time resumable workout cluster history migration when pending (`REQ-STB-062.3`). */
    @VisibleForTesting
    protected boolean executeWorkoutClusterMigrationIfPending() {
        final SharedPreferences prefs = cSharedPreferences;
        if (prefs == null || prefs.getBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, false)) {
            return false;
        }
        try {
            WorkoutClusterEngine engine = WorkoutClusterEngine.getInstance(this);
            if (!engine.hasPendingHistoryMigration(this)) {
                prefs.edit().putBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, true).apply();
                if (DEBUG) Log.i(TAG, "Workout Cluster History Migration skipped (already migrated).");
                return false;
            }
            if (DEBUG) Log.i(TAG, "Starting Workout Cluster History Migration...");
            engine.migrateHistory(this);
            prefs.edit().putBoolean(SP_MIGRATION_WORKOUT_CLUSTERS, true).apply();
            if (DEBUG) Log.i(TAG, "Workout Cluster History Migration Finished.");
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Workout Cluster History Migration failed; will resume on next launch.", e);
            return false;
        }
    }

    // helper method to create the Notification Builder
    @NonNull
    protected NotificationCompat.Builder getNewNotificationBuilder() {
        Bundle bundle = new Bundle();
        bundle.putString(MainActivityWithNavigation.SELECTED_FRAGMENT, MainActivityWithNavigation.SelectedFragment.START_OR_TRACKING.name());

        Intent newIntent = new Intent(this, MainActivityWithNavigation.class);
        newIntent.setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        newIntent.putExtras(bundle);
        newIntent.setAction("TrackerService");
        PendingIntent mStartMainActivityPendingIntent = PendingIntent.getActivity(this, 0, newIntent, PendingIntent.FLAG_IMMUTABLE);  // TODO: correct???

        return new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL__TRACKING_2)
                .setSmallIcon(R.drawable.ic_stat_notify_logo)
                .setContentTitle(getString(R.string.TrainingTracker))
                .setContentText(getString(R.string.notification_tracking))
                .setContentIntent(mStartMainActivityPendingIntent);
    }

    @SuppressLint("RestrictedApi")
    protected void addActionsToNotificationBuilder() {
        if (DEBUG) Log.i(TAG, "addActionsToNotificationBuilder");

        // first, remove all previously added actions
        // therefore, it seems to be best to use mActions.clear() as suggested in https://stackoverflow.com/questions/23922992/android-remove-action-button-from-notification
        if (mTrackingAndSearchingNotificationBuilder.mActions != null) {
            mTrackingAndSearchingNotificationBuilder.mActions.clear();
        }

        if (!BANALService.isSearching()) {
            mTrackingAndSearchingNotificationBuilder.addAction(
                    (new NotificationCompat.Action.Builder(R.drawable.research_icon, getString(R.string.research),
                        PendingIntent.getBroadcast(this, 0,
                                new Intent(REQUEST_START_SEARCH_FOR_PAIRED_DEVICES).putExtra(BANALService.EXTRA_MANUAL_SEARCH, true).setPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE)))
                    .build());
        }

        if (isPaused()) {
            mTrackingAndSearchingNotificationBuilder.addAction(
                    (new NotificationCompat.Action.Builder(R.drawable.control_start, getString(R.string.Resume),
                        PendingIntent.getBroadcast(this, 0,
                                new Intent(REQUEST_RESUME_FROM_PAUSED).setPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE)))
                    .build());

            mTrackingAndSearchingNotificationBuilder.addAction(
                    (new NotificationCompat.Action.Builder(R.drawable.control_stop, getString(R.string.Stop),
                        PendingIntent.getBroadcast(this, 0,
                                new Intent(REQUEST_STOP_TRACKING).setPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE)))
                    .build());
        } else {
            mTrackingAndSearchingNotificationBuilder.addAction(
                    (new NotificationCompat.Action.Builder(R.drawable.control_pause, getString(R.string.Pause),
                        PendingIntent.getBroadcast(this, 0,
                                new Intent(REQUEST_PAUSE_TRACKING).setPackage(getPackageName()), PendingIntent.FLAG_IMMUTABLE)))
                    .build());
        }
    }

    public void updateTimeAndDistanceToNotification(@Nullable SensorData<Integer> time, @Nullable SensorData<Number> distance, String sportType) {
        if (!isTracking()) {
            return;
        }
        if (DEBUG) Log.i(TAG, "updateTimeAndDistanceToNotification(" + time + ", " + distance);

        if (mNotificationManager.areNotificationsEnabled()) {
            String sTime = mTimeFormatter.format_with_units(time == null ? null : time.getValue());
            String sDistance = mDistanceFormatter.format_with_units(distance == null ? null : distance.getValue());

            // mTrackingAndSearchingNotificationBuilder.setDefaults(Notification.DEFAULT_ALL) // requires VIBRATE permission
            mTrackingAndSearchingNotificationBuilder.setStyle(new NotificationCompat.BigTextStyle()
                    .bigText(getString(R.string.tracking_details_format, mNotificationSummary, sDistance, sportType, sTime)));

            // showNotification();
            mNotificationManager.notify(TRACKING_NOTIFICATION_ID, mTrackingAndSearchingNotificationBuilder.build());
        }
    }

    private void updateNotificationSummary() {
        if (mDeviceCurrentlySearchingFor != null) {
            if (isPaused()) {
                mNotificationSummary = getString(R.string.notification_pause_and_searching_format, mDeviceCurrentlySearchingFor);
            } else { // probably tracking
                mNotificationSummary = getString(R.string.notification_tracking_and_searching_format, mDeviceCurrentlySearchingFor);
            }
        } else {
            if (isPaused()) {
                mNotificationSummary = getString(R.string.notification_paused);
            } else { // probably tracking
                mNotificationSummary = getString(R.string.notification_tracking);
            }
        }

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

            AutoPauseConfig autoPauseConfig = SettingsDataStoreJavaHelper.getAutoPauseConfig(this);
            BANALServiceRepository banalRepo = BANALServiceRepository.Companion.getInstance(this);
            BSportType sportType = BSportType.UNKNOWN;
            Double speedMps = null;
            boolean hasSpeedSource = false;
            if (banalRepo != null) {
                try {
                    Object sportVal = banalRepo.getBSportType() != null ? banalRepo.getBSportType().getValue() : null;
                    if (sportVal instanceof BSportType) {
                        sportType = (BSportType) sportVal;
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Could not resolve initial sport type: " + e.getMessage());
                }
                try {
                    Object speedVal = banalRepo.getCurrentSpeed() != null ? banalRepo.getCurrentSpeed().getValue() : null;
                    if (speedVal instanceof Number) {
                        speedMps = ((Number) speedVal).doubleValue();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Could not resolve initial speed: " + e.getMessage());
                }
                try {
                    hasSpeedSource = banalRepo.getHasSpeedSource();
                } catch (Exception e) {
                    Log.w(TAG, "Could not resolve hasSpeedSource: " + e.getMessage());
                }
            }

            if (AutoPauseManager.shouldStartInAutoPause(autoPauseConfig, sportType, speedMps, hasSpeedSource)) {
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
    public void resumeFromPaused() { resumeFromPaused(false); }

    public void resumeFromPaused(boolean isAutoResume) {
        if (DEBUG) Log.d(TAG, "resume tracking (auto=" + isAutoResume + ")");

        boolean wasAuto = mIsAutoPaused.get();
        mWasAutoPaused.set(wasAuto);

        setManualPauseLock(false, this);
        setAutoPaused(false, this);
        if (!isAutoResume) { TrackerService.notifyManualResume(); }

        if (TrainingApplication.startSearchWhenResumeFromPaused()) {
            sendBroadcast(new Intent(REQUEST_START_SEARCH_FOR_PAIRED_DEVICES)
                    .setPackage(getPackageName()));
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
    public static boolean isStoppingWorkout() { return sIsStoppingWorkout.get(); }
    public static void markStoppingWorkoutRequested() { sIsStoppingWorkout.set(true); }
    public static void clearStoppingWorkoutState() { sIsStoppingWorkout.set(false); }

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


    private void createNotificationChannel() {
        // Create the NotificationChannel, but only on API 26+ because
        // the NotificationChannel class is new and not in the support library
        NotificationManager notificationManager = getSystemService(NotificationManager.class);

        notificationManager.deleteNotificationChannel(NOTIFICATION_CHANNEL__TRACKING);

        // Channel for Tracking
        NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL__TRACKING_2,
                getString(R.string.notification_channel_name__tracking),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_description__tracking));
        notificationManager.createNotificationChannel(channel); // Register the channel with the system;

        channel = new NotificationChannel(NOTIFICATION_CHANNEL__EXPORT,
                getString(R.string.notification_channel_name__export),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.notification_channel_description__export));
        notificationManager.createNotificationChannel(channel);

        channel = new NotificationChannel(NOTIFICATION_CHANNEL__SENSOR_BATTERY,
                getString(R.string.notification_channel_name__sensor_battery),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(getString(R.string.notification_channel_description__sensor_battery));
        notificationManager.createNotificationChannel(channel);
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