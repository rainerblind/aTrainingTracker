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

package com.atrainingtracker.trainingtracker.localization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.regex.Pattern
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Automated verification test (TST-STR-018) enforcing translation coverage, format specifier safety,
 * string array depth consistency, and resource hierarchy hygiene across all 9 supported locales
 * pursuant to REQ-LOC-001 and REQ-UI-122.
 */
// Linked test specs: TST-LOC-001, TST-STR-013, TST-STR-014, TST-STR-016
class TranslationParityTest {

    private val locales = listOf("de", "es", "fr", "it", "ja", "nl", "pl", "pt")

    private val formatSpecifierPattern = Pattern.compile("%(\\d+\\\$)?([-#+ 0,(\\<]*)?(\\d+)?(\\.\\d+)?([tT])?([a-zA-Z%])")

    private lateinit var resDir: File

    data class StringResource(
        val name: String,
        val text: String,
        val isTranslatable: Boolean,
        val isFormatted: Boolean = true,
        val sourceFile: String
    )

    data class ArrayResource(
        val name: String,
        val itemCount: Int,
        val isTranslatable: Boolean,
        val sourceFile: String
    )

    data class PluralResource(
        val name: String,
        val quantities: Map<String, String>,
        val sourceFile: String
    )

    private fun getXmlFiles(dir: File, prefix: String): List<File> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return dir.listFiles { file ->
            file.isFile && file.name.endsWith(".xml") && file.name.startsWith(prefix)
        }?.sortedBy { it.name } ?: emptyList()
    }

    @Before
    fun setUp() {
        resDir = File("src/main/res").takeIf { it.exists() }
            ?: File("app/src/main/res").takeIf { it.exists() }
            ?: File("../app/src/main/res").takeIf { it.exists() }
            ?: File(System.getProperty("user.dir"), "app/src/main/res").takeIf { it.exists() }
            ?: error("Unable to locate res directory from ${System.getProperty("user.dir")}")
    }

    private fun parseStrings(dir: File): Map<String, StringResource> {
        val result = mutableMapOf<String, StringResource>()
        val docBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val xmlFiles = getXmlFiles(dir, "strings") + getXmlFiles(dir, "arrays")

        for (file in xmlFiles) {
            val fileName = file.name
            val doc = docBuilder.parse(file)
            val stringNodes = doc.getElementsByTagName("string")
            for (i in 0 until stringNodes.length) {
                val node = stringNodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) {
                    val elem = node as Element
                    val name = elem.getAttribute("name")
                    val translatableAttr = elem.getAttribute("translatable")
                    val isTranslatable = translatableAttr != "false"
                    val formattedAttr = elem.getAttribute("formatted")
                    val isFormatted = formattedAttr != "false"
                    val text = elem.textContent
                    result[name] = StringResource(name, text, isTranslatable, isFormatted, fileName)
                }
            }
        }
        return result
    }

    private fun parseArrays(dir: File): Map<String, ArrayResource> {
        val result = mutableMapOf<String, ArrayResource>()
        val docBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val xmlFiles = getXmlFiles(dir, "arrays") + getXmlFiles(dir, "strings")

        for (file in xmlFiles) {
            val fileName = file.name
            val doc = docBuilder.parse(file)
            val arrayNodes = doc.getElementsByTagName("string-array")
            for (i in 0 until arrayNodes.length) {
                val node = arrayNodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) {
                    val elem = node as Element
                    val name = elem.getAttribute("name")
                    val translatableAttr = elem.getAttribute("translatable")
                    val isTranslatable = translatableAttr != "false"

                    val itemNodes = elem.getElementsByTagName("item")
                    result[name] = ArrayResource(name, itemNodes.length, isTranslatable, fileName)
                }
            }
        }
        return result
    }

    private fun parsePlurals(dir: File): Map<String, PluralResource> {
        val result = mutableMapOf<String, PluralResource>()
        val docBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val xmlFiles = getXmlFiles(dir, "strings") + getXmlFiles(dir, "plurals")

        for (file in xmlFiles) {
            val fileName = file.name
            val doc = docBuilder.parse(file)
            val pluralNodes = doc.getElementsByTagName("plurals")
            for (i in 0 until pluralNodes.length) {
                val node = pluralNodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) {
                    val elem = node as Element
                    val name = elem.getAttribute("name")
                    val quantities = mutableMapOf<String, String>()

                    val itemNodes = elem.getElementsByTagName("item")
                    for (j in 0 until itemNodes.length) {
                        val itemNode = itemNodes.item(j) as Element
                        quantities[itemNode.getAttribute("quantity")] = itemNode.textContent
                    }
                    result[name] = PluralResource(name, quantities, fileName)
                }
            }
        }
        return result
    }

    private fun extractSpecifiers(text: String): List<String> {
        val specifiers = mutableListOf<String>()
        val matcher = formatSpecifierPattern.matcher(text)
        while (matcher.find()) {
            val spec = matcher.group()
            if (spec != "%%") {
                specifiers.add(spec)
            }
        }
        return specifiers
    }

    @Test
    fun testStringKeyParity_allTranslatableKeysPresentInAllLocales() {
        val baseStrings = parseStrings(File(resDir, "values"))
        val translatableBaseKeys = baseStrings.filter { it.value.isTranslatable }.keys

        for (locale in locales) {
            val localeStrings = parseStrings(File(resDir, "values-$locale"))
            val missingKeys = translatableBaseKeys.filter { it !in localeStrings }

            assertTrue(
                "Locale '$locale' is missing translatable keys: $missingKeys",
                missingKeys.isEmpty()
            )
        }
    }

    @Test
    fun testFormatSpecifierParity_allLocalesMatchBaseSpecifiers() {
        val baseStrings = parseStrings(File(resDir, "values"))

        for (locale in locales) {
            val localeStrings = parseStrings(File(resDir, "values-$locale"))

            for ((key, baseRes) in baseStrings) {
                if (!baseRes.isTranslatable || !baseRes.isFormatted) continue
                val locRes = localeStrings[key] ?: continue

                val baseSpecs = extractSpecifiers(baseRes.text)
                val locSpecs = extractSpecifiers(locRes.text)

                // 1. Same number of format specifiers
                assertEquals(
                    "Format specifier count mismatch for '$key' in locale '$locale': base=${baseSpecs}, loc=${locSpecs}",
                    baseSpecs.size,
                    locSpecs.size
                )

                if (baseSpecs.size > 1) {
                    // Multi-argument strings must use positional specifiers (%1$s, %2$d, etc.)
                    for (spec in locSpecs) {
                        assertTrue(
                            "Multi-arg format specifier '$spec' in '$key' (locale '$locale') must be positional (e.g. %1\$s)",
                            spec.matches(Regex("%\\d+\\\$.*"))
                        )
                    }

                    // Check that the set of referenced parameter positions matches
                    val basePositions = baseSpecs.mapNotNull { Regex("%(\\d+)\\\$").find(it)?.groupValues?.get(1) }.toSet()
                    val locPositions = locSpecs.mapNotNull { Regex("%(\\d+)\\\$").find(it)?.groupValues?.get(1) }.toSet()
                    assertEquals(
                        "Positional indices mismatch for '$key' in locale '$locale': base=$basePositions, loc=$locPositions",
                        basePositions,
                        locPositions
                    )
                } else if (baseSpecs.size == 1 && baseSpecs[0].matches(Regex("%\\d+\\\$.*"))) {
                    // If single-arg was made positional in base, locale should also be positional
                    assertTrue(
                        "Single-arg format specifier in '$key' (locale '$locale') was positional in base (${baseSpecs[0]}) but not in locale (${locSpecs.firstOrNull()})",
                        locSpecs[0].matches(Regex("%\\d+\\\$.*"))
                    )
                }
            }
        }
    }

    @Test
    fun testStringArrayParity_arrayLengthsMatchBase() {
        val baseArrays = parseArrays(File(resDir, "values"))

        for (locale in locales) {
            val localeArrays = parseArrays(File(resDir, "values-$locale"))

            for ((name, baseArray) in baseArrays) {
                val locArray = localeArrays[name] ?: continue
                assertEquals(
                    "Array length mismatch for array '$name' in locale '$locale'",
                    baseArray.itemCount,
                    locArray.itemCount
                )
            }
        }
    }

    @Test
    fun testPluralsParity_quantitiesAndSpecifiersMatchBase() {
        val basePlurals = parsePlurals(File(resDir, "values"))

        for (locale in locales) {
            val localePlurals = parsePlurals(File(resDir, "values-$locale"))

            for ((name, basePlural) in basePlurals) {
                val locPlural = localePlurals[name]
                assertNotNull("Plural '$name' missing in locale '$locale'", locPlural)

                for ((quantity, locText) in locPlural!!.quantities) {
                    val locSpecs = extractSpecifiers(locText)
                    val baseSampleText = basePlural.quantities["other"] ?: basePlural.quantities.values.first()
                    val baseSpecs = extractSpecifiers(baseSampleText)

                    assertEquals(
                        "Format specifier count mismatch in plural '$name' quantity '$quantity' in locale '$locale'",
                        baseSpecs.size,
                        locSpecs.size
                    )
                }
            }
        }
    }

    @Test
    fun testXmlHygiene_resourceHierarchyAndPlacement() {
        val docBuilder = DocumentBuilderFactory.newInstance().newDocumentBuilder()

        // 1. Verify no <string> tags inside any arrays.xml
        val allValuesDirs = listOf(File(resDir, "values")) + locales.map { File(resDir, "values-$it") }
        for (dir in allValuesDirs) {
            val arraysFile = File(dir, "arrays.xml")
            if (arraysFile.exists()) {
                val doc = docBuilder.parse(arraysFile)
                val stringNodes = doc.getElementsByTagName("string")
                assertEquals(
                    "Found unexpected <string> tag in ${arraysFile.path}",
                    0,
                    stringNodes.length
                )
            }
        }

        // 2. Verify filter_max is present in strings_filters.xml in all 9 locales
        for (dir in allValuesDirs) {
            val filtersFile = File(dir, "strings_filters.xml")
            assertTrue("File ${filtersFile.path} does not exist", filtersFile.exists())
            val doc = docBuilder.parse(filtersFile)
            val stringNodes = doc.getElementsByTagName("string")
            var hasFilterMax = false
            for (i in 0 until stringNodes.length) {
                val elem = stringNodes.item(i) as Element
                if (elem.getAttribute("name") == "filter_max") {
                    hasFilterMax = true
                    break
                }
            }
            assertTrue("filter_max missing from ${filtersFile.path}", hasFilterMax)
        }

        // 3. Verify devices_sensors_title is in strings_devices.xml in Spanish
        val esDevicesFile = File(resDir, "values-es/strings_devices.xml")
        val esDoc = docBuilder.parse(esDevicesFile)
        val esStringNodes = esDoc.getElementsByTagName("string")
        var hasSensorsTitle = false
        for (i in 0 until esStringNodes.length) {
            val elem = esStringNodes.item(i) as Element
            if (elem.getAttribute("name") == "devices_sensors_title") {
                hasSensorsTitle = true
                break
            }
        }
        assertTrue("devices_sensors_title missing from values-es/strings_devices.xml", hasSensorsTitle)

        // 4. Verify backup_interval_values in values/arrays.xml has translatable="false"
        val baseArraysFile = File(resDir, "values/arrays.xml")
        val baseDoc = docBuilder.parse(baseArraysFile)
        val arrayNodes = baseDoc.getElementsByTagName("string-array")
        var backupIntervalIsNonTranslatable = false
        for (i in 0 until arrayNodes.length) {
            val elem = arrayNodes.item(i) as Element
            if (elem.getAttribute("name") == "backup_interval_values") {
                backupIntervalIsNonTranslatable = elem.getAttribute("translatable") == "false"
                break
            }
        }
        assertTrue("backup_interval_values must have translatable=\"false\"", backupIntervalIsNonTranslatable)
    }

    /**
     * TST-STR-019.2 (REQ-LOC-002.2, REQ-LOC-002.4): Verify that keys marked translatable="false"
     * in the default values/ directory are NOT redeclared in any locale directory, preventing
     * Android ExtraTranslation lint warnings.
     */
    @Test
    fun testNoExtraTranslationsInLocales() {
        val baseStrings = parseStrings(File(resDir, "values"))
        val nonTranslatableBaseKeys = baseStrings.filter { !it.value.isTranslatable }.keys

        for (locale in locales) {
            val localeStrings = parseStrings(File(resDir, "values-$locale"))
            val extraKeys = nonTranslatableBaseKeys.filter { it in localeStrings }

            assertTrue(
                "Locale '$locale' declares translatable=false base keys (ExtraTranslation violation): $extraKeys",
                extraKeys.isEmpty()
            )
        }
    }

    /**
     * TST-STR-019.1 (REQ-LOC-002.1): Verify that previously untranslated English strings
     * in DE, NL, PL, and backup_restore across all locales contain localized translations.
     */
    @Test
    fun testTranslationCompleteness_localeSpecificLiterals() {
        // 1. German translations
        val deStrings = parseStrings(File(resDir, "values-de"))
        assertEquals("Integrierte Pebble-App", deStrings["pebble_build_in"]?.text)
        assertEquals("Trainingsbelastung", deStrings["tss"]?.text)
        assertEquals("Pedal-Leistungsbalance", deStrings["pedal_power_balance"]?.text)
        assertEquals("Zone 1 (Regeneration)", deStrings["zone_1_label"]?.text)
        assertEquals("Zone 2 (Aerob)", deStrings["zone_2_label"]?.text)
        assertEquals("Zone 3 (Tempo)", deStrings["zone_3_label"]?.text)
        assertEquals("Zone 4 (Schwelle)", deStrings["zone_4_label"]?.text)
        assertEquals("Zone 5 (Anaerob)", deStrings["zone_5_label"]?.text)
        assertEquals("Zone 6 (Anaerobe Kapazität)", deStrings["zone_6_label"]?.text)
        assertEquals("Zone 7 (Neuromuskuläre Leistung)", deStrings["zone_7_label"]?.text)

        // 2. Dutch translations
        val nlStrings = parseStrings(File(resDir, "values-nl"))
        assertEquals("Zone 2 (Aeroob)", nlStrings["zone_2_label"]?.text)
        assertEquals("Zone 5 (Anaeroob)", nlStrings["zone_5_label"]?.text)

        // 3. Polish translations
        val plStrings = parseStrings(File(resDir, "values-pl"))
        assertEquals("Eksport do pliku nie jest wymagany.", plStrings["exporting_to_file_not_wanted"]?.text)
        assertEquals("eksportowanie do pliku: %1\$s (%2\$d/%3\$d)", plStrings["exporting_to_file"]?.text)
        assertEquals("eksport do pliku nie powiódł się dla 1/%1\$d plików", plStrings["exporting_to_file_failed_for_one"]?.text)
        assertEquals("eksport do pliku nie powiódł się dla %1\$d/%2\$d plików", plStrings["exporting_to_file_failed_for_several"]?.text)

        // 4. backup_restore across all 8 non-default locales
        for (locale in locales) {
            val locStrings = parseStrings(File(resDir, "values-$locale"))
            val backupRestore = locStrings["backup_restore"]?.text
            assertNotNull("backup_restore missing in locale '$locale'", backupRestore)
            assertTrue(
                "Locale '$locale' backup_restore is still untranslated English: '$backupRestore'",
                backupRestore != "Backup & Restore" && backupRestore != "Backup \\u0026 Restore"
            )
        }
    }

    /**
     * TST-STR-019.3 (REQ-LOC-002.3): Verify that structural string-arrays referencing @string
     * tokens are not duplicated in locale arrays.xml files, relying instead on base values/arrays.xml.
     */
    @Test
    fun testRedundantArraysRemovedFromLocales() {
        val forbiddenArrays = setOf(
            "Basic_Sport_Types",
            "Filter_Types_UI",
            "PebbleWatchapps",
            "Time_Units_UI",
            "units",
            "display_options_titles",
            "default_export_formats",
            "export_formats_title"
        )

        for (locale in locales) {
            val localeArrays = parseArrays(File(resDir, "values-$locale"))
            val presentForbidden = localeArrays.keys.intersect(forbiddenArrays)

            assertTrue(
                "Locale '$locale' should not redeclare structural string-arrays: $presentForbidden",
                presentForbidden.isEmpty()
            )
        }
    }

    /**
     * TST-PRO-041.3 (REQ-PRO-041.3): Verify that partitioned string files (strings*.xml)
     * are dynamically discovered without hardcoded filename lists, and all discovered domain shards
     * are present and checked across all locales.
     */
    @Test
    fun testDynamicStringsDiscovery_detectsAllDomainShardedFiles() {
        val baseStringFiles = getXmlFiles(File(resDir, "values"), "strings")
        assertTrue("Base values directory must contain at least strings.xml", baseStringFiles.any { it.name == "strings.xml" })
        assertTrue("Base values directory must contain strings_devices.xml", baseStringFiles.any { it.name == "strings_devices.xml" })
        assertTrue("Base values directory must contain strings_filters.xml", baseStringFiles.any { it.name == "strings_filters.xml" })

        val discoveredFileNames = baseStringFiles.map { it.name }.toSet()
        for (locale in locales) {
            val locFiles = getXmlFiles(File(resDir, "values-$locale"), "strings").map { it.name }.toSet()
            for (shard in discoveredFileNames) {
                assertTrue("Locale '$locale' must contain domain shard '$shard'", locFiles.contains(shard))
            }
        }
    }

    /**
     * TST-PER-040.6 (REQ-PER-032.6): Verify that morning_hrv_instructions_desc in strings_hrv.xml
     * exists in base and all 8 non-default locales, contains zero crude clinical bladder voiding
     * references, and contains rest-oriented morning waking instructions across all 9 locales.
     */
    @Test
    fun testMorningHrvInstructionsDesc_noBladderPhrasingAcrossAllLocales_TST_PER_040_6() {
        val allLocaleDirs = listOf(File(resDir, "values")) + locales.map { File(resDir, "values-$it") }
        val forbiddenSubstrings = listOf(
            "blase", "bladder", "vejiga", "vessie", "vescica", "排尿", "blaas", "pęcherz", "bexiga"
        )
        val expectedRestPhrasings = mapOf(
            "values" to "at rest",
            "values-de" to "Ruhe",
            "values-es" to "en reposo",
            "values-fr" to "au repos",
            "values-it" to "a riposo",
            "values-ja" to "安静",
            "values-nl" to "in rust",
            "values-pl" to "w spoczynku",
            "values-pt" to "em repouso"
        )

        for (dir in allLocaleDirs) {
            val stringsMap = parseStrings(dir)
            val res = stringsMap["morning_hrv_instructions_desc"]
            assertNotNull("morning_hrv_instructions_desc missing in ${dir.name}", res)
            val text = res!!.text

            // 1. Forbidden terms check
            val lowerText = text.lowercase()
            for (forbidden in forbiddenSubstrings) {
                assertTrue(
                    "morning_hrv_instructions_desc in ${dir.name} must not contain '$forbidden', but was: '$text'",
                    !lowerText.contains(forbidden)
                )
            }

            // 2. Positive rest phrasing check
            val expectedPhrase = expectedRestPhrasings[dir.name]
            assertNotNull("No expected rest phrase configured for ${dir.name}", expectedPhrase)
            assertTrue(
                "morning_hrv_instructions_desc in ${dir.name} must contain '$expectedPhrase', but was: '$text'",
                text.contains(expectedPhrase!!)
            )
        }
    }

    /**
     * TST-PER-017 (REQ-UI-125): Verify no_periods_available and no_periods_available_hint
     * exist, are non-blank, and avoid XML line-break corruption across all 9 supported locales.
     */
    @Test
    fun testPeriodEmptyStateStrings_presentAcrossAllLocales_TST_PER_017() {
        val allLocaleDirs = listOf(File(resDir, "values")) + locales.map { File(resDir, "values-$it") }
        val requiredKeys = listOf("no_periods_available", "no_periods_available_hint")

        for (dir in allLocaleDirs) {
            val stringsMap = parseStrings(dir)
            for (key in requiredKeys) {
                val res = stringsMap[key]
                assertNotNull("$key missing in ${dir.name}", res)
                assertTrue(
                    "$key in ${dir.name} must be non-blank",
                    res!!.text.trim().isNotEmpty()
                )
            }
        }
    }

    /**
     * TST-LOC-003.1 (REQ-LOC-003.1, REQ-LOC-003.4): Verify 100% parity between
     * res/xml/locales_config.xml, AndroidManifest.xml android:localeConfig, and the 9 supported
     * values* locale directories.
     */
    @Test
    fun testLocaleConfig_matchesManifestAndSupportedValuesDirectories_TST_LOC_003_1() {
        val localesConfigFile = File(resDir, "xml/locales_config.xml")
        assertTrue("res/xml/locales_config.xml must exist", localesConfigFile.exists())

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val builder = factory.newDocumentBuilder()

        // 1. Verify AndroidManifest.xml references @xml/locales_config on <application>
        val manifestFile = File(resDir.parentFile, "AndroidManifest.xml")
        assertTrue("AndroidManifest.xml must exist at ${manifestFile.path}", manifestFile.exists())
        val manifestDoc = builder.parse(manifestFile)
        val appNodes = manifestDoc.getElementsByTagName("application")
        assertTrue("<application> must exist in AndroidManifest.xml", appNodes.length > 0)
        val appElem = appNodes.item(0) as Element
        assertEquals(
            "AndroidManifest.xml <application> must declare android:localeConfig=\"@xml/locales_config\"",
            "@xml/locales_config",
            appElem.getAttributeNS("http://schemas.android.com/apk/res/android", "localeConfig")
        )

        // 2. Parse <locale android:name="..."/> entries from res/xml/locales_config.xml
        val configDoc = builder.parse(localesConfigFile)
        val localeNodes = configDoc.getElementsByTagName("locale")
        val declaredLocales = mutableListOf<String>()
        for (i in 0 until localeNodes.length) {
            val elem = localeNodes.item(i) as Element
            val name = elem.getAttributeNS("http://schemas.android.com/apk/res/android", "name")
            assertTrue("locale entry must have non-empty android:name", name.isNotBlank())
            declaredLocales.add(name)
        }
        assertEquals(
            "locales_config.xml must not contain duplicate locale entries",
            declaredLocales.size,
            declaredLocales.toSet().size
        )

        // 3. Compare with supported values* locale directories (values -> en, values-<loc> -> <loc>)
        val expectedLocales = (listOf("en") + locales).toSet()
        val discoveredStringLocaleDirs = resDir.listFiles { dir ->
            dir.isDirectory &&
                dir.name.startsWith("values") &&
                dir.name != "values-night" &&
                getXmlFiles(dir, "strings").isNotEmpty()
        }?.map { dir ->
            if (dir.name == "values") "en" else dir.name.removePrefix("values-")
        }?.toSet() ?: emptySet()

        assertEquals(
            "values* locale directories must match expected 9 supported locales",
            expectedLocales,
            discoveredStringLocaleDirs
        )
        assertEquals(
            "locales_config.xml must declare strictly the 9 supported locales",
            expectedLocales,
            declaredLocales.toSet()
        )
    }
}

