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

package com.atrainingtracker.trainingtracker.exporter.writer;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.exporter.ExportInfo;
import com.atrainingtracker.trainingtracker.repositories.SportTypesRepository;
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository;
import com.atrainingtracker.trainingtracker.domain.laps.LapData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.CancellationException;

/**
 * Exporter responsible for generating GoldenCheetah-compatible JSON ride files (.json).
 * Conforms to GoldenCheetah Ride JSON specification (JsonRideFile.y, REQ-DAT-027).
 */
public class GCFileWriter extends BaseFileWriter {
    protected static final boolean WRITE_ONLY_ON_NEW_GEO_DATA = true;
    private static final String TAG = "GCFileExporter";
    private static final boolean DEBUG = false;

    public GCFileWriter(@NonNull Context context) {
        super(context);
    }

    /**
     * Converts SQLite UTC timestamp (yyyy-MM-dd HH:mm:ss) into GoldenCheetah ride timestamp (yyyy/MM/dd HH:mm:ss).
     * Thread-safe and locale-independent (REQ-DAT-027).
     *
     * @param dbTime Start time in SQLite UTC format.
     * @return Formatted GoldenCheetah UTC timestamp string.
     * @throws ParseException If the database timestamp cannot be parsed.
     */
    @NonNull
    protected static String dbTime2GCTime(@NonNull String dbTime) throws ParseException {
        SimpleDateFormat msdfFromDb = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        msdfFromDb.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat msdfToGC = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US);
        msdfToGC.setTimeZone(TimeZone.getTimeZone("UTC"));
        return msdfToGC.format(msdfFromDb.parse(dbTime));
    }

    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    @NonNull
    @Override
    protected ExportResult doExport(@NonNull ExportInfo exportInfo)
            throws IOException, IllegalArgumentException, JSONException, ParseException {
        if (DEBUG) Log.d(TAG, "exportWorkoutToFile");

        final String FORMAT_qq = "    \"%s\":\"%s\",\n";
        final String FORMAT_q = "    \"%s\":%s,\n";

        final String STARTTIME = "STARTTIME";
        final String RECINTSECS = "RECINTSECS";
        final String DEVICETYPE = "DEVICETYPE";
        final String IDENTIFIER = "IDENTIFIER";
        final String TAGS = "TAGS";
        final String DATA = "Data";
        final String SPORT = "Sport";
        final String SUB_SPORT = "SubSport";
        final String WORKOUT_CODE = "Workout Code";
        final String SECS = "SECS";
        final String KM = "KM";
        final String KPH = "KPH";
        final String WATTS = "WATTS";
        final String HR = "HR";
        final String CAD = "CAD";
        final String NM = "NM";
        final String ALT = "ALT";
        final String LAT = "LAT";
        final String LON = "LON";
        final String LRBALANCE = "LRBALANCE";
        final String LTE = "LTE";
        final String RTE = "RTE";
        final String LPS = "LPS";
        final String RPS = "RPS";

        getHeaderData(exportInfo);

        try (BufferedWriter bufferedWriter = getBufferedWriter(exportInfo.getShortPath())) {
            bufferedWriter.write("{\n");
            bufferedWriter.write("  \"RIDE\":{\n");
            if (startTime != null && !startTime.isEmpty()) {
                bufferedWriter.write(String.format(FORMAT_qq, STARTTIME, dbTime2GCTime(startTime) + " UTC"));
            }
            bufferedWriter.write(String.format(FORMAT_q, RECINTSECS, 1));
            bufferedWriter.write(String.format(FORMAT_qq, DEVICETYPE, TrainingApplication.getAppName()));
            bufferedWriter.write(String.format(FORMAT_qq, IDENTIFIER, ""));

            GoldenCheetahSportTags gcSportTags = ExportSportMapper.resolveGoldenCheetahTags(
                    mContext,
                    SportTypesRepository.getInstance(mContext),
                    sportTypeId,
                    indoorTrainerSession
            );

            JSONObject tags = new JSONObject();
            tags.put(DATA, data);
            tags.put(SPORT, gcSportTags.getSport());
            if (gcSportTags.getSubSport() != null && !gcSportTags.getSubSport().isEmpty()) {
                tags.put(SUB_SPORT, gcSportTags.getSubSport());
            }
            String workoutCode = (goal + " " + method).trim();
            tags.put(WORKOUT_CODE, workoutCode);
            if (workoutName != null && !workoutName.trim().isEmpty()) {
                tags.put("Workout Title", workoutName.trim());
            }
            if (description != null && !description.trim().isEmpty()) {
                tags.put("Notes", description.trim());
            }
            tags.put("Device", TrainingApplication.getAppName());
            bufferedWriter.write(String.format(FORMAT_q, TAGS, tags.toString()));

            // INTERVALS block (REQ-DAT-027)
            WorkoutRepository workoutRepository = WorkoutRepository.getInstance(mContext);
            List<LapData> laps = workoutRepository.getLaps(workoutID);
            if (laps != null && !laps.isEmpty()) {
                JSONArray intervalsArray = new JSONArray();
                int currentSec = 0;
                for (LapData lap : laps) {
                    JSONObject intervalObj = new JSONObject();
                    String lapName = lap.getName();
                    if (lapName == null || lapName.trim().isEmpty()) {
                        lapName = "Lap " + lap.getLapNr();
                    }
                    intervalObj.put("NAME", lapName);
                    intervalObj.put("START", currentSec);
                    currentSec += lap.getTimeTotalS();
                    intervalObj.put("STOP", currentSec);
                    intervalObj.put("COLOR", "#000000");
                    intervalsArray.put(intervalObj);
                }
                bufferedWriter.write("    \"INTERVALS\":" + intervalsArray.toString() + ",\n");
            }

            bufferedWriter.write("    \"SAMPLES\":[\n");

            final JSONException[] jsonErrorHolder = new JSONException[1];
            final IOException[] ioErrorHolder = new IOException[1];
            final boolean[] isFirstHolder = new boolean[]{true};
            final double[] prevGeo = new double[]{0.0, 0.0};
            workoutRepository.streamSamplesWhile(exportInfo.getFileBaseName(), sample -> {
                if (isCancelled()) {
                    throw new CancellationException("Export cancelled by WorkManager");
                }
                if (jsonErrorHolder[0] != null || ioErrorHolder[0] != null) {
                    return false;
                }
                if (sample.getTimeTotalS() != null) {
                    JSONObject sampleJson;
                    try {
                        sampleJson = new JSONObject();
                        sampleJson.put(SECS, sample.getTimeTotalS());

                        if (haveDistance && sample.getDistanceM() != null) {
                            sampleJson.put(KM, round3(sample.getDistanceM() / 1000.0));
                        }
                        if (haveSpeed && sample.getSpeedMps() != null) {
                            sampleJson.put(KPH, round3(sample.getSpeedMps() * 3.6));
                        }
                        if (havePower && sample.getPower() != null) {
                            sampleJson.put(WATTS, round1(sample.getPower()));
                        }
                        if (havePower && sample.getPedalPowerBalance() != null) {
                            sampleJson.put(LRBALANCE, round1(sample.getPedalPowerBalance()));
                        }
                        if (havePower && sample.getTorqueEffectivenessL() != null) {
                            sampleJson.put(LTE, round1(sample.getTorqueEffectivenessL()));
                        }
                        if (havePower && sample.getTorqueEffectivenessR() != null) {
                            sampleJson.put(RTE, round1(sample.getTorqueEffectivenessR()));
                        }
                        if (havePower && sample.getPedalSmoothnessL() != null) {
                            sampleJson.put(LPS, round1(sample.getPedalSmoothnessL()));
                        }
                        if (havePower && sample.getPedalSmoothnessR() != null) {
                            sampleJson.put(RPS, round1(sample.getPedalSmoothnessR()));
                        }
                        if (haveHR && sample.getHr() != null) {
                            sampleJson.put(HR, sample.getHr());
                        }
                        if (haveCadence && sample.getCadence() != null) {
                            sampleJson.put(CAD, round1(sample.getCadence()));
                        }
                        if (haveTorque && sample.getTorque() != null) {
                            sampleJson.put(NM, round3(sample.getTorque()));
                        }
                        if (haveAltitude && sample.getAltitude() != null) {
                            sampleJson.put(ALT, round1(sample.getAltitude()));
                        }
                        if (!indoorTrainerSession && haveGeo
                                && sample.getLatitude() != null
                                && sample.getLongitude() != null) {
                            double latitude = sample.getLatitude();
                            double longitude = sample.getLongitude();
                            if (WRITE_ONLY_ON_NEW_GEO_DATA && latitude == prevGeo[0] && longitude == prevGeo[1]) {
                                // do nothing
                            } else {
                                prevGeo[0] = latitude;
                                prevGeo[1] = longitude;
                                sampleJson.put(LAT, latitude);
                                sampleJson.put(LON, longitude);
                            }
                        }
                    } catch (JSONException e) {
                        jsonErrorHolder[0] = e;
                        return false;
                    }

                    try {
                        bufferedWriter.write(getSamplePrefix(isFirstHolder[0]) + sampleJson.toString());
                    } catch (IOException e) {
                        ioErrorHolder[0] = e;
                        return false;
                    }
                    isFirstHolder[0] = false;
                    if (isCancelled()) {
                        throw new CancellationException("Export cancelled by WorkManager");
                    }
                }
                return true;
            });
            if (ioErrorHolder[0] != null) {
                throw ioErrorHolder[0];
            }
            if (jsonErrorHolder[0] != null) {
                throw jsonErrorHolder[0];
            }

            bufferedWriter.write("\n    ]\n");
            bufferedWriter.write("  }\n");
            bufferedWriter.write("}\n");
        } catch (CancellationException e) {
            deleteOutputFileSafely(exportInfo);
            throw e;
        }

        return new ExportResult(true, false, "Successfully exported to GC File");
    }
}
