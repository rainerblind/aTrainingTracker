#!/usr/bin/env python3
"""
Python contract tests migrated from pure Markdown/YAML/JSON/Python doc tests under
app/src/test/java/com/atrainingtracker/trainingtracker/build/ (ATT-8136):
- OnlineUserGuideContractTest (REQ-PRO-033, TST-PRO-033)
- HoechstmassCoreFrameworkContractTest (REQ-PRO-035, TST-PRO-035, TST-PRO-038)
- HoechstmassToolingContractTest (REQ-PRO-036, TST-PRO-036)
- HoechstmassShowcaseAndCommunityContractTest (REQ-PRO-037, TST-PRO-037)
- ReleaseManagerSystemEvidenceContractTest (REQ-PRO-072, TST-PRO-072, REQ-PRO-112, TST-PRO-112)
- SystemRequirementsSpecificationContractTest (REQ-PRO-054, REQ-PRO-055, TST-PRO-054, TST-PRO-055, TST-PRO-131)
- SystemIntegrationTestContractTest (REQ-PRO-068, TST-PRO-068, REQ-PRO-112, TST-PRO-112)
"""

import json
import os
import re
import subprocess
import sys
import unittest

TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import verify_requirement_governance as vrg


def tst(*ids):
    """Lightweight method-level @tst(...) traceability decorator."""
    def _dec(fn):
        fn._tst_ids = ids
        return fn
    return _dec


REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))


def _repo_path(rel_path: str) -> str:
    return os.path.join(REPO_ROOT, rel_path)


def _read_repo_file(rel_path: str) -> str:
    with open(_repo_path(rel_path), "r", encoding="utf-8") as fh:
        return fh.read()


class TestOnlineUserGuideContract(unittest.TestCase):
    """TST-PRO-033 / REQ-PRO-033: Online User Guide YAML, 9-locale parity, images, layout, and anchors."""

    LOCALES = ("de", "en", "es", "fr", "it", "ja", "nl", "pl", "pt")

    EXPECTED_CHAPTERS = (
        "01-quick-start.md",
        "02-sensors-dual-protocol.md",
        "03-equipment-sensor-matrix.md",
        "04-live-cockpit-tabs.md",
        "05-maps-routes-climbs-segments.md",
        "06-automatic-route-clustering.md",
        "07-physiology-training-zones.md",
        "08-workout-aftermath-periods.md",
        "09-export-cloud-sync.md",
    )

    def test_jekyll_config_excludes_internal_developer_docs(self):
        content = _read_repo_file("docs/_config.yml")
        for exclusion in (
            "ci-secrets.md",
            "project_protocol.md",
            "coding_standards.md",
            "design_guidelines.md",
            "engineering/",
            "requirements/",
            "tests/",
        ):
            self.assertIn(exclusion, content, f"docs/_config.yml must exclude '{exclusion}'")

    def test_landing_page_and_chapters_exist_for_all_locales(self):
        index_content = _read_repo_file("docs/index.md")
        for loc in self.LOCALES:
            self.assertIn(f"guide/{loc}/", index_content)
            for chapter in self.EXPECTED_CHAPTERS:
                self.assertIn(f"guide/{loc}/{chapter}", index_content)
            idx_fp = _repo_path(f"docs/guide/{loc}/index.md")
            self.assertTrue(os.path.isfile(idx_fp) and os.path.getsize(idx_fp) > 100, f"Missing/empty: {idx_fp}")
            for chapter in self.EXPECTED_CHAPTERS:
                fp = _repo_path(f"docs/guide/{loc}/{chapter}")
                self.assertTrue(os.path.isfile(fp) and os.path.getsize(fp) > 100, f"Missing/empty: {fp}")

    def test_image_references_layout_and_sizes(self):
        guide_dir = _repo_path("docs/guide")
        md_re = re.compile(r"!\[.*?\]\((.*?)\)")
        html_re = re.compile(r'<img\s+[^>]*src=["\']([^"\']+)["\']', re.IGNORECASE)
        alt_re = re.compile(r'<img\s+[^>]*alt=["\']([^"\']+)["\']', re.IGNORECASE)
        caption_re = re.compile(r"<sub><em>([^<]+)</em></sub>", re.IGNORECASE)
        checked = 0

        for loc in self.LOCALES:
            loc_dir = os.path.join(guide_dir, loc)
            local_imgs = [f for f in os.listdir(loc_dir) if f.lower().endswith((".png", ".jpg", ".jpeg", ".webp"))]
            self.assertEqual([], local_imgs, f"Locale folder {loc} must share ../img/ and not duplicate images: {local_imgs}")

        for root, _, files in os.walk(guide_dir):
            for fn in sorted(files):
                if not fn.endswith(".md"):
                    continue
                fp = os.path.join(root, fn)
                rel_dir = os.path.basename(root)
                expected_prefix = "../img/de/" if rel_dir == "de" else "../img/"
                with open(fp, "r", encoding="utf-8") as fh:
                    text = fh.read()
                refs = md_re.findall(text) + html_re.findall(text)
                for ref in refs:
                    self.assertTrue(
                        ref.startswith(expected_prefix),
                        f"Image '{ref}' in {fp} must start with '{expected_prefix}'",
                    )
                    if rel_dir != "de":
                        self.assertFalse(
                            ref.startswith("../img/de/"),
                            f"Non-DE locale {rel_dir} must use English ../img/<file>, got '{ref}'",
                        )
                    resolved = os.path.realpath(os.path.join(root, ref))
                    self.assertTrue(
                        os.path.isfile(resolved) and os.path.getsize(resolved) > 0,
                        f"Missing image '{ref}' referenced in {fn}: {resolved}",
                    )
                    checked += 1
                if fn != "index.md":
                    img_count = len(html_re.findall(text))
                    self.assertGreaterEqual(img_count, 2, f"Expected >= 2 screenshots in {fp}")
                    self.assertIn('width="240"', text, f"Missing width=\"240\" 2-column layout in {fp}")
                    self.assertIn('<td width="65%" valign="top" markdown="1">', text, f"Missing 65% column in {fp}")
                    self.assertIn('<td width="35%" valign="top" align="center">', text, f"Missing 35% column in {fp}")
                    self.assertEqual(img_count, len(alt_re.findall(text)), f"Every <img> in {fp} must have non-empty alt")
                    self.assertEqual(img_count, len(caption_re.findall(text)), f"Every <img> in {fp} must have <sub><em>caption</em></sub>")
        self.assertGreaterEqual(checked, 90)

        img_dir = _repo_path("docs/guide/img")
        en_imgs = sorted(
            f for f in os.listdir(img_dir) if f.endswith((".png", ".jpg")) and os.path.isfile(os.path.join(img_dir, f))
        )
        de_img_dir = os.path.join(img_dir, "de")
        self.assertTrue(os.path.isdir(de_img_dir), "Missing German screenshot directory docs/guide/img/de/")
        de_imgs_on_disk = sorted(
            f for f in os.listdir(de_img_dir) if f.endswith((".png", ".jpg")) and os.path.isfile(os.path.join(de_img_dir, f))
        )
        self.assertTrue(en_imgs)
        self.assertEqual(en_imgs, de_imgs_on_disk, "EN (docs/guide/img/) and DE (docs/guide/img/de/) screenshot sets must match 1:1")
        oversized = []
        for sub, files in (("", en_imgs), ("de", de_imgs_on_disk)):
            for f in files:
                rel_f = os.path.join(sub, f) if sub else f
                if os.path.getsize(os.path.join(img_dir, rel_f)) > 1_000_000:
                    oversized.append(rel_f)
        self.assertEqual([], oversized, f"Oversized guide images (>1MB): {oversized}")

    def test_anchor_parity_switchers_du_pronouns_and_no_hallucinations(self):
        anchor_re = re.compile(r'<a id="(.*?)"></a>')
        img_src_re = re.compile(r'<img\s+[^>]*src=["\']([^"\']+)["\']', re.IGNORECASE)
        for chapter in self.EXPECTED_CHAPTERS:
            de_text = _read_repo_file(f"docs/guide/de/{chapter}")
            de_anchors = anchor_re.findall(de_text)
            de_img_basenames = [os.path.basename(p) for p in img_src_re.findall(de_text)]
            self.assertGreaterEqual(len(set(de_anchors)), 2)
            for loc in self.LOCALES:
                loc_text = _read_repo_file(f"docs/guide/{loc}/{chapter}")
                self.assertEqual(de_anchors, anchor_re.findall(loc_text), f"Anchor mismatch in {loc}/{chapter}")
                loc_img_basenames = [os.path.basename(p) for p in img_src_re.findall(loc_text)]
                self.assertEqual(de_img_basenames, loc_img_basenames, f"Screenshot list mismatch in {loc}/{chapter}")

        all_files = ("index.md",) + self.EXPECTED_CHAPTERS
        for loc in self.LOCALES:
            for fn in all_files:
                loc_text = _read_repo_file(f"docs/guide/{loc}/{fn}")
                for target_loc in self.LOCALES:
                    self.assertIn(
                        f"../{target_loc}/{fn}",
                        loc_text,
                        f"Missing 9-language switcher link '../{target_loc}/{fn}' in {loc}/{fn}",
                    )

        formal_re = re.compile(r"\b(Sie|Ihnen|Ihre|Ihrem|Ihren|Ihres)\b")
        violations = []
        for root, _, files in os.walk(_repo_path("docs/guide/de")):
            for fn in sorted(files):
                if not fn.endswith(".md"):
                    continue
                with open(os.path.join(root, fn), "r", encoding="utf-8") as fh:
                    for idx, line in enumerate(fh, 1):
                        m = formal_re.search(line)
                        if m:
                            violations.append(f"{fn}:{idx}:{m.group(1)}")
        self.assertEqual([], violations, f"Formal pronouns in DE guide: {violations}")

        forbidden = (
            "TrainingPeaks",
            "ACTIVITY_RECOGNITION",
            "Sprachansagen",
            "Text-to-Speech",
            "1x, 2x, 3x",
            "1x/2x/3x",
            "Eigengewicht des Fahrrads",
            "bike tare weight",
            "Normalized Power",
            "Intensity Factor",
            "Training Stress Score",
            "Performance Management Chart",
        )
        for root, _, files in os.walk(_repo_path("docs/guide")):
            for fn in sorted(files):
                if not fn.endswith(".md"):
                    continue
                with open(os.path.join(root, fn), "r", encoding="utf-8") as fh:
                    text_lower = fh.read().lower()
                for term in forbidden:
                    self.assertNotIn(term.lower(), text_lower, f"Forbidden term '{term}' in {root}/{fn}")

        # ATT-10564 / REQ-SET-086.5: No permanent free-tier promise in docs/index.md or chapter 09 across all 9 locales
        free_promise_files = ["docs/index.md"] + [f"docs/guide/{loc}/09-export-cloud-sync.md" for loc in self.LOCALES]
        permanent_free_terms = ("forever", "dauerhaft", "para siempre", "pour toujours", "per sempre", "永遠", "voor altijd", "na zawsze", "para sempre")
        for rel in free_promise_files:
            content_lower = _read_repo_file(rel).lower()
            for term in permanent_free_terms:
                self.assertNotIn(term.lower(), content_lower, f"Permanent free-tier term '{term}' in {rel}")


class TestHoechstmassContracts(unittest.TestCase):
    """TST-PRO-035 / TST-PRO-036 / TST-PRO-037 / TST-PRO-038: Höchstmaß framework, tooling, and showcase."""

    def test_core_framework_documentation_and_assets(self):
        """TST-PRO-035 / TST-PRO-038: README, protocol, SVG, triad templates, skills, CL matrix, SPC."""
        readme = _read_repo_file("tools/hoechstmass/README.md")
        protocol = _read_repo_file("tools/hoechstmass/docs/project_protocol.md")
        epigraph = "Power without control can become destructive. Power guided by intelligence becomes excellence."
        for token in (
            "# Höchstmaß — Automatic Agile Agentic ASPICE (`AAA+`)",
            "Höchst·maß",
            "/ˈhøːçstˌmaːs/",
            "Höchst-",
            "-maß",
            "Maßarbeit",
            "inside out",
            "Bidirectional traceability",
            "Schichtbetrieb",
            "Entry Barrier",
            "Human Discipline",
            "Ask Your Agent",
            "docs/project_protocol.md",
            ".agents/skills/",
        ):
            self.assertIn(token, readme)
        self.assertIn(epigraph, protocol)
        self.assertIn(".reviews/", protocol)
        self.assertIn("Emacs", protocol)

        self.assertTrue(os.path.getsize(_repo_path("tools/review_tool.py")) > 500)
        self.assertTrue(os.path.getsize(_repo_path("tools/hoechstmass/tools/review_tool.py")) > 500)
        svg = _read_repo_file("tools/hoechstmass/assets/swiss_cheese_layers.svg")
        for tok in ("Layer 1", "Layer 5", "Claude", "ChatGPT", "L1", "L2", "L3", "L4", "L5", "✕"):
            self.assertIn(tok, svg)

        rules = _read_repo_file("tools/hoechstmass/.agents/rules/aspice_governance.md")
        for i in range(1, 9):
            self.assertIn(f"Rule {i}", rules)
        self.assertNotIn("com.atrainingtracker", rules)

        for skill in (
            "stage1-analysis", "stage2-req-test-spec", "stage3-impl-plan",
            "stage4-implementation", "stage5-verification", "stage6-final-review",
            "sprint-planner", "jira-workflow", "regression-bisect", "brainstormer", "release-manager",
        ):
            sc = _read_repo_file(f"tools/hoechstmass/.agents/skills/{skill}/SKILL.md")
            self.assertIn(f"name: {skill}", sc)
            self.assertTrue(os.path.isfile(_repo_path(f".agents/skills/{skill}/SKILL.md")))

        for tmpl in (
            "analysis_template.md", "test_spec_template.md", "plan_template.md",
            "walkthrough_template.md", "backlog_ticket_template.md", "sprint_retro_template.md",
        ):
            self.assertGreater(os.path.getsize(_repo_path(f"tools/hoechstmass/templates/{tmpl}")), 100)

        for target in ("tools/hoechstmass/docs/project_protocol.md", "docs/project_protocol.md"):
            txt = _read_repo_file(target)
            for pa in ("PA 1.1", "PA 2.1", "PA 2.2", "PA 3.1", "PA 3.2", "PA 4.1", "PA 4.2", "PA 5.1", "PA 5.2"):
                self.assertIn(pa, txt)
            self.assertIn("[Target / Not Yet Claimed]", txt)

        for st in (".agents/skills/sprint-planner/SKILL.md", "tools/hoechstmass/.agents/skills/sprint-planner/SKILL.md"):
            txt = _read_repo_file(st)
            self.assertIn("sprint-metrics --record --post-to-retro", txt)
            self.assertIn("PA 4.2", txt)
            self.assertIn("PA 5.2", txt)

    def test_parameterized_tooling_and_python_tests(self):
        """TST-PRO-036 / REQ-PRO-036: Config JSON, parameterized scripts, and hoechstmass unittests."""
        cfg = json.loads(_read_repo_file("tools/hoechstmass/hoechstmass_config.json"))
        for key in ("project_key", "transitions", "roles", "custom_fields", "requirements", "paths"):
            self.assertIn(key, cfg)
        for tr in ("todo", "in_progress", "in_review", "done"):
            self.assertIn(tr, cfg["transitions"])

        env_ex = _read_repo_file("tools/hoechstmass/.env.jira.example")
        for var in ("JIRA_URL=", "JIRA_AGENT1_USER=", "JIRA_AGENT2_USER=", "JIRA_COORDINATOR_USER=", "JIRA_HUMAN_ACCOUNT_ID="):
            self.assertIn(var, env_ex)

        jira_hm = _read_repo_file("tools/hoechstmass/tools/jira_util.py")
        self.assertNotIn("project = ATT", jira_hm)
        self.assertNotIn("712020:63ce5f53-e2ba-43f5-9879-edf4a22ff748", jira_hm)
        self.assertIn("mask_secret", jira_hm)

        gov_hm = _read_repo_file("tools/hoechstmass/tools/verify_requirement_governance.py")
        self.assertNotIn("712020:63ce5f53", gov_hm)
        self.assertIn("validate_archaeology_section", gov_hm)
        self.assertIn("verify_master_table_parity", gov_hm)

        hm_tools_dir = _repo_path("tools/hoechstmass/tools")
        proc = subprocess.run(
            ["python3", "-m", "unittest", "discover", "-s", ".", "-p", "test_*.py"],
            cwd=hm_tools_dir,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(0, proc.returncode, f"hoechstmass tests failed:\n{proc.stdout}\n{proc.stderr}")

    def test_showcase_case_studies_and_community_articles(self):
        """TST-PRO-037 / REQ-PRO-037: Android showcase artifacts, case studies, and community articles."""
        showcase = "tools/hoechstmass/examples/android-jetpack-compose"
        self.assertGreater(os.path.getsize(_repo_path(f"{showcase}/README.md")), 200)
        self.assertGreater(os.path.getsize(_repo_path(f"{showcase}/coding_standards.md")), 500)
        self.assertGreater(os.path.getsize(_repo_path(f"{showcase}/design_guidelines.md")), 500)
        for art in (
            "ATT-5111_stage1_analysis.md", "ATT-5111_stage2_test_spec.md",
            "ATT-5111_stage3_impl_plan.md", "ATT-5111_stage4_impl_summary.md",
            "ATT-5111_stage5_walkthrough.md", "sprint_2026-44.1_retrospective.md",
        ):
            self.assertGreater(os.path.getsize(_repo_path(f"{showcase}/artifacts/{art}")), 100)

        cs = _read_repo_file(f"{showcase}/CASE_STUDIES.md")
        for tok in ("Mader-Heck", "ATT-3539", "Radar", "javap"):
            self.assertIn(tok, cs)

        epigraph = "Power without control can become destructive. Power guided by intelligence becomes excellence."
        for art in (
            "r_softwareengineering.md", "r_androiddev.md", "r_google_antigravity.md",
            "r_vibecoding.md", "hackernews_show_hn.md",
        ):
            txt = _read_repo_file(f"tools/hoechstmass/docs/community/{art}")
            self.assertIn(epigraph, txt)
            self.assertIn("ChatGPT", txt)
            self.assertIn("/ˈhøːçstˌmaːs/", txt)
            self.assertIn("Höchst-", txt)
            self.assertIn("-maß", txt)


class TestSystemAndReleaseDocContracts(unittest.TestCase):
    """TST-PRO-054, TST-PRO-055, TST-PRO-068, TST-PRO-072, TST-PRO-112, TST-PRO-131."""

    def test_release_manager_system_evidence_contracts(self):
        """TST-PRO-072 / TST-PRO-112 / REQ-PRO-072 / REQ-PRO-112."""
        skill = _read_repo_file(".agents/skills/release-manager/SKILL.md")
        for tok in ("SYS.5", "REQ-PRO-072", "REQ-PRO-112", "sys_verification_record.md", "verification_summary.md", "docs/releases/", "sys_verification_protocol.md", "INT-SWE-01..08", "BLOCKED"):
            self.assertIn(tok, skill)
        for bad in ("--output-json", "run_system_integration_tests.py", "system_integration_results.json"):
            self.assertNotIn(bad, skill)

        readme = _read_repo_file("docs/releases/README.md")
        for tok in ("SUP.8", "SYS.5", "sys_verification_record.md", "verification_summary.md", "BLOCKED", "retired as a blocking release gate"):
            self.assertIn(tok, readme)
        self.assertNotIn("--output-json", readme)

        tmpl = _read_repo_file("docs/releases/TEMPLATE.md")
        for tok in ("Release Qualification Dossier", "SYS.5", "sys_verification_record.md", "verification_summary.md", "Sign-Off"):
            self.assertIn(tok, tmpl)
        for bad in ("system_integration_results.json", "run_system_integration_tests.py"):
            self.assertNotIn(bad, tmpl)

        arch = _read_repo_file("docs/architecture.md")
        for tok in ("### 6.2", "### 6.4", "REQ-PRO-072", "TST-PRO-072", "REQ-PRO-112", "release-manager/SKILL.md", "docs/releases/"):
            self.assertIn(tok, arch)
        self.assertNotIn("run_system_integration_tests.py", arch)

    @tst("TST-PRO-152.1", "TST-PRO-152.2")
    def test_system_requirements_specification_contracts(self):
        """TST-PRO-054 / TST-PRO-055 / TST-PRO-131 / REQ-PRO-054 / REQ-PRO-055."""
        content = _read_repo_file("docs/system_requirements.md")
        self.assertIn("## 1. System Requirements Overview & Architecture", content)
        self.assertIn("## 2. Live Tracking with Sensors System Requirements (Summary)", content)
        self.assertIn("## 3. Data Exchange and Cloud Integration System Requirements (SYSREQ-DEX-001..008)", content)
        self.assertIn("## 4. Complete System Requirements Traceability Matrix", content)
        for i in range(1, 14):
            self.assertIn(f"SYSREQ-TRK-{i:03d}", content)
        for i in range(1, 9):
            self.assertIn(f"SYSREQ-DEX-{i:03d}", content)

        # TST-PRO-140.3: Section 4 Verification Method must cite SYS-INT / SYS-VRF, never doc-lint ContractTest
        sec4 = content.split("## 4. Complete System Requirements Traceability Matrix", 1)[1]
        sysreq_rows = [ln for ln in sec4.splitlines() if ln.strip().startswith("| `SYSREQ-")]
        self.assertEqual(21, len(sysreq_rows))
        for row in sysreq_rows:
            self.assertIn("STK-", row, f"SYSREQ row missing upward STK-* origin (TST-PRO-152.1): {row}")
            self.assertIn("SYS-INT-", row, f"SYSREQ row missing SYS-INT- measure: {row}")
            self.assertIn("SYS-VRF-", row, f"SYSREQ row missing SYS-VRF- measure: {row}")
            self.assertNotIn("RequirementsContractTest", row, f"SYSREQ row still cites doc-lint: {row}")

        # TST-PRO-152.1 / TST-PRO-152.2: Stakeholder baseline exists (Reviewed or PO-Approved) & summaries are black-box
        self.assertIn("system/stakeholder_requirements.md", content)
        sec2_3 = content.split("## 2. Live Tracking", 1)[1].split("## 4. Complete System", 1)[0]
        for leak in ("mDbExecutor", "TrackerService", "ATTFused", "SmartBrakeLightDetector", "DfaCalculator", "ElevationService"):
            self.assertNotIn(leak, sec2_3, f"docs/system_requirements.md summary leaks internal class '{leak}'")

        stk = _read_repo_file("docs/system/stakeholder_requirements.md")
        hdr = vrg.parse_work_product_header(stk)
        self.assertEqual(hdr["document_id"], "DOC-SYS-STK")
        self.assertIn(hdr["status"], ("Approved", "Reviewed"))
        if hdr["status"] == "Approved":
            self.assertTrue(
                vrg._is_human_approver(hdr["approver"]),
                f"DOC-SYS-STK Approved status requires authentic human approver, got {hdr['approver']!r}",
            )
            self.assertIsNotNone(
                vrg.parse_last_approved_baseline(hdr["last_approved_baseline"]),
                f"DOC-SYS-STK missing valid Last-Approved-Baseline: {hdr['last_approved_baseline']!r}",
            )
            self.assertIsNotNone(
                vrg.parse_working_tip_state(hdr["working_tip_state"]),
                f"DOC-SYS-STK missing valid Working-Tip-State: {hdr['working_tip_state']!r}",
            )
        else:
            self.assertEqual(hdr["approver"], "Pending PO Sign-Off")
        for i in range(1, 13):
            self.assertIn(f"STK-{i:03d}", stk)

        refs = set(re.findall(r"`([A-Za-z0-9_]+\.(?:kt|java|xml))`", content)) - {"auth_credentials_prefs.xml"}
        disk_names = set()
        for root, _, files in os.walk(REPO_ROOT):
            if ".git" in root or os.sep + "build" + os.sep in root:
                continue
            disk_names.update(files)
        self.assertEqual([], sorted(refs - disk_names))

        req_part1 = _read_repo_file("docs/requirements/req_process_stability_part1.md")
        req_part2 = _read_repo_file("docs/requirements/req_process_stability_part2.md")
        req_all = req_part1 + "\n" + req_part2
        for tok in ("REQ-PRO-055", "sysreq_data_exchange.md", "SYSREQ-DEX-001", "SYSREQ-DEX-006"):
            self.assertIn(tok, req_all)

    def test_system_integration_test_contracts(self):
        """TST-PRO-068 / TST-PRO-112 / TST-PRO-140 / REQ-PRO-068 / REQ-PRO-112 / REQ-PRO-140."""
        content = _read_repo_file("docs/system/sys_integration_tests.md")
        for tok in (
            "REQ-PRO-068", "TST-PRO-068", "REQ-PRO-112", "REQ-PRO-140", "TST-PRO-140",
            "```mermaid", "graph TD",
            "Environment A", "Environment B", "Android APK", "INT-SWE-01..08",
            "SYS-INT-001", "SYS-INT-002", "SYS-INT-003", "SYS-INT-004", "SYS-INT-005", "SYS-INT-006",
            "SIM-HR-001", "SIM-PWR-001", "SIM-RDR-001", "SIM-GPS-001", "SIM-RPL-001",
            "SYS-IF-01", "SYS-IF-02", "SYS-IF-03", "SYS-IF-04", "SYS-IF-05", "SYS-IF-06",
            "0x180D", "0x1818", "6a4e3200", "com.dsi.ant.plugins.antplus",
            "LocationManager.GPS_PROVIDER", "Strava",
            "SYSREQ-TRK-001", "SYSREQ-DEX-001", "SYS-EL-01", "SYS-EL-05",
            "blocking release gate", "SystemInterfaceIntegrationAndroidTest.kt",
            "device_testing/run_sys4_apk_integration.py",
        ):
            self.assertIn(tok, content)
        for bad in ("run_system_integration_tests.py", "docs/releases/<tag>/system_integration_results.json"):
            self.assertNotIn(bad, content)

        for tool_rel in (
            "device_testing/run_simulator_self_tests.py",
            "device_testing/test_simulator_self_tests.py",
            "device_testing/run_sys4_apk_integration.py",
            "device_testing/test_sys4_apk_integration.py",
            "device_testing/ble_hr_simulator.py",
            "device_testing/ble_power_simulator.py",
            "device_testing/ble_radar_simulator.py",
            "device_testing/fake_gps.py",
            "device_testing/replay_workout.py",
            "app/src/androidTest/java/com/atrainingtracker/trainingtracker/SystemInterfaceIntegrationAndroidTest.kt",
        ):
            self.assertTrue(os.path.isfile(_repo_path(tool_rel)), f"Missing {tool_rel}")
        self.assertFalse(os.path.exists(_repo_path("tools/run_system_integration_tests.py")))
        self.assertFalse(os.path.exists(_repo_path("tools/test_system_integration_tests.py")))

        # TST-PRO-140.2: Every INT-SWE suite & androidTest integration suite must carry SYS-IF-* and SYSREQ-* tags
        int_dir = _repo_path("app/src/test/java/com/atrainingtracker/trainingtracker/integration")
        int_files = sorted(f for f in os.listdir(int_dir) if f.endswith(".kt"))
        self.assertGreaterEqual(len(int_files), 9)
        for fn in int_files:
            txt = _read_repo_file(f"app/src/test/java/com/atrainingtracker/trainingtracker/integration/{fn}")
            self.assertRegex(txt, r"SYS-IF-0[1-6]", f"{fn} missing SYS-IF-* tag (TST-PRO-140.2)")
            self.assertRegex(txt, r"SYSREQ-(?:TRK|DEX)-\d{3}", f"{fn} missing SYSREQ-* tag (TST-PRO-140.2)")

        apk_txt = _read_repo_file(
            "app/src/androidTest/java/com/atrainingtracker/trainingtracker/SystemInterfaceIntegrationAndroidTest.kt"
        )
        for i in range(1, 7):
            self.assertIn(f"SYS-INT-{i:03d}", apk_txt)
            self.assertIn(f"SYS-IF-{i:02d}", apk_txt)

    def test_kw49_po_retro_review_later_and_fab_placement_contracts(self):
        """ATT-10299: KW49 PO retro rules in sprint-planner SKILL.md (453 vs 454) and design_guidelines.md (bottom-right FAB)."""
        sprint_planner = _read_repo_file(".agents/skills/sprint-planner/SKILL.md")
        for tok in (
            "I will review this later",
            "Bereit für PO Abnahme",
            "453",
            "Final Review (Human)",
            "MUST NOT",
            "defer-systemtest",
            "454",
            "SYS.5",
        ):
            self.assertIn(tok, sprint_planner)

        design_guidelines = _read_repo_file("docs/design_guidelines.md")
        for tok in (
            "FloatingActionButton",
            "Scaffold(floatingActionButton = ...)",
            "bottom-right",
            "Add Sensor, Add Equipment, Add Race",
            "MUST NOT",
            "inside page or section headings",
        ):
            self.assertIn(tok, design_guidelines)

    @vrg.tst("TST-PRO-192.1", "TST-PRO-192.4")
    def test_att_10407_device_testing_relocation_and_zero_stale_refs(self):
        """ATT-10407 / TST-PRO-192.1 & .4: All 24 simulator files reside in device_testing/, 0 remain in tools/, and aspice_governance <= 15 KB."""
        moved_files = (
            "agent_emulator.py", "replay_workout.py", "simulate_kill.py",
            "ble_hr_simulator.py", "ble_power_simulator.py", "ble_radar_simulator.py",
            "fake_gps.py", "run_multi_os_emulator_sweep.py", "run_sys4_apk_integration.py",
            "run_simulator_self_tests.py", "extract_pixel_field_evidence.py", "generate_promo_video.py",
            "test_agent_emulator.py", "test_replay_workout.py", "test_simulate_kill.py",
            "test_ble_hr_simulator.py", "test_ble_power_simulator.py", "test_ble_radar_simulator.py",
            "test_fake_gps.py", "test_run_multi_os_emulator_sweep.py", "test_sys4_apk_integration.py",
            "test_simulator_self_tests.py", "test_extract_pixel_field_evidence.py",
            "sample_workout.tcx",
        )
        self.assertTrue(os.path.isfile(_repo_path("device_testing/__init__.py")))
        for fname in moved_files:
            self.assertTrue(os.path.isfile(_repo_path(f"device_testing/{fname}")), f"Missing device_testing/{fname}")
            self.assertFalse(os.path.exists(_repo_path(f"tools/{fname}")), f"Stale tools/{fname} still exists")
        self.assertTrue(os.access(_repo_path("device_testing/generate_promo_video.py"), os.X_OK))
        self.assertLessEqual(os.path.getsize(_repo_path(".agents/rules/aspice_governance.md")), 15360)

        stale_re = re.compile(
            r"tools/(?:" + "|".join(re.escape(f) for f in moved_files) + r")\b"
        )
        scan_roots = (".agents", "tools", ".github", "docs/management", "app/src/test")
        stale_hits = []
        for root_rel in scan_roots:
            abs_root = _repo_path(root_rel)
            if not os.path.isdir(abs_root):
                continue
            for dirpath, dirnames, filenames in os.walk(abs_root):
                dirnames[:] = [d for d in dirnames if d not in ("hoechstmass", "__pycache__")]
                for fn in filenames:
                    if not fn.endswith((".py", ".md", ".yml", ".yaml", ".kt", ".java")):
                        continue
                    fp = os.path.join(dirpath, fn)
                    rel = os.path.relpath(fp, _repo_path("")).replace(os.sep, "/")
                    if rel == "tools/test_doc_and_system_contracts.py":
                        continue
                    with open(fp, "r", encoding="utf-8", errors="replace") as fh:
                        txt = fh.read()
                    if stale_re.search(txt):
                        stale_hits.append(rel)
        self.assertEqual(stale_hits, [], f"Stale tools/<simulator> paths found in: {stale_hits}")


if __name__ == "__main__":
    unittest.main()
