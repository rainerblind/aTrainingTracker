package com.atrainingtracker.trainingtracker.routes

import com.atrainingtracker.trainingtracker.testing.Tst
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/**
 * Unit tests for [WaypointType.fromGpx] and [WaypointType.fromTcx] classification heuristics,
 * verifying description parsing, outdoor keyword recognition, and disambiguation (REQ-MAP-026, REQ-MAP-033, TST-MAP-035.1).
 */
class WaypointTypeClassificationTest {

    @Test
    fun testFromGpx_withDescriptionOnly_classifiesCorrectly() {
        // Name is generic, but description has "Unterstand" -> now classified as POI_SHELTER
        val type = WaypointType.fromGpx(sym = "Circle, Red", type = "user", name = "Start Tour 13", desc = "Unterstand")
        assertEquals(WaypointType.POI_SHELTER, type)
    }

    @Test
    fun testFromGpx_shelters_classifiesAsPoiShelter() {
        val type1 = WaypointType.fromGpx(sym = "Fishing Hot Spot Facility", type = null, name = "Schutzhütte und Grillplatz")
        assertEquals(WaypointType.POI_SHELTER, type1)

        val type2 = WaypointType.fromGpx(sym = null, type = null, name = "Unterstand am Waldrand")
        assertEquals(WaypointType.POI_SHELTER, type2)

        val type3 = WaypointType.fromGpx(sym = null, type = null, name = "Refuge du Mont Blanc")
        assertEquals(WaypointType.POI_SHELTER, type3)

        val type4 = WaypointType.fromGpx(sym = null, type = null, name = "Biwakschachtel")
        assertEquals(WaypointType.POI_SHELTER, type4)
    }

    @Test
    fun testFromGpx_kreuzung_doesNotClassifyAsSummit() {
        // "Kreuzung" must NOT match summit "kreuz" false positive
        val type1 = WaypointType.fromGpx(sym = null, type = null, name = "Kreuzung Waldweg")
        assertEquals(WaypointType.GENERIC, type1)

        val type2 = WaypointType.fromGpx(sym = null, type = null, name = "Wegweiser an der Kreuzung", desc = "Große Kreuzung")
        assertEquals(WaypointType.GENERIC, type2)

        // But genuine summit crosses MUST match
        val type3 = WaypointType.fromGpx(sym = null, type = null, name = "Gipfelkreuz auf dem Jusi")
        assertEquals(WaypointType.POI_SUMMIT, type3)

        val type4 = WaypointType.fromGpx(sym = null, type = null, name = "Kreuz am Gipfel")
        assertEquals(WaypointType.POI_SUMMIT, type4)
    }

    @Test
    fun testFromGpx_picnicAndBenches_classifiesAsPoiBench() {
        val type1 = WaypointType.fromGpx(sym = "Picnic Area", type = null, name = "Holz-Sitzgelegenheit am Gansteichweg")
        assertEquals(WaypointType.POI_BENCH, type1)

        val type2 = WaypointType.fromGpx(sym = "Flag, Blue", type = null, name = "Rastplatz mit Aussichtsbank")
        assertEquals(WaypointType.POI_BENCH, type2)
    }

    @Test
    fun testFromGpx_summitsAndPasses_classifiesAsPoiSummit() {
        val type1 = WaypointType.fromGpx(sym = "Summit", type = null, name = "Gipfelkreuz auf dem Jusi")
        assertEquals(WaypointType.POI_SUMMIT, type1)

        val type2 = WaypointType.fromGpx(sym = "Flag, Blue", type = null, name = "Passhöhe Stilfser Joch")
        assertEquals(WaypointType.POI_SUMMIT, type2)
    }

    @Test
    fun testFromGpx_food_classifiesAsPoiFood() {
        val type1 = WaypointType.fromGpx(sym = "Restaurant", type = null, name = "Gasthof Hirsch")
        assertEquals(WaypointType.POI_FOOD, type1)

        val type2 = WaypointType.fromGpx(sym = "Cafe", type = null, name = "Café am Markt")
        assertEquals(WaypointType.POI_FOOD, type2)
    }

    @Test
    fun testFromGpx_viewpoints_classifiesAsPoiViewpoint() {
        val type1 = WaypointType.fromGpx(sym = "Flag, Blue", type = null, name = "Panoramablick vom Jusi")
        assertEquals(WaypointType.POI_VIEWPOINT, type1)

        val type2 = WaypointType.fromGpx(sym = "Flag, Blue", type = null, name = "Aussichtspunkt Floriansberg")
        assertEquals(WaypointType.POI_VIEWPOINT, type2)

        val type3 = WaypointType.fromGpx(sym = "Flag, Blue", type = null, name = "Blick auf Bartholomä und den Wirtsberg")
        assertEquals(WaypointType.POI_VIEWPOINT, type3)
    }

    @Test
    fun testFromGpx_water_classifiesAsPoiWater() {
        val type = WaypointType.fromGpx(sym = "Water", type = null, name = "Trinkbrunnen Dorfplatz")
        assertEquals(WaypointType.POI_WATER, type)
    }

    @Test
    fun testFromTcx_mapsStandardPointTypes() {
        assertEquals(WaypointType.POI_WATER, WaypointType.fromTcx("Water"))
        assertEquals(WaypointType.POI_FOOD, WaypointType.fromTcx("Food"))
        assertEquals(WaypointType.POI_SHELTER, WaypointType.fromTcx("Shelter"))
        assertEquals(WaypointType.POI_SUMMIT, WaypointType.fromTcx("Summit"))
        assertEquals(WaypointType.POI_VIEWPOINT, WaypointType.fromTcx("Valley"))
        assertEquals(WaypointType.POI_DANGER, WaypointType.fromTcx("Danger"))
        assertEquals(WaypointType.POI_FIRST_AID, WaypointType.fromTcx("First Aid"))
        assertEquals(WaypointType.TURN_LEFT, WaypointType.fromTcx("Left"))
        assertEquals(WaypointType.TURN_RIGHT, WaypointType.fromTcx("Right"))
        assertEquals(WaypointType.TURN_STRAIGHT, WaypointType.fromTcx("Straight"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromTcx("Generic"))
    }

    @Test
    @Tst("TST-GEO-004.1")
    fun testFromGpxAndFromTcx_turkishLocalePreservesEnglishKeywordMatching() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(WaypointType.POI_FIRST_AID, WaypointType.fromGpx("FIRST AID", null, "Station"))
            assertEquals(WaypointType.POI_FIRST_AID, WaypointType.fromTcx("FIRST AID"))
            assertEquals(WaypointType.POI_VIEWPOINT, WaypointType.fromGpx(null, null, "VIEWPOINT"))
            assertEquals(WaypointType.POI_BENCH, WaypointType.fromGpx("PICNIC AREA", null, "Rest"))
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    @Tst("TST-GEO-004.1")
    fun testFromGpx_wordBoundariesPreventFalseSubstringCollisions() {
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Bypass Nord"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Passau Altstadt"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Sparkasse Filiale"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Volksbank Mitte"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Essen Hauptbahnhof"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Hessen Landesgrenze"))
    }

    @Test
    @Tst("TST-GEO-004.1")
    fun testFromGpx_germanCompoundHutNames_classifyAsFoodWhileSchutzhuetteStaysShelter() {
        val foodHuts = listOf(
            "Berghütte",
            "Almhütte",
            "Skihütte",
            "Wanderhütte",
            "Alpenvereinshütte",
            "Schwarzwasserhütte",
            "Auenhütte",
            "Josefshütte",
            "Berggasthof",
            "Eiscafé",
            "Bergrestaurant",
            "Dorfbäckerei"
        )
        for (hut in foodHuts) {
            assertEquals("Expected $hut to classify as POI_FOOD", WaypointType.POI_FOOD, WaypointType.fromGpx(null, null, hut))
        }
        val shelters = listOf(
            "Schutzhütte",
            "Wetterschutzhütte",
            "Bergschutzhütte",
            "Notschutzhütte",
            "Notunterstand",
            "Regenunterstand",
            "Notbiwak"
        )
        for (shelter in shelters) {
            assertEquals("Expected $shelter to classify as POI_SHELTER", WaypointType.POI_SHELTER, WaypointType.fromGpx(null, null, shelter))
        }
    }

    @Test
    @Tst("TST-GEO-004.1")
    fun testFromGpx_germanOutdoorCompoundsAcrossAllCategories_preserveClassificationWithoutFalsePositives() {
        // Water compounds (without misclassifying Schwarzwasserhütte)
        assertEquals(WaypointType.POI_WATER, WaypointType.fromGpx(null, null, "Waldquelle"))
        assertEquals(WaypointType.POI_WATER, WaypointType.fromGpx(null, null, "Donauquelle"))
        assertEquals(WaypointType.POI_WATER, WaypointType.fromGpx(null, null, "Trinkwasserbrunnen"))
        // Bench / rest compounds (while rejecting Volksbank / Rastatt)
        assertEquals(WaypointType.POI_BENCH, WaypointType.fromGpx(null, null, "Panoramabank"))
        assertEquals(WaypointType.POI_BENCH, WaypointType.fromGpx(null, null, "Picknicktisch"))
        assertEquals(WaypointType.POI_BENCH, WaypointType.fromGpx(null, null, "Waldrastplatz"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Rastatt Bahnhof"))
        // Summit / pass compounds (while rejecting Bypass / Passau / Overpass / Underpass / Kompass / Autobahnkreuz)
        assertEquals(WaypointType.POI_SUMMIT, WaypointType.fromGpx(null, null, "Hauptgipfel"))
        assertEquals(WaypointType.POI_SUMMIT, WaypointType.fromGpx(null, null, "Nebengipfel"))
        assertEquals(WaypointType.POI_SUMMIT, WaypointType.fromGpx(null, null, "Brennerpass"))
        assertEquals(WaypointType.POI_SUMMIT, WaypointType.fromGpx(null, null, "Gotthardpass"))
        assertEquals(WaypointType.POI_SUMMIT, WaypointType.fromGpx(null, null, "Bergkreuz"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Highway Overpass"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Railway Underpass"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Kompass Denkmal"))
        assertEquals(WaypointType.GENERIC, WaypointType.fromGpx(null, null, "Autobahnkreuz Stuttgart"))
        // Danger / viewpoint / first-aid compounds
        assertEquals(WaypointType.POI_DANGER, WaypointType.fromGpx(null, null, "Steinschlaggefahr"))
        assertEquals(WaypointType.POI_DANGER, WaypointType.fromGpx(null, null, "Unwetterwarnung"))
        assertEquals(WaypointType.POI_VIEWPOINT, WaypointType.fromGpx(null, null, "Aussichtsfelsen"))
        assertEquals(WaypointType.POI_FIRST_AID, WaypointType.fromGpx(null, null, "Notarzt"))
        assertEquals(WaypointType.POI_FIRST_AID, WaypointType.fromGpx(null, null, "Stadtapotheke"))
    }
}
