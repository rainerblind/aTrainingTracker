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

package com.atrainingtracker.trainingtracker.tracker

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * XML-DOM architectural audit test verifying that source and merged debug/release manifests
 * declare minimal Google Play permissions (`FOREGROUND_SERVICE_LOCATION` + `shortService` on
 * `WorkoutPostProcessingService`) and strictly omit broad media permissions, redundant FGS
 * permissions (`HEALTH`, `DATA_SYNC`, `CONNECTED_DEVICE`), `SystemForegroundService` merge,
 * AdServices permissions, and `AppMeasurement*` components (`REQ-TRK-022`, `REQ-TRK-091.3`,
 * `REQ-MAP-072.5`, `REQ-UI-455.3`, `REQ-BLD-003.6`, `REQ-PRO-143.3`, `TST-TRK-014.1`,
 * `TST-BLD-003.4`, `TST-MAP-075.5`, `TST-PRO-142.3`, `ATT-3567`, `ATT-9944`, `ATT-10168`).
 */
class MergedManifestFgsAuditTest {

    companion object {
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        private const val TOOLS_NS = "http://schemas.android.com/tools"

        private val PROHIBITED_PERMISSIONS = setOf(
            "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "android.permission.FOREGROUND_SERVICE_HEALTH",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
            "android.permission.ACCESS_ADSERVICES_AD_ID"
        )

        private val PROHIBITED_FGS_TYPES = setOf("connectedDevice", "health", "dataSync")
    }

    private fun resolveManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
            File("../app/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate AndroidManifest.xml in any candidate path: $candidates")
    }

    private fun parseXmlFile(file: File): Document {
        return DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(file)
    }

    private fun parseXmlString(xml: String): Document {
        return DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    }

    private fun getAndroidAttr(element: Element, localName: String): String {
        val byNs = element.getAttributeNS(ANDROID_NS, localName)
        if (byNs.isNotEmpty()) return byNs
        return element.getAttribute("android:$localName")
    }

    private fun getToolsAttr(element: Element, localName: String): String {
        val byNs = element.getAttributeNS(TOOLS_NS, localName)
        if (byNs.isNotEmpty()) return byNs
        return element.getAttribute("tools:$localName")
    }

    private fun usesPermissions(doc: Document): Set<String> {
        val nodes = doc.getElementsByTagName("uses-permission")
        return (0 until nodes.length)
            .mapNotNull { (nodes.item(it) as? Element)?.let { el -> getAndroidAttr(el, "name") } }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun findService(doc: Document, serviceName: String): Element? {
        val nodes = doc.getElementsByTagName("service")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = getAndroidAttr(el, "name")
            if (name == serviceName || name.endsWith(serviceName)) {
                return el
            }
        }
        return null
    }

    private fun parseFgsTypes(element: Element): Set<String> {
        val raw = getAndroidAttr(element, "foregroundServiceType")
        return raw.split('|').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-TRK-014.1", "TST-BLD-003.4")
    fun testManifest_omitsProhibitedFgsMediaAndAdServicesPermissions() {
        val doc = parseXmlFile(resolveManifestFile())
        val permissions = usesPermissions(doc)

        for (forbidden in PROHIBITED_PERMISSIONS) {
            assertFalse(
                "AndroidManifest.xml must NOT declare $forbidden (REQ-TRK-022 / REQ-UI-455 / REQ-BLD-003.6)",
                forbidden in permissions
            )
        }
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-TRK-014.1")
    fun testManifest_retainsOnlyForegroundServiceLocationPermission() {
        val doc = parseXmlFile(resolveManifestFile())
        val permissions = usesPermissions(doc)

        assertTrue(
            "AndroidManifest.xml must retain FOREGROUND_SERVICE permission",
            "android.permission.FOREGROUND_SERVICE" in permissions
        )
        assertTrue(
            "AndroidManifest.xml must retain FOREGROUND_SERVICE_LOCATION permission",
            "android.permission.FOREGROUND_SERVICE_LOCATION" in permissions
        )
        val fgsTypePerms = permissions.filter { it.startsWith("android.permission.FOREGROUND_SERVICE_") }.toSet()
        assertEquals(
            "FOREGROUND_SERVICE_LOCATION must be the sole Play-declarable FGS permission",
            setOf("android.permission.FOREGROUND_SERVICE_LOCATION"),
            fgsTypePerms
        )
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-TRK-014.1")
    fun testManifest_trackerService_declaresLocationOnlyForegroundServiceType() {
        val doc = parseXmlFile(resolveManifestFile())
        val serviceEl = findService(doc, ".trainingtracker.tracker.TrackerService")
        assertNotNull("TrackerService declaration not found in AndroidManifest.xml", serviceEl)

        val fgsTypes = parseFgsTypes(serviceEl!!)
        assertEquals(
            "TrackerService foregroundServiceType must be strictly location, was $fgsTypes",
            setOf("location"),
            fgsTypes
        )
        for (forbidden in PROHIBITED_FGS_TYPES) {
            assertFalse("TrackerService must NOT declare '$forbidden'", forbidden in fgsTypes)
        }
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-TRK-014.1")
    fun testManifest_banalService_omitsForegroundServiceType() {
        val doc = parseXmlFile(resolveManifestFile())
        val serviceEl = findService(doc, ".banalservice.BANALService")
        assertNotNull("BANALService declaration not found in AndroidManifest.xml", serviceEl)

        val fgsTypes = parseFgsTypes(serviceEl!!)
        assertTrue(
            "Bound helper BANALService must NOT declare any foregroundServiceType, was $fgsTypes",
            fgsTypes.isEmpty()
        )
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-TRK-014.1", "TST-BLD-003.4")
    fun testMergedManifests_ifGenerated_enforcePlayPermissionAndAppMeasurementMinimization() {
        val mergedCandidates = listOf(
            File("build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml"),
            File("build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml"),
            File("build/intermediates/merged_manifests/debug/processDebugMainManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifests/debug/processDebugMainManifest/AndroidManifest.xml")
        ).filter { it.exists() }.distinctBy { it.canonicalPath }
        if (mergedCandidates.isEmpty()) return

        for (mergedFile in mergedCandidates) {
            val doc = parseXmlFile(mergedFile)
            val perms = usesPermissions(doc)
            assertTrue(
                "${mergedFile.path} must declare FOREGROUND_SERVICE_LOCATION",
                "android.permission.FOREGROUND_SERVICE_LOCATION" in perms
            )
            for (forbidden in PROHIBITED_PERMISSIONS) {
                assertFalse(
                    "${mergedFile.path} must NOT declare $forbidden",
                    forbidden in perms
                )
            }
            val services = doc.getElementsByTagName("service")
            for (i in 0 until services.length) {
                val el = services.item(i) as? Element ?: continue
                val name = getAndroidAttr(el, "name")
                val types = parseFgsTypes(el)
                for (forbidden in PROHIBITED_FGS_TYPES) {
                    assertFalse(
                        "${mergedFile.path} service $name must NOT declare '$forbidden' FGS type",
                        forbidden in types
                    )
                }
                assertFalse(
                    "${mergedFile.path} must NOT contain AppMeasurement service: $name",
                    name.contains("AppMeasurement")
                )
            }
            val receivers = doc.getElementsByTagName("receiver")
            for (i in 0 until receivers.length) {
                val el = receivers.item(i) as? Element ?: continue
                val name = getAndroidAttr(el, "name")
                assertFalse(
                    "${mergedFile.path} must NOT contain AppMeasurement receiver: $name",
                    name.contains("AppMeasurement")
                )
            }
        }
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-TRK-091.3")
    fun testManifest_postProcessingService_declaresShortServiceAndExportedFalse_tstTrk091_3() {
        val doc = parseXmlFile(resolveManifestFile())
        val serviceEl = findService(doc, ".trainingtracker.tracker.WorkoutPostProcessingService")
        assertNotNull("WorkoutPostProcessingService declaration not found in AndroidManifest.xml", serviceEl)

        val fgsTypes = parseFgsTypes(serviceEl!!)
        assertEquals(setOf("shortService"), fgsTypes)
        assertEquals("false", getAndroidAttr(serviceEl, "exported"))
        assertFalse("connectedDevice" in fgsTypes)
    }

    @Test
    @Tst("TST-PRO-142.3", "TST-MAP-075.5", "TST-BLD-003.4")
    fun testManifest_offlineMapWorkManager_omitsDataSyncPermissionAndServiceMerge_tstMap075_5() {
        val doc = parseXmlFile(resolveManifestFile())
        assertFalse(
            "AndroidManifest.xml must NOT declare FOREGROUND_SERVICE_DATA_SYNC (REQ-MAP-072.5 / ATT-10168)",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC" in usesPermissions(doc)
        )
        val serviceEl = findService(doc, "androidx.work.impl.foreground.SystemForegroundService")
        assertEquals(
            "AndroidManifest.xml must NOT declare SystemForegroundService dataSync merge override",
            null,
            serviceEl
        )
    }

    @Test
    @Tst("TST-PRO-142.3")
    fun testXmlDomParser_handlesReorderedAttributesAndChildElementsWithoutRegexFragility() {
        val reorderedManifest = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                xmlns:tools="http://schemas.android.com/tools"
                package="com.atrainingtracker">
                <application>
                    <service
                        android:exported="false"
                        android:foregroundServiceType="health|location"
                        android:name=".trainingtracker.tracker.TrackerService">
                        <meta-data android:name="test" android:value="1" />
                    </service>
                </application>
            </manifest>
        """.trimIndent()
        val doc = parseXmlString(reorderedManifest)
        val serviceEl = findService(doc, ".trainingtracker.tracker.TrackerService")
        assertNotNull("XML DOM must locate service regardless of attribute order or child elements", serviceEl)
        assertEquals(setOf("location", "health"), parseFgsTypes(serviceEl!!))
        assertEquals("false", getAndroidAttr(serviceEl, "exported"))
    }
}
