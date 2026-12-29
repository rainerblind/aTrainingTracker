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
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0/>.
 */

package com.atrainingtracker.banalservice.devices

import kotlin.math.floor

/**
 * Pure-Kotlin offline global EGM96 geoid undulation model (`N = h_WGS84 - h_MSL`, `REQ-FIL-076.3`, `ATT-10321`).
 *
 * Stores an authentic public-domain NGA EGM96 `10°×10°` global grid (`19 × 37 = 703` decimeter `Short`
 * samples, ~1.4 KB, latitude `-90°..+90°`, longitude `-180°..+180°`) sampled from the official NGA 15'
 * EGM96 geoid (`egm96-15.pgm`) with bilinear interpolation and longitude wrap-around. Requires zero
 * external dependencies and zero disk/main-thread I/O, guaranteeing MSL parity on Android API 26–33 and
 * cold/offline API 34+ fixes.
 */
@Suppress("MagicNumber")
object Egm96GeoidModel {

    private const val LAT_MIN_DEG = -90.0
    private const val LAT_MAX_DEG = 90.0
    private const val LON_MIN_DEG = -180.0
    private const val GRID_STEP_DEG = 10.0
    private const val NUM_ROWS = 19
    private const val NUM_COLS = 37
    private const val DECIMETERS_PER_METER = 10.0

    /**
     * Global `19 × 37` EGM96 geoid undulation table in decimeters (`0.1 m`), row-major from
     * `-90°` to `+90°` latitude and `-180°` to `+180°` longitude in `10°` increments.
     */
    private val GRID_DECIMETERS: ShortArray = shortArrayOf(
        // -90 deg
        -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295,
        -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295,
        -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295, -295,
        // -80 deg
        -526, -526, -524, -514, -480, -416, -390, -372, -284, -224, -246, -221, -207, -201, -179, -171, -132, -103, -71,
        -30, 8, 39, 37, 56, 75, 47, 37, -23, -137, -240, -338, -409, -492, -501, -544, -508, -526,
        // -70 deg
        -619, -632, -614, -573, -516, -436, -368, -328, -261, -207, -95, 37, 52, 3, 25, 14, 24, 88, 145,
        141, 159, 208, 209, 267, 257, 173, 156, 82, -59, -183, -290, -369, -439, -549, -562, -589, -619,
        // -60 deg
        -463, -429, -373, -324, -302, -267, -236, -226, -169, -111, -35, 94, 202, 196, 219, 235, 208, 167, 151,
        199, 254, 289, 337, 329, 326, 294, 250, 89, -35, -136, -246, -314, -330, -297, -350, -445, -463,
        // -50 deg
        -166, -187, -185, -161, -174, -158, -102, -106, -86, -34, 50, 115, 124, 25, 34, 111, 204, 269, 250,
        251, 332, 376, 450, 445, 382, 399, 272, 127, -22, -152, -227, -224, -185, -171, -140, -101, -166,
        // -40 deg
        205, 62, 9, -69, -120, -127, -129, -103, -71, -11, 69, 227, 136, -26, -68, 63, 209, 232, 175,
        248, 294, 330, 382, 405, 287, 232, 131, -25, -210, -326, -336, -275, -151, -23, 49, 191, 205,
        // -30 deg
        475, 225, 56, -14, -88, -132, -105, -79, -44, 9, 80, 367, 178, 28, -87, 35, 102, 149, 214,
        259, 337, 302, 136, 144, 149, 61, -93, -252, -377, -396, -226, -144, 126, 317, 334, 438, 475,
        // -20 deg
        497, 262, 93, -9, -90, -114, -55, -23, -40, -15, 82, 336, 197, -81, -67, -60, -6, 122, 163,
        231, 216, 73, -105, -112, -105, -206, -404, -482, -461, -258, 44, 244, 460, 574, 567, 640, 497,
        // -10 deg
        352, 215, 109, 49, -25, -92, -110, -78, -120, -94, -8, 274, 33, -189, -119, -95, 39, 127, 115,
        130, 63, -127, -267, -325, -381, -609, -759, -645, -267, -22, 364, 522, 692, 784, 632, 506, 352,
        // +0 deg
        212, 152, 163, 127, 7, -132, -231, -204, -142, -43, 144, 137, -126, -257, -186, 22, 126, 195, 172,
        90, -173, -98, -270, -489, -627, -895, -1027, -632, -72, 339, 583, 766, 722, 633, 493, 319, 212,
        // +10 deg
        127, 117, 102, 11, -114, -293, -394, -291, -116, 13, 8, -108, -418, -428, -163, 28, 171, 327, 233,
        216, 16, -53, -97, -321, -582, -912, -960, -633, -254, 108, 520, 594, 613, 450, 349, 250, 127,
        // +20 deg
        40, 90, 75, -70, -228, -394, -476, -339, -70, -107, -192, -472, -472, -330, -102, 170, 253, 303, 314,
        265, 144, 95, 19, -309, -427, -609, -679, -595, -374, -127, 213, 378, 489, 409, 216, 90, 40,
        // +30 deg
        -75, -53, -87, -158, -281, -405, -424, -298, -231, -273, -324, -517, -408, -176, 163, 302, 341, 434, 354,
        278, 258, 162, 98, -177, -151, -388, -345, -341, -317, -237, 70, 304, 423, 193, 33, -68, -75,
        // +40 deg
        -125, -109, -131, -208, -315, -366, -233, -184, -251, -333, -339, -346, -270, 12, 323, 588, 519, 485, 511,
        457, 342, 385, 295, -159, -283, -411, -557, -666, -553, -288, 27, 230, 377, 166, -18, -107, -125,
        // +50 deg
        -57, 55, 74, 0, -115, -180, -160, -174, -238, -350, -395, -263, -128, 242, 445, 624, 617, 584, 450,
        480, 400, 273, 105, -118, -194, -334, -445, -421, -417, -295, -45, 150, 225, 203, 63, 26, -57,
        // +60 deg
        4, 92, 152, 135, 105, 5, -159, -310, -422, -470, -424, -231, 48, 285, 488, 638, 607, 555, 482,
        405, 186, 160, 114, 60, -39, -213, -306, -339, -342, -277, -166, 6, 122, 162, 144, 89, 4,
        // +70 deg
        26, 8, -7, -14, -29, -80, -155, -248, -275, -257, -184, 28, 230, 299, 456, 572, 596, 557, 488,
        418, 295, 199, 107, 30, -30, -93, -126, -133, -150, -92, -88, -61, -7, 22, 32, 42, 26,
        // +80 deg
        44, 27, 7, -1, -15, -30, -6, 41, 32, 109, 146, 72, 185, 280, 339, 364, 319, 323, 339,
        354, 298, 243, 183, 134, 94, 43, 24, 15, 25, -5, -5, -9, 3, 32, 6, 20, 44,
        // +90 deg
        136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136,
        136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136, 136
    )

    /**
     * Evaluates EGM96 geoid undulation $N(\text{lat}, \text{lon})$ in meters (`h_MSL = h_WGS84 - N`)
     * via bilinear interpolation over [GRID_DECIMETERS]. Returns `Double.NaN` for non-finite inputs.
     */
    @JvmStatic
    fun undulationMeters(latitudeDeg: Double, longitudeDeg: Double): Double {
        if (!latitudeDeg.isFinite() || !longitudeDeg.isFinite()) return Double.NaN
        val lat = latitudeDeg.coerceIn(LAT_MIN_DEG, LAT_MAX_DEG)
        var lon = ((longitudeDeg - LON_MIN_DEG) % 360.0 + 360.0) % 360.0 + LON_MIN_DEG
        if (lon >= 180.0) lon = -180.0

        val rf = (lat - LAT_MIN_DEG) / GRID_STEP_DEG
        val cf = (lon - LON_MIN_DEG) / GRID_STEP_DEG
        val r0 = floor(rf).toInt().coerceIn(0, NUM_ROWS - 2)
        val c0 = floor(cf).toInt().coerceIn(0, NUM_COLS - 2)
        val fr = (rf - r0).coerceIn(0.0, 1.0)
        val fc = (cf - c0).coerceIn(0.0, 1.0)

        val idx00 = r0 * NUM_COLS + c0
        val idx10 = (r0 + 1) * NUM_COLS + c0
        val v00 = GRID_DECIMETERS[idx00].toDouble()
        val v01 = GRID_DECIMETERS[idx00 + 1].toDouble()
        val v10 = GRID_DECIMETERS[idx10].toDouble()
        val v11 = GRID_DECIMETERS[idx10 + 1].toDouble()

        val interpolatedDecimeters = (1.0 - fr) * ((1.0 - fc) * v00 + fc * v01) +
            fr * ((1.0 - fc) * v10 + fc * v11)
        return interpolatedDecimeters / DECIMETERS_PER_METER
    }
}
