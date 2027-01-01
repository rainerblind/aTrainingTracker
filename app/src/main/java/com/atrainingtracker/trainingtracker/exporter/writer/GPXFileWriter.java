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

import com.atrainingtracker.banalservice.helpers.HavePressureSensor;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.exporter.ExportInfo;
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository;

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
            ParseException parseEx = new ParseException("Unparseable date: " + dbTime, 0);
            parseEx.initCause(e);
            throw parseEx;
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

            final boolean[] isSegmentOpenHolder = new boolean[]{false};
            final ParseException[] parseErrorHolder = new ParseException[1];
            final IOException[] ioErrorHolder = new IOException[1];
            final double[] prevGeo = new double[]{0.0, 0.0};
            final long[] prevLineLapHolder = new long[]{-1L};
            WorkoutRepository.getInstance(mContext).streamSamplesWhile(exportInfo.getFileBaseName(), sample -> {
                if (isCancelled()) {
                    throw new CancellationException("GPX export cancelled at start of loop iteration");
                }
                if (parseErrorHolder[0] != null || ioErrorHolder[0] != null) {
                    return false;
                }

                int lap = sample.getLapNr();
                try {
                    if (prevLineLapHolder[0] != lap) {
                        if (isSegmentOpenHolder[0]) {
                            bufferedWriter.write("  </trkseg>\n");
                        }
                        bufferedWriter.write("  <trkseg>\n");
                        isSegmentOpenHolder[0] = true;
                    }
                    prevLineLapHolder[0] = lap;

                    if (haveGeo && sample.getLatitude() != null && sample.getLongitude() != null) {
                        double latitude = sample.getLatitude();
                        double longitude = sample.getLongitude();

                        if (WRITE_ONLY_ON_NEW_GEO_DATA && latitude == prevGeo[0] && longitude == prevGeo[1]) {
                            // do nothing
                        } else {
                            prevGeo[0] = latitude;
                            prevGeo[1] = longitude;
                            bufferedWriter.write("   <trkpt lat=\"" + latitude + "\" lon=\"" + longitude + "\">\n");

                            if (haveAltitude && sample.getAltitude() != null) {
                                double altitude = sample.getAltitude();
                                if (altitude >= -500.0 && altitude <= 9000.0) {
                                    bufferedWriter.write("    <ele>" + altitude + "</ele>\n");
                                }
                            }

                            String xmlTime;
                            try {
                                xmlTime = dbTime2XMLTime(sample.getTime() != null ? sample.getTime() : "");
                            } catch (ParseException e) {
                                parseErrorHolder[0] = e;
                                return false;
                            }
                            bufferedWriter.write("    <time>" + xmlTime + "</time>\n");

                            bufferedWriter.write("   </trkpt>\n");
                        }
                    }
                } catch (IOException e) {
                    ioErrorHolder[0] = e;
                    return false;
                }

                if (isCancelled()) {
                    throw new CancellationException("GPX export cancelled post-I/O");
                }
                return true;
            });
            if (ioErrorHolder[0] != null) {
                throw ioErrorHolder[0];
            }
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
