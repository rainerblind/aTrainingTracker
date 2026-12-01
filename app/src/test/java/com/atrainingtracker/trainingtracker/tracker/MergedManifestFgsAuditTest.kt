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
 * XML-DOM architectural audit test verifying that the application manifest and merged manifest
 * strictly omit `FOREGROUND_SERVICE_CONNECTED_DEVICE` and define streamlined foreground service
 * types for `TrackerService`, `BANALService`, `WorkoutPostProcessingService`, and
 * `SystemForegroundService` (`REQ-TRK-022`, `REQ-TRK-091.3`, `REQ-MAP-072.5`, `REQ-PRO-143.3`,
 * `TST-TRK-014`, `TST-PRO-142.3`, `ATT-3567`, `ATT-9944`).
 */
class MergedManifestFgsAuditTest {

    companion object {
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        private const val TOOLS_NS = "http://schemas.android.com/tools"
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
    @Tst("TST-PRO-142.3")
    fun testManifest_doesNotDeclareForegroundServiceConnectedDevice() {
        val doc = parseXmlFile(resolveManifestFile())
        val permissions = usesPermissions(doc)

        assertFalse(
            "AndroidManifest.xml must NOT declare FOREGROUND_SERVICE_CONNECTED_DEVICE permission (REQ-TRK-022)",
            "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" in permissions
        )
    }

    @Test
    @Tst("TST-PRO-142.3")
    fun testManifest_retainsForegroundServiceLocationAndHealthPermissions() {
        val doc = parseXmlFile(resolveManifestFile())
        val permissions = usesPermissions(doc)

        assertTrue(
            "AndroidManifest.xml must retain FOREGROUND_SERVICE_LOCATION permission",
            "android.permission.FOREGROUND_SERVICE_LOCATION" in permissions
        )
        assertTrue(
            "AndroidManifest.xml must retain FOREGROUND_SERVICE_HEALTH permission",
            "android.permission.FOREGROUND_SERVICE_HEALTH" in permissions
        )
    }

    @Test
    @Tst("TST-PRO-142.3")
    fun testManifest_trackerService_declaresLocationAndHealthForegroundServiceType() {
        val doc = parseXmlFile(resolveManifestFile())
        val serviceEl = findService(doc, ".trainingtracker.tracker.TrackerService")
        assertNotNull("TrackerService declaration not found in AndroidManifest.xml", serviceEl)

        val fgsTypes = parseFgsTypes(serviceEl!!)
        assertEquals(
            "TrackerService foregroundServiceType must be location|health, was $fgsTypes",
            setOf("location", "health"),
            fgsTypes
        )
        assertFalse(
            "TrackerService foregroundServiceType must NOT contain 'connectedDevice'",
            "connectedDevice" in fgsTypes
        )
    }

    @Test
    @Tst("TST-PRO-142.3")
    fun testManifest_banalService_declaresLocationAndHealthForegroundServiceType() {
        val doc = parseXmlFile(resolveManifestFile())
        val serviceEl = findService(doc, ".banalservice.BANALService")
        assertNotNull("BANALService declaration not found in AndroidManifest.xml", serviceEl)

        val fgsTypes = parseFgsTypes(serviceEl!!)
        assertEquals(
            "BANALService foregroundServiceType must be location|health, was $fgsTypes",
            setOf("location", "health"),
            fgsTypes
        )
        assertFalse(
            "BANALService foregroundServiceType must NOT contain 'connectedDevice'",
            "connectedDevice" in fgsTypes
        )
    }

    @Test
    @Tst("TST-PRO-142.3")
    fun testMergedManifest_ifGenerated_omitsConnectedDevicePermissionAndAttribute() {
        val mergedCandidates = listOf(
            File("build/intermediates/merged_manifests/debug/processDebugMainManifest/AndroidManifest.xml"),
            File("app/build/intermediates/merged_manifests/debug/processDebugMainManifest/AndroidManifest.xml")
        )
        val mergedFile = mergedCandidates.firstOrNull { it.exists() } ?: return
        val doc = parseXmlFile(mergedFile)

        assertFalse(
            "Merged manifest must NOT declare FOREGROUND_SERVICE_CONNECTED_DEVICE",
            "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" in usesPermissions(doc)
        )
        val services = doc.getElementsByTagName("service")
        for (i in 0 until services.length) {
            val el = services.item(i) as? Element ?: continue
            assertFalse(
                "Merged manifest service ${getAndroidAttr(el, "name")} must NOT declare connectedDevice FGS type",
                "connectedDevice" in parseFgsTypes(el)
            )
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
    @Tst("TST-PRO-142.3", "TST-MAP-075.5")
    fun testManifest_offlineMapWorkManager_declaresDataSyncPermissionAndServiceMerge_tstMap075_5() {
        val doc = parseXmlFile(resolveManifestFile())
        assertTrue(
            "AndroidManifest.xml must declare FOREGROUND_SERVICE_DATA_SYNC for OfflineMapDownloadWorker",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC" in usesPermissions(doc)
        )

        val serviceEl = findService(doc, "androidx.work.impl.foreground.SystemForegroundService")
        assertNotNull(
            "androidx.work.impl.foreground.SystemForegroundService declaration not found in AndroidManifest.xml",
            serviceEl
        )
        assertEquals(setOf("dataSync"), parseFgsTypes(serviceEl!!))
        assertEquals("merge", getToolsAttr(serviceEl, "node"))
        assertFalse("connectedDevice" in parseFgsTypes(serviceEl))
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
