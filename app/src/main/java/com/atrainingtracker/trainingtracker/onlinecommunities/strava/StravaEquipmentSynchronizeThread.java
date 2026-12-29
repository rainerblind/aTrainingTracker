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

package com.atrainingtracker.trainingtracker.onlinecommunities.strava;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.banalservice.BSportType;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.database.EquipmentDbHelper;
import com.atrainingtracker.trainingtracker.repositories.EquipmentRepository;
import com.atrainingtracker.trainingtracker.util.AppHttpClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Headless background worker thread for fetching and synchronizing Strava equipment (bikes and shoes).
 *
 * Operates purely as a headless background task without displaying modal progress dialogs,
 * toasts, or window-blocking UI notifications (REQ-EXP-017, ATT-1242, REQ-EXP-055.4, ATT-10193).
 *
 * Concurrency & Invariants:
 * - Acquires/releases atomic single-winner sync state via {@link EquipmentRepository#tryAcquireSync()}
 *   and {@link EquipmentRepository#releaseSync()} (REQ-EXP-016, REQ-EXP-055.4).
 * - Routes all HTTP requests through bounded timeouts derived from {@link AppHttpClient#newBuilder()}.
 * - Retains application context to prevent Activity memory leaks across network I/O.
 * - Broadcasts {@link #SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED} upon completion for UI receivers.
 */
public class StravaEquipmentSynchronizeThread extends Thread {

    public static final String SYNCHRONIZE_EQUIPMENT_STRAVA_START = "de.rainerblind.trainingtracker.equipment.StravaEquipmentHelper.SYNCHRONIZE_EQUIPMENT_STRAVA_START";
    public static final String SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED = "de.rainerblind.trainingtracker.equipment.StravaEquipmentHelper.SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED";

    public enum SyncOutcome { SUCCESS, RETRYABLE_FAILURE, PERMANENT_FAILURE, SKIPPED_ALREADY_SYNCING, NOT_CONNECTED }

    private static final String STRAVA_URL_ATHLETE = "https://www.strava.com/api/v3/athlete";
    private static final String STRAVA_URL_GEAR = "https://www.strava.com/api/v3/gear";
    private static final String AUTHORIZATION = "Authorization";
    private static final String BEARER = "Bearer";
    private static final String MESSAGE = "message";
    private static final String BIKES = "bikes";
    private static final String SHOES = "shoes";
    private static final String ID = "id";
    private static final String NAME = "name";
    private static final String FRAME_TYPE = "frame_type";
    private static final String RETIRED = "retired";
    private static final String UPDATING_FAILED = "updating failed";

    private static final String TAG = "StravaEquipmentThread";
    private static final boolean DEBUG = TrainingApplication.getDebug(false);

    private static final OkHttpClient DEFAULT_HTTP_CLIENT = AppHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build();

    private final Context mContext;
    private final OkHttpClient mHttpClient;
    private volatile SyncOutcome mLastOutcome;

    public StravaEquipmentSynchronizeThread(@NonNull Context context) {
        this(context, DEFAULT_HTTP_CLIENT);
    }

    StravaEquipmentSynchronizeThread(@NonNull Context context, @NonNull OkHttpClient httpClient) {
        Context appContext = context.getApplicationContext();
        mContext = appContext != null ? appContext : context;
        mHttpClient = httpClient;
    }

    @Nullable public SyncOutcome getLastOutcome() { return mLastOutcome; }

    @NonNull OkHttpClient getHttpClient() { return mHttpClient; }

    @Override
    public void run() {
        if (!EquipmentRepository.tryAcquireSync()) {
            if (DEBUG) Log.w(TAG, "Equipment synchronization already in progress. Ignoring duplicate execution.");
            mLastOutcome = SyncOutcome.SKIPPED_ALREADY_SYNCING;
            return;
        }

        try {
            final String result = getStravaEquipment();
            if (DEBUG) Log.d(TAG, "updated Strava equipment: " + result + " (outcome=" + mLastOutcome + ")");

            if (mLastOutcome == SyncOutcome.SUCCESS) {
                TrainingApplication.setLastUpdateTimeOfStravaEquipment(result);
            }
            try {
                mContext.sendBroadcast(new Intent(SYNCHRONIZE_EQUIPMENT_STRAVA_FINISHED)
                        .setPackage(mContext.getPackageName()));
            } catch (Exception e) {
                if (DEBUG) Log.e(TAG, "Failed to send equipment sync finished broadcast", e);
            }
        } catch (Throwable t) {
            mLastOutcome = SyncOutcome.RETRYABLE_FAILURE;
            Log.e(TAG, "Unexpected error in equipment synchronization thread", t);
        } finally {
            EquipmentRepository.releaseSync();
        }
    }

    @NonNull
    private String getStravaEquipment() {
        if (DEBUG) Log.d(TAG, "getStravaEquipment");

        String accessToken = StravaHelper.getRefreshedAccessToken();
        if (accessToken == null || accessToken.trim().isEmpty()) {
            Log.e(TAG, "Not connected to Strava (null or empty access token)");
            mLastOutcome = SyncOutcome.NOT_CONNECTED;
            return "Not connected to Strava";
        }

        Request request = new Request.Builder()
                .url(STRAVA_URL_ATHLETE)
                .get()
                .addHeader(AUTHORIZATION, BEARER + " " + accessToken)
                .build();

        try (Response response = mHttpClient.newCall(request).execute()) {
            int responseCode = response.code();
            ResponseBody responseBody = response.body();
            String bodyText = responseBody != null ? responseBody.string() : "";

            if (DEBUG) Log.d(TAG, "getStravaEquipment completed: responseCode=" + responseCode);

            if (responseCode == 401) {
                Log.e(TAG, "Strava equipment sync unauthorized (401)");
                mLastOutcome = SyncOutcome.PERMANENT_FAILURE;
                return "Unauthorized (401)";
            }
            if (responseCode == 429) {
                String limit = response.header("X-RateLimit-Limit");
                String usage = response.header("X-RateLimit-Usage");
                Log.w(TAG, "Strava equipment sync rate limit exceeded (429): limit=" + limit + ", usage=" + usage);
                mLastOutcome = SyncOutcome.RETRYABLE_FAILURE;
                return "Rate limit exceeded (429)";
            }
            if (responseCode >= 500 && responseCode < 600) {
                Log.w(TAG, "Strava equipment sync server error (" + responseCode + ")");
                mLastOutcome = SyncOutcome.RETRYABLE_FAILURE;
                return "Strava server error (" + responseCode + ")";
            }
            if (!response.isSuccessful()) {
                String errorMessage = extractErrorMessage(bodyText);
                Log.e(TAG, "Strava equipment sync HTTP error (" + responseCode + "): " + errorMessage);
                mLastOutcome = SyncOutcome.PERMANENT_FAILURE;
                return errorMessage != null ? errorMessage : ("HTTP error (" + responseCode + ")");
            }
            if (bodyText.trim().isEmpty()) {
                Log.e(TAG, "Strava equipment sync returned empty 2xx response body");
                mLastOutcome = SyncOutcome.RETRYABLE_FAILURE;
                return UPDATING_FAILED;
            }

            JSONObject responseJson = new JSONObject(bodyText);
            if (responseJson.has(MESSAGE) && responseJson.has("errors")) {
                String message = responseJson.optString(MESSAGE, UPDATING_FAILED);
                Log.e(TAG, "Strava Error: " + message);
                mLastOutcome = SyncOutcome.PERMANENT_FAILURE;
                return message;
            }

            return fillDbFromJsonObject(responseJson, accessToken);
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Error fetching equipment", e);
            mLastOutcome = SyncOutcome.RETRYABLE_FAILURE;
            return UPDATING_FAILED;
        }
    }

    @Nullable
    private String extractErrorMessage(@NonNull String bodyText) {
        if (bodyText.trim().isEmpty()) return null;
        try {
            JSONObject json = new JSONObject(bodyText);
            if (json.has(MESSAGE) && !json.isNull(MESSAGE)) {
                String msg = json.optString(MESSAGE, "");
                return msg.trim().isEmpty() ? null : msg;
            }
        } catch (JSONException ignored) {
            return null;
        }
        return null;
    }

    @NonNull String fillDbFromJsonObject(@NonNull JSONObject jsonObject) { return fillDbFromJsonObject(jsonObject, null); }

    @NonNull
    String fillDbFromJsonObject(@NonNull JSONObject jsonObject, @Nullable String accessToken) {
        if (!jsonObject.has(SHOES) && !jsonObject.has(BIKES)) {
            Log.w(TAG, "Strava athlete payload missing gear arrays (profile:read_all permission missing)");
            mLastOutcome = SyncOutcome.PERMANENT_FAILURE;
            return "No gear returned (missing profile:read_all permission)";
        }

        boolean isSubscriber = jsonObject.optBoolean("summit", false) || jsonObject.optBoolean("premium", false);
        JSONObject athleteObj = jsonObject.optJSONObject("athlete");
        if (athleteObj != null) {
            isSubscriber = isSubscriber || athleteObj.optBoolean("summit", false) || athleteObj.optBoolean("premium", false);
        }
        TrainingApplication.setStravaSubscriber(isSubscriber);

        try {
            EquipmentDbHelper equipmentDbHelper = EquipmentDbHelper.getInstance(mContext);

            if (DEBUG) Log.d(TAG, "checking strava shoes");
            if (jsonObject.has(SHOES) && !jsonObject.isNull(SHOES)) {
                JSONArray shoes = jsonObject.getJSONArray(SHOES);
                for (int i = 0; i < shoes.length(); i++) {
                    JSONObject shoe = shoes.getJSONObject(i);
                    String id = shoe.getString(ID);
                    String name = shoe.getString(NAME);
                    boolean retired = shoe.optBoolean(RETIRED, false);

                    if (DEBUG) Log.d(TAG, "got shoe: " + name + " id: " + id + " retired: " + retired);

                    equipmentDbHelper.addOrUpdateStravaGear(
                            id,
                            name,
                            0,
                            BSportType.RUN.name(),
                            retired
                    );
                }
            }

            if (DEBUG) Log.d(TAG, "checking strava bikes");
            if (jsonObject.has(BIKES) && !jsonObject.isNull(BIKES)) {
                JSONArray bikes = jsonObject.getJSONArray(BIKES);
                Map<String, Integer> cachedFrameTypes = loadCachedBikeFrameTypes(equipmentDbHelper);
                String effectiveToken = accessToken;
                boolean gearFetchBlocked = false;

                for (int i = 0; i < bikes.length(); i++) {
                    JSONObject bike = bikes.getJSONObject(i);
                    String id = bike.getString(ID);
                    String name = bike.getString(NAME);
                    boolean retired = bike.optBoolean(RETIRED, false);

                    int frameType = 0;
                    if (bike.has(FRAME_TYPE) && !bike.isNull(FRAME_TYPE)) {
                        frameType = bike.optInt(FRAME_TYPE, 0);
                    } else if (cachedFrameTypes.containsKey(id)) {
                        Integer cached = cachedFrameTypes.get(id);
                        frameType = cached != null ? cached : 0;
                    } else if (!gearFetchBlocked) {
                        if (effectiveToken == null || effectiveToken.trim().isEmpty()) {
                            effectiveToken = StravaHelper.getRefreshedAccessToken();
                        }
                        if (effectiveToken != null && !effectiveToken.trim().isEmpty()) {
                            GearDetailResult detail = fetchStravaGearDetails(id, effectiveToken);
                            frameType = detail.frameType;
                            if (!bike.has(RETIRED) && detail.hasRetired) {
                                retired = detail.retired;
                            }
                            if (detail.haltFurtherFetches) {
                                gearFetchBlocked = true;
                            }
                        }
                    }

                    if (DEBUG) Log.d(TAG, "got bike " + name + ": frameType=" + frameType + ", retired=" + retired);

                    equipmentDbHelper.addOrUpdateStravaGear(
                            id,
                            name,
                            frameType,
                            BSportType.BIKE.name(),
                            retired
                    );
                }
            }

            mLastOutcome = SyncOutcome.SUCCESS;
            return DateFormat.getDateTimeInstance().format(new Date());
        } catch (Exception e) {
            Log.e(TAG, "Error parsing or persisting equipment JSON", e);
            mLastOutcome = SyncOutcome.RETRYABLE_FAILURE;
            return UPDATING_FAILED;
        }
    }

    @NonNull
    private Map<String, Integer> loadCachedBikeFrameTypes(@NonNull EquipmentDbHelper equipmentDbHelper) {
        Map<String, Integer> cached = new HashMap<>();
        List<EquipmentDbHelper.EquipmentData> existingBikes = equipmentDbHelper.getEquipmentItems(BSportType.BIKE);
        if (existingBikes != null) {
            for (EquipmentDbHelper.EquipmentData item : existingBikes) {
                if (item != null && item.stravaId != null && !item.stravaId.trim().isEmpty() && item.frameType > 0) {
                    cached.put(item.stravaId.trim(), item.frameType);
                }
            }
        }
        return cached;
    }

    private static final class GearDetailResult {
        final int frameType;
        final boolean hasRetired;
        final boolean retired;
        final boolean haltFurtherFetches;

        GearDetailResult(int frameType, boolean hasRetired, boolean retired, boolean haltFurtherFetches) {
            this.frameType = frameType; this.hasRetired = hasRetired; this.retired = retired; this.haltFurtherFetches = haltFurtherFetches;
        }
    }

    @NonNull
    private GearDetailResult fetchStravaGearDetails(@NonNull String bikeId, @NonNull String accessToken) {
        Request request = new Request.Builder()
                .url(STRAVA_URL_GEAR + "/" + bikeId)
                .get()
                .addHeader(AUTHORIZATION, BEARER + " " + accessToken)
                .build();

        try (Response response = mHttpClient.newCall(request).execute()) {
            int responseCode = response.code();
            if (responseCode == 429 || responseCode == 401) {
                Log.w(TAG, "Halting remaining /gear fetches due to HTTP " + responseCode + " for " + bikeId);
                return new GearDetailResult(0, false, false, true);
            }
            if (!response.isSuccessful()) {
                Log.w(TAG, "Non-2xx HTTP " + responseCode + " fetching frame type for " + bikeId);
                return new GearDetailResult(0, false, false, false);
            }
            ResponseBody body = response.body();
            String responseText = body != null ? body.string() : "";
            if (responseText.trim().isEmpty()) {
                return new GearDetailResult(0, false, false, false);
            }
            JSONObject responseJson = new JSONObject(responseText);
            int frameType = responseJson.has(FRAME_TYPE) && !responseJson.isNull(FRAME_TYPE)
                    ? responseJson.optInt(FRAME_TYPE, 0)
                    : 0;
            boolean hasRetired = responseJson.has(RETIRED) && !responseJson.isNull(RETIRED);
            boolean retired = hasRetired && responseJson.optBoolean(RETIRED, false);
            return new GearDetailResult(frameType, hasRetired, retired, false);
        } catch (IOException | JSONException e) {
            Log.e(TAG, "Error fetching frame type for " + bikeId, e);
            return new GearDetailResult(0, false, false, false);
        }
    }
}
