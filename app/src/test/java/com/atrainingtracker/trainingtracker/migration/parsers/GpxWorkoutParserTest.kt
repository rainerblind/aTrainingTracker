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

package com.atrainingtracker.trainingtracker.migration.parsers

import android.content.ContentValues
import android.content.Context
import android.location.Location
import android.util.Log
import android.util.Xml
import com.atrainingtracker.banalservice.BSportType
import com.atrainingtracker.banalservice.database.SportTypeDatabaseManager
import com.atrainingtracker.banalservice.sensor.SensorType
import com.atrainingtracker.trainingtracker.testing.Tst
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Targeted unit tests for [GpxWorkoutParser] (REQ-MIG-038, TST-MIG-035, REQ-MIG-055, TST-MIG-055).
 */
// Linked test specs: TST-MIG-035, TST-MIG-055, TST-MIG-055.1, TST-MIG-055.2
class GpxWorkoutParserTest {

    private lateinit var mockContext: Context
    private lateinit var mockSportTypeDb: SportTypeDatabaseManager
    private val contentValueStores = java.util.Collections.synchronizedMap(java.util.IdentityHashMap<ContentValues, MutableMap<String, Any?>>())

    private fun io.mockk.MockKAnswerScope<*, *>.getRealInstance(): ContentValues {
        try {
            var obj: Any? = call.invocation.originalCall
            while (obj != null) {
                for (f in obj.javaClass.declaredFields) {
                    if (f.name == "self" || f.name == "\$self" || f.name.endsWith("\$self")) {
                        f.isAccessible = true
                        val s = f.get(obj)
                        if (s is ContentValues && s !== this.self) {
                            return s
                        }
                    }
                }
                val nextField = obj.javaClass.declaredFields.firstOrNull { 
                    it.name.contains("originalCall") || it.name.contains("callable") 
                }
                obj = nextField?.apply { isAccessible = true }?.get(obj)
            }
        } catch (_: Exception) { }
        return self as ContentValues
    }

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any<String>(), any<String>()) } returns 0
        every { Log.w(any<String>(), any<String>(), any()) } returns 0
        every { Log.e(any<String>(), any<String>()) } returns 0
        every { Log.e(any<String>(), any<String>(), any()) } returns 0
        every { Log.d(any<String>(), any<String>()) } returns 0
        every { Log.i(any<String>(), any<String>()) } returns 0

        mockkStatic(Xml::class)
        every { Xml.newPullParser() } answers {
            org.kxml2.io.KXmlParser()
        }

        mockkStatic(Location::class)
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val results = args[4] as FloatArray
            results[0] = 500f
        }

        mockContext = mockk(relaxed = true)
        mockSportTypeDb = mockk(relaxed = true)
        every { mockSportTypeDb.getSportTypeIdFromTcxName("Cycling") } returns 2L
        every { mockSportTypeDb.getBSportType(2L) } returns BSportType.BIKE
        mockkStatic(SportTypeDatabaseManager::class)
        every { SportTypeDatabaseManager.getInstance(any()) } returns mockSportTypeDb

        contentValueStores.clear()
        mockkConstructor(ContentValues::class)
        every { constructedWith<ContentValues>().put(any<String>(), any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<String>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Long>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Long>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Int>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Int>()
        }
        every { constructedWith<ContentValues>().put(any<String>(), any<Double>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores.computeIfAbsent(cv) { mutableMapOf() }
            map[firstArg<String>()] = secondArg<Double>()
        }
        every { constructedWith<ContentValues>().containsKey(any<String>()) } answers {
            val cv = getRealInstance()
            val map = contentValueStores[cv]
            map?.containsKey(firstArg<String>()) ?: false
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun testParseValidGpx() {
        val gpxContent = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1"
                 xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">
              <trk>
                <name>Afternoon Ride</name>
                <type>Cycling</type>
                <trkseg>
                  <trkpt lat="48.137154" lon="11.576124">
                    <ele>520.0</ele>
                    <time>2026-10-15T14:00:00Z</time>
                    <extensions>
                      <gpxtpx:TrackPointExtension>
                        <gpxtpx:hr>130</gpxtpx:hr>
                        <gpxtpx:cad>85</gpxtpx:cad>
                      </gpxtpx:TrackPointExtension>
                    </extensions>
                  </trkpt>
                  <trkpt lat="48.140000" lon="11.580000">
                    <ele>540.0</ele>
                    <time>2026-10-15T14:05:00Z</time>
                    <extensions>
                      <gpxtpx:TrackPointExtension>
                        <gpxtpx:hr>145</gpxtpx:hr>
                        <gpxtpx:cad>90</gpxtpx:cad>
                      </gpxtpx:TrackPointExtension>
                    </extensions>
                  </trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val tempFile = File.createTempFile("test_ride", ".gpx")
        try {
            tempFile.writeText(gpxContent)
            val result = GpxWorkoutParser.parse(tempFile, mockContext)
            assertTrue("GpxWorkoutParser should succeed", result.isSuccess)
            val workout = result.getOrThrow()

            assertEquals("Afternoon Ride", workout.workoutName)
            assertEquals("Cycling", workout.sportName)
            assertEquals(BSportType.BIKE, workout.bSportType)
            assertEquals(2L, workout.resolvedSportId)
            assertEquals("2026-10-15 14:00:00", workout.firstTime)
            assertEquals("2026-10-15 14:05:00", workout.lastTime)
            assertEquals(2, workout.points.size)
            assertEquals(2, workout.altitudes.size)
            assertEquals(520.0, workout.minAltVal, 0.001)
            assertEquals(540.0, workout.maxAltVal, 0.001)
            assertEquals(1, workout.parsedLaps.size)
            assertEquals(500.0, workout.parsedLaps[0].distanceMeters, 0.001)
            assertTrue(workout.foundSensors.contains(SensorType.HR))
            assertTrue(workout.foundSensors.contains(SensorType.CADENCE))
            assertTrue(workout.foundSensors.contains(SensorType.ALTITUDE))
            assertTrue(workout.foundSensors.contains(SensorType.DISTANCE_m))
            assertEquals(2, workout.bufferedSamples.size)
        } finally {
            tempFile.delete()
        }
    }

    /**
     * TST-MIG-055.2: Verifies DST spring-forward/fall-back boundaries under Europe/Berlin,
     * numeric offsets (+02:00, -05:00), fractional seconds (.SSS), bare local ISO, lap duration,
     * and malformed raw-string fallback without +1h DST shift.
     */
    @Test
    fun testParseDstBoundariesOffsetsAndFractionalSeconds_TST_MIG_055_2() {
        val originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            val gpxContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
                  <trk>
                    <name>DST &amp; Offsets</name>
                    <type>Cycling</type>
                    <trkseg>
                      <trkpt lat="48.10" lon="11.50"><time>2026-03-29T02:30:00Z</time></trkpt>
                      <trkpt lat="48.11" lon="11.51"><time>2026-03-29T02:35:00.789Z</time></trkpt>
                    </trkseg>
                  </trk>
                </gpx>
            """.trimIndent()
            val result = GpxWorkoutParser.parse(gpxContent.byteInputStream(), mockContext)
            assertTrue(result.isSuccess)
            val workout = result.getOrThrow()
            assertEquals("2026-03-29 02:30:00", workout.firstTime)
            assertEquals("2026-03-29 02:35:00", workout.lastTime)
            assertEquals(300.0, workout.parsedLaps[0].totalTimeSeconds, 0.001)

            val offsetFallBackGpx = """
                <?xml version="1.0" encoding="UTF-8"?>
                <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
                  <trk>
                    <trkseg>
                      <trkpt lat="48.10" lon="11.50"><time>2026-10-25T04:30:00+02:00</time></trkpt>
                      <trkpt lat="48.11" lon="11.51"><time>2026-10-25T02:30:00</time></trkpt>
                      <trkpt lat="48.12" lon="11.52"><time>2026-10-25T00:00:00-05:00</time></trkpt>
                    </trkseg>
                  </trk>
                </gpx>
            """.trimIndent()
            val offsetWorkout = GpxWorkoutParser.parse(offsetFallBackGpx.byteInputStream(), mockContext).getOrThrow()
            assertEquals("2026-10-25 02:30:00", offsetWorkout.firstTime)
            assertEquals("2026-10-25 05:00:00", offsetWorkout.lastTime)
            assertEquals(9000.0, offsetWorkout.parsedLaps[0].totalTimeSeconds, 0.001)

            val malformedGpx = """
                <?xml version="1.0" encoding="UTF-8"?>
                <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
                  <trk><trkseg><trkpt lat="48.10" lon="11.50"><time>not-a-timestamp</time></trkpt></trkseg></trk>
                </gpx>
            """.trimIndent()
            val malformedWorkout = GpxWorkoutParser.parse(malformedGpx.byteInputStream(), mockContext).getOrThrow()
            assertEquals("not-a-timestamp", malformedWorkout.firstTime)
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    /**
     * TST-MIG-055.1: Concurrent multi-thread parsing across 4 worker threads produces
     * deterministic timestamps without SimpleDateFormat race corruption.
     */
    @Test
    fun testConcurrentMultiThreadGpxParsing_isDeterministic_TST_MIG_055_1() {
        val threadCount = 4
        val iterationsPerThread = 25
        val pool = Executors.newFixedThreadPool(threadCount)
        val ready = CountDownLatch(threadCount)
        val go = CountDownLatch(1)
        try {
            val futures = (0 until threadCount).map { workerIdx ->
                val day = 10 + workerIdx
                val xml = """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
                      <trk>
                        <trkseg>
                          <trkpt lat="48.1" lon="11.5"><time>2026-05-${day}T06:15:00Z</time></trkpt>
                          <trkpt lat="48.2" lon="11.6"><time>2026-05-${day}T06:25:00Z</time></trkpt>
                        </trkseg>
                      </trk>
                    </gpx>
                """.trimIndent()
                pool.submit(Callable {
                    ready.countDown()
                    assertTrue(go.await(5, TimeUnit.SECONDS))
                    repeat(iterationsPerThread) {
                        val workout = GpxWorkoutParser.parse(xml.byteInputStream(), mockContext).getOrThrow()
                        assertEquals("2026-05-$day 06:15:00", workout.firstTime)
                        assertEquals("2026-05-$day 06:25:00", workout.lastTime)
                        assertEquals(600.0, workout.parsedLaps[0].totalTimeSeconds, 0.001)
                    }
                })
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            go.countDown()
            futures.forEach { it.get(15, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    /**
     * TST-MIG-058.3: Verifies GpxWorkoutParser tracks true peak maxSpeed from explicit <speed>
     * tags while rejecting implausible outliers (> 100 m/s or negative).
     */
    @Test
    fun testParseGpx_maxSpeedUsesPeakExplicitSpeedAndIgnoresOutliers_TST_MIG_058_3() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
              <trk>
                <name>Speed Peak Ride</name>
                <type>Cycling</type>
                <trkseg>
                  <trkpt lat="48.100" lon="11.500"><time>2026-10-15T14:00:00Z</time><speed>3.0</speed></trkpt>
                  <trkpt lat="48.101" lon="11.501"><time>2026-10-15T14:01:00Z</time><speed>12.5</speed></trkpt>
                  <trkpt lat="48.102" lon="11.502"><time>2026-10-15T14:02:00Z</time><speed>4.5</speed></trkpt>
                  <trkpt lat="48.103" lon="11.503"><time>2026-10-15T14:03:00Z</time><speed>150.0</speed></trkpt>
                  <trkpt lat="48.104" lon="11.504"><time>2026-10-15T14:04:00Z</time><speed>-2.0</speed></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val workout = GpxWorkoutParser.parse(gpx.byteInputStream(), mockContext).getOrThrow()
        assertEquals(1, workout.parsedLaps.size)
        val lap = workout.parsedLaps[0]
        // Average speed would be ~2000m / 240s = 8.33 m/s; peak valid <speed> is 12.5 m/s
        assertEquals(12.5, lap.maxSpeed!!, 0.001)
    }

    /**
     * TST-MIG-058.3: Verifies GpxWorkoutParser falls back to peak intra-lap GPS segment speed
     * when <speed> is absent, guarding against dt == 0, negative dt, > 100 m/s spikes, and cross-lap gaps.
     */
    @Test
    fun testParseGpx_maxSpeedFallsBackToPeakIntraLapSegmentSpeedAndGuardsDt_TST_MIG_058_3() {
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val startLat = firstArg<Double>()
            val endLat = thirdArg<Double>()
            val results = args[4] as FloatArray
            results[0] = when {
                startLat == 48.100 && endLat == 48.101 -> 100f  // seg 1: 100m / 20s = 5.0 m/s
                startLat == 48.101 && endLat == 48.102 -> 200f  // seg 2: 200m / 20s = 10.0 m/s (true peak!)
                startLat == 48.102 && endLat == 48.103 -> 50f   // duplicate timestamp dt == 0s -> ignored
                startLat == 48.103 && endLat == 48.104 -> 50f   // backward timestamp dt < 0s -> ignored
                startLat == 48.104 && endLat == 48.105 -> 5000f // cumulative distance step from skipped backward pt
                startLat == 48.103 && endLat == 48.105 -> 5000f // GPS teleport spike from prevLap (48.103): 5000m / 10s = 500 m/s > 100 -> ignored
                startLat == 48.105 && endLat == 48.200 -> 900f  // cross-lap jump into lap 2 -> must NOT enter lap 2 maxSpeed
                startLat == 48.200 && endLat == 48.201 -> 60f   // lap 2 intra-lap seg: 60m / 10s = 6.0 m/s
                else -> 0f
            }
        }

        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
              <trk>
                <name>GPS Segment Peak</name>
                <type>Cycling</type>
                <trkseg>
                  <trkpt lat="48.100" lon="11.500"><time>2026-10-15T14:00:00Z</time></trkpt>
                  <trkpt lat="48.101" lon="11.501"><time>2026-10-15T14:00:20Z</time></trkpt>
                  <trkpt lat="48.102" lon="11.502"><time>2026-10-15T14:00:40Z</time></trkpt>
                  <trkpt lat="48.103" lon="11.503"><time>2026-10-15T14:00:40Z</time></trkpt>
                  <trkpt lat="48.104" lon="11.504"><time>2026-10-15T14:00:35Z</time></trkpt>
                  <trkpt lat="48.105" lon="11.505"><time>2026-10-15T14:00:50Z</time></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="48.200" lon="11.600"><time>2026-10-15T14:01:00Z</time></trkpt>
                  <trkpt lat="48.201" lon="11.601"><time>2026-10-15T14:01:10Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val workout = GpxWorkoutParser.parse(gpx.byteInputStream(), mockContext).getOrThrow()
        assertEquals(2, workout.parsedLaps.size)
        assertEquals(10.0, workout.parsedLaps[0].maxSpeed!!, 0.001)
        assertEquals(6.0, workout.parsedLaps[1].maxSpeed!!, 0.001)
    }

    /**
     * TST-MIG-058.3: Verifies >1 Hz sub-second GPX trackpoints (2 Hz .000Z / .500Z / 1.000Z)
     * preserve millisecond dtMs and compute exact peak maxSpeed without 1-second truncation.
     */
    @Test
    fun testParseGpx_subSecondHighFrequencyTrackpointsComputeExactMaxSpeed_TST_MIG_058_3() {
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val startLat = firstArg<Double>()
            val endLat = thirdArg<Double>()
            val results = args[4] as FloatArray
            results[0] = when {
                startLat == 48.100 && endLat == 48.101 -> 5.0f  // 5m in 0.5s = 10.0 m/s
                startLat == 48.101 && endLat == 48.102 -> 2.5f  // 2.5m in 0.5s = 5.0 m/s
                else -> 0f
            }
        }

        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
              <trk>
                <name>2Hz Sub-Second Ride</name>
                <type>Cycling</type>
                <trkseg>
                  <trkpt lat="48.100" lon="11.500"><time>2026-10-15T14:00:00.000Z</time></trkpt>
                  <trkpt lat="48.101" lon="11.501"><time>2026-10-15T14:00:00.500Z</time></trkpt>
                  <trkpt lat="48.102" lon="11.502"><time>2026-10-15T14:00:01.000Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val workout = GpxWorkoutParser.parse(gpx.byteInputStream(), mockContext).getOrThrow()
        assertEquals(1, workout.parsedLaps.size)
        assertEquals(10.0, workout.parsedLaps[0].maxSpeed!!, 0.001)
    }

    /**
     * TST-MIG-064.2: Reproduces ATT-9820 760-day cold-start timestamp bug (`2011-02-04 -> 2013-03-05`),
     * verifying opening cold-start sample is stripped, `firstTime`, `activeTimeSeconds`, `parsedLaps`,
     * and speed-based sport inference reflect the authentic ride.
     */
    @Test
    fun testParseGpx_strips760DayColdStartTimestampAndPreservesSportInference_TST_MIG_064_2() {
        every { mockSportTypeDb.getSportTypeIdFromTcxName(any()) } returns -1L
        val mockDiscovery = mockk<
            com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
            >(relaxed = true)
        every {
            mockDiscovery.getCandidateBSportTypes(BSportType.UNKNOWN, match { it > 5.0 })
        } returns setOf(BSportType.BIKE)
        every {
            mockDiscovery.getCandidateBSportTypes(BSportType.UNKNOWN, match { it <= 5.0 })
        } returns emptySet()
        com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager
            .resetForTesting(mockDiscovery)
        every { SportTypeDatabaseManager.getSportTypeId(BSportType.BIKE) } returns 2L

        // Distance = 93,174 m across 101 trackpoints (100 steps * 931.74 m)
        every { Location.distanceBetween(any(), any(), any(), any(), any()) } answers {
            val results = args[4] as FloatArray
            results[0] = 931.74f
        }

        val sb = StringBuilder()
        sb.append(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="StravaGPX" xmlns="http://www.topografix.com/GPX/1/1">
              <trk>
                <name>05/03/2013</name>
                <trkseg>
                  <trkpt lat="48.1000" lon="11.5000"><time>2011-02-04T13:45:21Z</time></trkpt>
            """.trimIndent()
        )
        // 100 points spanning 3h 57m 36s (2013-03-05 09:00:00 .. 12:57:36, 144s apart) -> 14,256s
        val baseEpoch = java.time.Instant.parse("2013-03-05T09:00:00Z").epochSecond
        for (i in 0 until 100) {
            val t = java.time.Instant.ofEpochSecond(baseEpoch + i * 144L).toString()
            sb.append("""<trkpt lat="${48.1 + i * 0.001}" lon="${11.5 + i * 0.001}"><time>$t</time></trkpt>""")
        }
        sb.append("</trkseg></trk></gpx>")

        try {
            val workout = GpxWorkoutParser.parse(sb.toString().byteInputStream(), mockContext).getOrThrow()
            assertEquals("2013-03-05 09:00:00", workout.firstTime)
            assertEquals("2013-03-05 12:57:36", workout.lastTime)
            assertEquals(14_256, workout.activeTimeSeconds)
            assertEquals(100, workout.bufferedSamples.size) // Stale 2011 sample removed
            assertEquals("2013-03-05 09:00:00", workout.parsedLaps[0].startTime)
            assertEquals(14_256.0, workout.parsedLaps[0].totalTimeSeconds, 0.001)
            assertEquals(14_256.0, workout.parsedLaps[0].activeTimeSeconds!!, 0.001)
            assertEquals(BSportType.BIKE, workout.bSportType)
        } finally {
            com.atrainingtracker.trainingtracker.database.EquipmentAndSportTypeDiscoveryManager.resetForTesting(null)
        }
    }

    /**
     * TST-MIG-064.2: Verifies mid-ride multi-hour pause inside one `<trkseg>` is excluded from
     * `activeTimeSeconds`, short normal pauses (`<= 300s`) are retained, and an all-outlier opening
     * `<trkseg>` folds cleanly without losing distance or corrupting lap timestamps.
     */
    @Test
    fun testParseGpx_excludesLargeMidRideGapAndFoldsAllOutlierOpeningSegment_TST_MIG_064_2() {
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1">
              <trk>
                <type>Cycling</type>
                <trkseg>
                  <trkpt lat="48.090" lon="11.490"><time>2011-02-04T13:45:21Z</time></trkpt>
                </trkseg>
                <trkseg>
                  <trkpt lat="48.100" lon="11.500"><time>2026-06-01T08:00:00Z</time></trkpt>
                  <trkpt lat="48.101" lon="11.501"><time>2026-06-01T08:03:00Z</time></trkpt>
                  <trkpt lat="48.102" lon="11.502"><time>2026-06-01T11:03:00Z</time></trkpt>
                  <trkpt lat="48.103" lon="11.503"><time>2026-06-01T11:02:30Z</time></trkpt>
                  <trkpt lat="48.104" lon="11.504"><time>2026-06-01T11:05:00Z</time></trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val workout = GpxWorkoutParser.parse(gpx.byteInputStream(), mockContext).getOrThrow()
        assertEquals("2026-06-01 08:00:00", workout.firstTime)
        assertEquals("2026-06-01 11:05:00", workout.lastTime)
        assertEquals(1, workout.parsedLaps.size)
        // 08:00->08:03 (180s <= 300s) + 3h gap excluded + 11:02:30 backward ignored + 11:03->11:05 (120s) = 300s
        assertEquals(300, workout.activeTimeSeconds)
        assertEquals(300.0, workout.parsedLaps[0].activeTimeSeconds!!, 0.001)
        // Elapsed wall span of retained lap = 3h 05m = 11,100s
        assertEquals(11_100.0, workout.parsedLaps[0].totalTimeSeconds, 0.001)
        // Zero-based distance of retained segment 1 excludes the dropped 2011 cold-start jump (4 steps * 500m = 2000m, REQ-MIG-073.1)
        assertEquals(2000.0, workout.parsedLaps[0].distanceMeters, 0.001)
        assertEquals(0.0, workout.distances.first(), 0.001)
        assertEquals(2000.0, workout.distances.last(), 0.001)
        assertEquals(5, workout.bufferedSamples.size)
    }

    @Test
    @Tst("TST-MIG-073.2")
    fun testParseGpx_zeroBasesExplicitDistanceExtensionAndColdStartJump_TST_MIG_073_2() {
        val gpxWithDistanceOffset = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="Test" xmlns="http://www.topografix.com/GPX/1/1"
                 xmlns:gpxdata="http://www.cluetrust.com/XML/GPXDATA/1/0">
              <trk>
                <name>Offset GPX Run</name>
                <type>Running</type>
                <trkseg>
                  <trkpt lat="48.100" lon="11.500">
                    <time>2016-09-24T13:38:24Z</time>
                    <extensions><gpxdata:distance>203467.2</gpxdata:distance></extensions>
                  </trkpt>
                  <trkpt lat="48.105" lon="11.505">
                    <time>2016-09-24T14:26:48Z</time>
                    <extensions><gpxdata:distance>210809.5</gpxdata:distance></extensions>
                  </trkpt>
                </trkseg>
              </trk>
            </gpx>
        """.trimIndent()

        val workout = GpxWorkoutParser.parse(gpxWithDistanceOffset.byteInputStream(), mockContext).getOrThrow()
        assertEquals(0.0, workout.distances.first(), 0.001)
        assertEquals(7_342.3, workout.distances.last(), 0.001)
        assertEquals(7_342.3, workout.parsedLaps[0].distanceMeters, 0.001)
        assertEquals(0.0, contentValueStores[workout.bufferedSamples[0]]!![SensorType.DISTANCE_m.name] as Double, 0.001)
        assertEquals(7_342.3, contentValueStores[workout.bufferedSamples[1]]!![SensorType.DISTANCE_m.name] as Double, 0.001)
    }
}
