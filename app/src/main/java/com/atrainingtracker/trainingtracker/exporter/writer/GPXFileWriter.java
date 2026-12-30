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
import android.database.Cursor;
import android.util.Log;

import androidx.annotation.NonNull;

import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.helpers.HavePressureSensor;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager;
import com.atrainingtracker.trainingtracker.database.WorkoutSamplesDatabaseManager.WorkoutSamplesDbHelper;
import com.atrainingtracker.trainingtracker.exporter.ExportInfo;

import java.io.BufferedWriter;
import java.io.IOException;
import java.text.ParseException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.concurrent.CancellationException;


public class GPXFileWriter extends BaseFileWriter {
    protected static final boolean WRITE_ONLY_ON_NEW_GEO_DATA = true;
    private static final String TAG = "GPXFileExporter";
    private static final boolean DEBUG = false;
    // DateFormats to convert from Db style dates to XML style dates (UTC)
    private static final DateTimeFormatter DB_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter XML_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    public GPXFileWriter(@NonNull Context context) {
        super(context);
    }

    // convert from "2012-03-29 16:23:05" to "2012-03-29T16:23:05Z"
    @NonNull
    protected static String dbTime2XMLTime(@NonNull String dbTime) throws ParseException {
        try {
            LocalDateTime ldt = LocalDateTime.parse(dbTime, DB_TIME_FORMATTER);
            return ldt.atOffset(ZoneOffset.UTC).format(XML_TIME_FORMATTER);
        } catch (DateTimeParseException e) {
            throw new ParseException("Unparseable date: " + dbTime, 0);
        }
    }

    @NonNull
    @Override
    protected ExportResult doExport(@NonNull ExportInfo exportInfo)
            throws IOException, ParseException {
        if (DEBUG) Log.d(TAG, "exportToFile");

        getHeaderData(exportInfo);

        try (BufferedWriter bufferedWriter = getBufferedWriter(exportInfo.getShortPath())) {
            // write the header data to the file
            bufferedWriter.write("<?xml version=\"1.0\"?>\n");
            String creatorName = TrainingApplication.getAppName();
            if (HavePressureSensor.havePressureSensor(mContext)) {
                creatorName += " with barometer";
            } // add "with barometer" when a barometer was/is available, see Strava API Documentations
            bufferedWriter.write("<gpx xmlns=\"http://www.topografix.com/GPX/1/1\" creator=\"" + TCXFileWriter.escapeXml(creatorName) + "\" version=\"1.1\" "
                    + "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" "
                    + "xsi:schemaLocation=\"http://www.topografix.com/GPX/1/1 http://www.topografix.com/GPX/1/1/gpx.xsd\"> \n");

            bufferedWriter.write(" <metadata>\n");
            bufferedWriter.write("  <time>" + dbTime2XMLTime(startTime) + "</time>\n");
            bufferedWriter.write(" </metadata>\n");
            bufferedWriter.write(" <trk>\n");
            String trimmedWorkoutName = workoutName != null ? workoutName.trim() : "";
            String trackName = !trimmedWorkoutName.isEmpty() ? trimmedWorkoutName : (startTime != null ? startTime : "");
            bufferedWriter.write("  <name>" + TCXFileWriter.escapeXml(trackName) + "</name>\n");
            String trimmedDescription = description != null ? description.trim() : "";
            if (!trimmedDescription.isEmpty()) {
                bufferedWriter.write("  <desc>" + TCXFileWriter.escapeXml(trimmedDescription) + "</desc>\n");
            }

            WorkoutSamplesDatabaseManager databaseManager = WorkoutSamplesDatabaseManager.getInstance(mContext);
            final boolean[] isSegmentOpenHolder = new boolean[]{false};
            final ParseException[] parseErrorHolder = new ParseException[1];
            databaseManager.<Void, IOException>queryAllSamples(exportInfo.getFileBaseName(), cursor -> {
                boolean isSegmentOpen = isSegmentOpenHolder[0];

                double altitude;
                double latitude = 0.0;
                double longitude = 0.0;
                double latitudeOld;
                double longitudeOld;

                long prevLineLap = -1;

                while (cursor != null && cursor.moveToNext()) {
                    if (isCancelled()) {
                        throw new CancellationException("GPX export cancelled at start of loop iteration");
                    }

                    int lap = cursor.getInt(cursor.getColumnIndexOrThrow(SensorType.LAP_NR.name()));
                    if (prevLineLap != lap) { // new lap
                        if (isSegmentOpen) { // finish previous lap segment
                            bufferedWriter.write("  </trkseg>\n");
                        }
                        bufferedWriter.write("  <trkseg>\n");
                        isSegmentOpen = true;
                    }
                    prevLineLap = lap;

                    // TODO: extensions with atemp, hr, cadence, distance, hr, temp as described on http://strava.github.io/api/v3/uploads/
                    if (haveGeo && dataValid(cursor, SensorType.LATITUDE.name()) && dataValid(cursor, SensorType.LONGITUDE.name())) {
                        latitudeOld = latitude;
                        longitudeOld = longitude;
                        latitude = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.LATITUDE.name()));
                        longitude = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.LONGITUDE.name()));

                        if (WRITE_ONLY_ON_NEW_GEO_DATA && latitude == latitudeOld && longitude == longitudeOld) {
                            // do nothing
                        } else {
                            bufferedWriter.write("   <trkpt lat=\"" + latitude + "\" lon=\"" + longitude + "\">\n");

                            if (haveAltitude && dataValid(cursor, SensorType.ALTITUDE.name())) {
                                altitude = cursor.getDouble(cursor.getColumnIndexOrThrow(SensorType.ALTITUDE.name()));
                                if (altitude >= -500.0 && altitude <= 9000.0) {
                                    bufferedWriter.write("    <ele>" + altitude + "</ele>\n");
                                }
                            }

                            String xmlTime;
                            try {
                                xmlTime = dbTime2XMLTime(cursor.getString(cursor.getColumnIndexOrThrow(WorkoutSamplesDbHelper.TIME)));
                            } catch (ParseException e) {
                                parseErrorHolder[0] = e;
                                isSegmentOpenHolder[0] = isSegmentOpen;
                                return null;
                            }
                            bufferedWriter.write("    <time>" + xmlTime + "</time>\n");

                            bufferedWriter.write("   </trkpt>\n");
                        }
                    }

                    if (isCancelled()) {
                        throw new CancellationException("GPX export cancelled post-I/O");
                    }
                }
                isSegmentOpenHolder[0] = isSegmentOpen;
                return null;
            });
            if (parseErrorHolder[0] != null) {
                throw parseErrorHolder[0];
            }

            // now the tail
            if (isSegmentOpenHolder[0]) {
                bufferedWriter.write("  </trkseg>\n");
            }
            bufferedWriter.write(" </trk>\n");
            bufferedWriter.write("</gpx>\n");
        } catch (CancellationException e) {
            deleteOutputFileSafely(exportInfo);
            throw e;
        }

        return new ExportResult(true, false, "Successfully exported to GPX File");
    }

}
