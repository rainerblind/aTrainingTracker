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

package com.atrainingtracker.trainingtracker.ui.map.offline

import java.util.Locale

/**
 * Geographic continent grouping in the bundled static offline map catalog (`REQ-MAP-072.2`).
 */
enum class OfflineMapContinent {
    EUROPE,
    NORTH_AMERICA,
    SOUTH_AMERICA,
    ASIA,
    AFRICA,
    OCEANIA
}

/**
 * Immutable metadata entry for a downloadable Mapsforge v5 regional `.map` pack (`REQ-MAP-072.2`).
 */
data class OfflineMapRegion(
    val id: String,
    val displayName: String,
    val continent: OfflineMapContinent,
    val country: String,
    val relativePath: String,
    val fileName: String,
    val approxSizeMb: Int,
    val boundingBox: OfflineMapBounds
) {
    /** Canonical HTTPS mirror URL on `download.mapsforge.org/maps/v5/`. */
    val downloadUrl: String
        get() = "${OfflineMapCatalog.MAPSFORGE_V5_BASE_URL}$relativePath"

    /** Estimated size in bytes for pre-download disk-space checks. */
    val approxSizeBytes: Long
        get() = approxSizeMb.toLong() * 1024L * 1024L
}

/**
 * Bundled static hierarchical catalog of official Mapsforge v5 vector `.map` regions (`REQ-MAP-072.2`).
 *
 * Eliminates fragile HTML directory scraping, enforces strict HTTPS `download.mapsforge.org/maps/v5/`
 * URLs, and embeds precomputed WGS84 bounding boxes for instant location-based region recommendations
 * and downstream pre-ride route coverage checks (`ATT-8172`).
 */
object OfflineMapCatalog {
    const val MAPSFORGE_V5_BASE_URL = "https://download.mapsforge.org/maps/v5/"

    private val ALLOWED_PATH_REGEX = Regex("^[a-z0-9/_-]+\\.map$")

    /**
     * Authoritative static regional registry covering all 16 German federal states, DACH & major
     * European cycling/trail countries, plus major global regions.
     */
    val ALL_REGIONS: List<OfflineMapRegion> = listOf(
        // --- Europe: Germany (all 16 Bundeslaender) ---
        OfflineMapRegion(
            id = "de_baden_wuerttemberg",
            displayName = "Baden-Württemberg",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/baden-wuerttemberg.map",
            fileName = "baden-wuerttemberg.map",
            approxSizeMb = 440,
            boundingBox = OfflineMapBounds(47.53, 7.51, 49.79, 10.50)
        ),
        OfflineMapRegion(
            id = "de_bayern",
            displayName = "Bayern",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/bayern.map",
            fileName = "bayern.map",
            approxSizeMb = 620,
            boundingBox = OfflineMapBounds(47.27, 8.97, 50.56, 13.84)
        ),
        OfflineMapRegion(
            id = "de_berlin",
            displayName = "Berlin",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/berlin.map",
            fileName = "berlin.map",
            approxSizeMb = 65,
            boundingBox = OfflineMapBounds(52.34, 13.09, 52.68, 13.76)
        ),
        OfflineMapRegion(
            id = "de_brandenburg",
            displayName = "Brandenburg",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/brandenburg.map",
            fileName = "brandenburg.map",
            approxSizeMb = 210,
            boundingBox = OfflineMapBounds(51.36, 11.27, 53.56, 14.77)
        ),
        OfflineMapRegion(
            id = "de_bremen",
            displayName = "Bremen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/bremen.map",
            fileName = "bremen.map",
            approxSizeMb = 18,
            boundingBox = OfflineMapBounds(53.01, 8.48, 53.61, 8.99)
        ),
        OfflineMapRegion(
            id = "de_hamburg",
            displayName = "Hamburg",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/hamburg.map",
            fileName = "hamburg.map",
            approxSizeMb = 38,
            boundingBox = OfflineMapBounds(53.39, 9.73, 53.74, 10.33)
        ),
        OfflineMapRegion(
            id = "de_hessen",
            displayName = "Hessen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/hessen.map",
            fileName = "hessen.map",
            approxSizeMb = 260,
            boundingBox = OfflineMapBounds(49.39, 7.77, 51.66, 10.24)
        ),
        OfflineMapRegion(
            id = "de_mecklenburg_vorpommern",
            displayName = "Mecklenburg-Vorpommern",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/mecklenburg-vorpommern.map",
            fileName = "mecklenburg-vorpommern.map",
            approxSizeMb = 120,
            boundingBox = OfflineMapBounds(53.11, 10.59, 54.68, 14.41)
        ),
        OfflineMapRegion(
            id = "de_niedersachsen",
            displayName = "Niedersachsen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/niedersachsen.map",
            fileName = "niedersachsen.map",
            approxSizeMb = 390,
            boundingBox = OfflineMapBounds(51.29, 6.65, 53.89, 11.60)
        ),
        OfflineMapRegion(
            id = "de_nordrhein_westfalen",
            displayName = "Nordrhein-Westfalen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/nordrhein-westfalen.map",
            fileName = "nordrhein-westfalen.map",
            approxSizeMb = 560,
            boundingBox = OfflineMapBounds(50.32, 5.87, 52.53, 9.46)
        ),
        OfflineMapRegion(
            id = "de_rheinland_pfalz",
            displayName = "Rheinland-Pfalz",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/rheinland-pfalz.map",
            fileName = "rheinland-pfalz.map",
            approxSizeMb = 200,
            boundingBox = OfflineMapBounds(48.97, 6.11, 50.94, 8.51)
        ),
        OfflineMapRegion(
            id = "de_saarland",
            displayName = "Saarland",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/saarland.map",
            fileName = "saarland.map",
            approxSizeMb = 45,
            boundingBox = OfflineMapBounds(49.11, 6.36, 49.64, 7.40)
        ),
        OfflineMapRegion(
            id = "de_sachsen",
            displayName = "Sachsen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/sachsen.map",
            fileName = "sachsen.map",
            approxSizeMb = 205,
            boundingBox = OfflineMapBounds(50.17, 11.87, 51.68, 15.04)
        ),
        OfflineMapRegion(
            id = "de_sachsen_anhalt",
            displayName = "Sachsen-Anhalt",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/sachsen-anhalt.map",
            fileName = "sachsen-anhalt.map",
            approxSizeMb = 130,
            boundingBox = OfflineMapBounds(50.94, 10.56, 53.04, 13.19)
        ),
        OfflineMapRegion(
            id = "de_schleswig_holstein",
            displayName = "Schleswig-Holstein",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/schleswig-holstein.map",
            fileName = "schleswig-holstein.map",
            approxSizeMb = 155,
            boundingBox = OfflineMapBounds(53.36, 8.31, 55.06, 11.31)
        ),
        OfflineMapRegion(
            id = "de_thueringen",
            displayName = "Thüringen",
            continent = OfflineMapContinent.EUROPE,
            country = "Germany",
            relativePath = "europe/germany/thueringen.map",
            fileName = "thueringen.map",
            approxSizeMb = 120,
            boundingBox = OfflineMapBounds(50.20, 9.88, 51.65, 12.65)
        ),

        // --- Europe: DACH & Major European Countries ---
        OfflineMapRegion(
            id = "eu_austria",
            displayName = "Austria",
            continent = OfflineMapContinent.EUROPE,
            country = "Austria",
            relativePath = "europe/austria.map",
            fileName = "austria.map",
            approxSizeMb = 530,
            boundingBox = OfflineMapBounds(46.37, 9.53, 49.02, 17.16)
        ),
        OfflineMapRegion(
            id = "eu_switzerland",
            displayName = "Switzerland",
            continent = OfflineMapContinent.EUROPE,
            country = "Switzerland",
            relativePath = "europe/switzerland.map",
            fileName = "switzerland.map",
            approxSizeMb = 350,
            boundingBox = OfflineMapBounds(45.82, 5.96, 47.81, 10.49)
        ),
        OfflineMapRegion(
            id = "eu_liechtenstein",
            displayName = "Liechtenstein",
            continent = OfflineMapContinent.EUROPE,
            country = "Liechtenstein",
            relativePath = "europe/liechtenstein.map",
            fileName = "liechtenstein.map",
            approxSizeMb = 3,
            boundingBox = OfflineMapBounds(47.05, 9.47, 47.27, 9.64)
        ),
        OfflineMapRegion(
            id = "eu_monaco",
            displayName = "Monaco",
            continent = OfflineMapContinent.EUROPE,
            country = "Monaco",
            relativePath = "europe/monaco.map",
            fileName = "monaco.map",
            approxSizeMb = 1,
            boundingBox = OfflineMapBounds(43.72, 7.40, 43.76, 7.45)
        ),
        OfflineMapRegion(
            id = "eu_belgium",
            displayName = "Belgium",
            continent = OfflineMapContinent.EUROPE,
            country = "Belgium",
            relativePath = "europe/belgium.map",
            fileName = "belgium.map",
            approxSizeMb = 370,
            boundingBox = OfflineMapBounds(49.50, 2.54, 51.51, 6.41)
        ),
        OfflineMapRegion(
            id = "eu_netherlands",
            displayName = "Netherlands",
            continent = OfflineMapContinent.EUROPE,
            country = "Netherlands",
            relativePath = "europe/netherlands.map",
            fileName = "netherlands.map",
            approxSizeMb = 680,
            boundingBox = OfflineMapBounds(50.75, 3.36, 53.56, 7.23)
        ),
        OfflineMapRegion(
            id = "eu_luxembourg",
            displayName = "Luxembourg",
            continent = OfflineMapContinent.EUROPE,
            country = "Luxembourg",
            relativePath = "europe/luxembourg.map",
            fileName = "luxembourg.map",
            approxSizeMb = 25,
            boundingBox = OfflineMapBounds(49.45, 5.73, 50.18, 6.53)
        ),
        OfflineMapRegion(
            id = "eu_france_alps",
            displayName = "France — Rhône-Alpes",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/rhone-alpes.map",
            fileName = "rhone-alpes.map",
            approxSizeMb = 520,
            boundingBox = OfflineMapBounds(44.12, 3.69, 46.52, 7.19)
        ),
        OfflineMapRegion(
            id = "eu_france_alsace",
            displayName = "France — Alsace",
            continent = OfflineMapContinent.EUROPE,
            country = "France",
            relativePath = "europe/france/alsace.map",
            fileName = "alsace.map",
            approxSizeMb = 140,
            boundingBox = OfflineMapBounds(47.42, 6.84, 49.08, 8.23)
        ),
        OfflineMapRegion(
            id = "eu_italy_nord_est",
            displayName = "Italy — North-East (Alps / Dolomites)",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/nord-est.map",
            fileName = "italy-nord-est.map",
            approxSizeMb = 490,
            boundingBox = OfflineMapBounds(43.74, 9.20, 47.09, 13.92)
        ),
        OfflineMapRegion(
            id = "eu_italy_nord_ovest",
            displayName = "Italy — North-West",
            continent = OfflineMapContinent.EUROPE,
            country = "Italy",
            relativePath = "europe/italy/nord-ovest.map",
            fileName = "italy-nord-ovest.map",
            approxSizeMb = 440,
            boundingBox = OfflineMapBounds(43.78, 6.63, 46.63, 11.43)
        ),
        OfflineMapRegion(
            id = "eu_spain",
            displayName = "Spain",
            continent = OfflineMapContinent.EUROPE,
            country = "Spain",
            relativePath = "europe/spain.map",
            fileName = "spain.map",
            approxSizeMb = 890,
            boundingBox = OfflineMapBounds(35.95, -9.30, 43.79, 4.33)
        ),
        OfflineMapRegion(
            id = "eu_portugal",
            displayName = "Portugal",
            continent = OfflineMapContinent.EUROPE,
            country = "Portugal",
            relativePath = "europe/portugal.map",
            fileName = "portugal.map",
            approxSizeMb = 210,
            boundingBox = OfflineMapBounds(36.96, -9.50, 42.15, -6.19)
        ),
        OfflineMapRegion(
            id = "eu_czech_republic",
            displayName = "Czech Republic",
            continent = OfflineMapContinent.EUROPE,
            country = "Czech Republic",
            relativePath = "europe/czech-republic.map",
            fileName = "czech-republic.map",
            approxSizeMb = 540,
            boundingBox = OfflineMapBounds(48.55, 12.09, 51.06, 18.86)
        ),
        OfflineMapRegion(
            id = "eu_poland",
            displayName = "Poland",
            continent = OfflineMapContinent.EUROPE,
            country = "Poland",
            relativePath = "europe/poland.map",
            fileName = "poland.map",
            approxSizeMb = 1150,
            boundingBox = OfflineMapBounds(49.00, 14.12, 54.84, 24.15)
        ),
        OfflineMapRegion(
            id = "eu_denmark",
            displayName = "Denmark",
            continent = OfflineMapContinent.EUROPE,
            country = "Denmark",
            relativePath = "europe/denmark.map",
            fileName = "denmark.map",
            approxSizeMb = 290,
            boundingBox = OfflineMapBounds(54.56, 8.07, 57.75, 15.19)
        ),
        OfflineMapRegion(
            id = "eu_norway",
            displayName = "Norway",
            continent = OfflineMapContinent.EUROPE,
            country = "Norway",
            relativePath = "europe/norway.map",
            fileName = "norway.map",
            approxSizeMb = 760,
            boundingBox = OfflineMapBounds(57.96, 4.50, 71.19, 31.17)
        ),
        OfflineMapRegion(
            id = "eu_sweden",
            displayName = "Sweden",
            continent = OfflineMapContinent.EUROPE,
            country = "Sweden",
            relativePath = "europe/sweden.map",
            fileName = "sweden.map",
            approxSizeMb = 620,
            boundingBox = OfflineMapBounds(55.34, 10.96, 69.06, 24.17)
        ),
        OfflineMapRegion(
            id = "eu_slovenia",
            displayName = "Slovenia",
            continent = OfflineMapContinent.EUROPE,
            country = "Slovenia",
            relativePath = "europe/slovenia.map",
            fileName = "slovenia.map",
            approxSizeMb = 155,
            boundingBox = OfflineMapBounds(45.42, 13.38, 46.88, 16.61)
        ),
        OfflineMapRegion(
            id = "eu_croatia",
            displayName = "Croatia",
            continent = OfflineMapContinent.EUROPE,
            country = "Croatia",
            relativePath = "europe/croatia.map",
            fileName = "croatia.map",
            approxSizeMb = 150,
            boundingBox = OfflineMapBounds(42.39, 13.49, 46.55, 19.45)
        ),
        OfflineMapRegion(
            id = "eu_great_britain",
            displayName = "Great Britain",
            continent = OfflineMapContinent.EUROPE,
            country = "United Kingdom",
            relativePath = "europe/great-britain.map",
            fileName = "great-britain.map",
            approxSizeMb = 1120,
            boundingBox = OfflineMapBounds(49.96, -8.18, 60.86, 1.77)
        ),
        OfflineMapRegion(
            id = "eu_greece",
            displayName = "Greece",
            continent = OfflineMapContinent.EUROPE,
            country = "Greece",
            relativePath = "europe/greece.map",
            fileName = "greece.map",
            approxSizeMb = 215,
            boundingBox = OfflineMapBounds(34.80, 19.37, 41.75, 29.65)
        ),

        // --- North America ---
        OfflineMapRegion(
            id = "na_us_california",
            displayName = "USA — California",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/california.map",
            fileName = "california.map",
            approxSizeMb = 720,
            boundingBox = OfflineMapBounds(32.53, -124.41, 42.01, -114.13)
        ),
        OfflineMapRegion(
            id = "na_us_colorado",
            displayName = "USA — Colorado",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/colorado.map",
            fileName = "colorado.map",
            approxSizeMb = 240,
            boundingBox = OfflineMapBounds(36.99, -109.06, 41.00, -102.04)
        ),
        OfflineMapRegion(
            id = "na_us_new_york",
            displayName = "USA — New York",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "United States",
            relativePath = "north-america/us/new-york.map",
            fileName = "new-york.map",
            approxSizeMb = 340,
            boundingBox = OfflineMapBounds(40.49, -79.76, 45.02, -71.85)
        ),
        OfflineMapRegion(
            id = "na_ca_british_columbia",
            displayName = "Canada — British Columbia",
            continent = OfflineMapContinent.NORTH_AMERICA,
            country = "Canada",
            relativePath = "north-america/canada/british-columbia.map",
            fileName = "british-columbia.map",
            approxSizeMb = 310,
            boundingBox = OfflineMapBounds(48.30, -139.06, 60.00, -114.05)
        ),

        // --- South America ---
        OfflineMapRegion(
            id = "sa_brazil",
            displayName = "Brazil",
            continent = OfflineMapContinent.SOUTH_AMERICA,
            country = "Brazil",
            relativePath = "south-america/brazil.map",
            fileName = "brazil.map",
            approxSizeMb = 1280,
            boundingBox = OfflineMapBounds(-33.75, -73.99, 5.27, -34.79)
        ),
        OfflineMapRegion(
            id = "sa_chile",
            displayName = "Chile",
            continent = OfflineMapContinent.SOUTH_AMERICA,
            country = "Chile",
            relativePath = "south-america/chile.map",
            fileName = "chile.map",
            approxSizeMb = 210,
            boundingBox = OfflineMapBounds(-55.98, -75.64, -17.50, -66.42)
        ),

        // --- Asia ---
        OfflineMapRegion(
            id = "as_japan",
            displayName = "Japan",
            continent = OfflineMapContinent.ASIA,
            country = "Japan",
            relativePath = "asia/japan.map",
            fileName = "japan.map",
            approxSizeMb = 1480,
            boundingBox = OfflineMapBounds(24.04, 122.93, 45.55, 145.82)
        ),
        OfflineMapRegion(
            id = "as_taiwan",
            displayName = "Taiwan",
            continent = OfflineMapContinent.ASIA,
            country = "Taiwan",
            relativePath = "asia/taiwan.map",
            fileName = "taiwan.map",
            approxSizeMb = 145,
            boundingBox = OfflineMapBounds(21.89, 120.03, 25.30, 122.01)
        ),

        // --- Africa ---
        OfflineMapRegion(
            id = "af_south_africa",
            displayName = "South Africa & Lesotho",
            continent = OfflineMapContinent.AFRICA,
            country = "South Africa",
            relativePath = "africa/south-africa-and-lesotho.map",
            fileName = "south-africa-and-lesotho.map",
            approxSizeMb = 290,
            boundingBox = OfflineMapBounds(-34.84, 16.45, -22.13, 32.89)
        ),

        // --- Australia & Oceania ---
        OfflineMapRegion(
            id = "oc_australia",
            displayName = "Australia",
            continent = OfflineMapContinent.OCEANIA,
            country = "Australia",
            relativePath = "australia-oceania/australia.map",
            fileName = "australia.map",
            approxSizeMb = 890,
            boundingBox = OfflineMapBounds(-43.64, 113.15, -10.68, 153.64)
        ),
        OfflineMapRegion(
            id = "oc_new_zealand",
            displayName = "New Zealand",
            continent = OfflineMapContinent.OCEANIA,
            country = "New Zealand",
            relativePath = "australia-oceania/new-zealand-1.map",
            fileName = "new-zealand-1.map",
            approxSizeMb = 220,
            boundingBox = OfflineMapBounds(-47.29, 166.43, -34.39, 178.57)
        )
    )

    private val byId: Map<String, OfflineMapRegion> = ALL_REGIONS.associateBy { it.id }
    private val byFileName: Map<String, OfflineMapRegion> =
        ALL_REGIONS.associateBy { it.fileName.lowercase(Locale.ROOT) }

    /**
     * Validates that [url] strictly targets an official HTTPS Mapsforge v5 `.map` mirror without
     * path traversal, query injection, or plaintext HTTP downgrade (`REQ-MAP-072.2`).
     */
    @JvmStatic
    fun isTrustedMapsforgeUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (!url.startsWith(MAPSFORGE_V5_BASE_URL)) return false
        val rel = url.removePrefix(MAPSFORGE_V5_BASE_URL)
        if (rel.isBlank() || rel.contains("..") || rel.contains("//")) return false
        return ALLOWED_PATH_REGEX.matches(rel)
    }

    /** Finds a catalog region by its stable [id]. */
    @JvmStatic
    fun findById(id: String?): OfflineMapRegion? = id?.let { byId[it] }

    /** Finds a catalog region matching an installed [fileName] (case-insensitive). */
    @JvmStatic
    fun findByFileName(fileName: String?): OfflineMapRegion? =
        fileName?.lowercase(Locale.ROOT)?.let { byFileName[it] }

    /**
     * Recommends regional `.map` packs covering ([latitude], [longitude]), prioritized by
     * smallest geographic area first so specific federal states appear ahead of wider regions.
     */
    @JvmStatic
    fun recommendRegionsForLocation(
        latitude: Double,
        longitude: Double,
        maxResults: Int = 4
    ): List<OfflineMapRegion> {
        if (!latitude.isFinite() || !longitude.isFinite()) return emptyList()
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return emptyList()
        if (kotlin.math.abs(latitude) < 1e-5 && kotlin.math.abs(longitude) < 1e-5) {
            // Reject null-island (0.0, 0.0) per Coding Standards §5.9
            return emptyList()
        }
        return ALL_REGIONS
            .filter { it.boundingBox.contains(latitude, longitude) }
            .sortedBy { it.boundingBox.areaDegSq() }
            .take(maxResults.coerceAtLeast(1))
    }

    /** Filters catalog entries by optional [continent] and case-insensitive [query]. */
    @JvmStatic
    fun filterRegions(
        query: String = "",
        continent: OfflineMapContinent? = null
    ): List<OfflineMapRegion> {
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
        return ALL_REGIONS.filter { region ->
            val continentOk = continent == null || region.continent == continent
            val queryOk = normalizedQuery.isEmpty() ||
                region.displayName.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                region.country.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                region.fileName.lowercase(Locale.ROOT).contains(normalizedQuery)
            continentOk && queryOk
        }
    }
}
