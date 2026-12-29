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

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Contract verification test for Non-Functional Requirements (NFRs) under ASPICE SWE.1 BP1/BP4,
 * SWE.2 BP3/BP4, and SWE.6 BP3 (`REQ-PRO-113`, `TST-PRO-113`, `REQ-NFR-001`..`018`, `ATT-8158`).
 *
 * Replaces legacy doc-string presence checks with authentic verification enforcement:
 * 1. Group A (11 JVM/Robolectric measurable NFRs: 001, 002, 003, 005, 007, 008, 009, 010, 011, 013, 014)
 *    MUST have executable warmup+measured benchmark implementations in `MeasuredNfrBenchmarkTest.kt`,
 *    and when `app/build/reports/nfr/nfr_measurements.json` is generated, every recorded entry MUST pass.
 * 2. Group B (7 hardware/battery/Vitals NFRs: 004, 006, 012, 015, 016, 017, 018) MUST be classified as
 *    `Verification Method: On-Device Manual`, MUST NOT be falsely marked `[Verified]` by JVM unit tests
 *    without an attested physical-device protocol report, and MUST be covered in
 *    `docs/engineering/test_evidence/nfr_manual_protocol_template.md`.
 * 3. Living requirements/test shards maintain bidirectional `REQ-NFR` <-> `TST-NFR` traceability
 *    and Architecture §4.9 traceability (`REQ-NFR-003`..`014`).
 */
class NonFunctionalRequirementsContractTest {

    companion object {
        val GROUP_A_MEASURABLE_IDS = listOf(1, 2, 3, 5, 7, 8, 9, 10, 11, 13, 14)
        val GROUP_B_MANUAL_IDS = listOf(4, 6, 12, 15, 16, 17, 18)

        const val UNFILLED_PROTOCOL_STAMP = "[MANUAL PROTOCOL — NOT EXECUTED IN JVM]"

        private val EXECUTED_BANNER_REGEX = Regex(
            """^\*\*\[(?=[^\]]*ON-DEVICE)(?=[^\]]*(?:EXECUTED|ATTESTED))[^\]]+\]\*\*\s*$""",
            setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)
        )
        private val NON_JVM_HONESTY_POLICY_REGEX = Regex(
            """(?:none\s+of\b.*\bmeasured|cannot\s+be\s+measured|must\s+not\s+be\s+measured|not\s+executed\s+in\s+jvm).*\b(?:JVM|Robolectric)\b""",
            RegexOption.IGNORE_CASE
        )
        private val SYNTHETIC_JVM_CLAIM_REGEX = Regex(
            """\b(?:EXECUTED|MEASURED|VERIFIED|PASSED|ATTESTED)\s+(?:IN|ON|VIA)\s+(?:THE\s+)?(?:HOST\s+)?(?:JVM|ROBOLECTRIC)\b""",
            RegexOption.IGNORE_CASE
        )
        private val SYNTHETIC_MANUAL_BANNER_REGEX = Regex(
            """\[\s*MANUAL\s+PROTOCOL\s*[—–-]\s*EXECUTED\s+IN\s+JVM\s*\]""",
            RegexOption.IGNORE_CASE
        )
        private val SYNTHETIC_ENV_REGEX = Regex(
            """\b(?:jvm|robolectric|emulator|sdk_gphone|goldfish|ranchu|virtual\s*device|mock|synthetic|host\s*jvm)\b""",
            RegexOption.IGNORE_CASE
        )
        private val SYNTHETIC_OPERATOR_REGEX = Regex(
            """\b(?:jvm|robolectric|emulator|agent\d*|bot|automated|synthetic|claude|gemini|mock)\b""",
            RegexOption.IGNORE_CASE
        )
        private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
        private val REQ_NFR_ROW_ID_REGEX = Regex("""REQ-NFR-(\d{3})""")

        private fun stripMarkdownCell(raw: String): String =
            raw.trim().trim('*').trim('`').trim()

        private fun extractMetadataField(content: String, fieldName: String): String? {
            val pattern = Regex(
                """^\s*-\s+\*\*${Regex.escape(fieldName)}\*\*:\s*(.+)$""",
                RegexOption.MULTILINE
            )
            val raw = pattern.find(content)?.groupValues?.get(1)?.trim() ?: return null
            return if (raw.startsWith("`") && raw.endsWith("`") && raw.indexOf('`', 1) == raw.length - 1) {
                raw.substring(1, raw.length - 1).trim()
            } else {
                raw
            }
        }

        private fun isPlaceholder(value: String?): Boolean {
            if (value.isNullOrBlank()) return true
            val upper = value.trim().uppercase(Locale.US)
            return upper.startsWith("<TBD") ||
                upper == "<NOT MEASURED>" ||
                upper == "<MISSING>" ||
                upper == "TBD" ||
                upper == "N/A"
        }

        private data class ProtocolLedgerRow(
            val reqId: String,
            val deviceBuild: String,
            val date: String,
            val operator: String,
            val measuredValue: String,
            val verdict: String
        )

        private fun parseProtocolLedgerRows(content: String): Map<String, ProtocolLedgerRow> {
            val rows = mutableMapOf<String, ProtocolLedgerRow>()
            for (line in content.lineSequence()) {
                val trimmed = line.trim()
                if (!trimmed.startsWith("|")) continue
                val cells = trimmed.removePrefix("|").removeSuffix("|").split("|").map(::stripMarkdownCell)
                if (cells.size < 8) continue
                val reqMatch = REQ_NFR_ROW_ID_REGEX.find(cells[0]) ?: continue
                val reqId = reqMatch.value
                rows[reqId] = ProtocolLedgerRow(
                    reqId = reqId,
                    deviceBuild = cells[3],
                    date = cells[4],
                    operator = cells[5],
                    measuredValue = cells[6],
                    verdict = cells[7]
                )
            }
            return rows
        }

        /**
         * Validates `nfr_manual_protocol_template.md` under BOTH unfilled template mode
         * (`[MANUAL PROTOCOL — NOT EXECUTED IN JVM]`) and authentic physical-device execution mode
         * (e.g., Pixel 10 + ISO UTC date + PO attribution), while strictly rejecting synthetic JVM,
         * Robolectric, or emulator claims and inconsistent row attestations.
         */
        internal fun findManualProtocolViolations(
            protocolContent: String,
            groupBIds: List<Int> = GROUP_B_MANUAL_IDS
        ): List<String> {
            val violations = mutableListOf<String>()

            if (!protocolContent.contains("Device / Build") ||
                !protocolContent.contains("Operator") ||
                !protocolContent.contains("Measured Value") ||
                !protocolContent.contains("Verdict")
            ) {
                violations.add("Manual protocol must require Device / Build, Operator, Measured Value, and Verdict columns.")
            }

            if (SYNTHETIC_MANUAL_BANNER_REGEX.containsMatchIn(protocolContent)) {
                violations.add("Manual protocol must never claim '[MANUAL PROTOCOL — EXECUTED IN JVM]'.")
            }

            for (match in SYNTHETIC_JVM_CLAIM_REGEX.findAll(protocolContent)) {
                val prefixStart = (match.range.first - 8).coerceAtLeast(0)
                val prefix = protocolContent.substring(prefixStart, match.range.first).uppercase(Locale.US)
                if (!prefix.endsWith("NOT ") && !prefix.endsWith("NEVER ")) {
                    violations.add("Manual protocol contains synthetic JVM/Robolectric execution claim: '${match.value}'.")
                }
            }

            val hasUnfilledStamp = protocolContent.contains(UNFILLED_PROTOCOL_STAMP)
            val hasExecutedBanner = EXECUTED_BANNER_REGEX.containsMatchIn(protocolContent)

            if (!hasUnfilledStamp && !NON_JVM_HONESTY_POLICY_REGEX.containsMatchIn(protocolContent)) {
                violations.add("Manual protocol must preserve an explicit non-JVM / non-Robolectric honesty policy.")
            }

            val ledgerRows = parseProtocolLedgerRows(protocolContent)
            for (id in groupBIds) {
                val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
                val tstId = String.format(Locale.US, "TST-NFR-%03d", id)
                if (!protocolContent.contains(reqId) || !protocolContent.contains(tstId)) {
                    violations.add("Manual protocol must list $reqId and $tstId.")
                }
                if (!ledgerRows.containsKey(reqId)) {
                    violations.add("Manual protocol ledger table is missing a row for $reqId.")
                }
            }

            val executionStatus = extractMetadataField(protocolContent, "Execution Status")
            val deviceModel = extractMetadataField(protocolContent, "Reference Device Model")
            val androidBuild = extractMetadataField(protocolContent, "Android OS / Build ID")
            val appVersion = extractMetadataField(protocolContent, "App Version / Git Commit")
            val executionDate = extractMetadataField(protocolContent, "Execution Date (UTC)")
            val operator = extractMetadataField(protocolContent, "Operator")

            when {
                hasUnfilledStamp && hasExecutedBanner -> {
                    violations.add("Manual protocol cannot declare both unfilled template stamp and executed on-device banner.")
                }
                hasUnfilledStamp -> {
                    if (executionStatus != UNFILLED_PROTOCOL_STAMP) {
                        violations.add("Unfilled template Execution Status metadata must equal '$UNFILLED_PROTOCOL_STAMP'.")
                    }
                    for ((reqId, row) in ledgerRows) {
                        if (!row.verdict.equals("PENDING MANUAL", ignoreCase = true)) {
                            violations.add("Unfilled template row $reqId must remain 'PENDING MANUAL', found '${row.verdict}'.")
                        }
                    }
                }
                hasExecutedBanner -> {
                    if (isPlaceholder(executionStatus) ||
                        !executionStatus!!.contains("ON-DEVICE", ignoreCase = true) ||
                        (!executionStatus.contains("EXECUTED", ignoreCase = true) &&
                            !executionStatus.contains("ATTESTED", ignoreCase = true)) ||
                        SYNTHETIC_ENV_REGEX.containsMatchIn(executionStatus)
                    ) {
                        violations.add("Executed protocol Execution Status must attest ON-DEVICE execution without JVM/emulator claims.")
                    }
                    if (isPlaceholder(deviceModel) || SYNTHETIC_ENV_REGEX.containsMatchIn(deviceModel!!)) {
                        violations.add("Executed protocol Reference Device Model must name physical hardware, not '$deviceModel'.")
                    }
                    if (isPlaceholder(androidBuild) || SYNTHETIC_ENV_REGEX.containsMatchIn(androidBuild!!)) {
                        violations.add("Executed protocol Android OS / Build ID must record a real OS/build, not '$androidBuild'.")
                    }
                    if (isPlaceholder(appVersion)) {
                        violations.add("Executed protocol App Version / Git Commit must not be placeholder '$appVersion'.")
                    }
                    if (executionDate == null || !ISO_DATE_REGEX.matches(executionDate)) {
                        violations.add("Executed protocol Execution Date (UTC) must be ISO YYYY-MM-DD, found '$executionDate'.")
                    }
                    if (isPlaceholder(operator) || SYNTHETIC_OPERATOR_REGEX.containsMatchIn(operator!!)) {
                        violations.add("Executed protocol Operator must attribute a human operator, not '$operator'.")
                    }

                    var executedRowCount = 0
                    for ((reqId, row) in ledgerRows) {
                        if (row.verdict.equals("PENDING MANUAL", ignoreCase = true)) {
                            if (!isPlaceholder(row.measuredValue)) {
                                violations.add("Pending row $reqId must keep '<NOT MEASURED>', found '${row.measuredValue}'.")
                            }
                            continue
                        }
                        executedRowCount++
                        if (isPlaceholder(row.deviceBuild) || SYNTHETIC_ENV_REGEX.containsMatchIn(row.deviceBuild)) {
                            violations.add("Executed row $reqId must record physical device/build or Play Vitals source, not '${row.deviceBuild}'.")
                        }
                        if (!ISO_DATE_REGEX.matches(row.date)) {
                            violations.add("Executed row $reqId must record ISO YYYY-MM-DD date, not '${row.date}'.")
                        }
                        if (isPlaceholder(row.operator) || SYNTHETIC_OPERATOR_REGEX.containsMatchIn(row.operator)) {
                            violations.add("Executed row $reqId must record human operator attribution, not '${row.operator}'.")
                        }
                        if (isPlaceholder(row.measuredValue)) {
                            violations.add("Executed row $reqId must record concrete Measured Value, not '${row.measuredValue}'.")
                        }
                        if (isPlaceholder(row.verdict) || SYNTHETIC_ENV_REGEX.containsMatchIn(row.verdict)) {
                            violations.add("Executed row $reqId has invalid/synthetic Verdict '${row.verdict}'.")
                        }
                    }
                    if (executedRowCount == 0) {
                        violations.add("Executed protocol banner requires at least one executed Group B row (non-'PENDING MANUAL').")
                    }
                }
                else -> {
                    violations.add(
                        "Manual protocol must carry either unfilled stamp '$UNFILLED_PROTOCOL_STAMP' " +
                            "or an attested physical-device banner '**[ON-DEVICE ... EXECUTED ...]**'."
                    )
                }
            }

            return violations
        }
    }

    private fun findRepoRootFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath"),
            File("../../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath in ${File(".").absolutePath}")
    }

    private fun loadShardContent(dirRel: String, stem: String): String {
        val dir = findRepoRootFile(dirRel)
        val files = dir.listFiles { _, name ->
            name == "$stem.md" || (name.startsWith("${stem}_part") && name.endsWith(".md"))
        }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected living-doc shard(s) for $dirRel/$stem*.md", files.isNotEmpty())
        return files.joinToString("\n\n") { it.readText() }
    }

    private fun extractSection(content: String, headingPrefix: String): String {
        val idx = content.indexOf(headingPrefix)
        assertTrue("Missing section starting with '$headingPrefix'", idx >= 0)
        val nextHeadingIdx = content.indexOf("\n### ", idx + headingPrefix.length)
        return if (nextHeadingIdx > idx) content.substring(idx, nextHeadingIdx) else content.substring(idx)
    }

    @Test
    fun testGroupA_measurableNfrsHaveRealBenchmarkImplementationsInMeasuredNfrBenchmarkTest() {
        val benchmarkFile = findRepoRootFile(
            "app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt"
        )
        val benchmarkSource = benchmarkFile.readText()
        val reqContent = loadShardContent("docs/requirements", "req_process_stability")
        val tstContent = loadShardContent("docs/tests", "tst_process_stability")

        for (id in GROUP_A_MEASURABLE_IDS) {
            val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
            val tstId = String.format(Locale.US, "TST-NFR-%03d", id)

            assertTrue("MeasuredNfrBenchmarkTest.kt must implement $tstId", benchmarkSource.contains(tstId))
            assertTrue("MeasuredNfrBenchmarkTest.kt must record measurement for $reqId", benchmarkSource.contains(reqId))

            val reqSection = extractSection(reqContent, "### $reqId:")
            val tstSection = extractSection(tstContent, "### $tstId:")
            assertTrue("$reqId must cite $tstId", reqSection.contains(tstId))
            assertTrue("$tstId must cite $reqId", tstSection.contains(reqId))
            assertFalse(
                "$reqId is JVM/Robolectric measurable and must not be On-Device Manual",
                reqSection.contains("**Verification Method**: On-Device Manual")
            )
        }

        assertTrue(
            "MeasuredNfrBenchmarkTest.kt must declare @AfterClass atomic completeness validator",
            benchmarkSource.contains("verifyCombinedMeasurementsAtomic")
        )

        // Validate atomic per-NFR JSON artifacts & combined nfr_measurements.json without parallel-fork races
        val repoRoot = findRepoRootFile("tools/generate_test_evidence.py")
            .canonicalFile
            .parentFile
            ?.parentFile
            ?: error("Could not resolve repository root")
        val reportDir = File(repoRoot, "app/build/reports/nfr")
        val perNfrFiles = reportDir.listFiles { file ->
            file.isFile && file.name.startsWith("REQ-NFR-") && file.name.endsWith(".json")
        }?.sortedBy { it.name }.orEmpty()

        val observedByReq = mutableMapOf<String, JSONObject>()
        for (perFile in perNfrFiles) {
            val obj = JSONObject(perFile.readText())
            val reqId = obj.getString("req_id")
            assertTrue("$reqId measured NFR must pass", obj.getBoolean("passed"))
            assertTrue("$reqId must record positive measured_iterations", obj.getInt("measured_iterations") > 0)
            observedByReq[reqId] = obj
        }

        val measurementsFile = File(reportDir, "nfr_measurements.json")
        if (measurementsFile.isFile) {
            val lockFile = File(reportDir, ".nfr.lock")
            val root = RandomAccessFile(lockFile, "rw").channel.use { ch ->
                ch.lock().use {
                    JSONObject(measurementsFile.readText())
                }
            }
            val arr = root.getJSONArray("measurements")
            val byReq = mutableMapOf<String, JSONObject>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                byReq[obj.getString("req_id")] = obj
            }
            val isComplete = root.optBoolean("complete", false) || perNfrFiles.size == GROUP_A_MEASURABLE_IDS.size
            if (isComplete) {
                for (id in GROUP_A_MEASURABLE_IDS) {
                    val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
                    val entry = byReq[reqId]
                    assertTrue("Complete NFR report must contain $reqId (no silent skip)", entry != null)
                    assertTrue("$reqId measured NFR must pass", entry!!.getBoolean("passed"))
                    assertTrue("$reqId must record positive measured_iterations", entry.getInt("measured_iterations") > 0)
                }
            } else {
                for ((reqId, entry) in byReq) {
                    assertTrue("$reqId measured NFR must pass", entry.getBoolean("passed"))
                    assertTrue("$reqId must record positive measured_iterations", entry.getInt("measured_iterations") > 0)
                }
            }
            observedByReq.putAll(byReq)
        }

        for (id in GROUP_B_MANUAL_IDS) {
            val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
            assertFalse(
                "Group B manual NFR $reqId must never be emitted by JVM benchmark JSON",
                observedByReq.containsKey(reqId)
            )
        }
    }

    @Test
    fun testGroupB_manualHardwareNfrsEnforceOnDeviceManualHonestyAndProtocolTemplate() {
        val reqContent = loadShardContent("docs/requirements", "req_process_stability")
        val tstContent = loadShardContent("docs/tests", "tst_process_stability")
        val benchmarkSource = findRepoRootFile(
            "app/src/test/java/com/atrainingtracker/trainingtracker/build/MeasuredNfrBenchmarkTest.kt"
        ).readText()
        val protocolFile = findRepoRootFile("docs/engineering/test_evidence/nfr_manual_protocol_template.md")
        val protocolContent = protocolFile.readText()

        val violations = findManualProtocolViolations(protocolContent)
        assertTrue(
            "Manual protocol validation failed:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )

        for (id in GROUP_B_MANUAL_IDS) {
            val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
            val tstId = String.format(Locale.US, "TST-NFR-%03d", id)

            val reqSection = extractSection(reqContent, "### $reqId:")
            val tstSection = extractSection(tstContent, "### $tstId:")

            assertTrue(
                "$reqId must declare Verification Method: On-Device Manual",
                reqSection.contains("**Verification Method**: On-Device Manual")
            )
            assertTrue(
                "$tstId must declare Verification Method: On-Device Manual",
                tstSection.contains("**Verification Method**: On-Device Manual")
            )
            assertFalse(
                "$reqId must NOT claim [Verified] without an attested physical-device run",
                reqSection.lines().first().contains("[Verified]")
            )
            assertFalse(
                "$tstId must NOT claim [Verified] without an attested physical-device run",
                tstSection.lines().first().contains("[Verified]")
            )
            assertTrue(
                "Manual protocol template must list $reqId and $tstId",
                protocolContent.contains(reqId) && protocolContent.contains(tstId)
            )
            assertFalse(
                "MeasuredNfrBenchmarkTest.kt must not falsely record JVM measurements for manual $reqId",
                benchmarkSource.contains("reqId = \"$reqId\"")
            )
        }
    }

    @Test
    fun testArchitectureSection49_traceabilityToNfrsAndPro113() {
        val archFile = findRepoRootFile("docs/architecture.md")
        val archContent = archFile.readText()

        for (id in 3..14) {
            val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
            assertTrue("Architecture Section 4.9 must trace to $reqId", archContent.contains(reqId))
        }

        val reqContent = loadShardContent("docs/requirements", "req_process_stability")
        val tstContent = loadShardContent("docs/tests", "tst_process_stability")
        assertEquals(11, GROUP_A_MEASURABLE_IDS.size)
        assertEquals(7, GROUP_B_MANUAL_IDS.size)
        assertTrue("req_process_stability*.md must define REQ-PRO-113", reqContent.contains("### REQ-PRO-113:"))
        assertTrue("tst_process_stability*.md must define TST-PRO-113:", tstContent.contains("### TST-PRO-113:"))
    }

    private fun buildSampleManualProtocol(
        banner: String = "**$UNFILLED_PROTOCOL_STAMP**",
        honestyPolicy: String = "> **Evidence Honesty Policy**: None of the 7 NFRs below can be measured authentically on a host JVM or Robolectric shadow environment.",
        executionStatus: String = UNFILLED_PROTOCOL_STAMP,
        deviceModel: String = "<TBD — e.g., Pixel 8>",
        androidBuild: String = "<TBD — e.g., Android 15 / AP3A...>",
        appVersion: String = "<TBD>",
        executionDate: String = "<TBD>",
        operator: String = "<TBD>",
        rowOverrides: Map<Int, String> = emptyMap()
    ): String {
        val header = """
            # Non-Functional Requirements — Attested On-Device Manual Verification Protocol

            $banner

            $honestyPolicy

            - **Execution Status**: `$executionStatus`
            - **Reference Device Model**: `$deviceModel`
            - **Android OS / Build ID**: `$androidBuild`
            - **App Version / Git Commit**: `$appVersion`
            - **Execution Date (UTC)**: `$executionDate`
            - **Operator**: `$operator`

            | REQ / TST ID | Budget Target | Verification Procedure & Exact Tooling | Device / Build | Date | Operator | Measured Value | Verdict |
            | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
        """.trimIndent()

        val rows = GROUP_B_MANUAL_IDS.joinToString("\n") { id ->
            val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
            val tstId = String.format(Locale.US, "TST-NFR-%03d", id)
            rowOverrides[id]
                ?: "| `$reqId` / `$tstId` | target | procedure | `<TBD>` | `<TBD>` | `<TBD>` | `<NOT MEASURED>` | `PENDING MANUAL` |"
        }
        return "$header\n$rows\n"
    }

    @Test
    fun testManualProtocolValidator_acceptsUnfilledTemplateAndExecutedPhysicalDeviceStamps() {
        val unfilledDoc = buildSampleManualProtocol()
        assertEquals(emptyList<String>(), findManualProtocolViolations(unfilledDoc))

        val partialExecutedPixel10Doc = buildSampleManualProtocol(
            banner = "**[ON-DEVICE BASELINE PARTIALLY EXECUTED — V5.0.0 BETA R8 ATTESTATION PENDING]**",
            executionStatus = "PARTIAL BASELINE EXECUTED ON-DEVICE (4/7 measured; V5.0.0 Beta R8 pending)",
            deviceModel = "Google Pixel 10 (Serial: 66020DLCR002FL)",
            androidBuild = "Android 17 (API 37) / CP3A.261005.005",
            appVersion = "`com.atrainingtracker.debug 5.0.0-dev (vc 273)` & `com.atrainingtracker 4.9.41 (vc 272)`",
            executionDate = "2026-12-10",
            operator = "Rainer Blind (PO)",
            rowOverrides = mapOf(
                12 to "| `REQ-NFR-012` / `TST-NFR-012` | `< 16.6 ms` | gfxinfo | `Pixel 10 (66020DLCR002FL)` | `2026-12-10` | `Rainer Blind (PO)` | `p95=22ms` | `BASELINE (PENDING V5.0.0 BETA)` |"
            )
        )
        assertEquals(emptyList<String>(), findManualProtocolViolations(partialExecutedPixel10Doc))

        val fullExecutedRows = GROUP_B_MANUAL_IDS.associateWith { id ->
            val reqId = String.format(Locale.US, "REQ-NFR-%03d", id)
            val tstId = String.format(Locale.US, "TST-NFR-%03d", id)
            "| `$reqId` / `$tstId` | target | procedure | `Pixel 10 (66020DLCR002FL) / V5.0.0 Beta R8` | `2026-12-15` | `Rainer Blind (PO)` | `within budget` | `PASS` |"
        }
        val fullExecutedDoc = buildSampleManualProtocol(
            banner = "**[ON-DEVICE PROTOCOL EXECUTED — V5.0.0 BETA R8 ATTESTED]**",
            executionStatus = "ATTESTED ON-DEVICE (7/7 measured)",
            deviceModel = "Google Pixel 10 (Serial: 66020DLCR002FL)",
            androidBuild = "Android 17 (API 37) / CP3A.261005.005",
            appVersion = "com.atrainingtracker 5.0.0-beta1 (vc 275)",
            executionDate = "2026-12-15",
            operator = "Rainer Blind (PO)",
            rowOverrides = fullExecutedRows
        )
        assertEquals(emptyList<String>(), findManualProtocolViolations(fullExecutedDoc))
    }

    @Test
    fun testManualProtocolValidator_rejectsFabricatedJvmAndIncompleteStamps() {
        val fabricatedJvmBanner = buildSampleManualProtocol(
            banner = "**[MANUAL PROTOCOL — EXECUTED IN JVM]**",
            executionStatus = "[MANUAL PROTOCOL — EXECUTED IN JVM]"
        )
        assertTrue(
            "Must reject synthetic '[MANUAL PROTOCOL — EXECUTED IN JVM]' claim",
            findManualProtocolViolations(fabricatedJvmBanner).isNotEmpty()
        )

        val emulatorDisguisedAsDevice = buildSampleManualProtocol(
            banner = "**[ON-DEVICE PROTOCOL EXECUTED]**",
            executionStatus = "EXECUTED ON-DEVICE",
            deviceModel = "emulator-5554 (sdk_gphone64_arm64)",
            androidBuild = "Android 15",
            appVersion = "5.0.0-dev",
            executionDate = "2026-12-10",
            operator = "Rainer Blind (PO)",
            rowOverrides = mapOf(
                12 to "| `REQ-NFR-012` / `TST-NFR-012` | target | proc | `emulator-5554` | `2026-12-10` | `Rainer Blind (PO)` | `p95=12ms` | `PASS` |"
            )
        )
        assertTrue(
            "Must reject emulator/Robolectric device disguised as physical hardware",
            findManualProtocolViolations(emulatorDisguisedAsDevice).isNotEmpty()
        )

        val missingHonestyPolicy = buildSampleManualProtocol(
            banner = "**[ON-DEVICE PROTOCOL EXECUTED]**",
            honestyPolicy = "> **Policy**: Executed somewhere.",
            executionStatus = "EXECUTED ON-DEVICE",
            deviceModel = "Google Pixel 10",
            androidBuild = "Android 17",
            appVersion = "5.0.0-dev",
            executionDate = "2026-12-10",
            operator = "Rainer Blind (PO)",
            rowOverrides = mapOf(
                12 to "| `REQ-NFR-012` / `TST-NFR-012` | target | proc | `Pixel 10` | `2026-12-10` | `Rainer Blind (PO)` | `p95=12ms` | `PASS` |"
            )
        )
        assertTrue(
            "Must reject executed protocol that drops non-JVM honesty policy",
            findManualProtocolViolations(missingHonestyPolicy).isNotEmpty()
        )

        val missingAttributionAndZeroRows = buildSampleManualProtocol(
            banner = "**[ON-DEVICE PROTOCOL EXECUTED]**",
            executionStatus = "EXECUTED ON-DEVICE",
            deviceModel = "Google Pixel 10",
            androidBuild = "Android 17",
            appVersion = "5.0.0-dev",
            executionDate = "<TBD>",
            operator = "agent1"
        )
        val attributionViolations = findManualProtocolViolations(missingAttributionAndZeroRows)
        assertTrue(
            "Must reject missing date, agent operator, and zero executed rows",
            attributionViolations.size >= 3
        )

        val unfilledSneakingPassRow = buildSampleManualProtocol(
            rowOverrides = mapOf(
                12 to "| `REQ-NFR-012` / `TST-NFR-012` | target | proc | `<TBD>` | `<TBD>` | `<TBD>` | `<NOT MEASURED>` | `PASS` |"
            )
        )
        assertTrue(
            "Must reject unfilled template that sneaks a PASS row verdict",
            findManualProtocolViolations(unfilledSneakingPassRow).isNotEmpty()
        )
    }
}
