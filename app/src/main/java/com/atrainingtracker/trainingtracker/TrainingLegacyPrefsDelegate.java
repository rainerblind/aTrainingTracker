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

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.R;
import com.atrainingtracker.banalservice.database.DevicesDatabaseManager;
import com.atrainingtracker.trainingtracker.batterysaver.DimmingLevel;
import com.atrainingtracker.trainingtracker.batterysaver.DisplayBrightnessMode;
import com.atrainingtracker.trainingtracker.exporter.FileFormat;
import com.atrainingtracker.trainingtracker.migration.AutoImportManager;
import com.atrainingtracker.trainingtracker.security.AuthCredentialsStore;
import com.atrainingtracker.trainingtracker.settings.TuningConfig;
import com.atrainingtracker.trainingtracker.settings.TuningPreferencesDataStore;
import com.dropbox.core.oauth.DbxCredential;

import java.util.Locale;

/**
 * Cohesive delegate for legacy SharedPreferences and credential persistence helpers extracted
 * from {@link TrainingApplication} (ATT-10221 / REQ-ARC-012.3).
 *
 * <p>All preference reads and writes enforce Rule 75 ({@code sp != null}) null-safety so plain
 * JVM unit tests that do not invoke {@link TrainingApplication#onCreate()} never fail with NPE.
 */
final class TrainingLegacyPrefsDelegate {

    private static final String TAG = "TrainingLegacyPrefs";

    private TrainingLegacyPrefsDelegate() {
        // Utility class
    }

    enum StravaSyncPref {
        EQUIPMENT(
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT,
                R.string.lastUpdateOfEquipmentNever,
                TrainingApplication.SP_AUTOMATED_STRAVA_EQUIPMENT_SYNC,
                TrainingApplication.SP_STRAVA_EQUIPMENT_SYNC_INTERVAL_DAYS
        ),
        ROUTES(
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES,
                R.string.lastUpdateOfRoutesNever,
                TrainingApplication.SP_AUTOMATED_STRAVA_ROUTES_SYNC,
                TrainingApplication.SP_STRAVA_ROUTES_SYNC_INTERVAL_DAYS
        ),
        SEGMENTS(
                TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS,
                R.string.lastUpdateOfSegmentsNever,
                TrainingApplication.SP_AUTOMATED_STRAVA_SEGMENTS_SYNC,
                TrainingApplication.SP_STRAVA_SEGMENTS_SYNC_INTERVAL_DAYS
        );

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

    // -- Generic SharedPreferences primitives (Rule 75 null-safe) --

    static boolean getBoolean(@Nullable SharedPreferences sp, @NonNull String key, boolean defValue) {
        return sp != null ? sp.getBoolean(key, defValue) : defValue;
    }

    static void putBoolean(@Nullable SharedPreferences sp, @NonNull String key, boolean value) {
        if (sp != null) {
            sp.edit().putBoolean(key, value).apply();
        }
    }

    static long getLong(@Nullable SharedPreferences sp, @NonNull String key, long defValue) {
        return sp != null ? sp.getLong(key, defValue) : defValue;
    }

    static void putLong(@Nullable SharedPreferences sp, @NonNull String key, long value) {
        if (sp != null) {
            sp.edit().putLong(key, value).apply();
        }
    }

    static float getFloat(@Nullable SharedPreferences sp, @NonNull String key, float defValue) {
        return sp != null ? sp.getFloat(key, defValue) : defValue;
    }

    @Nullable
    static String getString(@Nullable SharedPreferences sp, @NonNull String key, @Nullable String defValue) {
        return sp != null ? sp.getString(key, defValue) : defValue;
    }

    @NonNull
    static String getNonNullString(@Nullable SharedPreferences sp, @NonNull String key, @NonNull String defValue) {
        if (sp == null) {
            return defValue;
        }
        String value = sp.getString(key, defValue);
        return value != null ? value : defValue;
    }

    static void putString(@Nullable SharedPreferences sp, @NonNull String key, @Nullable String value) {
        if (sp != null) {
            sp.edit().putString(key, value).apply();
        }
    }

    static boolean showInstallPlayServicesDialog(@Nullable SharedPreferences sp, @NonNull String key, int maxTries) {
        if (sp == null) {
            return false;
        }
        int tries = sp.getInt(key, 0);
        sp.edit().putInt(key, tries + 1).apply();
        return tries < maxTries;
    }

    static int getBtleSearchPeriodSec(@Nullable SharedPreferences sp) {
        if (sp == null) {
            return TrainingApplication.DEFAULT_BTLE_SEARCH_PERIOD_SEC;
        }
        int sec = sp.getInt(
                TrainingApplication.SP_BTLE_SEARCH_PERIOD_SEC,
                TrainingApplication.DEFAULT_BTLE_SEARCH_PERIOD_SEC
        );
        return Math.max(
                TrainingApplication.MIN_BTLE_SEARCH_PERIOD_SEC,
                Math.min(TrainingApplication.MAX_BTLE_SEARCH_PERIOD_SEC, sec)
        );
    }

    static void setBtleSearchPeriodSec(@Nullable SharedPreferences sp, int seconds) {
        if (sp == null) {
            return;
        }
        int clamped = Math.max(
                TrainingApplication.MIN_BTLE_SEARCH_PERIOD_SEC,
                Math.min(TrainingApplication.MAX_BTLE_SEARCH_PERIOD_SEC, seconds)
        );
        sp.edit().putInt(TrainingApplication.SP_BTLE_SEARCH_PERIOD_SEC, clamped).apply();
    }

    static boolean trackLocation(@Nullable Context appContext) {
        DevicesDatabaseManager db = DevicesDatabaseManager.getInstance(appContext);
        return db.isPaired(db.getSpeedAndLocationGPSDeviceId())
                || db.isPaired(db.getSpeedAndLocationGoogleFusedDeviceId());
    }

    static double getSpeedUserUnits(@Nullable SharedPreferences sp, @NonNull String key, double defaultMps) {
        String fallback = String.format(Locale.getDefault(), "%f", MyHelper.mps2userUnit(defaultMps));
        return MyHelper.string2Double(getNonNullString(sp, key, fallback));
    }

    // -- Display brightness helpers --

    @NonNull
    static DisplayBrightnessMode getDisplayBrightnessMode(@Nullable SharedPreferences sp) {
        if (sp == null) {
            return DisplayBrightnessMode.AUTO;
        }
        String modeId = sp.getString(TrainingApplication.SP_DISPLAY_BRIGHTNESS_MODE, null);
        if (modeId != null) {
            return DisplayBrightnessMode.Companion.fromId(modeId);
        }
        if (sp.contains(TrainingApplication.SP_BATTERY_SAVER)) {
            boolean legacyEnabled = sp.getBoolean(
                    TrainingApplication.SP_BATTERY_SAVER,
                    TrainingApplication.DEFAULT_BATTERY_SAVER
            );
            return legacyEnabled ? DisplayBrightnessMode.AUTO : DisplayBrightnessMode.SYSTEM;
        }
        return DisplayBrightnessMode.AUTO;
    }

    static void setDisplayBrightnessMode(@Nullable SharedPreferences sp, @NonNull DisplayBrightnessMode mode) {
        if (sp != null) {
            sp.edit()
                    .putString(TrainingApplication.SP_DISPLAY_BRIGHTNESS_MODE, mode.getId())
                    .putBoolean(TrainingApplication.SP_BATTERY_SAVER, mode == DisplayBrightnessMode.AUTO)
                    .apply();
        }
    }

    static void setCustomDisplayBrightness(@Nullable SharedPreferences sp, float brightness) {
        if (sp != null) {
            float clamped = Math.max(DimmingLevel.SAFETY_FLOOR, Math.min(1.0f, brightness));
            sp.edit().putFloat(TrainingApplication.SP_CUSTOM_DISPLAY_BRIGHTNESS, clamped).apply();
        }
    }

    static void setDisplayBrightnessSettings(
            @Nullable SharedPreferences sp,
            @NonNull DisplayBrightnessMode mode,
            float customBrightness
    ) {
        if (sp != null) {
            float clamped = Math.max(DimmingLevel.SAFETY_FLOOR, Math.min(1.0f, customBrightness));
            sp.edit()
                    .putString(TrainingApplication.SP_DISPLAY_BRIGHTNESS_MODE, mode.getId())
                    .putBoolean(TrainingApplication.SP_BATTERY_SAVER, mode == DisplayBrightnessMode.AUTO)
                    .putFloat(TrainingApplication.SP_CUSTOM_DISPLAY_BRIGHTNESS, clamped)
                    .apply();
        }
    }

    // -- Dropbox credential helpers --

    static void setUploadToDropbox(@Nullable Context appContext, @Nullable SharedPreferences sp, boolean value) {
        if (sp == null) {
            return;
        }
        sp.edit().putBoolean(TrainingApplication.SP_UPLOAD_TO_DROPBOX, value).apply();
        if (!value && appContext != null) {
            AutoImportManager.invalidateDropboxState(appContext);
        }
    }

    static void storeDropboxCredential(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            @Nullable DbxCredential dbxCredential
    ) {
        String credentialString = (dbxCredential != null) ? DbxCredential.Writer.writeToString(dbxCredential) : null;
        if (appContext != null) {
            AuthCredentialsStore.storeDropboxCredential(appContext, credentialString);
        }
        if (sp != null) {
            sp.edit().remove(TrainingApplication.SP_DROPBOX_CREDENTIAL).apply();
        }
    }

    @Nullable
    static DbxCredential readDropboxCredential(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        String credential = (appContext != null)
                ? AuthCredentialsStore.readDropboxCredential(appContext)
                : (sp != null ? sp.getString(TrainingApplication.SP_DROPBOX_CREDENTIAL, null) : null);
        if (credential == null || credential.trim().isEmpty()) {
            return null;
        }
        try {
            return DbxCredential.Reader.readFully(credential);
        } catch (Exception e) {
            Log.e(TAG, "Error reading dropbox credential: " + e.getMessage());
            return null;
        }
    }

    static void deleteDropboxCredential(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            AuthCredentialsStore.deleteDropboxCredential(appContext);
            AuthCredentialsStore.deleteDropboxAccountEmail(appContext);
            AutoImportManager.invalidateDropboxState(appContext);
        }
        if (sp != null) {
            sp.edit().remove(TrainingApplication.SP_DROPBOX_CREDENTIAL).apply();
        }
    }

    // -- Google Drive credential helpers --

    static void setUploadToGoogleDrive(@Nullable Context appContext, @Nullable SharedPreferences sp, boolean value) {
        if (sp == null) {
            return;
        }
        sp.edit().putBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, value).apply();
        if (!value && appContext != null) {
            AutoImportManager.invalidateGoogleDriveState(appContext);
        }
    }

    static void storeGoogleDriveCredential(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            @Nullable String email,
            @Nullable String token
    ) {
        if (appContext != null) {
            AuthCredentialsStore.storeGoogleDriveCredential(appContext, email, token);
            if (sp != null) {
                sp.edit()
                        .remove(TrainingApplication.SP_GOOGLE_DRIVE_ACCOUNT_EMAIL)
                        .remove(TrainingApplication.SP_GOOGLE_DRIVE_AUTH_TOKEN)
                        .putBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, true)
                        .apply();
            }
        } else if (sp != null) {
            sp.edit()
                    .putString(TrainingApplication.SP_GOOGLE_DRIVE_ACCOUNT_EMAIL, email)
                    .putString(TrainingApplication.SP_GOOGLE_DRIVE_AUTH_TOKEN, token)
                    .putBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, true)
                    .apply();
        }
    }

    @Nullable
    static String getGoogleDriveAccountEmail(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            return AuthCredentialsStore.getGoogleDriveAccountEmail(appContext);
        }
        if (sp == null) {
            return null;
        }
        String email = sp.getString(TrainingApplication.SP_GOOGLE_DRIVE_ACCOUNT_EMAIL, null);
        return (email == null || email.trim().isEmpty()) ? null : email;
    }

    @Nullable
    static String getGoogleDriveAuthToken(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            return AuthCredentialsStore.getGoogleDriveAuthToken(appContext);
        }
        if (sp == null) {
            return null;
        }
        String token = sp.getString(TrainingApplication.SP_GOOGLE_DRIVE_AUTH_TOKEN, null);
        return (token == null || token.trim().isEmpty()) ? null : token;
    }

    static void deleteGoogleDriveCredential(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            AuthCredentialsStore.deleteGoogleDriveCredential(appContext);
            AutoImportManager.invalidateGoogleDriveState(appContext);
        }
        if (sp != null) {
            sp.edit()
                    .remove(TrainingApplication.SP_GOOGLE_DRIVE_ACCOUNT_EMAIL)
                    .remove(TrainingApplication.SP_GOOGLE_DRIVE_AUTH_TOKEN)
                    .putBoolean(TrainingApplication.SP_UPLOAD_TO_GOOGLE_DRIVE, false)
                    .apply();
        }
    }

    // -- Cloud Auto-Import helpers --

    static void setAutoImportFormat(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            @Nullable String format
    ) {
        if (sp == null) {
            return;
        }
        String prev = sp.getString(TrainingApplication.SP_AUTO_IMPORT_FORMAT, "fit");
        String next = format != null ? format : "fit";
        sp.edit().putString(TrainingApplication.SP_AUTO_IMPORT_FORMAT, next).apply();
        if (appContext != null && !next.equalsIgnoreCase(prev)) {
            AutoImportManager.invalidateAllState(appContext);
        }
    }

    // -- Strava credentials & sync preference helpers --

    @Nullable
    static String getStravaAccessToken(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            return AuthCredentialsStore.getStravaAccessToken(appContext);
        }
        if (sp == null) {
            return null;
        }
        String token = sp.getString(TrainingApplication.SP_STRAVA_TOKEN, null);
        return (token == null || token.isEmpty()) ? null : token;
    }

    static void setStravaAccessToken(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            @Nullable String token
    ) {
        if (appContext != null) {
            AuthCredentialsStore.setStravaAccessToken(appContext, token);
        }
        if (sp != null) {
            sp.edit().remove(TrainingApplication.SP_STRAVA_TOKEN).apply();
        }
    }

    @Nullable
    static String getStravaRefreshToken(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            return AuthCredentialsStore.getStravaRefreshToken(appContext);
        }
        return sp != null ? sp.getString(TrainingApplication.SP_STRAVA_REFRESH_TOKEN, null) : null;
    }

    static void setStravaRefreshToken(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            @Nullable String refreshToken
    ) {
        if (appContext != null) {
            AuthCredentialsStore.setStravaRefreshToken(appContext, refreshToken);
        }
        if (sp != null) {
            sp.edit().remove(TrainingApplication.SP_STRAVA_REFRESH_TOKEN).apply();
        }
    }

    static int getStravaTokenExpiresAt(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            return AuthCredentialsStore.getStravaTokenExpiresAt(appContext);
        }
        return sp != null ? sp.getInt(TrainingApplication.SP_STRAVA_TOKEN_EXPIRES_AT, 0) : 0;
    }

    static void setStravaTokenExpiresAt(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            int expiresAt
    ) {
        if (appContext != null) {
            AuthCredentialsStore.setStravaTokenExpiresAt(appContext, expiresAt);
        }
        if (sp != null) {
            sp.edit().remove(TrainingApplication.SP_STRAVA_TOKEN_EXPIRES_AT).apply();
        }
    }

    static int getStravaAthleteId(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            return AuthCredentialsStore.getStravaAthleteId(appContext);
        }
        return sp != null ? sp.getInt(TrainingApplication.SP_STRAVA_ATHLETE_ID, 0) : 0;
    }

    static void setStravaAthleteId(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            int stravaAthleteId
    ) {
        if (appContext != null) {
            AuthCredentialsStore.setStravaAthleteId(appContext, stravaAthleteId);
        }
        if (sp != null) {
            sp.edit().remove(TrainingApplication.SP_STRAVA_ATHLETE_ID).apply();
        }
    }

    static void deleteStravaToken(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            AuthCredentialsStore.clearStravaCredentials(appContext);
        }
        if (sp != null) {
            sp.edit()
                    .remove(TrainingApplication.SP_STRAVA_TOKEN)
                    .remove(TrainingApplication.SP_STRAVA_REFRESH_TOKEN)
                    .remove(TrainingApplication.SP_STRAVA_TOKEN_EXPIRES_AT)
                    .remove(TrainingApplication.SP_STRAVA_ATHLETE_ID)
                    .remove(TrainingApplication.SP_STRAVA_IS_SUBSCRIBER)
                    .remove(TrainingApplication.SP_STRAVA_OAUTH_STATE)
                    .remove(TrainingApplication.SP_STRAVA_OAUTH_STATE_TIMESTAMP)
                    .putBoolean(TrainingApplication.SP_UPLOAD_TO_STRAVA, false)
                    .putBoolean(TrainingApplication.SP_STRAVA_DEMO_MODE, false)
                    .remove(TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_EQUIPMENT)
                    .remove(TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_ROUTES)
                    .remove(TrainingApplication.SP_LAST_UPDATE_TIME_OF_STRAVA_SEGMENTS)
                    .apply();
        }
    }

    static void injectMockStravaAccount(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        if (appContext != null) {
            AuthCredentialsStore.setStravaAccessToken(appContext, "mock_access_token");
            AuthCredentialsStore.setStravaRefreshToken(appContext, "mock_refresh_token");
            AuthCredentialsStore.setStravaTokenExpiresAt(appContext, (int) (System.currentTimeMillis() / 1000 + 3600));
            AuthCredentialsStore.setStravaAthleteId(appContext, 12345);
        }
        if (sp != null) {
            sp.edit()
                    .remove(TrainingApplication.SP_STRAVA_TOKEN)
                    .remove(TrainingApplication.SP_STRAVA_REFRESH_TOKEN)
                    .remove(TrainingApplication.SP_STRAVA_TOKEN_EXPIRES_AT)
                    .remove(TrainingApplication.SP_STRAVA_ATHLETE_ID)
                    .putBoolean(TrainingApplication.SP_UPLOAD_TO_STRAVA, true)
                    .putBoolean(TrainingApplication.SP_STRAVA_DEMO_MODE, true)
                    .apply();
        }
    }

    @NonNull
    static String getStravaLastUpdateTime(
            @Nullable Context appContext,
            @Nullable SharedPreferences sp,
            @NonNull StravaSyncPref pref
    ) {
        String fallback = appContext != null ? appContext.getString(pref.neverStringResId) : "";
        return getNonNullString(sp, pref.lastUpdateKey, fallback);
    }

    static void setStravaLastUpdateTime(
            @Nullable SharedPreferences sp,
            @NonNull StravaSyncPref pref,
            @Nullable String updateTime
    ) {
        putString(sp, pref.lastUpdateKey, updateTime);
    }

    static boolean isAutomatedStravaSyncEnabled(@Nullable SharedPreferences sp, @NonNull StravaSyncPref pref) {
        return getBoolean(sp, pref.automatedKey, true);
    }

    static void setAutomatedStravaSyncEnabled(
            @Nullable SharedPreferences sp,
            @NonNull StravaSyncPref pref,
            boolean enabled
    ) {
        putBoolean(sp, pref.automatedKey, enabled);
    }

    @NonNull
    static String getStravaSyncIntervalDays(@Nullable SharedPreferences sp, @NonNull StravaSyncPref pref) {
        return getNonNullString(sp, pref.intervalKey, "1");
    }

    static void setStravaSyncIntervalDays(
            @Nullable SharedPreferences sp,
            @NonNull StravaSyncPref pref,
            @Nullable String intervalDays
    ) {
        putString(sp, pref.intervalKey, intervalDays);
    }

    // -- Cluster tuning lookups --

    @Nullable
    static TuningConfig getTuningConfigOrNull(@Nullable Context appContext) {
        if (TuningPreferencesDataStore.hasInitializedInstance() && appContext != null) {
            return TuningPreferencesDataStore.getInstance(appContext).getTuningConfig();
        }
        return null;
    }

    static float getClusterTolEndpoints(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterTolEndpoints()
                : getFloat(sp, TrainingApplication.SP_CLUSTER_TOL_ENDPOINTS, 200f);
    }

    static float getClusterTolApex(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterTolApex()
                : getFloat(sp, TrainingApplication.SP_CLUSTER_TOL_APEX, 400f);
    }

    static float getClusterTolDistance(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterTolDistance()
                : getFloat(sp, TrainingApplication.SP_CLUSTER_TOL_DISTANCE, 0.20f);
    }

    static boolean useSportTypeForClustering(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterUseSportType()
                : getBoolean(sp, TrainingApplication.SP_CLUSTER_USE_SPORT_TYPE, true);
    }

    static boolean useAltitudePosForClustering(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterUseAltitudePos()
                : getBoolean(sp, TrainingApplication.SP_CLUSTER_USE_ALTITUDE_POS, true);
    }

    static float getClusterTolAltitudePos(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterTolAltitudePos()
                : getFloat(sp, TrainingApplication.SP_CLUSTER_TOL_ALTITUDE_POS, 400f);
    }

    static float getClusterScoreThreshold(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getClusterScoreThreshold()
                : getFloat(sp, TrainingApplication.SP_CLUSTER_SCORE_THRESHOLD, 1.2f);
    }

    static boolean askOnNewClusterDuringImport(@Nullable Context appContext, @Nullable SharedPreferences sp) {
        TuningConfig config = getTuningConfigOrNull(appContext);
        return config != null
                ? config.getAskOnNewClusterDuringImport()
                : getBoolean(sp, TrainingApplication.SP_CLUSTER_ASK_ON_NEW_DURING_IMPORT, false);
    }

    // -- File export dispatch --

    static boolean exportToFile(@NonNull FileFormat fileFormat) {
        return switch (fileFormat) {
            case CSV -> TrainingApplication.exportToCSV();
            case GC -> TrainingApplication.exportToGCJson();
            case TCX -> TrainingApplication.exportToTCX();
            case GPX -> TrainingApplication.exportToGPX();
            case FIT -> TrainingApplication.exportToFIT();
            case RAW_SENSOR -> TrainingApplication.exportToRawSensor();
            case STRAVA -> TrainingApplication.uploadToStrava();
            case HEALTH_CONNECT -> false;
        };
    }

    static boolean uploadToCommunity(@NonNull FileFormat fileFormat) {
        return switch (fileFormat) {
            case STRAVA -> TrainingApplication.uploadToStrava();
            case HEALTH_CONNECT -> TrainingApplication.syncToHealthConnect();
            default -> false;
        };
    }
}
