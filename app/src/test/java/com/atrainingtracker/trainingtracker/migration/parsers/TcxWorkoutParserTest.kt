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
import org.junit.Assert.assertNotNull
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
 * Targeted unit tests for [TcxWorkoutParser] (REQ-MIG-038, TST-MIG-035, REQ-MIG-055, TST-MIG-055).
 */
// Linked test specs: TST-MIG-035, TST-MIG-055, TST-MIG-055.1, TST-MIG-055.2
class TcxWorkoutParserTest {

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

        mockContext = mockk(relaxed = true)
        mockSportTypeDb = mockk(relaxed = true)
        every { mockSportTypeDb.getSportTypeIdFromTcxName("Running") } returns 1L
        every { mockSportTypeDb.getBSportType(1L) } returns BSportType.RUN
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
    fun testParseValidTcx() {
        val tcxContent = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Running">
                  <Id>2026-10-15T08:00:00Z</Id>
                  <Lap StartTime="2026-10-15T08:00:00Z">
                    <TotalTimeSeconds>300.0</TotalTimeSeconds>
                    <DistanceMeters>1000.0</DistanceMeters>
                    <Calories>75</Calories>
                    <AverageHeartRateBpm><Value>145</Value></AverageHeartRateBpm>
                    <Track>
                      <Trackpoint>
                        <Time>2026-10-15T08:00:00Z</Time>
                        <Position>
                          <LatitudeDegrees>48.137154</LatitudeDegrees>
                          <LongitudeDegrees>11.576124</LongitudeDegrees>
                        </Position>
                        <AltitudeMeters>520.0</AltitudeMeters>
                        <DistanceMeters>0.0</DistanceMeters>
                        <HeartRateBpm><Value>140</Value></HeartRateBpm>
                      </Trackpoint>
                      <Trackpoint>
                        <Time>2026-10-15T08:05:00Z</Time>
                        <Position>
                          <LatitudeDegrees>48.140000</LatitudeDegrees>
                          <LongitudeDegrees>11.580000</LongitudeDegrees>
                        </Position>
                        <AltitudeMeters>535.0</AltitudeMeters>
                        <DistanceMeters>1000.0</DistanceMeters>
                        <HeartRateBpm><Value>150</Value></HeartRateBpm>
                      </Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val tempFile = File.createTempFile("test_run", ".tcx")
        try {
            tempFile.writeText(tcxContent)
            val result = TcxWorkoutParser.parse(tempFile, mockContext)
            assertTrue("TcxWorkoutParser should succeed", result.isSuccess)
            val workout = result.getOrThrow()

            assertEquals("Running", workout.sportName)
            assertEquals(BSportType.RUN, workout.bSportType)
            assertEquals(1L, workout.resolvedSportId)
            assertEquals("2026-10-15 08:00:00", workout.firstTime)
            assertEquals("2026-10-15 08:05:00", workout.lastTime)
            assertEquals(2, workout.points.size)
            assertEquals(2, workout.altitudes.size)
            assertEquals(520.0, workout.minAltVal, 0.001)
            assertEquals(535.0, workout.maxAltVal, 0.001)
            assertEquals(1, workout.parsedLaps.size)
            assertEquals(1000.0, workout.parsedLaps[0].distanceMeters, 0.001)
            assertEquals(75, workout.parsedLaps[0].calories)
            assertEquals(145, workout.parsedLaps[0].avgHeartRate)
            assertTrue(workout.foundSensors.contains(SensorType.HR))
            assertTrue(workout.foundSensors.contains(SensorType.ALTITUDE))
            assertEquals(2, workout.bufferedSamples.size)
        } finally {
            tempFile.delete()
        }
    }

    /**
     * TST-MAP-070.3: Verifies that indoor trackpoints lacking <Position> are retained with full
     * telemetry (HR, power, cadence), and decimal <Watts> and <Cadence> values round to nearest integer.
     */
    @Test
    fun testParseIndoorTcxWithDecimalWattsAndCadence() {
        val indoorTcx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Biking">
                  <Id>2026-10-15T09:00:00Z</Id>
                  <Lap StartTime="2026-10-15T09:00:00Z">
                    <TotalTimeSeconds>120.0</TotalTimeSeconds>
                    <DistanceMeters>1500.0</DistanceMeters>
                    <Calories>45</Calories>
                    <Track>
                      <!-- Trackpoint 1 without Position, with decimal Watts and Cadence -->
                      <Trackpoint>
                        <Time>2026-10-15T09:00:00Z</Time>
                        <DistanceMeters>0.0</DistanceMeters>
                        <HeartRateBpm><Value>135</Value></HeartRateBpm>
                        <Cadence>89.6</Cadence>
                        <Extensions>
                          <TPX xmlns="http://www.garmin.com/xmlschemas/ActivityExtension/v2">
                            <Watts>249.7</Watts>
                          </TPX>
                        </Extensions>
                      </Trackpoint>
                      <!-- Trackpoint 2 without Position, with decimal Watts and Cadence -->
                      <Trackpoint>
                        <Time>2026-10-15T09:01:00Z</Time>
                        <DistanceMeters>750.0</DistanceMeters>
                        <HeartRateBpm><Value>142</Value></HeartRateBpm>
                        <Cadence>91.2</Cadence>
                        <Extensions>
                          <TPX xmlns="http://www.garmin.com/xmlschemas/ActivityExtension/v2">
                            <Watts>250.4</Watts>
                          </TPX>
                        </Extensions>
                      </Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val tempFile = File.createTempFile("test_indoor", ".tcx")
        try {
            tempFile.writeText(indoorTcx)
            val result = TcxWorkoutParser.parse(tempFile, mockContext)
            assertTrue(result.isSuccess)
            val workout = result.getOrThrow()

            // Indoor points without coordinates: points list must be empty
            assertTrue("No GPS coordinates present", workout.points.isEmpty())
            // Both trackpoints must be buffered with telemetry
            assertEquals(2, workout.bufferedSamples.size)

            assertTrue(workout.foundSensors.contains(SensorType.HR))
            assertTrue(workout.foundSensors.contains(SensorType.CADENCE))
            assertTrue(workout.foundSensors.contains(SensorType.POWER))

            // Verify decimal rounding: 89.6 -> 90, 249.7 -> 250
            val sample1 = contentValueStores[workout.bufferedSamples[0]]
            assertNotNull(sample1)
            assertEquals(135, sample1!![SensorType.HR.name])
            assertEquals(90, sample1[SensorType.CADENCE.name])
            assertEquals(250, sample1[SensorType.POWER.name])

            // Verify decimal rounding: 91.2 -> 91, 250.4 -> 250
            val sample2 = contentValueStores[workout.bufferedSamples[1]]
            assertNotNull(sample2)
            assertEquals(142, sample2!![SensorType.HR.name])
            assertEquals(91, sample2[SensorType.CADENCE.name])
            assertEquals(250, sample2[SensorType.POWER.name])
        } finally {
            tempFile.delete()
        }
    }

    /**
     * TST-MIG-055.2: Verifies DST spring-forward/fall-back boundaries under Europe/Berlin,
     * numeric offsets (+02:00, -05:00), fractional seconds (.SSS), bare local ISO, and
     * malformed fallback across TCX Lap StartTime and Trackpoint Time.
     */
    @Test
    fun testParseDstBoundariesOffsetsAndMalformedFallback_TST_MIG_055_2() {
        val originalTz = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            val tcxContent = """
                <?xml version="1.0" encoding="UTF-8"?>
                <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
                  <Activities>
                    <Activity Sport="Running">
                      <Id>2026-03-29T02:30:00Z</Id>
                      <Lap StartTime="2026-03-29T02:30:00Z">
                        <TotalTimeSeconds>600.0</TotalTimeSeconds>
                        <DistanceMeters>1500.0</DistanceMeters>
                        <Track>
                          <Trackpoint><Time>2026-03-29T02:30:00.250Z</Time></Trackpoint>
                          <Trackpoint><Time>2026-10-25T04:30:00+02:00</Time></Trackpoint>
                          <Trackpoint><Time>2026-10-25T00:00:00-05:00</Time></Trackpoint>
                          <Trackpoint><Time>2026-10-25T06:00:00</Time></Trackpoint>
                        </Track>
                      </Lap>
                      <Lap StartTime="bad-lap-time">
                        <TotalTimeSeconds>10.0</TotalTimeSeconds>
                        <DistanceMeters>50.0</DistanceMeters>
                      </Lap>
                    </Activity>
                  </Activities>
                </TrainingCenterDatabase>
            """.trimIndent()

            val workout = TcxWorkoutParser.parse(tcxContent.byteInputStream(), mockContext).getOrThrow()
            assertEquals("2026-03-29 02:30:00", workout.parsedLaps[0].startTime)
            assertEquals("2026-03-29 02:30:00", workout.firstTime)
            assertEquals("2026-10-25 06:00:00", workout.lastTime)
            assertEquals("2026-10-25 02:30:00", contentValueStores[workout.bufferedSamples[1]]!!["time"])
            assertEquals("2026-10-25 05:00:00", contentValueStores[workout.bufferedSamples[2]]!!["time"])
            assertEquals("bad-lap-time", workout.parsedLaps[1].startTime)
        } finally {
            TimeZone.setDefault(originalTz)
        }
    }

    /**
     * TST-MIG-055.1: Concurrent multi-thread TCX parsing across 4 worker threads produces
     * deterministic Lap StartTime and Trackpoint timestamps with zero race corruption.
     */
    @Test
    fun testConcurrentMultiThreadTcxParsing_isDeterministic_TST_MIG_055_1() {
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
                    <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
                      <Activities>
                        <Activity Sport="Running">
                          <Id>2026-06-${day}T07:00:00Z</Id>
                          <Lap StartTime="2026-06-${day}T07:00:00Z">
                            <TotalTimeSeconds>300.0</TotalTimeSeconds>
                            <DistanceMeters>1000.0</DistanceMeters>
                            <Track>
                              <Trackpoint><Time>2026-06-${day}T07:00:00Z</Time></Trackpoint>
                              <Trackpoint><Time>2026-06-${day}T07:05:00Z</Time></Trackpoint>
                            </Track>
                          </Lap>
                        </Activity>
                      </Activities>
                    </TrainingCenterDatabase>
                """.trimIndent()
                pool.submit(Callable {
                    ready.countDown()
                    assertTrue(go.await(5, TimeUnit.SECONDS))
                    repeat(iterationsPerThread) {
                        val workout = TcxWorkoutParser.parse(xml.byteInputStream(), mockContext).getOrThrow()
                        assertEquals("2026-06-$day 07:00:00", workout.parsedLaps[0].startTime)
                        assertEquals("2026-06-$day 07:00:00", workout.firstTime)
                        assertEquals("2026-06-$day 07:05:00", workout.lastTime)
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
     * TST-MIG-064.3: Verifies TCX without explicit `<TotalTimeSeconds>` lap active-time metadata
     * strips opening cold-start outliers and sums gap-bounded trackpoint deltas (`<= 300s`).
     */
    @Test
    fun testParseTcx_withoutExplicitLapTime_stripsColdStartAndExcludesLargeGap_TST_MIG_064_3() {
        val tcxNoLapTimer = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Running">
                  <Id>2011-02-04T13:45:21Z</Id>
                  <Lap StartTime="2011-02-04T13:45:21Z">
                    <DistanceMeters>5000.0</DistanceMeters>
                    <Track>
                      <Trackpoint><Time>2011-02-04T13:45:21Z</Time></Trackpoint>
                      <Trackpoint><Time>2026-06-10T07:00:00Z</Time></Trackpoint>
                      <Trackpoint><Time>2026-06-10T07:02:00Z</Time></Trackpoint>
                      <Trackpoint><Time>2026-06-10T10:02:00Z</Time></Trackpoint>
                      <Trackpoint><Time>2026-06-10T10:03:00Z</Time></Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val workout = TcxWorkoutParser.parse(tcxNoLapTimer.byteInputStream(), mockContext).getOrThrow()
        assertEquals("2026-06-10 07:00:00", workout.firstTime)
        assertEquals("2026-06-10 10:03:00", workout.lastTime)
        // 120s + (3h gap excluded) + 60s = 180s
        assertEquals(180, workout.activeTimeSeconds)
        assertEquals(4, workout.bufferedSamples.size)
        assertEquals("2026-06-10 07:00:00", workout.parsedLaps[0].startTime)
        assertEquals(180.0, workout.parsedLaps[0].activeTimeSeconds!!, 0.001)
    }

    /**
     * TST-MIG-064.3: Verifies multi-lap timer-less TCX prunes an opening `<Lap>` whose samples were
     * all cold-start outliers and folds its distance into the first retained authentic lap.
     */
    @Test
    fun testParseTcx_multiLapWithoutLapTime_prunesAllOutlierOpeningLap_TST_MIG_064_3() {
        val tcxMultiLap = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Running">
                  <Id>2011-02-04T13:45:21Z</Id>
                  <Lap StartTime="2011-02-04T13:45:21Z">
                    <DistanceMeters>150.0</DistanceMeters>
                    <Track>
                      <Trackpoint><Time>2011-02-04T13:45:21Z</Time></Trackpoint>
                    </Track>
                  </Lap>
                  <Lap StartTime="2026-06-10T07:00:00Z">
                    <DistanceMeters>3000.0</DistanceMeters>
                    <Track>
                      <Trackpoint><Time>2026-06-10T07:00:00Z</Time></Trackpoint>
                      <Trackpoint><Time>2026-06-10T07:05:00Z</Time></Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val workout = TcxWorkoutParser.parse(tcxMultiLap.byteInputStream(), mockContext).getOrThrow()
        assertEquals("2026-06-10 07:00:00", workout.firstTime)
        assertEquals("2026-06-10 07:05:00", workout.lastTime)
        assertEquals(1, workout.parsedLaps.size)
        assertEquals("2026-06-10 07:00:00", workout.parsedLaps[0].startTime)
        assertEquals(3150.0, workout.parsedLaps[0].distanceMeters, 0.001)
        assertEquals(300, workout.activeTimeSeconds)
        assertEquals(2, workout.bufferedSamples.size)
    }

    @Test
    @Tst("TST-MIG-068.3")
    fun testParseLegacyTcx_missingOpeningLapAndTrack_ingestsTelemetryAndActiveTime_TST_MIG_068_3() {
        val legacyTcx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
                xmlns:att="http://atrainingtracker.com/xmlschemas/TrainingCenterDatabaseExtensions/v1">
              <Activities>
                <Activity Sport="Running">
                  <Id>2015-03-16T06:13:42Z</Id>
                      <Trackpoint>
                        <Time>2015-03-16T06:13:42Z</Time>
                        <Position>
                          <LatitudeDegrees>48.137154</LatitudeDegrees>
                          <LongitudeDegrees>11.576124</LongitudeDegrees>
                        </Position>
                        <AltitudeMeters>520.0</AltitudeMeters>
                        <DistanceMeters>0.0</DistanceMeters>
                        <HeartRateBpm><Value>142</Value></HeartRateBpm>
                        <Cadence>84</Cadence>
                        <Extensions>
                          <TPX xmlns="http://www.garmin.com/xmlschemas/ActivityExtension/v2">
                            <Watts>210</Watts>
                          </TPX>
                        </Extensions>
                      </Trackpoint>
                      <Trackpoint>
                        <Time>2015-03-16T06:15:42Z</Time>
                        <Position>
                          <LatitudeDegrees>48.140000</LatitudeDegrees>
                          <LongitudeDegrees>11.580000</LongitudeDegrees>
                        </Position>
                        <AltitudeMeters>530.0</AltitudeMeters>
                        <DistanceMeters>600.0</DistanceMeters>
                        <HeartRateBpm><Value>156</Value></HeartRateBpm>
                        <Cadence>88</Cadence>
                        <Extensions>
                          <TPX xmlns="http://www.garmin.com/xmlschemas/ActivityExtension/v2">
                            <Watts>240</Watts>
                          </TPX>
                        </Extensions>
                      </Trackpoint>
                    </Track>
                  </Lap>
                  <Notes>[Legacy Run] Barometer track</Notes>
                  <Extensions>
                    <att:ActivityExtension>
                      <att:Name>Legacy Run</att:Name>
                      <att:Description>Barometer track</att:Description>
                    </att:ActivityExtension>
                  </Extensions>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val result = TcxWorkoutParser.parse(legacyTcx.byteInputStream(), mockContext)
        assertTrue("Legacy TCX missing <Lap><Track> must parse via TcxWorkoutParser", result.isSuccess)
        val workout = result.getOrThrow()

        assertEquals("Legacy Run", workout.workoutName)
        assertEquals("Barometer track", workout.workoutNotes)
        assertEquals("2015-03-16 06:13:42", workout.firstTime)
        assertEquals("2015-03-16 06:15:42", workout.lastTime)
        assertEquals(120, workout.activeTimeSeconds)
        assertEquals(2, workout.points.size)
        assertEquals(2, workout.bufferedSamples.size)
        assertEquals(1, workout.parsedLaps.size)
        assertEquals("2015-03-16 06:13:42", workout.parsedLaps[0].startTime)
        assertTrue(workout.foundSensors.contains(SensorType.HR))
        assertTrue(workout.foundSensors.contains(SensorType.CADENCE))
        assertTrue(workout.foundSensors.contains(SensorType.POWER))
        assertTrue(workout.foundSensors.contains(SensorType.ALTITUDE))
        assertTrue(workout.foundSensors.contains(SensorType.DISTANCE_m))
        assertEquals(0L, contentValueStores[workout.bufferedSamples[0]]!![SensorType.LAP_NR.name])
    }

    @Test
    @Tst("TST-MIG-068.3")
    fun testParseLegacyMultiLapTcx_ingestsRepairedLap0AndNormalLap1InOrder_TST_MIG_068_3() {
        val multiLapTcx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Running">
                  <Id>2015-03-16T06:13:42Z</Id>
                      <Trackpoint>
                        <Time>2015-03-16T06:13:42Z</Time>
                        <DistanceMeters>0.0</DistanceMeters>
                      </Trackpoint>
                    </Track>
                  </Lap>
                  <Lap StartTime="2015-03-16T06:20:00Z">
                    <TotalTimeSeconds>300.0</TotalTimeSeconds>
                    <DistanceMeters>1000.0</DistanceMeters>
                    <Track>
                      <Trackpoint>
                        <Time>2015-03-16T06:20:00Z</Time>
                        <DistanceMeters>1000.0</DistanceMeters>
                      </Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val result = TcxWorkoutParser.parse(multiLapTcx.byteInputStream(), mockContext)
        assertTrue("Multi-lap legacy TCX must parse", result.isSuccess)
        val workout = result.getOrThrow()

        assertEquals(2, workout.parsedLaps.size)
        assertEquals(0L, workout.parsedLaps[0].lapNr)
        assertEquals("2015-03-16 06:13:42", workout.parsedLaps[0].startTime)
        assertEquals(1L, workout.parsedLaps[1].lapNr)
        assertEquals("2015-03-16 06:20:00", workout.parsedLaps[1].startTime)
        assertEquals(2, workout.bufferedSamples.size)
        assertEquals(0L, contentValueStores[workout.bufferedSamples[0]]!![SensorType.LAP_NR.name])
        assertEquals(1L, contentValueStores[workout.bufferedSamples[1]]!![SensorType.LAP_NR.name])
    }

    @Test
    @Tst("TST-MIG-073.2")
    fun testParseTcx_zeroBasesLaufenAtHomeAndMultiLapOffsetsWhilePreservingZeroOrigin_TST_MIG_073_2() {
        val offsetTcx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Running">
                  <Id>2016-09-24T13:38:24Z</Id>
                  <Lap StartTime="2016-09-24T13:38:24Z">
                    <TotalTimeSeconds>2906.0</TotalTimeSeconds>
                    <DistanceMeters>210810.0</DistanceMeters>
                    <Track>
                      <Trackpoint><Time>2016-09-24T13:38:24Z</Time><DistanceMeters>203467.2</DistanceMeters></Trackpoint>
                      <Trackpoint><Time>2016-09-24T14:00:00Z</Time><DistanceMeters>207000.0</DistanceMeters></Trackpoint>
                      <Trackpoint><Time>2016-09-24T14:26:48Z</Time><DistanceMeters>210809.5</DistanceMeters></Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val run = TcxWorkoutParser.parse(offsetTcx.byteInputStream(), mockContext).getOrThrow()
        assertEquals(0.0, run.distances.first(), 0.001)
        assertEquals(7_342.3, run.distances.last(), 0.001)
        assertEquals(7_342.3, run.parsedLaps[0].distanceMeters, 0.001)
        assertEquals(0.0, contentValueStores[run.bufferedSamples[0]]!![SensorType.DISTANCE_m.name] as Double, 0.001)
        assertEquals(7_342.3, contentValueStores[run.bufferedSamples[2]]!![SensorType.DISTANCE_m.name] as Double, 0.001)

        // Multi-lap AC-4: 21,110 -> 25,000 (lap 0), 25,010 -> 29,590 (lap 1) => 3,890 + 4,590 = 8,480 m
        val multiLapOffsetTcx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
              <Activities>
                <Activity Sport="Biking">
                  <Id>2018-08-30T07:00:00Z</Id>
                  <Lap StartTime="2018-08-30T07:00:00Z">
                    <TotalTimeSeconds>600.0</TotalTimeSeconds>
                    <DistanceMeters>25000.0</DistanceMeters>
                    <Track>
                      <Trackpoint><Time>2018-08-30T07:00:00Z</Time><DistanceMeters>21110.0</DistanceMeters></Trackpoint>
                      <Trackpoint><Time>2018-08-30T07:10:00Z</Time><DistanceMeters>25000.0</DistanceMeters></Trackpoint>
                    </Track>
                  </Lap>
                  <Lap StartTime="2018-08-30T07:10:01Z">
                    <TotalTimeSeconds>700.0</TotalTimeSeconds>
                    <DistanceMeters>4590.0</DistanceMeters>
                    <Track>
                      <Trackpoint><Time>2018-08-30T07:10:01Z</Time><DistanceMeters>25010.0</DistanceMeters></Trackpoint>
                      <Trackpoint><Time>2018-08-30T07:21:41Z</Time><DistanceMeters>29590.0</DistanceMeters></Trackpoint>
                    </Track>
                  </Lap>
                </Activity>
              </Activities>
            </TrainingCenterDatabase>
        """.trimIndent()

        val multi = TcxWorkoutParser.parse(multiLapOffsetTcx.byteInputStream(), mockContext).getOrThrow()
        assertEquals(listOf(0.0, 3_890.0, 3_900.0, 8_480.0), multi.distances)
        assertEquals(3_890.0, multi.parsedLaps[0].distanceMeters, 0.001)
        assertEquals(4_590.0, multi.parsedLaps[1].distanceMeters, 0.001)
    }
}
