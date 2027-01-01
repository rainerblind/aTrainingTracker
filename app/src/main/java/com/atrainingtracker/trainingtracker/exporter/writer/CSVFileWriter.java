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
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atrainingtracker.banalservice.sensor.SensorType;
import com.atrainingtracker.banalservice.sensor.SensorValueType;
import com.atrainingtracker.trainingtracker.TrainingApplication;
import com.atrainingtracker.trainingtracker.exporter.ExportInfo;
import com.atrainingtracker.trainingtracker.repositories.WorkoutRepository;
import com.atrainingtracker.util.EnumUtils;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;

public class CSVFileWriter extends BaseFileWriter {
    private static final String TAG = "CSVFileExporter";
    private static final boolean DEBUG = TrainingApplication.getDebug(false);
    private static final String DEVICE_DELIMITER = " (";
    private static final String[] LOCATION_SOURCE_SUFFIXES = {
            "_gps", "_network", "_google_fused", "_att_fused"
    };

    public CSVFileWriter(@NonNull Context context) {
        super(context);
    }


    @Override
    protected void onFinished(@NonNull ExportInfo exportInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            copyFileToDownloads(exportInfo);
        }
    }

    @NonNull
    @Override
    public ExportResult doExport(@NonNull ExportInfo exportInfo)
            throws IOException {
        if (DEBUG) Log.d(TAG, "exportToFile: " + exportInfo.getFileBaseName());

        final IOException[] ioErrorHolder = new IOException[1];
        WorkoutRepository.getInstance(mContext).streamRawSampleTable(exportInfo.getFileBaseName(), (columnNames, rows) -> {
            List<String> sortedNames = new LinkedList<>();
            List<String> unsortedNames = new LinkedList<>();

            Map<String, SensorValueType> columnName2Type = new HashMap<>();
            Map<String, Integer> columnName2Index = new HashMap<>();

            for (int i = 0; i < columnNames.size(); i++) {
                String columnName = columnNames.get(i);
                columnName2Index.put(columnName, i);
                if (isMetadataColumn(columnName)) {
                    sortedNames.add(columnName);
                    columnName2Type.put(columnName, SensorValueType.STRING);
                    continue;
                }

                String sensorTypeName = extractSourcedSensorTypeName(columnName);
                if (sensorTypeName != null) {
                    unsortedNames.add(columnName);
                    if (DEBUG) Log.i(TAG, columnName + " is a " + sensorTypeName);
                } else {
                    if (DEBUG) Log.i(TAG, columnName + " is already a SensorType");
                    sortedNames.add(columnName);
                    sensorTypeName = columnName;
                }

                SensorType sensorType = EnumUtils.safeValueOfOrNull(SensorType.class, sensorTypeName, TAG);
                columnName2Type.put(columnName, sensorType != null ? sensorType.getSensorValueType() : SensorValueType.STRING);
            }

            Collections.sort(unsortedNames);
            sortedNames.addAll(unsortedNames);

            try (Rfc4180CsvWriter csvWrite = new Rfc4180CsvWriter(getBufferedWriter(exportInfo.getShortPath()))) {
                csvWrite.writeNext(sortedNames.toArray(new String[0]));

                String[] columnString = new String[columnNames.size()];

                rows.forEach(row -> {
                    if (isCancelled()) {
                        throw new CancellationException("Export cancelled by WorkManager");
                    }
                    if (ioErrorHolder[0] != null) {
                        return false;
                    }
                    int csvIndex = 0;

                    for (String columnName : sortedNames) {
                        Integer columnIndexObj = columnName2Index.get(columnName);
                        int columnIndex = columnIndexObj != null ? columnIndexObj : -1;

                        if (columnIndex < 0 || row.isNull(columnIndex)) {
                            columnString[csvIndex] = "";
                        } else {
                            switch (columnName2Type.get(columnName)) {
                                case DOUBLE:
                                    columnString[csvIndex] = Double.toString(row.getDouble(columnIndex));
                                    break;
                                case INTEGER:
                                    columnString[csvIndex] = Integer.toString(row.getInt(columnIndex));
                                    break;
                                case STRING:
                                default:
                                    columnString[csvIndex] = row.getString(columnIndex);
                                    break;
                            }
                        }

                        csvIndex++;
                    }
                    try {
                        csvWrite.writeNext(columnString);
                    } catch (IOException ioe) {
                        if (ioErrorHolder[0] == null) {
                            ioErrorHolder[0] = ioe;
                        }
                        return false;
                    }
                    if (isCancelled()) {
                        throw new CancellationException("Export cancelled by WorkManager");
                    }
                    return true;
                });
            } catch (CancellationException e) {
                deleteOutputFileSafely(exportInfo);
                throw e;
            } catch (IOException e) {
                if (ioErrorHolder[0] == null) {
                    ioErrorHolder[0] = e;
                } else if (e != ioErrorHolder[0]) {
                    ioErrorHolder[0].addSuppressed(e);
                }
            }
        });
        if (ioErrorHolder[0] != null) {
            throw ioErrorHolder[0];
        }

        return new ExportResult(true, false, "Successfully exported to CSV");
    }

    /**
     * Returns {@code true} for non-sensor {@code WorkoutSamples.db} metadata columns
     * ({@code _id}, {@code time}) so they are exported verbatim without enum lookup.
     */
    private static boolean isMetadataColumn(@Nullable String columnName) {
        return WorkoutRepository.isSampleMetadataColumn(columnName);
    }

    /**
     * Extracts the canonical {@link SensorType} prefix from a source-qualified sample column
     * (splitting on the first {@code " ("} before checking location suffixes so nested parentheses
     * like {@code ALTITUDE (Topografische Höhe (DEM))} resolve cleanly), or {@code null} if unsourced.
     */
    @Nullable
    static String extractSourcedSensorTypeName(@NonNull String columnName) {
        int parenIndex = columnName.indexOf(DEVICE_DELIMITER);
        if (parenIndex > 0) {
            return columnName.substring(0, parenIndex);
        }
        for (String suffix : LOCATION_SOURCE_SUFFIXES) {
            if (columnName.endsWith(suffix) && columnName.length() > suffix.length()) {
                return columnName.substring(0, columnName.length() - suffix.length());
            }
        }
        return null;
    }

}
