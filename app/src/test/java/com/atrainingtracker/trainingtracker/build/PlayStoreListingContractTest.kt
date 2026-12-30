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

package com.atrainingtracker.trainingtracker.build

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.regex.Pattern

/**
 * Validates Google Play Store presence listings across all 9 supported locales:
 * DE, EN, ES, FR, IT, JA, NL, PL, PT (REQ-STP-001..004, TST-STP-001..004, ATT-4853, ATT-8977, ATT-10554).
 *
 * Asserts strict Google Play character bounds:
 * - App Title: <= 30 UTF-16 code units
 * - Short Description: <= 80 UTF-16 code units
 * - Full Description: <= 4000 UTF-16 code units
 *
 * Also validates V5.0 core capability messaging, trademark-free sports science terminology,
 * explicit `<br>` HTML line-break preservation, DE-only `Made in Germany` localization,
 * and 8-card localized screenshot uniqueness.
 */
// Linked test specs: TST-PRO-084, TST-STP-001, TST-STP-002, TST-STP-003, TST-STP-004
class PlayStoreListingContractTest {

    private fun findRepoRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: throw IllegalStateException("Could not locate $relativePath in working directory: ${File(".").absolutePath}")
    }

    private val supportedLocales = listOf("de", "en", "es", "fr", "it", "ja", "nl", "pl", "pt")

    private val titlePattern = Pattern.compile(
        """\*\*App[- ](?:Title|Titel|Título|Titulo)\*\*:\s*([^\n]+?)(?:\s*\(\d+/\d+\))?$""",
        Pattern.MULTILINE or Pattern.CASE_INSENSITIVE
    )

    private val shortDescPattern = Pattern.compile(
        """\*\*(?:Short Description|Kurzbeschreibung|Descripción corta|Description courte|Descrizione breve|簡単な説明|Korte beschrijving|Krótki opis|Descrição curta)\*\*:\s*\n?([^\n]+?)(?:\s*\(\d+/\d+\))?$""",
        Pattern.MULTILINE or Pattern.CASE_INSENSITIVE
    )

    private val fullDescPattern = Pattern.compile(
        """\*\*(?:Full Description|Vollständige Beschreibung|Descripción completa|Description complète|Descrizione completa|完全な説明|Volledige beschrijving|Pełny opis|Descrição completa)\*\*:\s*\n(.*)""",
        Pattern.DOTALL or Pattern.CASE_INSENSITIVE
    )

    data class StoreListing(
        val locale: String,
        val file: File,
        val title: String,
        val shortDescription: String,
        val fullDescription: String
    )

    private fun loadListing(locale: String): StoreListing {
        val file = findRepoRootFile("docs/store_presence/$locale.md")
        assertTrue("Store presence file for locale '$locale' must exist: ${file.path}", file.isFile)
        val text = file.readText(Charsets.UTF_8)

        val titleMatch = titlePattern.matcher(text)
        assertTrue("App Title pattern not found in docs/store_presence/$locale.md", titleMatch.find())
        val title = titleMatch.group(1)!!.trim()

        val shortMatch = shortDescPattern.matcher(text)
        assertTrue("Short Description pattern not found in docs/store_presence/$locale.md", shortMatch.find())
        val shortDesc = shortMatch.group(1)!!.trim()

        val fullMatch = fullDescPattern.matcher(text)
        assertTrue("Full Description pattern not found in docs/store_presence/$locale.md", fullMatch.find())
        val fullDesc = fullMatch.group(1)!!.trim()

        return StoreListing(locale, file, title, shortDesc, fullDesc)
    }

    @Test
    @Tst("TST-STP-001")
    fun allSupportedLanguageFilesExist() {
        for (locale in supportedLocales) {
            val file = findRepoRootFile("docs/store_presence/$locale.md")
            assertTrue("Store presence file for locale '$locale' must exist", file.exists() && file.isFile)
        }
    }

    @Test
    @Tst("TST-STP-001")
    fun allTitlesDoNotExceedGooglePlayCharacterLimit() {
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            assertTrue("Title in locale '$locale' cannot be blank", listing.title.isNotBlank())
            assertTrue(
                "Title in docs/store_presence/${locale}.md exceeds Google Play limit (30 chars): " +
                        "'${listing.title}' has length ${listing.title.length}",
                listing.title.length <= 30
            )
        }
    }

    @Test
    @Tst("TST-STP-001")
    fun allShortDescriptionsDoNotExceedGooglePlayCharacterLimit() {
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            assertTrue("Short description in locale '$locale' cannot be blank", listing.shortDescription.isNotBlank())
            assertTrue(
                "Short description in docs/store_presence/${locale}.md exceeds Google Play limit (80 chars): " +
                        "'${listing.shortDescription}' has length ${listing.shortDescription.length}",
                listing.shortDescription.length <= 80
            )
        }
    }

    @Test
    @Tst("TST-STP-001")
    fun allFullDescriptionsDoNotExceedGooglePlayCharacterLimit() {
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            assertTrue("Full description in locale '$locale' cannot be blank", listing.fullDescription.isNotBlank())
            assertTrue(
                "Full description in docs/store_presence/${locale}.md exceeds Google Play limit (4000 chars): " +
                        "locale '$locale' has length ${listing.fullDescription.length} (ATT-490)",
                listing.fullDescription.length <= 4000
            )
        }
    }

    /**
     * Asserts mandatory V5.0 feature messaging, map styles, trademark-free physiology,
     * DE-only Made in Germany localization, and transparent Supporter disclosure (REQ-STP-002, TST-STP-002, ATT-10554).
     */
    @Test
    @Tst("TST-STP-002")
    fun fullDescriptionsContainMandatoryV5Features() {
        val trademarkPatterns = listOf(
            Pattern.compile("""\bNormalized Power\b""", Pattern.CASE_INSENSITIVE),
            Pattern.compile("""\bIntensity Factor\b""", Pattern.CASE_INSENSITIVE),
            Pattern.compile("""\bTraining Stress Score\b""", Pattern.CASE_INSENSITIVE),
            Pattern.compile("""\b(?:NP|TSS|PMC|CTL|ATL|TSB)\b""")
        )
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            val full = listing.fullDescription

            assertTrue("Locale '$locale' must mention .FIT format (ATT-1117)", full.contains(".FIT", ignoreCase = true))
            assertTrue("Locale '$locale' must mention ANT+ protocol", full.contains("ANT+"))
            assertTrue("Locale '$locale' must mention Bluetooth/BLE", full.contains("BLE") || full.contains("Bluetooth", ignoreCase = true))
            assertTrue("Locale '$locale' must mention Strava", full.contains("Strava"))
            assertTrue("Locale '$locale' must mention Google Drive cloud backup", full.contains("Drive", ignoreCase = true))
            assertTrue("Locale '$locale' must mention Google Maps & Offline OpenStreetMap (ATT-10554)", full.contains("Google") && full.contains("OpenStreetMap"))
            assertTrue("Locale '$locale' must mention Ironman training scope (ATT-10554)", full.contains("Ironman", ignoreCase = true))

            val hasPrivacy = full.contains("priva", ignoreCase = true) ||
                    full.contains("datenschutz", ignoreCase = true) ||
                    full.contains("privé", ignoreCase = true) ||
                    full.contains("prywatnoś", ignoreCase = true) ||
                    full.contains("プライバシー")
            assertTrue("Locale '$locale' must emphasize privacy / local data sovereignty", hasPrivacy)

            // V5.0.0 headline features (ATT-1286, ATT-3539, ATT-5910, ATT-166, tire pressure)
            val hasRadar = full.contains("radar", ignoreCase = true) || full.contains("レーダー")
            assertTrue("Locale '$locale' must highlight Cycling Rearview Radar (ATT-1286)", hasRadar)
            assertTrue("Locale '$locale' must highlight HRV & live DFA-a1 (ATT-3539)", full.contains("DFA-a1", ignoreCase = true) && full.contains("rMSSD", ignoreCase = true))
            assertTrue("Locale '$locale' must mention Health Connect HRV sync (ATT-3539)", full.contains("Health Connect", ignoreCase = true))
            assertTrue("Locale '$locale' must highlight Polar H10 & Verity Sense (ATT-5910)", full.contains("Polar H10", ignoreCase = true) && full.contains("Verity Sense", ignoreCase = true))

            val hasTirePressure = listOf(
                "tire pressure", "reifendruck", "presión de neumáticos", "pression des pneus",
                "pressione gomme", "空気圧", "bandenspanning", "ciśnienie w oponach", "pressão de pneus"
            ).any { full.contains(it, ignoreCase = true) }
            assertTrue("Locale '$locale' must mention tire pressure sensor support", hasTirePressure)

            // Made in Germany strictly in de.md only (ATT-10554)
            if (locale == "de") {
                assertTrue("German listing must include 'Made in Germany' (ATT-10554)", full.contains("Made in Germany"))
            } else {
                assertTrue("Non-German locale '$locale' must omit 'Made in Germany' (ATT-10554)", !full.contains("Made in Germany", ignoreCase = true))
            }

            // Peaksware trademark exclusion (ATT-5678, ATT-10554)
            for (pat in trademarkPatterns) {
                assertTrue(
                    "Locale '$locale' must omit Peaksware trademark matching '${pat.pattern()}' (ATT-5678, ATT-10554)",
                    !pat.matcher(full).find()
                )
            }

            // Transparent Free Core vs. Supporter disclosure (ATT-8977 / ATT-9881 / REQ-SET-084)
            val fullLower = full.lowercase()
            assertTrue("Locale '$locale' must NOT contain misleading 'paywall' claim", !fullLower.contains("paywall"))
            assertTrue("Locale '$locale' must NOT claim Supporter is merely 'optional' for external sensors", !fullLower.contains("optional") && !fullLower.contains("voluntario") && !fullLower.contains("dobrowolnego"))
            val hasOneExternalSensor = full.contains("1 ") || full.contains("1 台") || full.contains("1台")
            assertTrue("Locale '$locale' must explicitly state the 1 external BLE/ANT+ sensor Free Core allowance", hasOneExternalSensor)
        }
    }

    @Test
    @Tst("TST-STP-002")
    fun freeCoreBulletsOmitPermanentFreePromiseAcrossAllLocales() {
        val forbiddenPermanentTerms = listOf(
            "forever", "dauerhaft", "voor altijd", "今後もずっと",
            "pour toujours", "siempre", "per sempre", "para sempre", "na zawsze"
        )
        val forbiddenPermanenceVerbsOnFreeCoreLine = listOf(
            "remain", "bleiben", "restent", "rimangono", "permanecem", "pozostają", "blijven"
        )
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            val fullLower = listing.fullDescription.lowercase()
            for (term in forbiddenPermanentTerms) {
                assertTrue(
                    "Locale '$locale' must NOT promise permanent free tier via '$term' (ATT-10564)",
                    !fullLower.contains(term.lowercase())
                )
            }
            val freeCoreLine = listing.fullDescription
                .lineSequence()
                .firstOrNull { (it.contains("100%") && it.contains("Supporter", ignoreCase = false)) || it.contains("サポーター制度") }
                ?.lowercase()
                ?: error("Could not locate Free Core & Supporter bullet in docs/store_presence/$locale.md")
            for (verb in forbiddenPermanenceVerbsOnFreeCoreLine) {
                assertTrue(
                    "Free Core bullet in '$locale' must use factual present tense rather than '$verb' (ATT-10564)",
                    !freeCoreLine.contains(verb)
                )
            }
        }
    }

    @Test
    @Tst("TST-STP-003")
    fun storeListingsContainZeroEmojis() {
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            val combined = "${listing.title}\n${listing.shortDescription}\n${listing.fullDescription}"
            var i = 0
            while (i < combined.length) {
                val cp = combined.codePointAt(i)
                val isEmoji = cp > 0xFFFF || (cp in 0x2600..0x27BF) || (cp in 0xFE00..0xFE0F)
                assertTrue(
                    "Locale '$locale' must not contain decorative Unicode emoji U+%04X (ATT-5400)".format(cp),
                    !isEmoji
                )
                i += Character.charCount(cp)
            }
        }
    }

    @Test
    @Tst("TST-STP-003")
    fun htmlFormattingTagsAndExplicitLineBreaksAreValid() {
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            val full = listing.fullDescription

            val openBCount = countOccurrences(full, "<b>")
            val closeBCount = countOccurrences(full, "</b>")
            assertEquals("Mismatched <b> and </b> tags in locale '$locale'", openBCount, closeBCount)

            val openICount = countOccurrences(full, "<i>")
            val closeICount = countOccurrences(full, "</i>")
            assertEquals("Mismatched <i> and </i> tags in locale '$locale'", openICount, closeICount)

            // Ensure single newlines inside sections end with explicit <br> so Google Play HTML parser never collapses bullets (ATT-10554)
            val lines = full.lines()
            for (idx in 0 until lines.lastIndex) {
                if (lines[idx].isNotEmpty() && lines[idx + 1].isNotEmpty()) {
                    assertTrue(
                        "Single newline in '$locale' at line ${idx + 1} must end with <br> so Google Play preserves the break: '${lines[idx]}'",
                        lines[idx].endsWith("<br>")
                    )
                }
            }
        }
    }

    @Test
    @Tst("TST-STP-003")
    fun storeListingsDoNotContainUnimplementedBacklogFeatures() {
        val bannedKeywords = listOf("mader", "glykogen", "glycogen", "stoffwechselmodell")
        for (locale in supportedLocales) {
            val listing = loadListing(locale)
            val fullLower = listing.fullDescription.lowercase()
            val shortLower = listing.shortDescription.lowercase()
            val titleLower = listing.title.lowercase()

            for (kw in bannedKeywords) {
                assertTrue(
                    "Store copy in locale '$locale' contains banned unimplemented backlog keyword '$kw' (Rule 71)",
                    !fullLower.contains(kw) && !shortLower.contains(kw) && !titleLower.contains(kw)
                )
            }
        }
    }

    /**
     * Asserts screenshot resolution (1080x2400), SHA-256 uniqueness across root, de/, and en/,
     * and distinct localization between de/ and en/ across all 8 showcase cards (REQ-STP-004, TST-STP-004, ATT-10554).
     */
    @Test
    @Tst("TST-STP-004")
    fun storeScreenshotsAreUniqueAndValid() {
        val screenshotNames = listOf(
            "01_control_tracking.png",
            "02_cockpit_radar_z2.png",
            "03_sensor_management.png",
            "04_live_map.png",
            "05_alpe_dhuez.png",
            "06_prinzessin_runde.png",
            "07_amoled_zones.png",
            "08_periods_analytics.png"
        )
        val screenshotDir = findRepoRootFile("docs/store_presence/screenshots")
        assertTrue("Screenshots directory must exist", screenshotDir.isDirectory)

        fun verifyDirectory(dir: File, label: String): Map<String, String> {
            assertTrue("Screenshots directory '$label' must exist", dir.isDirectory)
            val hashesByName = mutableMapOf<String, String>()
            val uniqueHashes = mutableSetOf<String>()
            val md = MessageDigest.getInstance("SHA-256")

            for (name in screenshotNames) {
                val file = File(dir, name)
                assertTrue("Screenshot '$name' must exist in $label", file.exists() && file.isFile)
                assertTrue("Screenshot '$name' in $label must have size > 50 KB (actual: ${file.length()} bytes)", file.length() > 50_000)

                val bytes = file.readBytes()
                val hash = md.digest(bytes).joinToString("") { "%02x".format(it) }
                assertTrue("Screenshot '$name' in $label duplicate hash detected ($hash). All screenshots must be unique (Rule 71)", uniqueHashes.add(hash))
                hashesByName[name] = hash

                val (width, height) = getPngDimensions(file)
                assertEquals("Screenshot '$name' in $label width must be 1080 px", 1080, width)
                assertTrue("Screenshot '$name' in $label height must be 2400 or 2424 px (actual: $height)", height in listOf(2400, 2424))
            }

            assertEquals("Must have exactly 8 distinct screenshot hashes in $label", 8, uniqueHashes.size)
            return hashesByName
        }

        verifyDirectory(screenshotDir, "docs/store_presence/screenshots/")
        val deHashes = verifyDirectory(File(screenshotDir, "de"), "docs/store_presence/screenshots/de/")
        val enHashes = verifyDirectory(File(screenshotDir, "en"), "docs/store_presence/screenshots/en/")

        for (name in screenshotNames) {
            assertTrue(
                "English screenshot 'en/$name' must be genuinely localized and NOT an identical copy of 'de/$name' (ATT-8977, ATT-10554)",
                deHashes[name] != enHashes[name]
            )
        }
    }

    private fun getPngDimensions(file: File): Pair<Int, Int> {
        file.inputStream().use { input ->
            val header = ByteArray(24)
            val read = input.read(header)
            require(read == 24) { "File too short for PNG header: ${file.name}" }
            require(
                header[0] == 0x89.toByte() && header[1] == 0x50.toByte() &&
                        header[2] == 0x4E.toByte() && header[3] == 0x47.toByte()
            ) { "Not a valid PNG file: ${file.name}" }
            val width = ((header[16].toInt() and 0xFF) shl 24) or
                    ((header[17].toInt() and 0xFF) shl 16) or
                    ((header[18].toInt() and 0xFF) shl 8) or
                    (header[19].toInt() and 0xFF)
            val height = ((header[20].toInt() and 0xFF) shl 24) or
                    ((header[21].toInt() and 0xFF) shl 16) or
                    ((header[22].toInt() and 0xFF) shl 8) or
                    (header[23].toInt() and 0xFF)
            return Pair(width, height)
        }
    }

    private fun countOccurrences(text: String, sub: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            val found = text.indexOf(sub, idx)
            if (found == -1) break
            count++
            idx = found + sub.length
        }
        return count
    }
}
