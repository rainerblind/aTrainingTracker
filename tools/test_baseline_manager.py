#!/usr/bin/env python3
"""
tools/test_baseline_manager.py
Offline unit tests for tools/baseline_manager.py (REQ-PRO-119 / TST-PRO-119.1..3).
Uses isolated temporary Git repositories; never mutates the live workspace or Jira.
"""

import json
import os
import stat
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from tools.baseline_manager import (
    _resolve_governance_status,
    archive_schicht_apk,
    audit_and_cleanup_branches,
    check_remote_sync_lag,
    create_annotated_tag,
    generate_baseline_manifest,
    main as baseline_main,
    normalize_schicht_name,
    parse_governance_disposition,
    prepare_release_approval,
    prune_stale_local_branches,
    record_release_approval,
    resolve_cached_apk,
    sanitize_baseline_dirname,
    set_manifest_disposition,
)
from tools.verify_requirement_governance import tst


def _git_env():
    env = os.environ.copy()
    env.update({
        "GIT_AUTHOR_NAME": "Test Agent",
        "GIT_AUTHOR_EMAIL": "test@example.com",
        "GIT_COMMITTER_NAME": "Test Agent",
        "GIT_COMMITTER_EMAIL": "test@example.com",
    })
    return env


def _init_temp_git_repo(tmpdir: str) -> str:
    env = _git_env()
    subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
    readme = os.path.join(tmpdir, "README.md")
    with open(readme, "w", encoding="utf-8") as f:
        f.write("seed\n")
    subprocess.check_call(["git", "add", "README.md"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
    subprocess.check_call(["git", "commit", "-m", "initial commit"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
    sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
    return sha


class TestBaselineManager(unittest.TestCase):

    def test_sanitize_baseline_dirname(self):
        self.assertEqual(sanitize_baseline_dirname("sprint/2026-11-17_02_Spät"), "sprint_2026-11-17_02_Spät")
        self.assertEqual(sanitize_baseline_dirname("V5.0.0"), "V5.0.0")

    def test_tst_pro_119_1_create_annotated_tag_and_refuse_overwrite_and_collision(self):
        """TST-PRO-119.1: Annotated tag creation, overwrite refusal, and branch/tag collision refusal."""
        with tempfile.TemporaryDirectory() as tmpdir:
            head_sha = _init_temp_git_repo(tmpdir)

            # 1. Create immutable annotated tag
            ok, msg = create_annotated_tag("sprint/2026-99.1", target_ref="HEAD", message="Sprint 99.1", repo_root=tmpdir)
            self.assertTrue(ok, msg)
            tag_type = subprocess.check_output(
                ["git", "cat-file", "-t", "refs/tags/sprint/2026-99.1"], cwd=tmpdir, text=True
            ).strip()
            self.assertEqual(tag_type, "tag")

            # 2. Refuse overwriting existing tag (even via CLI)
            rc = baseline_main(["--repo-root", tmpdir, "tag", "sprint/2026-99.1", "--target", head_sha])
            self.assertNotEqual(rc, 0)

            # 3. Refuse branch/tag ref collision
            subprocess.check_call(
                ["git", "branch", "sprint/2026-99.2"], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL
            )
            ok_col, msg_col = create_annotated_tag("sprint/2026-99.2", repo_root=tmpdir)
            self.assertFalse(ok_col)
            self.assertIn("collision", msg_col.lower())

    def test_tst_pro_119_2_generate_baseline_manifest(self):
        """TST-PRO-119.2: Deterministic baseline content manifest generation."""
        with tempfile.TemporaryDirectory() as tmpdir:
            head_sha = _init_temp_git_repo(tmpdir)
            ok_tag, msg_tag = create_annotated_tag("sprint/2026-99.1", repo_root=tmpdir)
            self.assertTrue(ok_tag, msg_tag)

            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "test_evidence"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "management"), exist_ok=True)

            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write(
                    "| [Core](requirements/req.md) | Scope | `PRO` | 10 | 8 | 1 | 1 |\n\n"
                    "**Total Living Requirements**: 10 across 1 shards.\n"
                )
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write(
                    "| [Core](tests/tst.md) | Scope | `PRO` | 12 | 9 | 2 | 1 |\n\n"
                    "**Total Living Tests**: 12 across 1 shards.\n"
                )
            ev_json = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "sprint_2026-99.1.json")
            ev_md = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "sprint_2026-99.1.md")
            with open(ev_json, "w", encoding="utf-8") as f:
                json.dump({"unit_tests": {"total": 42, "passed": 42, "failures": 0, "errors": 0}}, f)
            with open(ev_md, "w", encoding="utf-8") as f:
                f.write("# Test Evidence\n")
            with open(os.path.join(tmpdir, "docs", "management", "risk_register.md"), "w", encoding="utf-8") as f:
                f.write(
                    "| **RISK-001** | Operational | **Key Bottleneck**: desc | 4 | 4 | **16** | **High** | mit | ATT-1 | RM |\n"
                )

            ok_m, out_file, msg_m = generate_baseline_manifest(
                "sprint/2026-99.1",
                target_ref="sprint/2026-99.1",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok_m, msg_m)
            expected_path = os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.1", "manifest.md")
            self.assertEqual(os.path.abspath(out_file), os.path.abspath(expected_path))
            with open(out_file, "r", encoding="utf-8") as f:
                content = f.read()

            self.assertIn("sprint/2026-99.1", content)
            self.assertIn(head_sha, content)
            self.assertIn("| `docs/requirements.md` | 10 | 8 | 1 | 1 |", content)
            self.assertIn("| `docs/tests.md` | 12 | 9 | 2 | 1 |", content)
            self.assertIn("docs/engineering/test_evidence/sprint_2026-99.1.md", content)
            self.assertIn("PASS (42/42 passed", content)
            self.assertIn("RISK-001 (High, E=16)", content)
            self.assertIn("PASS (exit 0)", content)

    def test_tst_pro_119_3_cleanup_audit_dry_run_and_po_gate(self):
        """TST-PRO-119.3: Dry-run reports without mutation; --execute requires --confirm-po and only deletes merged."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = _git_env()
            _init_temp_git_repo(tmpdir)

            # Create a merged branch and a lightweight tag
            subprocess.check_call(["git", "branch", "feature/ATT-merged"], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "tag", "sprint/2026-00.0-lightweight"], cwd=tmpdir, env=env)

            # Create an unmerged branch with a new commit
            subprocess.check_call(["git", "checkout", "-b", "feature/ATT-unmerged"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "wip.txt"), "w", encoding="utf-8") as f:
                f.write("wip\n")
            subprocess.check_call(["git", "add", "wip.txt"], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "wip"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "checkout", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # 1. Dry-run mutates nothing
            ok_dry, rep_dry, _ = audit_and_cleanup_branches(base_ref="develop", execute=False, repo_root=tmpdir)
            self.assertTrue(ok_dry)
            self.assertEqual(rep_dry["mode"], "dry-run")
            self.assertIn("feature/ATT-merged", rep_dry["merged_local_branches"])
            self.assertNotIn("feature/ATT-unmerged", rep_dry["merged_local_branches"])
            self.assertEqual(rep_dry["lightweight_tags_count"], 1)
            self.assertEqual(rep_dry["deleted_branches"], [])

            # 2. --execute without --confirm-po fails loudly
            ok_no_po, _, msg_no_po = audit_and_cleanup_branches(base_ref="develop", execute=True, confirm_po=False, repo_root=tmpdir)
            self.assertFalse(ok_no_po)
            self.assertIn("--confirm-po", msg_no_po)

            # 3. --execute --confirm-po refuses unmerged branch
            ok_unm, _, msg_unm = audit_and_cleanup_branches(
                base_ref="develop",
                execute=True,
                confirm_po=True,
                target_branches=["feature/ATT-unmerged"],
                repo_root=tmpdir,
            )
            self.assertFalse(ok_unm)
            self.assertIn("unmerged", msg_unm.lower())

            # 4. --execute --confirm-po deletes merged local branch only
            ok_exec, rep_exec, _ = audit_and_cleanup_branches(
                base_ref="develop",
                execute=True,
                confirm_po=True,
                target_branches=["feature/ATT-merged"],
                repo_root=tmpdir,
            )
            self.assertTrue(ok_exec)
            self.assertEqual(rep_exec["deleted_branches"], ["feature/ATT-merged"])
            branches_after = subprocess.check_output(["git", "branch"], cwd=tmpdir, text=True)
            self.assertNotIn("feature/ATT-merged", branches_after)
            self.assertIn("feature/ATT-unmerged", branches_after)

    def test_tst_pro_138_1_latest_fail_sweep_surfaces_open_release_deviation(self):
        """TST-PRO-138.1: Latest FAIL emulator sweep surfaces as an Open Release Deviation with failed/total counts."""
        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            ok_tag, msg_tag = create_annotated_tag("sprint/2026-99.2", repo_root=tmpdir)
            self.assertTrue(ok_tag, msg_tag)

            sweep_dir = os.path.join(tmpdir, "docs", "engineering", "emulator_sweeps")
            os.makedirs(os.path.join(sweep_dir, "img"), exist_ok=True)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "sprint_2026-99.2.json"), "w", encoding="utf-8") as f:
                json.dump({"unit_tests": {"total": 10, "passed": 10, "failures": 0, "errors": 0}}, f)
            with open(os.path.join(sweep_dir, "README.md"), "w", encoding="utf-8") as f:
                f.write("# Emulator Sweeps\n**Verdict**: `PASS`\n")
            with open(os.path.join(sweep_dir, "2026-11-21_sweep.md"), "w", encoding="utf-8") as f:
                f.write(
                    "# Multi-OS & 9-Language Emulator UI Verification Sweep (2026-11-21)\n\n"
                    "**Ticket / Requirement**: `ATT-8222` / `REQ-PRO-135` | **Verdict**: `FAIL` | **Base SHA**: `HEAD`\n\n"
                    "| `Pixel_5_Android_12` | `Android_12` | `en` | `emulator-5554` | `FAIL` | 0 | 0 | `N/A` |\n"
                    "| `Pixel_8_Android_15` | `Android_15` | `de` | `emulator-5554` | `PASS` | 0 | 0 | `a.png` |\n"
                    "| `Pixel_7_Android_36` | `Android_36` | `fr` | `emulator-5554` | `FAIL` | 0 | 0 | `N/A` |\n"
                )

            ok_m, out_file, msg_m = generate_baseline_manifest(
                "sprint/2026-99.2",
                target_ref="sprint/2026-99.2",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok_m, msg_m)
            with open(out_file, "r", encoding="utf-8") as f:
                content = f.read()

            self.assertIn("- **Open Release Deviations**: 1", content)
            self.assertIn("docs/engineering/emulator_sweeps/2026-11-21_sweep.md", content)
            self.assertIn("verdict is `FAIL` (2/3 runs failed)", content)

    def test_tst_pro_138_1_newer_pass_sweep_supersedes_older_fail_and_ignores_non_sweep_files(self):
        """TST-PRO-138.1: Newer PASS sweep supersedes older FAIL sweep yielding 0 deviations; non-sweep files ignored."""
        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            create_annotated_tag("sprint/2026-99.3", repo_root=tmpdir)

            sweep_dir = os.path.join(tmpdir, "docs", "engineering", "emulator_sweeps")
            os.makedirs(sweep_dir, exist_ok=True)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "sprint_2026-99.3.json"), "w", encoding="utf-8") as f:
                json.dump({"unit_tests": {"total": 10, "passed": 10, "failures": 0, "errors": 0}}, f)
            with open(os.path.join(sweep_dir, "2026-11-21_sweep.md"), "w", encoding="utf-8") as f:
                f.write("**Verdict**: `FAIL`\n| `a` | `FAIL` |\n")
            with open(os.path.join(sweep_dir, "2026-11-22_sweep.md"), "w", encoding="utf-8") as f:
                f.write("**Verdict**: `PASS`\n| `a` | `PASS` |\n")
            # Non-matching filename with FAIL verdict must be ignored (Guardrail #6)
            with open(os.path.join(sweep_dir, "9999-99-99_notes.md"), "w", encoding="utf-8") as f:
                f.write("**Verdict**: `FAIL`\n")

            ok_m, out_file, msg_m = generate_baseline_manifest(
                "sprint/2026-99.3",
                target_ref="sprint/2026-99.3",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok_m, msg_m)
            with open(out_file, "r", encoding="utf-8") as f:
                content = f.read()

            self.assertIn("- **Open Release Deviations**: 0", content)

    def test_tst_pro_138_1_malformed_missing_verdict_sweep_fails_closed(self):
        """TST-PRO-138.1: Latest sweep report missing Verdict fails closed as an Open Release Deviation."""
        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            create_annotated_tag("sprint/2026-99.4", repo_root=tmpdir)

            sweep_dir = os.path.join(tmpdir, "docs", "engineering", "emulator_sweeps")
            os.makedirs(sweep_dir, exist_ok=True)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "sprint_2026-99.4.json"), "w", encoding="utf-8") as f:
                json.dump({"unit_tests": {"total": 10, "passed": 10, "failures": 0, "errors": 0}}, f)
            with open(os.path.join(sweep_dir, "2026-11-22_sweep.md"), "w", encoding="utf-8") as f:
                f.write("# Corrupted sweep report without verdict line\n")

            ok_m, out_file, msg_m = generate_baseline_manifest(
                "sprint/2026-99.4",
                target_ref="sprint/2026-99.4",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok_m, msg_m)
            with open(out_file, "r", encoding="utf-8") as f:
                content = f.read()

            self.assertIn("- **Open Release Deviations**: 1", content)
            self.assertIn("verdict is `UNKNOWN`", content)

    def test_att_9500_resolve_case_insensitive_name_and_sprint_id_evidence(self):
        """TST-PRO-119.2 / ATT-9500: Resolve case-insensitive sprint_<name>.md and sprint_<id>.md evidence."""
        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            metrics_dir = os.path.join(tmpdir, "docs", "engineering", "metrics")
            os.makedirs(ev_dir, exist_ok=True)
            os.makedirs(metrics_dir, exist_ok=True)

            # 1. Case-insensitive sprint_<name>.md (lowercase filename vs mixed-case baseline)
            lc_md = os.path.join(ev_dir, "sprint_2026-11-26_03_nacht.md")
            with open(lc_md, "w", encoding="utf-8") as f:
                f.write("# Test Evidence\n**Overall Test Result**: **PASS**\n")
            ok_lc, out_lc, msg_lc = generate_baseline_manifest(
                "sprint/2026-11-26_03_Nacht",
                target_ref="HEAD",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok_lc, msg_lc)
            with open(out_lc, "r", encoding="utf-8") as f:
                self.assertIn("docs/engineering/test_evidence/sprint_2026-11-26_03_nacht.md", f.read())

            # 2. sprint_<id>.md via explicit --sprint-id
            id_md = os.path.join(ev_dir, "sprint_464.md")
            with open(id_md, "w", encoding="utf-8") as f:
                f.write("# Test Evidence: sprint_464\n**Overall Test Result**: **PASS**\n")
            rc_sid = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-11-19_03_Nacht",
                "--sprint-id", "464", "--governance-status", "PASS (exit 0)",
            ])
            self.assertEqual(rc_sid, 0)
            manifest_464 = os.path.join(tmpdir, "docs", "releases", "sprint_2026-11-19_03_Nacht", "manifest.md")
            with open(manifest_464, "r", encoding="utf-8") as f:
                self.assertIn("docs/engineering/test_evidence/sprint_464.md", f.read())

            # 3. Automatic sprint_<id>.md resolution via process_metrics.jsonl mapping
            with open(os.path.join(metrics_dir, "process_metrics.jsonl"), "w", encoding="utf-8") as f:
                f.write(json.dumps({"sprint_id": 464, "sprint_name": "2026-11-19_03_Nacht"}) + "\n")
            ok_auto, out_auto, msg_auto = generate_baseline_manifest(
                "sprint/2026-11-19_03_Nacht",
                target_ref="HEAD",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok_auto, msg_auto)
            with open(out_auto, "r", encoding="utf-8") as f:
                self.assertIn("docs/engineering/test_evidence/sprint_464.md", f.read())

    def test_att_9500_manifest_refuses_failed_governance_and_missing_evidence(self):
        """TST-PRO-119.2 / ATT-9500: Exit non-zero and refuse emitting manifest on FAIL governance or NONE evidence."""
        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "sprint_2026-99.5.md"), "w", encoding="utf-8") as f:
                f.write("**Overall Test Result**: **PASS**\n")

            # 1. Failed governance -> exit non-zero and NO manifest.md written
            rc_gov = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-99.5",
                "--governance-status", "FAIL (exit 1)",
            ])
            self.assertNotEqual(rc_gov, 0)
            self.assertFalse(
                os.path.exists(os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.5", "manifest.md"))
            )

            # 2. Missing evidence (NONE) -> exit non-zero and NO manifest.md written
            rc_ev = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-99.6",
                "--governance-status", "PASS (exit 0)",
            ])
            self.assertNotEqual(rc_ev, 0)
            self.assertFalse(
                os.path.exists(os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.6", "manifest.md"))
            )

            # 3. Explicit opt-in flags permit emission when authorized
            rc_override = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-99.6",
                "--governance-status", "FAIL (exit 1)",
                "--allow-failed-governance", "--allow-missing-evidence",
            ])
            self.assertEqual(rc_override, 0)
            self.assertTrue(
                os.path.isfile(os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.6", "manifest.md"))
            )

    def test_att_9900_resolve_governance_status_passes_base_ref_for_merged_baseline(self):
        """ATT-9900 AC1: _resolve_governance_status passes --base-ref <target_ref> so clean merges report PASS (exit 0)."""
        with tempfile.TemporaryDirectory() as tmpdir:
            head_sha = _init_temp_git_repo(tmpdir)
            create_annotated_tag("sprint/2026-99.7", repo_root=tmpdir)

            os.makedirs(os.path.join(tmpdir, "tools"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "test_evidence"), exist_ok=True)
            with open(os.path.join(tmpdir, "docs", "engineering", "test_evidence", "sprint_2026-99.7.md"), "w", encoding="utf-8") as f:
                f.write("**Overall Test Result**: **PASS**\n")

            args_log = os.path.join(tmpdir, "gov_args.json")
            gov_stub = os.path.join(tmpdir, "tools", "verify_requirement_governance.py")
            with open(gov_stub, "w", encoding="utf-8") as f:
                f.write(
                    "import json, sys\n"
                    f"with open({args_log!r}, 'w', encoding='utf-8') as fh:\n"
                    "    json.dump(sys.argv[1:], fh)\n"
                    "if '--base-ref' in sys.argv:\n"
                    "    idx = sys.argv.index('--base-ref')\n"
                    "    ref = sys.argv[idx + 1] if idx + 1 < len(sys.argv) else ''\n"
                    "    sys.exit(0 if ref and ref != 'develop' else 1)\n"
                    "sys.exit(1)\n"
                )

            # Direct _resolve_governance_status passes --base-ref
            status = _resolve_governance_status(tmpdir, base_ref="sprint/2026-99.7")
            self.assertEqual(status, "PASS (exit 0)")
            with open(args_log, "r", encoding="utf-8") as f:
                self.assertEqual(json.load(f), ["--base-ref", "sprint/2026-99.7"])

            # generate_baseline_manifest succeeds WITHOUT --allow-failed-governance
            rc = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-99.7",
                "--target", "sprint/2026-99.7",
            ])
            self.assertEqual(rc, 0)
            manifest_path = os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.7", "manifest.md")
            self.assertTrue(os.path.isfile(manifest_path))
            with open(manifest_path, "r", encoding="utf-8") as f:
                self.assertIn("`PASS (exit 0)`", f.read())

            # When --target develop is passed, resolves exact commit SHA so --base-ref develop heuristic is avoided
            ok_dev, _, msg_dev = generate_baseline_manifest(
                "sprint/2026-99.7", target_ref="develop", repo_root=tmpdir
            )
            self.assertTrue(ok_dev, msg_dev)
            with open(args_log, "r", encoding="utf-8") as f:
                self.assertEqual(json.load(f), ["--base-ref", head_sha])

    def test_att_9900_remote_sync_lag_warning_and_safe_prune_stale_branches(self):
        """ATT-9900 AC3: Non-blocking origin/develop lag warning + safe pruning skipping worktree & unmerged branches."""
        import io
        from contextlib import redirect_stderr

        with tempfile.TemporaryDirectory() as root_tmp:
            env = _git_env()
            bare_remote = os.path.join(root_tmp, "origin.git")
            local_repo = os.path.join(root_tmp, "repo")
            extra_wt = os.path.join(root_tmp, "active_wt")
            os.makedirs(bare_remote)
            os.makedirs(local_repo)

            subprocess.check_call(["git", "init", "--bare", "-b", "develop"], cwd=bare_remote, env=env, stdout=subprocess.DEVNULL)
            _init_temp_git_repo(local_repo)
            subprocess.check_call(["git", "remote", "add", "origin", bare_remote], cwd=local_repo, env=env)
            subprocess.check_call(["git", "push", "-u", "origin", "develop"], cwd=local_repo, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # In sync -> no warning
            sync_clean = check_remote_sync_lag(repo_root=local_repo)
            self.assertTrue(sync_clean["checked"])
            self.assertEqual(sync_clean["ahead"], 0)
            self.assertIsNone(sync_clean["warning"])

            # Advance local develop by 2 commits without pushing -> non-blocking lag warning
            for i in range(2):
                p = os.path.join(local_repo, f"ahead_{i}.txt")
                with open(p, "w", encoding="utf-8") as f:
                    f.write(f"commit {i}\n")
                subprocess.check_call(["git", "add", f"ahead_{i}.txt"], cwd=local_repo, env=env)
                subprocess.check_call(["git", "commit", "-m", f"ahead {i}"], cwd=local_repo, env=env, stdout=subprocess.DEVNULL)

            sync_lag = check_remote_sync_lag(repo_root=local_repo)
            self.assertTrue(sync_lag["checked"])
            self.assertEqual(sync_lag["ahead"], 2)
            self.assertEqual(sync_lag["behind"], 0)
            self.assertIn("2 commit(s) ahead", sync_lag["warning"])

            # Create merged stale branches, an active worktree branch (merged), and an unmerged WIP branch
            subprocess.check_call(["git", "branch", "feature/stale-merged"], cwd=local_repo, env=env)
            subprocess.check_call(["git", "branch", "subagent-old-123"], cwd=local_repo, env=env)
            subprocess.check_call(["git", "branch", "feature/active-worktree"], cwd=local_repo, env=env)
            subprocess.check_call(
                ["git", "worktree", "add", extra_wt, "feature/active-worktree"],
                cwd=local_repo, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            )
            subprocess.check_call(["git", "checkout", "-b", "feature/active-wip"], cwd=local_repo, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(local_repo, "wip.txt"), "w", encoding="utf-8") as f:
                f.write("wip\n")
            subprocess.check_call(["git", "add", "wip.txt"], cwd=local_repo, env=env)
            subprocess.check_call(["git", "commit", "-m", "wip"], cwd=local_repo, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "checkout", "develop"], cwd=local_repo, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            try:
                # Dry-run lists only merged non-worktree branches
                ok_dry, rep_dry, msg_dry = prune_stale_local_branches(execute=False, repo_root=local_repo)
                self.assertTrue(ok_dry, msg_dry)
                self.assertEqual(sorted(rep_dry["stale_merged_branches"]), ["feature/stale-merged", "subagent-old-123"])
                self.assertEqual(rep_dry["unmerged_local_count"], 1)
                self.assertIn("2 commit(s) ahead", msg_dry)

                # Refusing explicit unmerged branch
                ok_refuse, _, msg_refuse = prune_stale_local_branches(
                    execute=True, target_branches=["feature/active-wip"], repo_root=local_repo
                )
                self.assertFalse(ok_refuse)
                self.assertIn("unmerged", msg_refuse.lower())

                # Safe CLI --prune-stale-branches deletes ONLY merged non-worktree branches
                ev_dir = os.path.join(local_repo, "docs", "engineering", "test_evidence")
                os.makedirs(ev_dir, exist_ok=True)
                with open(os.path.join(ev_dir, "sprint_2026-99.8.md"), "w", encoding="utf-8") as f:
                    f.write("**Overall Test Result**: **PASS**\n")

                stderr_buf = io.StringIO()
                with redirect_stderr(stderr_buf):
                    rc_man = baseline_main([
                        "--repo-root", local_repo, "manifest", "sprint/2026-99.8",
                        "--governance-status", "PASS (exit 0)",
                        "--prune-stale-branches",
                    ])
                self.assertEqual(rc_man, 0)
                stderr_out = stderr_buf.getvalue()
                self.assertIn("2 commit(s) ahead", stderr_out)
                self.assertIn("Pruned 2 merged stale local branch(es)", stderr_out)

                branches_after = subprocess.check_output(["git", "branch"], cwd=local_repo, text=True)
                self.assertNotIn("feature/stale-merged", branches_after)
                self.assertNotIn("subagent-old-123", branches_after)
                self.assertIn("feature/active-worktree", branches_after)
                self.assertIn("feature/active-wip", branches_after)
                self.assertIn("develop", branches_after)
            finally:
                subprocess.call(["git", "worktree", "remove", "--force", extra_wt], cwd=local_repo, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    @tst("TST-PRO-141.1")
    def test_tst_pro_141_1_check_release_acceptance_cli_blocks_and_passes(self):
        """TST-PRO-141.1 / ATT-9516: baseline_manager check-release-acceptance blocks non-Erledigt tickets and passes when all Erledigt."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = _git_env()
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as f:
                f.write("v1\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "Release V4.9.41"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "tag", "-a", "V4.9.41", "-m", "Release V4.9.41"], cwd=tmpdir, env=env)

            with open(os.path.join(tmpdir, "f.txt"), "w", encoding="utf-8") as f:
                f.write("change\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-9516: Release gate"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            with patch("tools.jira_util.check_release_acceptance", return_value=(False, {"passed": False, "blocked_tickets": [{"key": "ATT-9516", "status": "Final Review (Human)"}]})):
                rc_fail = baseline_main(["--repo-root", tmpdir, "check-release-acceptance", "--from-ref", "V4.9.41", "--to-ref", "HEAD", "--json"])
                self.assertEqual(rc_fail, 1)

            with patch("tools.jira_util.check_release_acceptance", return_value=(True, {"passed": True, "blocked_tickets": []})):
                rc_ok = baseline_main(["--repo-root", tmpdir, "check-release-acceptance", "--from-ref", "V4.9.41", "--to-ref", "HEAD", "--json"])
                self.assertEqual(rc_ok, 0)

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_manifest_surfaces_not_performed_po_session_deviation(self):
        """TST-PRO-141.3 / ATT-9516: generate_baseline_manifest surfaces NOT_PERFORMED weekly PO session as Open Release Deviation."""
        with tempfile.TemporaryDirectory() as tmpdir:
            env = _git_env()
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(rev_dir, exist_ok=True)
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(rev_dir, "po_sessions.jsonl"), "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW48", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}) + "\n")
            with open(os.path.join(ev_dir, "sprint_2026-99.9.md"), "w", encoding="utf-8") as f:
                f.write("**Overall Test Result**: **PASS**\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-9516: test"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            ok, out_path, msg = generate_baseline_manifest(
                "sprint/2026-99.9",
                target_ref="HEAD",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertTrue(ok, msg)
            with open(out_path, "r", encoding="utf-8") as f:
                content = f.read()
            self.assertIn("Weekly PO Decision Session `2026-KW48` — `NOT_PERFORMED`", content)

    @tst("TST-PRO-141.3")
    def test_tst_pro_141_3_manifest_surfaces_missing_week_deviation_md_and_dedup(self):
        """TST-PRO-141.3 / ATT-9516: baseline_manager delegates to po_weekly_session so missing_prior_week, po_deviation_*.md, and iso_week deduplication work identically."""
        import datetime as dt
        import po_weekly_session

        with tempfile.TemporaryDirectory() as tmpdir:
            env = _git_env()
            subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            rev_dir = os.path.join(tmpdir, "docs", "engineering", "reviews")
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(rev_dir, exist_ok=True)
            os.makedirs(ev_dir, exist_ok=True)
            # 2026-KW46 NOT_PERFORMED superseded by APPROVED; 2026-KW47 APPROVED -> 2026-KW48 missing on 2026-11-30; po_deviation_2026-KW45.md also present
            with open(os.path.join(rev_dir, "po_sessions.jsonl"), "w", encoding="utf-8") as f:
                f.write(json.dumps({"iso_week": "2026-KW46", "status": "NOT_PERFORMED", "deviation": "Deferred"}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW46", "status": "APPROVED", "minutes": 30}) + "\n")
                f.write(json.dumps({"iso_week": "2026-KW47", "status": "APPROVED", "minutes": 25}) + "\n")
            with open(os.path.join(rev_dir, "po_deviation_2026-KW45.md"), "w", encoding="utf-8") as f:
                f.write("# PO Deviation 2026-KW45\n")
            with open(os.path.join(ev_dir, "sprint_2026-99.9.md"), "w", encoding="utf-8") as f:
                f.write("**Overall Test Result**: **PASS**\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-9516: dedup test"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            orig_collect = po_weekly_session.collect_open_review_deviations
            with patch.object(
                po_weekly_session,
                "collect_open_review_deviations",
                side_effect=lambda **kw: orig_collect(**{**kw, "today": dt.date(2026, 11, 30)}),
            ):
                ok, out_path, msg = generate_baseline_manifest(
                    "sprint/2026-99.9",
                    target_ref="HEAD",
                    governance_status="PASS (exit 0)",
                    repo_root=tmpdir,
                )
            self.assertTrue(ok, msg)
            with open(out_path, "r", encoding="utf-8") as f:
                content = f.read()
            self.assertNotIn("2026-KW46", content)
            self.assertIn("Weekly PO Decision Session `2026-KW45` — `NOT_PERFORMED`", content)
            self.assertIn("Weekly PO Decision Session `2026-KW48` — `NOT_PERFORMED`", content)

    def test_att_9960_normalize_schicht_name_ascii_umlauts_and_sanitization(self):
        """ATT-9960: German umlauts and non-[A-Za-z0-9._-] chars normalize cleanly to ASCII."""
        self.assertEqual(normalize_schicht_name("2026-11-30_01_Früh"), "2026-11-30_01_Frueh")
        self.assertEqual(normalize_schicht_name("2026-11-30_02_Spät"), "2026-11-30_02_Spaet")
        self.assertEqual(normalize_schicht_name("2026-11-30_03_Nacht"), "2026-11-30_03_Nacht")
        self.assertEqual(normalize_schicht_name("ÄÖÜäöüß"), "AeOeUeaeoeuess")
        self.assertEqual(normalize_schicht_name("  --2026-12-01 / 01_Früh__ "), "2026-12-01_01_Frueh")
        self.assertEqual(normalize_schicht_name(""), "")
        self.assertEqual(normalize_schicht_name(None), "")

    def test_att_9960_archive_apk_atomic_metadata_pruning_and_resolve(self):
        """ATT-9960: archive-apk creates stamped APK, atomic latest.apk + latest.json, prunes to max 10, and resolve-cached-apk matches/rejects."""
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_dir = os.path.join(tmpdir, "repo")
            cache_dir = os.path.join(tmpdir, "cache")
            os.makedirs(os.path.join(repo_dir, "app"), exist_ok=True)
            _init_temp_git_repo(repo_dir)
            with open(os.path.join(repo_dir, "app", "build.gradle"), "w", encoding="utf-8") as f:
                f.write('defaultConfig {\n    versionName = "5.0.0-dev"\n}\n')

            src_apk = os.path.join(tmpdir, "app-debug.apk")
            with open(src_apk, "wb") as f:
                f.write(b"PK\x03\x04dummy-apk-payload")

            # Missing cache initially
            ok_miss, rep_miss, _ = resolve_cached_apk(target_sha="abc1234", cache_dir=cache_dir, repo_root=repo_dir)
            self.assertFalse(ok_miss)
            self.assertEqual(rep_miss["status"], "missing")

            # Archive 12 APKs with increasing mtimes to verify max-10 pruning
            last_sha = ""
            for idx in range(12):
                sha = f"deadbe{idx:02d}"
                last_sha = sha
                schicht = f"2026-11-{10 + idx:02d}_01_Früh" if idx % 2 == 0 else f"2026-11-{10 + idx:02d}_02_Spät"
                ok_a, rep_a, msg_a = archive_schicht_apk(
                    apk_path=src_apk,
                    schicht=schicht,
                    commit_sha=sha,
                    cache_dir=cache_dir,
                    max_keep=10,
                    repo_root=repo_dir,
                )
                self.assertTrue(ok_a, msg_a)
                # Ensure deterministic ascending mtime_ns across fast loop iterations
                ts_ns = (1_700_000_000 + idx) * 1_000_000_000
                os.utime(rep_a["apk_path"], ns=(ts_ns, ts_ns))

            archived_apks = sorted(
                fn for fn in os.listdir(cache_dir)
                if fn.startswith("aTrainingTracker-") and fn.endswith(".apk")
            )
            archived_jsons = sorted(
                fn for fn in os.listdir(cache_dir)
                if fn.startswith("aTrainingTracker-") and fn.endswith(".json")
            )
            self.assertEqual(len(archived_apks), 10)
            self.assertEqual(len(archived_jsons), 10)
            self.assertTrue(os.path.islink(os.path.join(cache_dir, "latest.apk")))

            with open(os.path.join(cache_dir, "latest.json"), "r", encoding="utf-8") as f:
                latest_meta = json.load(f)
            self.assertEqual(latest_meta["schicht"], "2026-11-21_02_Spät")
            self.assertEqual(latest_meta["ascii_schicht"], "2026-11-21_02_Spaet")
            self.assertEqual(latest_meta["commit_sha"], last_sha)
            self.assertEqual(latest_meta["version_name"], f"5.0.0-dev-2026-11-21_02_Spaet-{last_sha}")
            self.assertTrue(os.path.isfile(latest_meta["apk_path"]))
            self.assertTrue(latest_meta["archived_at_utc"].endswith("Z"))

            # Resolve matching SHA (exact and prefix)
            ok_hit, rep_hit, _ = resolve_cached_apk(target_sha=last_sha, cache_dir=cache_dir, repo_root=repo_dir)
            self.assertTrue(ok_hit)
            self.assertEqual(rep_hit["status"], "matched")
            self.assertEqual(rep_hit["version_name"], f"5.0.0-dev-2026-11-21_02_Spaet-{last_sha}")

            # Resolve stale SHA
            ok_stale, rep_stale, _ = resolve_cached_apk(target_sha="99999999", cache_dir=cache_dir, repo_root=repo_dir)
            self.assertFalse(ok_stale)
            self.assertEqual(rep_stale["status"], "stale")

            # CLI resolve-cached-apk --print-path exit codes
            rc_hit = baseline_main(["--repo-root", repo_dir, "resolve-cached-apk", "--sha", last_sha, "--cache-dir", cache_dir, "--print-path"])
            self.assertEqual(rc_hit, 0)
            rc_stale = baseline_main(["--repo-root", repo_dir, "resolve-cached-apk", "--sha", "99999999", "--cache-dir", cache_dir, "--print-path"])
            self.assertEqual(rc_stale, 1)

    def test_att_9960_archive_apk_install_if_attached_behavior(self):
        """ATT-9960: --install-if-attached skips cleanly when unplugged and installs onto attached physical device."""
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_dir = os.path.join(tmpdir, "repo")
            cache_dir = os.path.join(tmpdir, "cache")
            os.makedirs(repo_dir, exist_ok=True)
            _init_temp_git_repo(repo_dir)
            src_apk = os.path.join(tmpdir, "app-debug.apk")
            with open(src_apk, "wb") as f:
                f.write(b"PK\x03\x04apk")

            with patch("tools.baseline_manager._detect_attached_physical_serials", return_value=[]):
                ok_unplugged, rep_unplugged, _ = archive_schicht_apk(
                    apk_path=src_apk,
                    schicht="2026-12-01_01_Früh",
                    commit_sha="63e2ddcf",
                    cache_dir=cache_dir,
                    install_if_attached=True,
                    repo_root=repo_dir,
                )
            self.assertTrue(ok_unplugged)
            self.assertFalse(rep_unplugged["installed"])
            self.assertEqual(rep_unplugged["install_status"], "skipped_no_device")

            real_run = subprocess.run
            adb_calls = []

            def _selective_run(cmd, *args, **kwargs):
                if cmd and cmd[0] == "adb":
                    adb_calls.append(cmd)
                    return subprocess.CompletedProcess(args=cmd, returncode=0, stdout="Success\n", stderr="")
                return real_run(cmd, *args, **kwargs)

            with patch("tools.baseline_manager._detect_attached_physical_serials", return_value=["66020DLCR002FL"]), \
                 patch("tools.baseline_manager.subprocess.run", side_effect=_selective_run):
                ok_plugged, rep_plugged, _ = archive_schicht_apk(
                    apk_path=src_apk,
                    schicht="2026-12-01_01_Früh",
                    commit_sha="63e2ddcf",
                    cache_dir=cache_dir,
                    install_if_attached=True,
                    repo_root=repo_dir,
                )
            self.assertTrue(ok_plugged)
            self.assertTrue(rep_plugged["installed"])
            self.assertEqual(rep_plugged["install_status"], "installed")
            self.assertEqual(len(adb_calls), 1)
            self.assertEqual(adb_calls[0][:5], ["adb", "-s", "66020DLCR002FL", "install", "-r"])

    def test_att_9960_archive_apk_resolves_symbolic_git_refs_to_full_sha(self):
        """ATT-9960 Bounce 1+2 Fix: --sha develop / annotated tag peels to commit full_sha & short_sha for both archive and resolve."""
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_dir = os.path.join(tmpdir, "repo")
            cache_dir = os.path.join(tmpdir, "cache")
            os.makedirs(repo_dir, exist_ok=True)
            full_sha = _init_temp_git_repo(repo_dir)
            short_sha = subprocess.check_output(
                ["git", "rev-parse", "--short", "develop"], cwd=repo_dir, text=True
            ).strip()
            self.assertTrue(full_sha.startswith(short_sha))

            # Create an annotated tag whose tag object SHA differs from commit full_sha
            subprocess.check_call(
                ["git", "tag", "-a", "sprint/2026-12-01_01_Früh", "-m", "annotated baseline"],
                cwd=repo_dir,
                env=_git_env(),
                stdout=subprocess.DEVNULL,
            )

            src_apk = os.path.join(tmpdir, "app-debug.apk")
            with open(src_apk, "wb") as f:
                f.write(b"PK\x03\x04apk")

            # Archive via annotated tag ref and verify peeled commit full_sha + short_sha
            ok_tag, rep_tag, msg_tag = archive_schicht_apk(
                apk_path=src_apk,
                schicht="2026-12-01_01_Früh",
                commit_sha="sprint/2026-12-01_01_Früh",
                cache_dir=cache_dir,
                repo_root=repo_dir,
            )
            self.assertTrue(ok_tag, msg_tag)
            self.assertEqual(rep_tag["commit_sha"], full_sha)
            self.assertEqual(rep_tag["short_sha"], short_sha)
            self.assertTrue(rep_tag["commit_sha"].startswith(rep_tag["short_sha"]))

            # Archive via symbolic branch ref 'develop'
            ok, rep, msg = archive_schicht_apk(
                apk_path=src_apk,
                schicht="2026-12-01_01_Früh",
                commit_sha="develop",
                cache_dir=cache_dir,
                repo_root=repo_dir,
            )
            self.assertTrue(ok, msg)
            self.assertEqual(rep["commit_sha"], full_sha)
            self.assertEqual(len(rep["commit_sha"]), 40)
            self.assertEqual(rep["short_sha"], short_sha)
            self.assertTrue(rep["commit_sha"].startswith(rep["short_sha"]))
            self.assertEqual(rep["version_name"], f"5.0.0-dev-2026-12-01_01_Frueh-{short_sha}")

            with open(os.path.join(cache_dir, "latest.json"), "r", encoding="utf-8") as f:
                latest_meta = json.load(f)
            self.assertEqual(latest_meta["commit_sha"], full_sha)
            self.assertEqual(latest_meta["short_sha"], short_sha)

            # resolve_cached_apk matches short SHA, symbolic ref 'develop', and annotated tag ref
            for target in (short_sha, "develop", "sprint/2026-12-01_01_Früh"):
                ok_hit, rep_hit, _ = resolve_cached_apk(target_sha=target, cache_dir=cache_dir, repo_root=repo_dir)
                self.assertTrue(ok_hit, f"Expected HIT for target={target}, got {rep_hit}")
                self.assertEqual(rep_hit["status"], "matched")


class TestWeeklyBetaReleaseHelpers(unittest.TestCase):
    """TST-PRO-143.2 / REQ-PRO-144.2: Deterministic weekly Play Store beta planning, versionCode bump & <=500-char notes."""

    def _init_beta_repo(self, repo_dir: str, version_name: str = "5.0.0-dev", version_code: int = 273) -> None:
        _init_temp_git_repo(repo_dir)
        app_dir = os.path.join(repo_dir, "app")
        os.makedirs(app_dir, exist_ok=True)
        with open(os.path.join(app_dir, "build.gradle"), "w", encoding="utf-8") as f:
            f.write(
                f'android {{\n    defaultConfig {{\n        versionName = "{version_name}"\n'
                f'        versionCode = {version_code}\n    }}\n}}\n'
            )
        subprocess.check_call(["git", "add", "app/build.gradle"], cwd=repo_dir, stdout=subprocess.DEVNULL)
        subprocess.check_call(
            ["git", "commit", "-m", "ATT-9982: seed gradle version"],
            cwd=repo_dir, env=_git_env(), stdout=subprocess.DEVNULL,
        )

    def _seed_beta_local_configs(
        self,
        repo_dir: str,
        commit_tracked: bool = True,
        keystore_rel: str = "release.keystore",
    ) -> None:
        gitignore_path = os.path.join(repo_dir, ".gitignore")
        gitignore_lines = [
            "/app/build/",
            "secrets.properties",
            "release.properties",
            "release.keystore",
            "app/google-services.json",
        ]
        with open(gitignore_path, "w", encoding="utf-8") as gf:
            gf.write("\n".join(gitignore_lines) + "\n")

        defaults_path = os.path.join(repo_dir, "secrets.defaults.properties")
        with open(defaults_path, "w", encoding="utf-8") as df:
            df.write(
                "MAPS_API_KEY=placeholder_default_maps_key\n"
                "STRAVA_CLIENT_ID=00000\n"
                "STRAVA_CLIENT_SECRET=placeholder_default_strava_secret\n"
                "DROPBOX_APP_KEY=placeholder_default_dropbox_key\n"
            )
        if commit_tracked:
            subprocess.check_call(["git", "add", ".gitignore", "secrets.defaults.properties"], cwd=repo_dir, stdout=subprocess.DEVNULL)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10320: add gitignore and defaults"],
                cwd=repo_dir, env=_git_env(), stdout=subprocess.DEVNULL,
            )

        with open(os.path.join(repo_dir, "secrets.properties"), "w", encoding="utf-8") as sf:
            sf.write(
                "MAPS_API_KEY=local_dummy_real_maps_override_key\n"
                "STRAVA_CLIENT_ID=98765\n"
                "STRAVA_CLIENT_SECRET=local_dummy_real_strava_override\n"
                "DROPBOX_APP_KEY=local_dummy_real_dropbox_override\n"
            )
        os.makedirs(os.path.join(repo_dir, "app"), exist_ok=True)
        with open(os.path.join(repo_dir, "app", "google-services.json"), "w", encoding="utf-8") as gsf:
            gsf.write('{"project_info": {"project_id": "att-test"}}\n')

        ks_full = os.path.join(repo_dir, keystore_rel)
        os.makedirs(os.path.dirname(ks_full) or repo_dir, exist_ok=True)
        with open(ks_full, "wb") as kf:
            kf.write(b"fake-keystore-bytes")
        with open(os.path.join(repo_dir, "release.properties"), "w", encoding="utf-8") as rf:
            rf.write(f"keyStore={keystore_rel}\nkeyAlias=atrainingtracker\n")

    def test_plan_beta_release_first_drop_skip_guard_force_and_collision(self):
        from baseline_manager import (
            bump_gradle_version_code,
            create_annotated_tag,
            get_latest_beta_tag_info,
            plan_beta_release,
        )

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_beta_repo(tmpdir)
            self.assertIsNone(get_latest_beta_tag_info(tmpdir))

            ok, rep, _ = plan_beta_release(
                schicht_name="2026-12-01_01_Früh", release_date="2026-12-01", repo_root=tmpdir
            )
            self.assertTrue(ok)
            self.assertEqual(rep["base_version"], "5.0.0")
            self.assertEqual(rep["beta_version_name"], "5.0.0-beta.2026-12-01")
            self.assertEqual(rep["current_version_code"], 273)
            self.assertEqual(rep["next_version_code"], 274)
            self.assertEqual(rep["schicht_slug"], "2026-12-01_01_Frueh")
            self.assertEqual(rep["beta_tag"], "beta/2026-12-01_2026-12-01_01_Frueh")
            self.assertEqual(rep["play_store_release_name"], "V5.0.0-beta (2026-12-01 · 2026-12-01_01_Früh)")
            self.assertFalse(rep["should_skip"])

            # Tag current commit and add ONLY a pure versionCode bump commit -> must skip unless forced
            ok_tag, _ = create_annotated_tag("beta/2026-11-24_01_Frueh", target_ref="HEAD", message="prior beta", repo_root=tmpdir)
            self.assertTrue(ok_tag)
            ok_bump, bump_rep, _ = bump_gradle_version_code(274, repo_root=tmpdir)
            self.assertTrue(ok_bump)
            self.assertEqual(bump_rep["new_version_code"], 274)
            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as f:
                gradle_text = f.read()
            self.assertIn('versionName = "5.0.0-dev"', gradle_text)
            self.assertIn("versionCode = 274", gradle_text)
            subprocess.check_call(["git", "add", "app/build.gradle"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(
                ["git", "commit", "-m", "chore(beta): bump versionCode to 274 for beta/2026-11-24_01_Frueh (ATT-9982)"],
                cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL,
            )

            ok_skip, rep_skip, _ = plan_beta_release(schicht_name="01_Früh", release_date="2026-12-01", repo_root=tmpdir)
            self.assertTrue(ok_skip)
            self.assertEqual(rep_skip["commits_since_last_beta"], 0)
            self.assertTrue(rep_skip["should_skip"])

            ok_force, rep_force, _ = plan_beta_release(
                schicht_name="01_Früh", release_date="2026-12-01", force=True, repo_root=tmpdir
            )
            self.assertTrue(ok_force)
            self.assertFalse(rep_force["should_skip"])

            # Upfront tag collision refusal (REQ-PRO-119.1)
            ok_col, _, msg_col = plan_beta_release(
                schicht_name="01_Früh", release_date="2026-11-24", force=True, repo_root=tmpdir
            )
            self.assertFalse(ok_col)
            self.assertIn("REQ-PRO-119.1", msg_col)

            # Non-monotonic bump rejected
            ok_bad, _, _ = bump_gradle_version_code(274, repo_root=tmpdir)
            self.assertFalse(ok_bad)

    def test_generate_beta_release_notes_filters_noise_caps_500_chars_and_fallback(self):
        from baseline_manager import create_annotated_tag, generate_beta_release_notes

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_beta_repo(tmpdir)
            create_annotated_tag("beta/2026-11-24_01_Frueh", target_ref="HEAD", message="prior", repo_root=tmpdir)
            out_dir = os.path.join(tmpdir, "whatsnew")

            # Empty diff -> clean maintenance fallback <= 500 chars
            ok_fb, rep_fb, _ = generate_beta_release_notes(
                schicht_name="2026-12-01_01_Früh", release_date="2026-12-01",
                since_tag="beta/2026-11-24_01_Frueh", out_dir=out_dir, repo_root=tmpdir,
            )
            self.assertTrue(ok_fb)
            self.assertLessEqual(rep_fb["char_count"], 500)
            self.assertIn("Maintenance", rep_fb["notes"])
            self.assertEqual(os.listdir(out_dir), ["whatsnew-en-US"])

            # Add noisy ceremony commit + 20 substantive commits -> noise filtered, <= 500 chars with overflow count
            for idx in range(20):
                p = os.path.join(tmpdir, f"f_{idx}.txt")
                with open(p, "w", encoding="utf-8") as f:
                    f.write(str(idx))
                subprocess.check_call(["git", "add", p], cwd=tmpdir, stdout=subprocess.DEVNULL)
                msg = (
                    "chore(ceremony2): archive retro metrics (ATT-9982)"
                    if idx == 0
                    else f"ATT-{9000 + idx}: Improve BLE sensor telemetry stability and workout summary chart rendering #{idx}"
                )
                subprocess.check_call(["git", "commit", "-m", msg], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL)

            ok_cap, rep_cap, _ = generate_beta_release_notes(
                schicht_name="2026-12-01_01_Früh", release_date="2026-12-01",
                since_tag="beta/2026-11-24_01_Frueh", out_dir=out_dir, max_chars=500, repo_root=tmpdir,
            )
            self.assertTrue(ok_cap)
            self.assertLessEqual(len(rep_cap["notes"]), 500)
            self.assertNotIn("ceremony2", rep_cap["notes"])
            self.assertGreater(rep_cap["omitted_count"], 0)
            self.assertIn("more change", rep_cap["notes"])
            self.assertEqual(os.listdir(out_dir), ["whatsnew-en-US"])

    def test_generate_beta_release_notes_filters_all_chore_and_wip_variants(self):
        from baseline_manager import create_annotated_tag, generate_beta_release_notes

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_beta_repo(tmpdir)
            create_annotated_tag("beta/2026-12-08_01_Frueh", target_ref="HEAD", message="prior", repo_root=tmpdir)
            out_dir = os.path.join(tmpdir, "whatsnew")

            noise_commits = [
                "chore(release): finish V5.0.0 release",
                "chore(ceremony1): record 2026-12-16_01_Früh risk register review (ATT-10605)",
                "chore(ceremony2): record 2026-12-15_03_Nacht metrics, gates, QA audit, retro, and risk review (ATT-10602)",
                "chore(baseline): record manifest for sprint/2026-12-15_03_Nacht",
                "chore(beta): bump versionCode to 274",
                "chore(stage6): queue ATT-10579 in post_hoc_claude_rereview_queue.md",
                "chore(qa): record merged SHA 13d931ee for ATT-10483",
                "chore: sync formatting",
                "chore!: drop legacy helper",
                "wip: temporary snapshot",
                "wip(lane1): checkpoint before rebase",
                "WIP(ATT-10525): work in progress",
                "ATT-10162: bump versionCode to 276 for beta/2026-12-07_02_Spaet",
                "Merge branch 'sprint/2026-12-15_03_Nacht' into develop",
            ]
            for idx, msg in enumerate(noise_commits):
                p = os.path.join(tmpdir, f"noise_{idx}.txt")
                with open(p, "w", encoding="utf-8") as f:
                    f.write(str(idx))
                subprocess.check_call(["git", "add", p], cwd=tmpdir, stdout=subprocess.DEVNULL)
                subprocess.check_call(["git", "commit", "-m", msg], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL)

            # Noise-only history since prior beta/* tag -> maintenance fallback
            ok_noise_only, rep_noise_only, _ = generate_beta_release_notes(
                schicht_name="2026-12-16_01_Früh",
                release_date="2026-12-16",
                since_tag="beta/2026-12-08_01_Frueh",
                out_dir=out_dir,
                repo_root=tmpdir,
            )
            self.assertTrue(ok_noise_only)
            self.assertEqual(rep_noise_only["included_count"], 0)
            self.assertEqual(rep_noise_only["omitted_count"], 0)
            self.assertLessEqual(rep_noise_only["char_count"], 500)
            self.assertIn("Maintenance, stability, and test improvements.", rep_noise_only["notes"])

            # Add user-facing ATT-* commits (including duplicate and subject containing "chore")
            user_commits = [
                "ATT-10558: Open filtered Workouts list from Radar bubbles",
                "ATT-10558: Open filtered Workouts list from Radar bubbles",
                "ATT-10525: Fix chore checklist alignment in settings",
                "ATT-10559: Fix sparse GPX pause detection",
            ]
            for idx, msg in enumerate(user_commits):
                p = os.path.join(tmpdir, f"feat_{idx}.txt")
                with open(p, "w", encoding="utf-8") as f:
                    f.write(str(idx))
                subprocess.check_call(["git", "add", p], cwd=tmpdir, stdout=subprocess.DEVNULL)
                subprocess.check_call(["git", "commit", "-m", msg], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL)

            ok_mixed, rep_mixed, _ = generate_beta_release_notes(
                schicht_name="2026-12-16_01_Früh",
                release_date="2026-12-16",
                since_tag="beta/2026-12-08_01_Frueh",
                out_dir=out_dir,
                max_chars=500,
                repo_root=tmpdir,
            )
            self.assertTrue(ok_mixed)
            self.assertLessEqual(len(rep_mixed["notes"]), 500)
            self.assertEqual(rep_mixed["included_count"], 3)
            self.assertEqual(rep_mixed["omitted_count"], 0)
            for forbidden in (
                "chore(release)",
                "chore(ceremony1)",
                "chore(ceremony2)",
                "chore(baseline)",
                "chore(beta)",
                "chore(stage6)",
                "chore(qa)",
                "chore: sync",
                "chore!: drop",
                "wip: temporary",
                "wip(lane1)",
                "WIP(ATT-10525)",
                "bump versionCode",
                "Merge branch",
            ):
                self.assertNotIn(forbidden, rep_mixed["notes"])
            self.assertIn("Open filtered Workouts list from Radar bubbles", rep_mixed["notes"])
            self.assertIn("Fix chore checklist alignment in settings", rep_mixed["notes"])
            self.assertIn("Fix sparse GPX pause detection", rep_mixed["notes"])
            self.assertNotIn("ATT-10558", rep_mixed["notes"])
            self.assertNotIn("ATT-10525", rep_mixed["notes"])
            self.assertNotIn("ATT-10559", rep_mixed["notes"])
            self.assertEqual(rep_mixed["notes"].count("Open filtered Workouts list from Radar bubbles"), 1)

    def test_generate_beta_release_notes_filters_internal_commits_and_supports_curated_override(self):
        from baseline_manager import create_annotated_tag, generate_beta_release_notes, main as bm_main
        import io
        from contextlib import redirect_stderr, redirect_stdout

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_beta_repo(tmpdir)
            create_annotated_tag("beta/2026-12-13_01_Frueh", target_ref="HEAD", message="prior", repo_root=tmpdir)
            out_dir = os.path.join(tmpdir, "whatsnew")

            # Internal-only tooling commit and ASPICE/audit subject commit must be filtered out
            os.makedirs(os.path.join(tmpdir, "tools"), exist_ok=True)
            with open(os.path.join(tmpdir, "tools", "helper.py"), "w", encoding="utf-8") as f:
                f.write("# helper\n")
            subprocess.check_call(["git", "add", "tools/helper.py"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10799: Update flake_register helper"], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL)

            with open(os.path.join(tmpdir, "audit.txt"), "w", encoding="utf-8") as f:
                f.write("x")
            subprocess.check_call(["git", "add", "audit.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10699: Weekly Dual-Vendor ASPICE Audit (2026-KW51)"], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL)

            with open(os.path.join(tmpdir, "app_fix.txt"), "w", encoding="utf-8") as f:
                f.write("ok")
            subprocess.check_call(["git", "add", "app_fix.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10692: Improved cycling radar overlay and smoother vehicle icons (ATT-10692)"], cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL)

            ok, rep, _ = generate_beta_release_notes(
                schicht_name="2026-12-20_02_Spät", release_date="2026-12-20",
                since_tag="beta/2026-12-13_01_Frueh", out_dir=out_dir, repo_root=tmpdir,
            )
            self.assertTrue(ok)
            self.assertEqual(rep["included_count"], 1)
            self.assertEqual(rep["filtered_internal_count"], 2)
            self.assertIn("Improved cycling radar overlay and smoother vehicle icons", rep["notes"])
            self.assertNotIn("ATT-10692", rep["notes"])
            self.assertNotIn("flake_register", rep["notes"])
            self.assertNotIn("ASPICE", rep["notes"])

            # Curated override accepted within <= 500 chars and rejected when > 500 chars
            curated = "Highlights:\n- Smoother cycling radar overlay\n- Faster workout stop & save\n- Reliability fixes for BLE sensors"
            ok_cur, rep_cur, _ = generate_beta_release_notes(
                schicht_name="2026-12-20_02_Spät", release_date="2026-12-20",
                out_dir=out_dir, custom_notes=curated, repo_root=tmpdir,
            )
            self.assertTrue(ok_cur)
            self.assertTrue(rep_cur["curated"])
            self.assertEqual(rep_cur["notes"], curated)

            ok_too_long, _, err_long = generate_beta_release_notes(
                schicht_name="2026-12-20_02_Spät", release_date="2026-12-20",
                out_dir=out_dir, custom_notes="x" * 501, repo_root=tmpdir,
            )
            self.assertFalse(ok_too_long)
            self.assertIn("500", err_long)

            # stage-beta-bundle --json includes "error" field on failure (ATT-10800)
            buf = io.StringIO()
            with redirect_stderr(buf):
                rc = bm_main(["--repo-root", tmpdir, "stage-beta-bundle", "--schicht", "01_Früh", "--ticket", "INVALID", "--json"])
            self.assertEqual(rc, 1)
            parsed = json.loads(buf.getvalue())
            self.assertIn("error", parsed)
            self.assertIn("Invalid --ticket", parsed["error"])

    def test_cli_beta_subcommands_roundtrip(self):
        from baseline_manager import main as bm_main

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_beta_repo(tmpdir)
            out_dir = os.path.join(tmpdir, "out_notes")
            self.assertEqual(bm_main(["--repo-root", tmpdir, "beta-release-plan", "--schicht", "01_Früh", "--date", "2026-12-01", "--json"]), 0)
            self.assertEqual(bm_main(["--repo-root", tmpdir, "bump-version-code", "--version-code", "274", "--json"]), 0)
            self.assertEqual(bm_main(["--repo-root", tmpdir, "generate-beta-notes", "--schicht", "01_Früh", "--date", "2026-12-01", "--out-dir", out_dir, "--json"]), 0)
            self.assertTrue(os.path.isfile(os.path.join(out_dir, "whatsnew-en-US")))

    def test_verify_bundle_signature(self):
        import zipfile
        from baseline_manager import verify_bundle_signature

        with tempfile.TemporaryDirectory() as tmpdir:
            missing_aab = os.path.join(tmpdir, "missing.aab")
            ok_miss, _, _ = verify_bundle_signature(missing_aab)
            self.assertFalse(ok_miss)

            unsigned_aab = os.path.join(tmpdir, "unsigned.aab")
            with zipfile.ZipFile(unsigned_aab, "w") as zf:
                zf.writestr("BundleConfig.pb", b"cfg")
            ok_unsig, _, msg_unsig = verify_bundle_signature(unsigned_aab)
            self.assertFalse(ok_unsig)
            self.assertIn("ATRAININ", msg_unsig)

            partial_aab = os.path.join(tmpdir, "partial.aab")
            with zipfile.ZipFile(partial_aab, "w") as zf:
                zf.writestr("META-INF/ATRAININ.SF", b"sf")
            ok_part, _, _ = verify_bundle_signature(partial_aab)
            self.assertFalse(ok_part)

            signed_aab = os.path.join(tmpdir, "signed.aab")
            with zipfile.ZipFile(signed_aab, "w") as zf:
                zf.writestr("BundleConfig.pb", b"cfg")
                zf.writestr("META-INF/ATRAININ.SF", b"sf")
                zf.writestr("META-INF/ATRAININ.RSA", b"rsa")
            ok_sig, entries, _ = verify_bundle_signature(signed_aab)
            self.assertTrue(ok_sig)
            self.assertEqual(entries, ["META-INF/ATRAININ.RSA", "META-INF/ATRAININ.SF"])

    def test_stage_beta_bundle_dry_run_guards_and_rollback(self):
        from baseline_manager import main as bm_main, stage_beta_bundle

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_beta_repo(tmpdir, version_code=275)
            self._seed_beta_local_configs(tmpdir, commit_tracked=True)
            # Ensure initial branch is develop
            subprocess.check_call(["git", "checkout", "-B", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            cache_dir = os.path.join(tmpdir, "beta_cache")

            # 1. Dry-run succeeds without mutating app/build.gradle, git commits, tags, or cache_dir
            ok_dry, dry_rep, _ = stage_beta_bundle(
                schicht_name="2026-12-07_02_Spät",
                ticket_key="ATT-10162",
                release_date="2026-12-07",
                dry_run=True,
                cache_dir=cache_dir,
                repo_root=tmpdir,
                secrets_checker=lambda _: (True, "clean"),
            )
            self.assertTrue(ok_dry)
            self.assertTrue(dry_rep["dry_run"])
            self.assertEqual(dry_rep["version_code"], 276)
            self.assertEqual(dry_rep["version_name"], "5.0.0-beta.2026-12-07")
            self.assertEqual(dry_rep["beta_tag"], "beta/2026-12-07_2026-12-07_02_Spaet")
            self.assertEqual(
                dry_rep["commit_message"].splitlines()[0],
                "ATT-10162: bump versionCode to 276 for beta/2026-12-07_2026-12-07_02_Spaet",
            )
            from tools.parallel_sprint_lock import validate_commit_trailers

            tr_ok, tr_issues = validate_commit_trailers(dry_rep["commit_message"])
            self.assertTrue(tr_ok, f"Expected valid ATT-9525 trailers in dry-run commit_message: {tr_issues}")
            self.assertIn("Play Store Open Testing (Beta) Bundle Staged (Option A)", dry_rep["jira_handoff_comment"])
            self.assertFalse(os.path.exists(cache_dir))
            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as f:
                self.assertIn("versionCode = 275", f.read())

            # 2. Invalid ticket rejected
            ok_bad_tkt, _, _ = stage_beta_bundle(
                schicht_name="02_Spät", ticket_key="BAD", dry_run=True, repo_root=tmpdir, secrets_checker=lambda _: (True, "ok")
            )
            self.assertFalse(ok_bad_tkt)

            # 3. Non-develop branch rejected unless allow_non_develop=True
            subprocess.check_call(["git", "checkout", "-b", "feature/ATT-10162"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            ok_br, _, msg_br = stage_beta_bundle(
                schicht_name="02_Spät", release_date="2026-12-07", dry_run=True, repo_root=tmpdir, secrets_checker=lambda _: (True, "ok")
            )
            self.assertFalse(ok_br)
            self.assertIn("develop", msg_br)
            subprocess.check_call(["git", "checkout", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # 4. Dirty working tree rejected unless allow_dirty=True
            with open(os.path.join(tmpdir, "dirty.txt"), "w", encoding="utf-8") as f:
                f.write("dirty\n")
            ok_dirty, _, msg_dirty = stage_beta_bundle(
                schicht_name="02_Spät", release_date="2026-12-07", dry_run=True, repo_root=tmpdir, secrets_checker=lambda _: (True, "ok")
            )
            self.assertFalse(ok_dirty)
            self.assertIn("clean", msg_dirty)
            os.remove(os.path.join(tmpdir, "dirty.txt"))

            # 5. Secrets hygiene failure aborts before bump/build
            ok_sec, _, msg_sec = stage_beta_bundle(
                schicht_name="02_Spät", release_date="2026-12-07", dry_run=True, repo_root=tmpdir, secrets_checker=lambda _: (False, "leaked token")
            )
            self.assertFalse(ok_sec)
            self.assertIn("Secret hygiene", msg_sec)

            # 6. Build failure restores app/build.gradle cleanly without commit or tag
            def _failing_build(cmd, cwd):
                return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="gradle failed")

            ok_fail, _, _ = stage_beta_bundle(
                schicht_name="02_Spät",
                ticket_key="ATT-10162",
                release_date="2026-12-07",
                cache_dir=cache_dir,
                repo_root=tmpdir,
                build_runner=_failing_build,
                secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_fail)
            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as f:
                self.assertIn("versionCode = 275", f.read())
            self.assertEqual(subprocess.check_output(["git", "status", "--porcelain"], cwd=tmpdir, text=True).strip(), "")

            # 7. CLI dry-run via main() works end-to-end (with patched secrets check)
            with unittest.mock.patch("baseline_manager._run_secrets_hygiene_check", return_value=(True, "clean")):
                self.assertEqual(
                    bm_main([
                        "--repo-root", tmpdir, "stage-beta-bundle",
                        "--schicht", "02_Spät", "--ticket", "ATT-10162",
                        "--date", "2026-12-07", "--dry-run", "--cache-dir", cache_dir, "--json",
                    ]),
                    0,
                )

    def test_stage_beta_bundle_end_to_end_commit_tag_archive_latest_and_pruning(self):
        import json
        import zipfile
        from baseline_manager import plan_beta_release, stage_beta_bundle

        with tempfile.TemporaryDirectory() as tmpdir, tempfile.TemporaryDirectory() as cache_dir:
            self._init_beta_repo(tmpdir, version_code=275)
            self._seed_beta_local_configs(tmpdir, commit_tracked=True)
            subprocess.check_call(["git", "checkout", "-B", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            # Configure git identity in repo config so _run_git(["commit", ...]) works without env overrides
            subprocess.check_call(["git", "config", "user.name", "Test Bot"], cwd=tmpdir)
            subprocess.check_call(["git", "config", "user.email", "bot@example.com"], cwd=tmpdir)

            # Pre-seed 2 older bundle directories to verify pruning with max_keep=2
            for old_name in ("beta_2026-11-10_01_Frueh", "beta_2026-11-17_01_Frueh"):
                old_dir = os.path.join(cache_dir, old_name)
                os.makedirs(old_dir, exist_ok=True)
                with open(os.path.join(old_dir, "app-release.aab"), "wb") as f:
                    f.write(b"old")

            def _fake_gradle_build(cmd, cwd):
                self.assertIn(":app:bundlePlayRelease", cmd)
                self.assertTrue(any(a.startswith("-PbetaVersionName=5.0.0-beta.") for a in cmd))
                aab_out = os.path.join(cwd, "app", "build", "outputs", "bundle", "release", "app-release.aab")
                map_out = os.path.join(cwd, "app", "build", "outputs", "mapping", "release", "mapping.txt")
                os.makedirs(os.path.dirname(aab_out), exist_ok=True)
                os.makedirs(os.path.dirname(map_out), exist_ok=True)
                with zipfile.ZipFile(aab_out, "w") as zf:
                    zf.writestr("BundleConfig.pb", b"bundle-bytes")
                    zf.writestr("META-INF/ATRAININ.SF", b"sf-bytes")
                    zf.writestr("META-INF/ATRAININ.RSA", b"rsa-bytes")
                with open(map_out, "w", encoding="utf-8") as mf:
                    mf.write("com.atrainingtracker.Main -> a.b.c:\n")
                return subprocess.CompletedProcess(cmd, 0, stdout="BUILD SUCCESSFUL", stderr="")

            ok, rep, msg = stage_beta_bundle(
                schicht_name="02_Spät",
                ticket_key="ATT-10162",
                release_date="2026-12-07",
                cache_dir=cache_dir,
                max_keep=2,
                repo_root=tmpdir,
                build_runner=_fake_gradle_build,
                secrets_checker=lambda _: (True, "clean"),
            )
            self.assertTrue(ok, msg)
            self.assertFalse(rep["dry_run"])
            self.assertTrue(rep["signature_verified"])
            self.assertEqual(rep["version_code"], 276)
            self.assertEqual(rep["version_name"], "5.0.0-beta.2026-12-07")
            self.assertEqual(rep["beta_tag"], "beta/2026-12-07_02_Spaet")

            # Commit message & annotated tag verified on local develop
            head_msg = subprocess.check_output(["git", "log", "-1", "--format=%s"], cwd=tmpdir, text=True).strip()
            self.assertEqual(head_msg, "ATT-10162: bump versionCode to 276 for beta/2026-12-07_02_Spaet")
            tag_type = subprocess.check_output(["git", "cat-file", "-t", "beta/2026-12-07_02_Spaet"], cwd=tmpdir, text=True).strip()
            self.assertEqual(tag_type, "tag")

            # Archived files + atomic latest symlink + latest.json verified
            self.assertTrue(os.path.isfile(rep["aab_path"]))
            self.assertTrue(os.path.isfile(rep["mapping_path"]))
            self.assertTrue(os.path.isfile(rep["whatsnew_path"]))
            self.assertTrue(os.path.isfile(rep["evidence_path"]))
            self.assertTrue(os.path.islink(rep["latest_symlink"]))
            self.assertEqual(os.readlink(rep["latest_symlink"]), "beta_2026-12-07_02_Spaet")
            with open(rep["evidence_path"], "r", encoding="utf-8") as ef:
                ev = json.load(ef)
            self.assertEqual(ev["ticket_key"], "ATT-10162")
            self.assertEqual(ev["version_code"], 276)
            self.assertIn(rep["aab_path"], ev["jira_handoff_comment"])
            self.assertIn(rep["mapping_path"], ev["jira_handoff_comment"])
            self.assertEqual(len(rep["pruned_bundles"]), 1)

            # Subsequent plan_beta_release with zero substantive commits skips cleanly
            ok_plan_after, rep_after, _ = plan_beta_release(schicht_name="03_Nacht", release_date="2026-12-08", repo_root=tmpdir)
            self.assertTrue(ok_plan_after)
            self.assertTrue(rep_after["should_skip"])

            # Unsigned build output causes signature check failure & restores app/build.gradle
            def _unsigned_gradle_build(cmd, cwd):
                aab_out = os.path.join(cwd, "app", "build", "outputs", "bundle", "release", "app-release.aab")
                with zipfile.ZipFile(aab_out, "w") as zf:
                    zf.writestr("BundleConfig.pb", b"unsigned")
                return subprocess.CompletedProcess(cmd, 0, stdout="OK", stderr="")

            with open(os.path.join(tmpdir, "feature.txt"), "w", encoding="utf-8") as ff:
                ff.write("new change\n")
            subprocess.check_call(["git", "add", "feature.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10999: substantive fix"], cwd=tmpdir, stdout=subprocess.DEVNULL)

            ok_bad_sig, _, msg_bad_sig = stage_beta_bundle(
                schicht_name="03_Nacht",
                ticket_key="ATT-10162",
                release_date="2026-12-08",
                cache_dir=cache_dir,
                repo_root=tmpdir,
                build_runner=_unsigned_gradle_build,
                secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_bad_sig)
            self.assertIn("ATRAININ", msg_bad_sig)
            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as f:
                self.assertIn("versionCode = 276", f.read())

            # Tag failure (False return or exception) rolls back bump commit cleanly via git reset --hard pre_bump_sha
            pre_fail_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            with unittest.mock.patch("baseline_manager.create_annotated_tag", return_value=(False, "ERROR: simulated tag failure")):
                ok_tag_false, _, msg_tag_false = stage_beta_bundle(
                    schicht_name="03_Nacht",
                    ticket_key="ATT-10162",
                    release_date="2026-12-08",
                    cache_dir=cache_dir,
                    repo_root=tmpdir,
                    build_runner=_fake_gradle_build,
                    secrets_checker=lambda _: (True, "clean"),
                )
            self.assertFalse(ok_tag_false)
            self.assertIn("simulated tag failure", msg_tag_false)
            self.assertEqual(subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip(), pre_fail_sha)
            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as f:
                self.assertIn("versionCode = 276", f.read())

            with unittest.mock.patch("baseline_manager.create_annotated_tag", side_effect=RuntimeError("tag boom")):
                ok_tag_exc, _, msg_tag_exc = stage_beta_bundle(
                    schicht_name="03_Nacht",
                    ticket_key="ATT-10162",
                    release_date="2026-12-08",
                    cache_dir=cache_dir,
                    repo_root=tmpdir,
                    build_runner=_fake_gradle_build,
                    secrets_checker=lambda _: (True, "clean"),
                )
            self.assertFalse(ok_tag_exc)
            self.assertIn("tag boom", msg_tag_exc)
            self.assertEqual(subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip(), pre_fail_sha)
            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as f:
                self.assertIn("versionCode = 276", f.read())

    @tst("TST-PRO-143.2")
    def test_stage_beta_bundle_fails_closed_on_missing_empty_or_default_secrets(self):
        """AC-1 (ATT-10320): stage_beta_bundle fails closed before Gradle if secrets/google-services/release/keystore are missing, empty, or identical to defaults."""
        from baseline_manager import stage_beta_bundle

        with tempfile.TemporaryDirectory() as tmpdir, tempfile.TemporaryDirectory() as cache_dir:
            self._init_beta_repo(tmpdir, version_code=275)
            self._seed_beta_local_configs(tmpdir, commit_tracked=True)
            subprocess.check_call(["git", "checkout", "-B", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            gradle_invoked = []

            def _trap_build(cmd, cwd):
                gradle_invoked.append(cmd)
                return subprocess.CompletedProcess(cmd, 0, stdout="", stderr="")

            secrets_path = os.path.join(tmpdir, "secrets.properties")
            defaults_path = os.path.join(tmpdir, "secrets.defaults.properties")

            # 1. Missing secrets.properties
            os.unlink(secrets_path)
            ok, _, msg = stage_beta_bundle(
                schicht_name="01_Früh", release_date="2026-12-08", cache_dir=cache_dir,
                repo_root=tmpdir, build_runner=_trap_build, secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok)
            self.assertIn("secrets.properties", msg)
            self.assertIn("secrets.defaults.properties", msg)
            self.assertEqual(gradle_invoked, [])

            # 2. Empty / whitespace-only secrets.properties
            with open(secrets_path, "w", encoding="utf-8") as sf:
                sf.write("   \n# comment only\n")
            ok_empty, _, msg_empty = stage_beta_bundle(
                schicht_name="01_Früh", release_date="2026-12-08", cache_dir=cache_dir,
                repo_root=tmpdir, build_runner=_trap_build, secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_empty)
            self.assertIn("secrets.properties", msg_empty)
            self.assertEqual(gradle_invoked, [])

            # 3. Byte-identical to secrets.defaults.properties
            with open(defaults_path, "rb") as df, open(secrets_path, "wb") as sf:
                sf.write(df.read())
            ok_ident, _, msg_ident = stage_beta_bundle(
                schicht_name="01_Früh", release_date="2026-12-08", cache_dir=cache_dir,
                repo_root=tmpdir, build_runner=_trap_build, secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_ident)
            self.assertIn("identical to secrets.defaults.properties", msg_ident)
            self.assertEqual(gradle_invoked, [])

            # 4. Different comments/spacing, but all values match secrets.defaults.properties
            with open(secrets_path, "w", encoding="utf-8") as sf:
                sf.write(
                    "# copied defaults\n"
                    "MAPS_API_KEY=placeholder_default_maps_key\n"
                    "STRAVA_CLIENT_ID=00000\n"
                )
            ok_def_vals, _, msg_def_vals = stage_beta_bundle(
                schicht_name="01_Früh", release_date="2026-12-08", cache_dir=cache_dir,
                repo_root=tmpdir, build_runner=_trap_build, secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_def_vals)
            self.assertIn("default placeholder values", msg_def_vals)
            self.assertEqual(gradle_invoked, [])

            # Restore real secrets.properties and verify google-services.json, release.properties, and keyStore guards
            with open(secrets_path, "w", encoding="utf-8") as sf:
                sf.write("MAPS_API_KEY=local_dummy_real_maps_override_key\n")

            gs_path = os.path.join(tmpdir, "app", "google-services.json")
            os.unlink(gs_path)
            ok_gs, _, msg_gs = stage_beta_bundle(
                schicht_name="01_Früh", release_date="2026-12-08", cache_dir=cache_dir,
                repo_root=tmpdir, build_runner=_trap_build, secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_gs)
            self.assertIn("google-services.json", msg_gs)
            self.assertEqual(gradle_invoked, [])
            with open(gs_path, "w", encoding="utf-8") as gsf:
                gsf.write('{"project_info": {"project_id": "att-test"}}\n')

            os.unlink(os.path.join(tmpdir, "release.keystore"))
            ok_ks, _, msg_ks = stage_beta_bundle(
                schicht_name="01_Früh", release_date="2026-12-08", cache_dir=cache_dir,
                repo_root=tmpdir, build_runner=_trap_build, secrets_checker=lambda _: (True, "clean"),
            )
            self.assertFalse(ok_ks)
            self.assertIn("keyStore", msg_ks)
            self.assertEqual(gradle_invoked, [])

            with open(os.path.join(tmpdir, "app", "build.gradle"), "r", encoding="utf-8") as gf:
                self.assertIn("versionCode = 275", gf.read())

    @tst("TST-PRO-143.2")
    def test_stage_beta_bundle_secondary_worktree_hydration_and_cleanup(self):
        """AC-2 (ATT-10320): Linked secondary git worktree hydrates 0600 configs + relative keyStore from primary worktree and cleans up in finally on both failure and success."""
        import zipfile
        from baseline_manager import resolve_primary_repo_root, stage_beta_bundle

        with tempfile.TemporaryDirectory() as root_tmp, tempfile.TemporaryDirectory() as cache_dir:
            primary_dir = os.path.join(root_tmp, "primary")
            secondary_dir = os.path.join(root_tmp, "secondary_wt")
            os.makedirs(primary_dir)

            self._init_beta_repo(primary_dir, version_code=275)
            # Keep keystore at relative path keys/upload.jks (not even listed in .gitignore)
            self._seed_beta_local_configs(primary_dir, commit_tracked=True, keystore_rel="keys/upload.jks")
            subprocess.check_call(["git", "config", "user.name", "Test Bot"], cwd=primary_dir)
            subprocess.check_call(["git", "config", "user.email", "bot@example.com"], cwd=primary_dir)

            # Primary checkout holds sprint/test_schicht while linked secondary worktree holds develop
            subprocess.check_call(["git", "checkout", "-b", "sprint/test_schicht"], cwd=primary_dir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "worktree", "add", secondary_dir, "develop"], cwd=primary_dir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            try:
                cur_wt, prim_wt, is_linked = resolve_primary_repo_root(secondary_dir)
                self.assertTrue(is_linked)
                self.assertEqual(os.path.realpath(cur_wt), os.path.realpath(secondary_dir))
                self.assertEqual(os.path.realpath(prim_wt), os.path.realpath(primary_dir))
                self.assertFalse(os.path.exists(os.path.join(secondary_dir, "secrets.properties")))
                self.assertFalse(os.path.exists(os.path.join(secondary_dir, "app", "google-services.json")))
                self.assertFalse(os.path.exists(os.path.join(secondary_dir, "release.properties")))

                # 1. Dry-run validates from primary without writing into secondary worktree
                ok_dry, dry_rep, msg_dry = stage_beta_bundle(
                    schicht_name="01_Früh", ticket_key="ATT-10320", release_date="2026-12-08",
                    dry_run=True, cache_dir=cache_dir, repo_root=secondary_dir,
                    secrets_checker=lambda _: (True, "clean"),
                )
                self.assertTrue(ok_dry, msg_dry)
                self.assertTrue(dry_rep["is_linked_worktree"])
                self.assertFalse(os.path.exists(os.path.join(secondary_dir, "secrets.properties")))
                self.assertFalse(os.path.exists(os.path.join(secondary_dir, "release.properties")))

                observed_modes = {}
                observed_keystore_prop = []

                def _assert_hydrated_state(cwd: str) -> None:
                    for rel in ("secrets.properties", os.path.join("app", "google-services.json"), "release.properties"):
                        full = os.path.join(cwd, rel)
                        self.assertTrue(os.path.isfile(full), f"Expected hydrated file '{full}'")
                        observed_modes[rel] = stat.S_IMODE(os.stat(full).st_mode)
                    with open(os.path.join(cwd, "release.properties"), "r", encoding="utf-8") as rf:
                        observed_keystore_prop.append(rf.read())

                # 2. Failed Gradle build cleans up all hydrated files and restores app/build.gradle
                def _failing_gradle(cmd, cwd):
                    _assert_hydrated_state(cwd)
                    return subprocess.CompletedProcess(cmd, 1, stdout="", stderr="simulated release build error")

                ok_fail, _, _ = stage_beta_bundle(
                    schicht_name="01_Früh", ticket_key="ATT-10320", release_date="2026-12-08",
                    cache_dir=cache_dir, repo_root=secondary_dir,
                    build_runner=_failing_gradle, secrets_checker=lambda _: (True, "clean"),
                )
                self.assertFalse(ok_fail)
                for rel, mode in observed_modes.items():
                    self.assertEqual(mode, 0o600, f"{rel} should have 0o600 permissions")
                    self.assertFalse(os.path.exists(os.path.join(secondary_dir, rel)), f"{rel} should be cleaned up on failure")
                expected_abs_ks = os.path.abspath(os.path.join(primary_dir, "keys", "upload.jks"))
                self.assertIn(f"keyStore={expected_abs_ks}", observed_keystore_prop[-1])
                self.assertEqual(subprocess.check_output(["git", "status", "--porcelain"], cwd=secondary_dir, text=True).strip(), "")
                with open(os.path.join(secondary_dir, "app", "build.gradle"), "r", encoding="utf-8") as gf:
                    self.assertIn("versionCode = 275", gf.read())

                # 3. Successful Gradle build verifies ATRAININ.(RSA|SF), cleans up hydrated files, and leaves primary configs intact
                def _passing_gradle(cmd, cwd):
                    _assert_hydrated_state(cwd)
                    aab_out = os.path.join(cwd, "app", "build", "outputs", "bundle", "release", "app-release.aab")
                    map_out = os.path.join(cwd, "app", "build", "outputs", "mapping", "release", "mapping.txt")
                    os.makedirs(os.path.dirname(aab_out), exist_ok=True)
                    os.makedirs(os.path.dirname(map_out), exist_ok=True)
                    with zipfile.ZipFile(aab_out, "w") as zf:
                        zf.writestr("BundleConfig.pb", b"bundle")
                        zf.writestr("META-INF/ATRAININ.SF", b"sf")
                        zf.writestr("META-INF/ATRAININ.RSA", b"rsa")
                    with open(map_out, "w", encoding="utf-8") as mf:
                        mf.write("a -> b:\n")
                    return subprocess.CompletedProcess(cmd, 0, stdout="BUILD SUCCESSFUL", stderr="")

                ok_pass, rep_pass, msg_pass = stage_beta_bundle(
                    schicht_name="01_Früh", ticket_key="ATT-10320", release_date="2026-12-08",
                    cache_dir=cache_dir, repo_root=secondary_dir,
                    build_runner=_passing_gradle, secrets_checker=lambda _: (True, "clean"),
                )
                self.assertTrue(ok_pass, msg_pass)
                self.assertTrue(rep_pass["signature_verified"])
                self.assertTrue(rep_pass["is_linked_worktree"])
                for rel in ("secrets.properties", os.path.join("app", "google-services.json"), "release.properties"):
                    self.assertFalse(os.path.exists(os.path.join(secondary_dir, rel)), f"{rel} should be cleaned up on success")
                self.assertEqual(subprocess.check_output(["git", "status", "--porcelain"], cwd=secondary_dir, text=True).strip(), "")
                self.assertTrue(os.path.isfile(os.path.join(primary_dir, "secrets.properties")))
                self.assertTrue(os.path.isfile(os.path.join(primary_dir, "release.properties")))

                # 4. Scenario B: local release.properties exists in secondary_dir referencing relative release.keystore in primary_dir
                with open(os.path.join(primary_dir, "release.keystore"), "wb") as kf:
                    kf.write(b"primary-ks")
                with open(os.path.join(secondary_dir, "release.properties"), "w", encoding="utf-8") as rf:
                    rf.write("keyStore=release.keystore\nkeyAlias=atrainingtracker\n")
                # Add a substantive commit so beta stage runs again
                with open(os.path.join(secondary_dir, "work.txt"), "w", encoding="utf-8") as wf:
                    wf.write("change\n")
                subprocess.check_call(["git", "add", "work.txt"], cwd=secondary_dir, stdout=subprocess.DEVNULL)
                subprocess.check_call(["git", "commit", "-m", "ATT-10320: substantive change"], cwd=secondary_dir, env=_git_env(), stdout=subprocess.DEVNULL)

                ks_seen_in_build = []

                def _scenario_b_build(cmd, cwd):
                    ks_local = os.path.join(cwd, "release.keystore")
                    self.assertTrue(os.path.isfile(ks_local))
                    ks_seen_in_build.append(stat.S_IMODE(os.stat(ks_local).st_mode))
                    return _passing_gradle(cmd, cwd)

                ok_b, _, msg_b = stage_beta_bundle(
                    schicht_name="02_Spät", ticket_key="ATT-10320", release_date="2026-12-08",
                    cache_dir=cache_dir, repo_root=secondary_dir,
                    build_runner=_scenario_b_build, secrets_checker=lambda _: (True, "clean"),
                )
                self.assertTrue(ok_b, msg_b)
                self.assertEqual(ks_seen_in_build, [0o600])
                self.assertFalse(os.path.exists(os.path.join(secondary_dir, "release.keystore")))
                self.assertTrue(os.path.isfile(os.path.join(secondary_dir, "release.properties")))
                self.assertEqual(subprocess.check_output(["git", "status", "--porcelain"], cwd=secondary_dir, text=True).strip(), "")
            finally:
                subprocess.check_call(["git", "worktree", "remove", "--force", secondary_dir], cwd=primary_dir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    @tst("TST-PRO-143.2")
    def test_stage_beta_bundle_emits_att_9525_trailers_and_passes_commit_hygiene(self):
        """ATT-10522: stage_beta_bundle commits on develop include ATT-9525 trailers honoring --ticket/--as/JIRA_ACTOR/ATT_AGENT_ROLE and pass verify_commit_hygiene."""
        import io
        import zipfile
        from contextlib import redirect_stdout
        from baseline_manager import main as bm_main, stage_beta_bundle
        from tools.verify_requirement_governance import verify_commit_hygiene

        def _fake_play_build(cmd, cwd):
            aab_out = os.path.join(cwd, "app", "build", "outputs", "bundle", "playRelease", "app-play-release.aab")
            map_out = os.path.join(cwd, "app", "build", "outputs", "mapping", "playRelease", "mapping.txt")
            os.makedirs(os.path.dirname(aab_out), exist_ok=True)
            os.makedirs(os.path.dirname(map_out), exist_ok=True)
            with zipfile.ZipFile(aab_out, "w") as zf:
                zf.writestr("BundleConfig.pb", b"play-bundle")
                zf.writestr("META-INF/ATRAININ.SF", b"sf")
                zf.writestr("META-INF/ATRAININ.RSA", b"rsa")
            with open(map_out, "w", encoding="utf-8") as mf:
                mf.write("com.atrainingtracker.Main -> a.b.c:\n")
            return subprocess.CompletedProcess(cmd, 0, stdout="BUILD SUCCESSFUL", stderr="")

        trailer_env_keys = (
            "ATT_AGENT_ROLE", "AGENT_ROLE", "JIRA_ACTOR",
            "AGENT_MODEL", "ATT_AGENT_MODEL",
            "REVIEWED_BY", "REVIEWER_VENDOR", "REVIEWER_MODEL",
            "STAGE6_REVIEWER_VENDOR", "STAGE6_REVIEWER_MODEL",
        )
        clean_env = {k: v for k, v in os.environ.items() if k not in trailer_env_keys}

        with tempfile.TemporaryDirectory() as tmpdir, tempfile.TemporaryDirectory() as cache_dir, patch.dict(os.environ, clean_env, clear=True):
            self._init_beta_repo(tmpdir, version_code=273)
            self._seed_beta_local_configs(tmpdir, commit_tracked=True)
            subprocess.check_call(["git", "checkout", "-B", "develop"], cwd=tmpdir, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "config", "user.name", "Test Bot"], cwd=tmpdir)
            subprocess.check_call(["git", "config", "user.email", "bot@example.com"], cwd=tmpdir)

            # 1. Default trailers when role/model env vars are unset
            ok_def, rep_def, msg_def = stage_beta_bundle(
                schicht_name="01_Früh",
                ticket_key="ATT-10244",
                release_date="2026-12-13",
                cache_dir=cache_dir,
                repo_root=tmpdir,
                build_runner=_fake_play_build,
                secrets_checker=lambda _: (True, "clean"),
            )
            self.assertTrue(ok_def, msg_def)
            sha1 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            body1 = subprocess.check_output(["git", "log", "-1", "--format=%B"], cwd=tmpdir, text=True)
            self.assertTrue(body1.startswith("ATT-10244: bump versionCode to 274 for beta/2026-12-13_01_Frueh\n\n"))
            self.assertIn("Agent-Role: agent1\n", body1)
            self.assertIn("Agent-Model: unspecified\n", body1)
            self.assertIn("Reviewed-by: Agent 2 (Reviewer, unspecified)\n", body1)
            hyg_ok1, hyg_msgs1 = verify_commit_hygiene(repo_root=tmpdir, refs_to_check=[sha1], require_trailers=True)
            self.assertTrue(hyg_ok1, hyg_msgs1)

            # 2. Shifted/invalid agent_role fails closed before Gradle without mutating app/build.gradle
            gradle_calls = []
            ok_bad, _, msg_bad = stage_beta_bundle(
                schicht_name="02_Spät",
                ticket_key="ATT-10522",
                release_date="2026-12-14",
                force=True,
                cache_dir=cache_dir,
                repo_root=tmpdir,
                build_runner=lambda cmd, cwd: gradle_calls.append(cmd) or _fake_play_build(cmd, cwd),
                secrets_checker=lambda _: (True, "clean"),
                agent_role="flash",
            )
            self.assertFalse(ok_bad)
            self.assertIn("trailer", msg_bad.lower())
            self.assertEqual(gradle_calls, [])

            # 3. Honors JIRA_ACTOR and ATT_AGENT_ROLE env vars (dry-run & commit)
            with patch.dict(os.environ, {"JIRA_ACTOR": "agent2"}, clear=False):
                ok_ja, rep_ja, msg_ja = stage_beta_bundle(
                    schicht_name="02_Spät",
                    ticket_key="ATT-10522",
                    release_date="2026-12-14",
                    force=True,
                    dry_run=True,
                    cache_dir=cache_dir,
                    repo_root=tmpdir,
                    secrets_checker=lambda _: (True, "clean"),
                )
                self.assertTrue(ok_ja, msg_ja)
                self.assertIn("Agent-Role: agent2", rep_ja["commit_message"])

            with patch.dict(os.environ, {"ATT_AGENT_ROLE": "coordinator", "JIRA_ACTOR": "agent1"}, clear=False):
                ok_att, rep_att, msg_att = stage_beta_bundle(
                    schicht_name="02_Spät",
                    ticket_key="ATT-10522",
                    release_date="2026-12-14",
                    force=True,
                    dry_run=True,
                    cache_dir=cache_dir,
                    repo_root=tmpdir,
                    secrets_checker=lambda _: (True, "clean"),
                )
                self.assertTrue(ok_att, msg_att)
                self.assertIn("Agent-Role: coordinator", rep_att["commit_message"])

            # 4. End-to-end CLI invocation with --ticket, --as, and --agent-model on develop passes verify_commit_hygiene
            with open(os.path.join(tmpdir, "work.txt"), "w", encoding="utf-8") as wf:
                wf.write("next beta commit\n")
            subprocess.check_call(["git", "add", "work.txt"], cwd=tmpdir, stdout=subprocess.DEVNULL)
            subprocess.check_call(
                ["git", "commit", "-m", "ATT-10522: substantive change\n\nAgent-Role: agent1\nAgent-Model: flash\nReviewed-by: Agent 2 (Reviewer, flash)"],
                cwd=tmpdir, env=_git_env(), stdout=subprocess.DEVNULL,
            )
            with unittest.mock.patch("baseline_manager._run_secrets_hygiene_check", return_value=(True, "clean")):
                real_run = subprocess.run

                def _cli_subprocess_run(cmd, **kwargs):
                    if isinstance(cmd, list) and cmd and cmd[0] == "./gradlew":
                        return _fake_play_build(cmd, kwargs.get("cwd", tmpdir))
                    return real_run(cmd, **kwargs)

                with unittest.mock.patch("baseline_manager.subprocess.run", side_effect=_cli_subprocess_run), \
                     patch.dict(os.environ, {"ATT_AGENT_ROLE": "agent1"}, clear=False):
                    buf = io.StringIO()
                    with redirect_stdout(buf):
                        rc = bm_main([
                            "--repo-root", tmpdir, "stage-beta-bundle",
                            "--schicht", "03_Nacht",
                            "--ticket", "ATT-10522",
                            "--date", "2026-12-15",
                            "--as", "coordinator",
                            "--agent-model", "gemini-2.5-flash",
                            "--cache-dir", cache_dir,
                            "--json",
                        ])
                    self.assertEqual(rc, 0, buf.getvalue())
            sha2 = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            body2 = subprocess.check_output(["git", "log", "-1", "--format=%B"], cwd=tmpdir, text=True)
            self.assertIn("Agent-Role: coordinator\n", body2)
            self.assertIn("Agent-Model: gemini-2.5-flash\n", body2)
            hyg_ok2, hyg_msgs2 = verify_commit_hygiene(repo_root=tmpdir, refs_to_check=[sha2], require_trailers=True)
            self.assertTrue(hyg_ok2, hyg_msgs2)


class TestCeremony2TwoModeTier2Cadence(unittest.TestCase):
    """TST-PRO-162 / ATT-10424: Two-mode Ceremony 2 gate selection, cumulative diff rollover & SUP.8 manifests."""

    def _seed_living_indexes(self, repo_dir: str) -> None:
        os.makedirs(os.path.join(repo_dir, "docs", "management"), exist_ok=True)
        with open(os.path.join(repo_dir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
            f.write("| [Core](requirements/req.md) | Scope | `PRO` | 10 | 10 | 0 | 0 |\n**Total Living Requirements**: 10 across 1 shards.\n")
        with open(os.path.join(repo_dir, "docs", "tests.md"), "w", encoding="utf-8") as f:
            f.write("| [Core](tests/tst.md) | Scope | `PRO` | 10 | 10 | 0 | 0 |\n**Total Living Tests**: 10 across 1 shards.\n")

    def _write_daily_manifest(self, repo_dir: str, baseline: str, commit_sha: str, generated_utc: str) -> None:
        dirname = sanitize_baseline_dirname(baseline)
        rel_dir = os.path.join(repo_dir, "docs", "releases", dirname)
        os.makedirs(rel_dir, exist_ok=True)
        ev_dir = os.path.join(repo_dir, "docs", "engineering", "test_evidence")
        os.makedirs(ev_dir, exist_ok=True)
        with open(os.path.join(ev_dir, f"{dirname}.md"), "w", encoding="utf-8") as f:
            f.write("# Daily Tier-2 Evidence\n**Overall Test Result**: **PASS**\n")
        with open(os.path.join(ev_dir, f"{dirname}.json"), "w", encoding="utf-8") as f:
            json.dump({"unit_tests": {"total": 25, "passed": 25, "failures": 0, "errors": 0}}, f)
        with open(os.path.join(rel_dir, "manifest.md"), "w", encoding="utf-8") as f:
            f.write(
                f"# Baseline Content Manifest: {baseline}\n\n"
                f"- **Baseline Tag**: `{baseline}` (Type: `sprint`, Git Tag Type: `tag`)\n"
                f"- **Baseline Commit**: `{commit_sha}` — Daily baseline\n"
                f"- **Generated (UTC)**: `{generated_utc}`\n"
                f"- **Governance Status (`verify_requirement_governance.py`)**: `PASS (exit 0)`\n"
                f"- **Tier-2 Mode**: `Daily Tier-2 Gate`\n\n"
                f"## 2. Verification & Test Evidence\n"
                f"- **Test Evidence Artifact**: `docs/engineering/test_evidence/{dirname}.md`\n"
                f"- **Test Evidence Summary**: PASS (25/25 passed, 0 failures, 0 errors)\n"
            )

    def _write_ticket_bundle(self, repo_dir: str, ticket_key: str, commit_sha: str, verdict: str = "PASS") -> None:
        import hashlib
        b_dir = os.path.join(repo_dir, "docs", "engineering", "test_evidence", "tickets", ticket_key)
        os.makedirs(b_dir, exist_ok=True)
        summary_path = os.path.join(b_dir, "evidence_summary.json")
        with open(summary_path, "w", encoding="utf-8") as f:
            json.dump({
                "ticket_key": ticket_key,
                "commit_sha": commit_sha,
                "verdict": verdict,
                "run_tests": True,
            }, f)
        h = hashlib.sha256()
        with open(summary_path, "rb") as f:
            h.update(f.read())
        with open(os.path.join(b_dir, "manifest.json"), "w", encoding="utf-8") as f:
            json.dump({
                "ticket_key": ticket_key,
                "commit_sha": commit_sha,
                "run_started_utc": "2026-12-11T04:00:00Z",
                "files": {"evidence_summary.json": h.hexdigest()},
            }, f)

    @tst("TST-PRO-162.1")
    def test_tst_pro_162_1_tier2_gate_mode_merge_safety_daily_cumulative_and_rollover(self):
        """TST-PRO-162.1 / ATT-10424: Merge-Safety on 01_Früh/03_Nacht, Daily cumulative diff on docs-only 02_Spät, and >24h skipped-02_Spät rollover."""
        import datetime as dt
        from tools.baseline_manager import determine_tier2_gate_mode

        env = _git_env()
        with tempfile.TemporaryDirectory() as tmpdir:
            base_sha = _init_temp_git_repo(tmpdir)
            self._seed_living_indexes(tmpdir)
            self._write_daily_manifest(tmpdir, "sprint/2026-12-10_02_Spät", base_sha, "2026-12-10T21:00:00Z")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "chore(baseline): daily manifest"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            daily_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            ok_tag, tag_msg = create_annotated_tag("sprint/2026-12-10_02_Spät", target_ref=daily_sha, repo_root=tmpdir)
            self.assertTrue(ok_tag, tag_msg)

            # 1. 03_Nacht (7h after 02_Spät) touching app/ + strings.xml -> Merge-Safety Gate + TranslationParityTest
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-10_03_Nacht"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            os.makedirs(os.path.join(tmpdir, "app", "src", "main", "res", "values-de"), exist_ok=True)
            with open(os.path.join(tmpdir, "app", "src", "main", "Feature.kt"), "w", encoding="utf-8") as f:
                f.write("class Feature\n")
            with open(os.path.join(tmpdir, "app", "src", "main", "res", "values-de", "strings.xml"), "w", encoding="utf-8") as f:
                f.write("<resources/>\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10501: add feature and strings"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            t_nacht = dt.datetime(2026, 12, 11, 4, 0, 0, tzinfo=dt.timezone.utc)
            rep_nacht = determine_tier2_gate_mode("2026-12-10_03_Nacht", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_nacht)
            self.assertEqual(rep_nacht["mode"], "merge-safety")
            self.assertTrue(rep_nacht["run_merge_safety_android_compile"])
            self.assertTrue(rep_nacht["run_translation_parity"])
            self.assertFalse(rep_nacht["run_python_tests"])
            self.assertFalse(rep_nacht["run_android_daily_tier2"])
            self.assertFalse(rep_nacht["run_export_test_evidence"])

            # Merge 03_Nacht into develop so 02_Spät later sees cumulative app/ changes even if 02_Spät is docs-only
            subprocess.check_call(["git", "checkout", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "merge", "--no-ff", "sprint/2026-12-10_03_Nacht", "-m", "Merge 03_Nacht"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            # 2. 01_Früh (17h after 02_Spät) touching tools/ only -> Merge-Safety Gate + run_python_tests=True
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-11_01_Früh"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            os.makedirs(os.path.join(tmpdir, "tools"), exist_ok=True)
            with open(os.path.join(tmpdir, "tools", "helper.py"), "w", encoding="utf-8") as f:
                f.write("x = 1\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10502: tooling update"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            t_frueh = dt.datetime(2026, 12, 11, 14, 0, 0, tzinfo=dt.timezone.utc)
            rep_frueh = determine_tier2_gate_mode("2026-12-11_01_Früh", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_frueh)
            self.assertEqual(rep_frueh["mode"], "merge-safety")
            self.assertFalse(rep_frueh["run_merge_safety_android_compile"])
            self.assertTrue(rep_frueh["run_python_tests"])
            self.assertFalse(rep_frueh["run_android_daily_tier2"])

            # 3. Skipped 02_Spät -> next closing Schicht >24h (26h) with cumulative app/ changes rolls over to Daily Tier-2
            t_rollover = dt.datetime(2026, 12, 11, 23, 0, 0, tzinfo=dt.timezone.utc)
            rep_roll = determine_tier2_gate_mode("2026-12-11_03_Nacht", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_rollover)
            self.assertEqual(rep_roll["mode"], "daily")
            self.assertTrue(rep_roll["rollover"])
            self.assertEqual(rep_roll["reason"], "skipped_02_spaet_over_24h_with_app_changes")
            self.assertTrue(rep_roll["run_android_daily_tier2"])
            self.assertTrue(rep_roll["run_export_test_evidence"])
            self.assertEqual(rep_roll["cumulative_base_ref"], "sprint/2026-12-10_02_Spät")
            self.assertIn("app/src/main/Feature.kt", rep_roll["cumulative_app_files"])

            # 4. Docs-only 02_Spät still sees cumulative app/ changes from 03_Nacht and triggers Daily Android Tier-2
            subprocess.check_call(["git", "checkout", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-11_02_Spät"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "docs", "notes.md"), "w", encoding="utf-8") as f:
                f.write("# Notes\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10503: docs only"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            rep_spaet = determine_tier2_gate_mode("2026-12-11_02_Spät", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_rollover)
            self.assertEqual(rep_spaet["mode"], "daily")
            self.assertFalse(rep_spaet["rollover"])
            self.assertEqual(rep_spaet["schicht_app_count"], 0)
            self.assertEqual(rep_spaet["cumulative_app_count"], 2)
            self.assertTrue(rep_spaet["run_android_daily_tier2"])

            # CLI check-tier2-mode exits 0
            rc_cli = baseline_main(["--repo-root", tmpdir, "check-tier2-mode", "2026-12-11_02_Spät", "--json"])
            self.assertEqual(rc_cli, 0)

            # Programmatic check_tier2_mode & fast-exit notice parity (ATT-10562)
            from tools.baseline_manager import check_tier2_mode, format_merge_safety_fast_exit_message
            rep_alias = check_tier2_mode("2026-12-11_01_Früh", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_frueh)
            self.assertEqual(rep_alias["mode"], "merge-safety")
            msg_fast = format_merge_safety_fast_exit_message("2026-12-11_01_Früh", rep_alias)
            self.assertIn("baseline_manager.py --tier2-mode auto", msg_fast)

    @tst("TST-PRO-162.2")
    def test_tst_pro_162_2_merge_safety_manifest_links_bundles_and_daily_baseline_and_fails_closed(self):
        """TST-PRO-162.2 / ATT-10424: Merge-Safety manifest records Tier-2 Mode, per-ticket SHA-256 bundles, and latest Daily baseline without synthetic sprint XMLs."""
        env = _git_env()
        with tempfile.TemporaryDirectory() as tmpdir:
            base_sha = _init_temp_git_repo(tmpdir)
            self._seed_living_indexes(tmpdir)
            self._write_daily_manifest(tmpdir, "sprint/2026-12-10_02_Spät", base_sha, "2026-12-10T21:00:00Z")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "chore(baseline): daily manifest"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            daily_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            create_annotated_tag("sprint/2026-12-10_02_Spät", target_ref=daily_sha, repo_root=tmpdir)

            # Create 01_Früh commit with per-ticket SHA-256 bundle and NO sprint_2026-12-11_01_Früh.json
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-11_01_Früh"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            os.makedirs(os.path.join(tmpdir, "app"), exist_ok=True)
            with open(os.path.join(tmpdir, "app", "Dummy.kt"), "w", encoding="utf-8") as f:
                f.write("class Dummy\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "commit", "-m", "ATT-10510: implement dummy"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            ticket_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            self._write_ticket_bundle(tmpdir, "ATT-10510", ticket_sha, verdict="PASS")

            ok_ms, out_ms, msg_ms = generate_baseline_manifest(
                "sprint/2026-12-11_01_Früh",
                target_ref="HEAD",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
                tier2_mode="merge-safety",
            )
            self.assertTrue(ok_ms, msg_ms)
            with open(out_ms, "r", encoding="utf-8") as f:
                content = f.read()
            self.assertIn("Merge-Safety Gate (Daily Tier-2 scheduled at 02_Spät)", content)
            self.assertIn("docs/releases/sprint_2026-12-10_02_Spät/manifest.md", content)
            self.assertIn("docs/engineering/test_evidence/tickets/ATT-10510/", content)
            self.assertIn("SHA-256 verified", content)

            # Failing or tampered per-ticket bundle must fail closed
            self._write_ticket_bundle(tmpdir, "ATT-10510", ticket_sha, verdict="FAIL")
            ok_bad, _, msg_bad = generate_baseline_manifest(
                "sprint/2026-12-11_01_Früh",
                target_ref="HEAD",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
                tier2_mode="merge-safety",
            )
            self.assertFalse(ok_bad)
            self.assertIn("ATT-10510", msg_bad)

            # Daily mode (02_Spät) without sprint evidence still fails closed
            ok_daily_miss, _, _ = generate_baseline_manifest(
                "sprint/2026-12-11_02_Spät",
                target_ref="HEAD",
                governance_status="PASS (exit 0)",
                repo_root=tmpdir,
            )
            self.assertFalse(ok_daily_miss)

    @tst("TST-PRO-162.4")
    def test_tst_pro_162_4_governance_and_skill_cadence_contracts(self):
        """TST-PRO-162.4 / ATT-10424: Governance and Ceremony 2 skills codify Two-Mode Cadence, cumulative diff rollover & failure attribution."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        gov_path = os.path.join(repo_root, ".agents", "rules", "aspice_governance.md")
        with open(gov_path, "r", encoding="utf-8") as f:
            gov = f.read()
        self.assertIn("Fast Merge-Safety Gate", gov)
        self.assertIn("Daily Tier-2 Gate", gov)
        self.assertIn("file-process-escape", gov)

        for rel in (
            os.path.join(".agents", "skills", "sprint-planner", "SKILL.md"),
            os.path.join(".agents", "skills", "schicht-orchestrator", "SKILL.md"),
            os.path.join(".agents", "skills", "stage5-verification", "SKILL.md"),
        ):
            with open(os.path.join(repo_root, rel), "r", encoding="utf-8") as f:
                txt = f.read()
            self.assertIn("check-tier2-mode", txt, rel)
            self.assertIn("Merge-Safety Gate", txt, rel)
            self.assertIn("Daily Tier-2 Gate", txt, rel)
            self.assertIn(":app:lintDebug", txt, rel)
            self.assertIn("check_static_analysis_baselines.py", txt, rel)


class TestSpl2ManagementReleaseApproval(unittest.TestCase):
    """TST-PRO-163 / REQ-PRO-163 / ATT-10381: Offline tests for SPL.2 Management Release Approval & cut-off gate."""

    def _build_candidate_repo(self, tmpdir: str):
        env = _git_env()
        subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        os.makedirs(os.path.join(tmpdir, "tools"), exist_ok=True)
        with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as f:
            f.write("v4.9.41\n")
        with open(os.path.join(tmpdir, "tools", "verify_requirement_governance.py"), "w", encoding="utf-8") as f:
            f.write("import sys\nsys.exit(0)\n")
        subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
        subprocess.check_call(["git", "commit", "-m", "Release V4.9.41"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        subprocess.check_call(["git", "tag", "-a", "V4.9.41", "-m", "Release V4.9.41"], cwd=tmpdir, env=env)

        # Accepted candidate commit (ATT-10001) with passing governance
        with open(os.path.join(tmpdir, "feature_a.txt"), "w", encoding="utf-8") as f:
            f.write("accepted feature\n")
        subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
        subprocess.check_call(["git", "commit", "-m", "ATT-10001: Accepted release feature"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        candidate_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
        subprocess.check_call(["git", "tag", "-a", "sprint/2026-12-10_02_Spät", "-m", "Closed Schicht"], cwd=tmpdir, env=env)

        # Newer unaccepted commit on develop HEAD (ATT-10002) + failing governance script on HEAD
        with open(os.path.join(tmpdir, "feature_b.txt"), "w", encoding="utf-8") as f:
            f.write("newer schicht commit\n")
        with open(os.path.join(tmpdir, "tools", "verify_requirement_governance.py"), "w", encoding="utf-8") as f:
            f.write("import sys\nsys.exit(1)\n")
        subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
        subprocess.check_call(["git", "commit", "-m", "ATT-10002: Newer unaccepted Schicht feature"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
        return candidate_sha, head_sha

    @staticmethod
    def _sample_open_issues():
        return [
            {"key": "ATT-10001", "fields": {"summary": "Already merged in target", "status": {"name": "Final Review (Human)"}, "issuetype": {"name": "Feature"}, "priority": {"name": "Medium"}, "labels": ["tier-b"], "customfield_10016": 5.0, "customfield_10020": [{"id": 528, "name": "2026-12-11_01_Früh", "state": "active"}]}},
            {"key": "ATT-20001", "fields": {"summary": "Active WIP not in target", "status": {"name": "Implementation"}, "issuetype": {"name": "Bug"}, "priority": {"name": "High"}, "labels": ["severity-major", "tier-a"], "customfield_10016": 3.0, "customfield_10020": [{"id": 528, "name": "2026-12-11_01_Früh", "state": "active"}]}},
            {"key": "ATT-20002", "fields": {"summary": "447 critical review bug", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Bug"}, "priority": {"name": "Critical"}, "labels": ["severity-critical", "tier-a"], "customfield_10016": 5.0, "customfield_10020": [{"id": 447, "name": "Vom PO Freigegeben", "state": "future"}]}},
            {"key": "ATT-20003", "fields": {"summary": "453 PO review item", "status": {"name": "Final Review (Human)"}, "issuetype": {"name": "Verbesserung"}, "priority": {"name": "Medium"}, "labels": ["severity-minor"], "customfield_10016": 2.0, "customfield_10020": [{"id": 453, "name": "Bereit für PO Abnahme", "state": "future"}], "customfield_10206": {"value": "tier-b"}}},
            {"key": "ATT-20004", "fields": {"summary": "454 Pixel 10 field test", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "priority": {"name": "High"}, "labels": ["human-execution"], "customfield_10016": 1.0, "customfield_10020": [{"id": 454, "name": "Bereit für PO Systemtest", "state": "future"}]}},
            {"key": "ATT-20005", "fields": {"summary": "Backlog above V5.0.0 cutline", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Verbesserung"}, "priority": {"name": "Low"}, "labels": ["tier-c"], "customfield_10016": 1.0, "customfield_10020": []}},
            {"key": "ATT-5314", "fields": {"summary": "-- Release V5.0.0 --", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "priority": {"name": "Medium"}, "labels": [], "customfield_10016": 1.0, "customfield_10020": []}},
            {"key": "ATT-30001", "fields": {"summary": "V5.1 Swim IMU deferred feature", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "priority": {"name": "Medium"}, "labels": ["tier-b"], "customfield_10016": 8.0, "customfield_10020": []}},
        ]

    @staticmethod
    def _sample_accepted_fetcher(keys):
        db = {
            "ATT-10001": {"key": "ATT-10001", "fields": {"summary": "Accepted release feature", "status": {"name": "Erledigt"}, "issuetype": {"name": "Feature"}, "labels": [], "customfield_10016": 5.0}},
            "ATT-10002": {"key": "ATT-10002", "fields": {"summary": "Newer unaccepted Schicht feature", "status": {"name": "Final Review (Human)"}, "issuetype": {"name": "Feature"}, "labels": [], "customfield_10016": 3.0}},
        }
        return [db[k] for k in keys if k in db]

    @tst("TST-PRO-163.1")
    def test_tst_pro_163_1_prepare_candidate_sha_detached_governance_and_scope_snapshot(self):
        """TST-PRO-163.1 / ATT-10381: Candidate-SHA passes acceptance+detached governance while develop HEAD is newer; missing cutline & traversal fail safely."""
        with tempfile.TemporaryDirectory() as tmpdir:
            cand_sha, _ = self._build_candidate_repo(tmpdir)
            preview_out = os.path.join(tmpdir, "preview.md")

            ok, rep, md = prepare_release_approval(
                release_tag="V5.0.0__273",
                target_ref="sprint/2026-12-10_02_Spät",
                from_ref="V4.9.41",
                cutline_key="ATT-5314",
                out_path=preview_out,
                repo_root=tmpdir,
                accepted_issues_fetcher=self._sample_accepted_fetcher,
                open_issues_fetcher=self._sample_open_issues,
                weekly_overdue_checker=lambda _r: {"code_review": True, "aspice_audit": False, "emulator_sweep": False, "full_test_suite": False},
                review_deviations_collector=lambda _r: [{"iso_week": "2026-KW48", "status": "NOT_PERFORMED", "deviation": "PO session not performed"}],
            )
            self.assertTrue(ok, md)
            self.assertEqual(rep["target_commit_sha"], cand_sha)
            self.assertEqual(rep["dossier_tag"], "V5.0.0")
            self.assertTrue(rep["hard_gates"]["release_acceptance"]["passed"])
            self.assertEqual(rep["included_scope"]["accepted_count"], 1)
            self.assertEqual(rep["included_scope"]["accepted_sp"], 5.0)
            # Candidate-SHA governance evaluated in clean detached worktree -> PASS despite broken HEAD script!
            self.assertTrue(rep["hard_gates"]["governance_parity"]["passed"])
            self.assertEqual(rep["hard_gates"]["governance_parity"]["evaluated_in"], "detached_worktree")
            wt_list = subprocess.check_output(["git", "worktree", "list", "--porcelain"], cwd=tmpdir, text=True)
            self.assertEqual(wt_list.count("worktree "), 1)

            defr = rep["deferred_known_issues"]
            self.assertEqual(defr["total_count"], 5)
            self.assertEqual(defr["total_sp"], 12.0)
            self.assertEqual(defr["by_queue"], {"po_approved_447": 1, "po_acceptance_453": 1, "po_systemtest_454": 1, "active_schicht": 1, "backlog_above_cutline": 1})
            self.assertEqual(defr["by_severity"], {"critical": 1, "major": 1, "minor": 1, "unspecified": 2})
            self.assertEqual(defr["by_tier"], {"tier-a": 2, "tier-b": 1, "tier-c": 1, "unclassified": 1})
            defr_keys = {t["key"] for t in defr["tickets"]}
            self.assertNotIn("ATT-10001", defr_keys)  # already merged in target_ref
            self.assertNotIn("ATT-30001", defr_keys)  # V5.1 below ATT-5314
            self.assertEqual(rep["waived_items"]["weekly_timers_overdue"], ["code_review"])
            self.assertIn("PREVIEW ONLY — NOT APPROVED", md)
            self.assertTrue(os.path.isfile(preview_out))
            self.assertTrue(os.path.isfile(os.path.join(tmpdir, "preview.json")))

            # Missing --cutline-key MUST NOT dump V5.1+ deferred backlog
            ok_miss, rep_miss, _ = prepare_release_approval(
                release_tag="V5.0.0", target_ref=cand_sha, from_ref="V4.9.41", cutline_key="ATT-99999", repo_root=tmpdir,
                accepted_issues_fetcher=self._sample_accepted_fetcher, open_issues_fetcher=self._sample_open_issues,
                governance_checker=lambda _r, _s: "PASS (exit 0)", weekly_overdue_checker=lambda _r: {}, review_deviations_collector=lambda _r: [],
            )
            self.assertTrue(ok_miss)
            self.assertFalse(rep_miss["deferred_known_issues"]["cutline_found"])
            self.assertEqual(rep_miss["deferred_known_issues"]["by_queue"]["backlog_above_cutline"], 0)
            self.assertNotIn("ATT-30001", {t["key"] for t in rep_miss["deferred_known_issues"]["tickets"]})

            # Fail closed on unknown --target-ref, unknown --from-ref, and path-traversal --release
            ok_bad_ref, _, msg_ref = prepare_release_approval("V5.0.0", "refs/tags/does-not-exist", repo_root=tmpdir)
            self.assertFalse(ok_bad_ref)
            self.assertIn("target-ref", msg_ref.lower())
            ok_bad_from, _, msg_from = prepare_release_approval("V5.0.0", cand_sha, from_ref="refs/tags/no-such-base", repo_root=tmpdir)
            self.assertFalse(ok_bad_from)
            self.assertIn("from-ref", msg_from.lower())
            for bad_rel in ("..", "../evil", "V5/evil", "V5\\evil", ""):
                ok_trav, _, _ = prepare_release_approval(bad_rel, cand_sha, repo_root=tmpdir)
                self.assertFalse(ok_trav, f"Expected traversal rejection for {bad_rel!r}")

            # Bounce 1/5 Finding 2: Non-protected future sprint ticket & in-sprint cutline marker MUST NOT pollute backlog_above_cutline
            issues_with_future = [
                {"key": "ATT-20999", "fields": {"summary": "Scheduled in future sprint 999", "status": {"name": "Zu erledigen"}, "issuetype": {"name": "Feature"}, "priority": {"name": "Medium"}, "labels": ["tier-b"], "customfield_10016": 2.0, "customfield_10020": [{"id": 999, "name": "2026-12-12_01_Früh", "state": "future"}]}},
            ] + self._sample_open_issues()
            ok_fut, rep_fut, _ = prepare_release_approval(
                "V5.0.0", cand_sha, from_ref="V4.9.41", cutline_key="ATT-5314", repo_root=tmpdir,
                accepted_issues_fetcher=self._sample_accepted_fetcher, open_issues_fetcher=lambda: issues_with_future,
                governance_checker=lambda _r, _s: "PASS (exit 0)", weekly_overdue_checker=lambda _r: {}, review_deviations_collector=lambda _r: [],
            )
            self.assertTrue(ok_fut)
            self.assertNotIn("ATT-20999", {t["key"] for t in rep_fut["deferred_known_issues"]["tickets"]})
            self.assertEqual(rep_fut["deferred_known_issues"]["by_queue"]["backlog_above_cutline"], 1)

            issues_cutline_in_sprint = [
                {**i, "fields": {**i["fields"], "customfield_10020": [{"id": 447, "name": "Vom PO Freigegeben", "state": "future"}]}} if i["key"] == "ATT-5314" else i
                for i in self._sample_open_issues()
            ]
            ok_cis, rep_cis, _ = prepare_release_approval(
                "V5.0.0", cand_sha, from_ref="V4.9.41", cutline_key="ATT-5314", repo_root=tmpdir,
                accepted_issues_fetcher=self._sample_accepted_fetcher, open_issues_fetcher=lambda: issues_cutline_in_sprint,
                governance_checker=lambda _r, _s: "PASS (exit 0)", weekly_overdue_checker=lambda _r: {}, review_deviations_collector=lambda _r: [],
            )
            self.assertTrue(ok_cis)
            self.assertFalse(rep_cis["deferred_known_issues"]["cutline_found"])
            self.assertEqual(rep_cis["deferred_known_issues"]["by_queue"]["backlog_above_cutline"], 0)
            self.assertTrue(any("not Product Backlog" in w for w in rep_cis["deferred_known_issues"]["warnings"]))

    @tst("TST-PRO-163.2")
    def test_tst_pro_163_2_record_fail_closed_hard_gates_and_signed_artifact(self):
        """TST-PRO-163.2 / ATT-10381: Hard gates & non-human/placeholder validation fail closed with 0 files written; valid approval writes co-located .md/.json."""
        with tempfile.TemporaryDirectory() as tmpdir:
            cand_sha, head_sha = self._build_candidate_repo(tmpdir)
            md_expected = os.path.join(tmpdir, "docs", "releases", "V5.0.0", "management_release_approval.md")
            json_expected = os.path.join(tmpdir, "docs", "releases", "V5.0.0", "management_release_approval.json")
            base_seams = {
                "accepted_issues_fetcher": self._sample_accepted_fetcher,
                "open_issues_fetcher": self._sample_open_issues,
                "governance_checker": lambda _r, _s: "PASS (exit 0)",
                "weekly_overdue_checker": lambda _r: {"code_review": True},
                "review_deviations_collector": lambda _r: [],
            }
            good_rat = "PO accepts V5.0.0 candidate after reviewing all open deferred backlog items for V5.0.1."

            # 1. Non-Erledigt commit inside target range (HEAD contains ATT-10002) -> exit 1, 0 files written
            ok_unacc, _, msg_unacc = record_release_approval("V5.0.0", head_sha, "Rainer Blind (PO)", "APPROVED", good_rat, from_ref="V4.9.41", repo_root=tmpdir, **base_seams)
            self.assertFalse(ok_unacc)
            self.assertIn("check-release-acceptance", msg_unacc)
            self.assertFalse(os.path.exists(md_expected))

            # 2. Failed candidate governance -> exit 1
            ok_gov, _, _ = record_release_approval("V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", good_rat, from_ref="V4.9.41", repo_root=tmpdir, **{**base_seams, "governance_checker": lambda _r, _s: "FAIL (exit 1)"})
            self.assertFalse(ok_gov)
            self.assertFalse(os.path.exists(md_expected))

            # 3. Missing SYS.5 when --require-sys5 active, and failing verification_summary when --require-verification-summary active
            ok_s5, _, msg_s5 = record_release_approval("V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", good_rat, from_ref="V4.9.41", require_sys5=True, repo_root=tmpdir, **base_seams)
            self.assertFalse(ok_s5)
            self.assertIn("SYS.5", msg_s5)
            ok_vs, _, msg_vs = record_release_approval("V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", good_rat, from_ref="V4.9.41", require_verification_summary=True, repo_root=tmpdir, **base_seams)
            self.assertFalse(ok_vs)
            self.assertIn("verification_summary", msg_vs)
            self.assertFalse(os.path.exists(md_expected))

            # 4. Non-human approvers and short/placeholder rationales rejected
            for bad_app in ("agent1", "coordinator", "Claude", "Gemini 4 Neon", "Pending PO Sign-Off", ""):
                ok_a, _, _ = record_release_approval("V5.0.0", cand_sha, bad_app, "APPROVED", good_rat, from_ref="V4.9.41", repo_root=tmpdir, **base_seams)
                self.assertFalse(ok_a, f"Expected non-human approver rejection for {bad_app!r}")
            for bad_rat in ("", "too short", "TBD release waiver rationale for V5.0.0", "Approved with <placeholder> rationale"):
                ok_r, _, _ = record_release_approval("V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", bad_rat, from_ref="V4.9.41", repo_root=tmpdir, **base_seams)
                self.assertFalse(ok_r, f"Expected rationale rejection for {bad_rat!r}")
            self.assertFalse(os.path.exists(md_expected))

            # 5. Valid APPROVED with @FILE rationale and --release V5.0.0__273 co-locates in docs/releases/V5.0.0/
            rat_file = os.path.join(tmpdir, "rationale.txt")
            with open(rat_file, "w", encoding="utf-8") as rf:
                rf.write(good_rat)
            ok_pass, rep_pass, msg_pass = record_release_approval(
                "V5.0.0__273", cand_sha, "Rainer Blind (PO)", "APPROVED", f"@{rat_file}",
                from_ref="V4.9.41", require_sys5=True, require_verification_summary=True, repo_root=tmpdir,
                sys5_collector=lambda _r, _t: {"available": True, "path": "docs/releases/V5.0.0/sys_verification_record.md", "deviations": []},
                verification_gate_checker=lambda _r, _t: (True, ["PASS (READY FOR RELEASE)"]),
                **base_seams,
            )
            self.assertTrue(ok_pass, msg_pass)
            self.assertTrue(os.path.isfile(md_expected))
            self.assertTrue(os.path.isfile(json_expected))
            with open(json_expected, "r", encoding="utf-8") as jf:
                data = json.load(jf)
            self.assertEqual(data["release_tag"], "V5.0.0__273")
            self.assertEqual(data["dossier_tag"], "V5.0.0")
            self.assertEqual(data["included_scope"]["accepted_sp"], 5.0)
            self.assertEqual(data["approver"], "Rainer Blind (PO)")
            self.assertEqual(data["rationale"], good_rat)
            self.assertFalse(data["jira_actions"]["queue_447_mutated"])
            with open(md_expected, "r", encoding="utf-8") as mf:
                md_text = mf.read()
            self.assertIn("Rainer Blind (PO)", md_text)
            self.assertIn("ATT-20002", md_text)
            self.assertIn("code_review", md_text)

            # 6. CLI dispatch round-trip (pass + --json failure includes error message & hard_failures)
            import io
            from contextlib import redirect_stderr
            with patch("tools.baseline_manager.record_release_approval", return_value=(True, {"decision": "APPROVED"}, "RECORDED")):
                rc_cli = baseline_main([
                    "--repo-root", tmpdir, "record-release-approval", "--release", "V5.0.0",
                    "--target-ref", cand_sha, "--approver", "Rainer Blind (PO)",
                    "--decision", "APPROVED", "--rationale", good_rat, "--json",
                ])
                self.assertEqual(rc_cli, 0)

            err_buf = io.StringIO()
            with patch("tools.baseline_manager.record_release_approval", return_value=(False, {"hard_gates": {"all_required_passed": False}}, "ERROR: hard gate failed")):
                with redirect_stderr(err_buf):
                    rc_fail_json = baseline_main([
                        "--repo-root", tmpdir, "record-release-approval", "--release", "V5.0.0",
                        "--target-ref", cand_sha, "--approver", "Rainer Blind (PO)",
                        "--decision", "APPROVED", "--rationale", good_rat, "--json",
                    ])
            self.assertEqual(rc_fail_json, 1)
            err_json = json.loads(err_buf.getvalue())
            self.assertEqual(err_json["error"], "ERROR: hard gate failed")
            self.assertFalse(err_json["hard_gates"]["all_required_passed"])

            # Bounce 1/5 Finding 1: REJECTED against failing hard gates MUST truthfully record all_required_passed=False & hard_failures
            ok_rej_fail, rep_rej_fail, _ = record_release_approval(
                "V5.0.0", head_sha, "Rainer Blind (PO)", "REJECTED",
                "Rejecting candidate because unaccepted ticket ATT-10002 is still open in range.",
                from_ref="V4.9.41", require_sys5=True, repo_root=tmpdir, **base_seams,
            )
            self.assertTrue(ok_rej_fail)
            self.assertFalse(rep_rej_fail["hard_gates"]["all_required_passed"])
            self.assertGreaterEqual(len(rep_rej_fail["hard_gates"]["hard_failures"]), 2)
            with open(json_expected, "r", encoding="utf-8") as jf:
                rej_disk = json.load(jf)
            self.assertFalse(rej_disk["hard_gates"]["all_required_passed"])
            self.assertEqual(rej_disk["decision"], "REJECTED")

    @tst("TST-PRO-163.3")
    def test_tst_pro_163_3_447_non_disruption_strict_cutline_and_two_phase_truthfulness(self):
        """TST-PRO-163.3 / ATT-10381: 447 untouched, pre-flight cutline guard, comment dedup, REJECTED non-advance & truthful two-phase failure handling."""
        with tempfile.TemporaryDirectory() as tmpdir:
            cand_sha, _ = self._build_candidate_repo(tmpdir)
            md_path = os.path.join(tmpdir, "docs", "releases", "V5.0.0", "management_release_approval.md")
            json_path = os.path.join(tmpdir, "docs", "releases", "V5.0.0", "management_release_approval.json")
            base_seams = {
                "accepted_issues_fetcher": self._sample_accepted_fetcher,
                "open_issues_fetcher": self._sample_open_issues,
                "governance_checker": lambda _r, _s: "PASS (exit 0)",
                "weekly_overdue_checker": lambda _r: {},
                "review_deviations_collector": lambda _r: [],
            }
            rat = "Formal PO release cut-off approval deferring remaining 447 queue to V5.0.1."

            # 1. Pre-flight refusal when --advance-cutline is inside protected 447 (zero files written!)
            ok_447, _, msg_447 = record_release_approval("V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", rat, from_ref="V4.9.41", advance_cutline="ATT-20002", repo_root=tmpdir, **base_seams)
            self.assertFalse(ok_447)
            self.assertIn("Rule 9.1", msg_447)
            self.assertFalse(os.path.exists(md_path))

            # 2. Pre-flight refusal when --advance-cutline is missing from open issues
            ok_miss, _, _ = record_release_approval("V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", rat, from_ref="V4.9.41", advance_cutline="ATT-99999", repo_root=tmpdir, **base_seams)
            self.assertFalse(ok_miss)
            self.assertFalse(os.path.exists(md_path))

            # 3. Same key for --release-ticket & --advance-cutline deduplicates to strictly 1 comment; 447 never mutated
            ranks, comments = [], []
            with patch("tools.jira_util.move_issues_to_sprint_guarded") as mock_move, patch("tools.jira_util.transition_issue") as mock_trans:
                ok_dedup, rep_dedup, msg_dedup = record_release_approval(
                    "V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", rat, from_ref="V4.9.41",
                    release_ticket="ATT-5314", advance_cutline="ATT-5314", repo_root=tmpdir,
                    rank_fn=lambda m, b: ranks.append((m, b)), comment_fn=lambda k, body, r: comments.append((k, body, r)),
                    **base_seams,
                )
                self.assertTrue(ok_dedup, msg_dedup)
                mock_move.assert_not_called()
                mock_trans.assert_not_called()
            self.assertEqual(ranks, [("ATT-5314", "ATT-20005")])
            self.assertEqual(len(comments), 1)
            self.assertEqual(comments[0][0], "ATT-5314")
            self.assertTrue(rep_dedup["jira_actions"]["cutline_advanced"])
            self.assertEqual(rep_dedup["jira_actions"]["commented_tickets"], ["ATT-5314"])
            self.assertFalse(rep_dedup["jira_actions"]["queue_447_mutated"])

            # 4. Distinct --release-ticket and --advance-cutline post 2 structured comments
            comments_two = []
            ok_two, rep_two, _ = record_release_approval(
                "V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", rat, from_ref="V4.9.41",
                release_ticket="ATT-1191", advance_cutline="ATT-5314", repo_root=tmpdir,
                rank_fn=lambda _m, _b: None, comment_fn=lambda k, body, _r: comments_two.append(k), **base_seams,
            )
            self.assertTrue(ok_two)
            self.assertEqual(comments_two, ["ATT-1191", "ATT-5314"])
            self.assertEqual(rep_two["jira_actions"]["commented_tickets"], ["ATT-1191", "ATT-5314"])

            # 5. Two-phase truthfulness: rank RuntimeError -> exit 1 & disk JSON/MD truthfully records cutline_advanced=False
            ok_rf, _, msg_rf = record_release_approval(
                "V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", rat, from_ref="V4.9.41",
                release_ticket="ATT-5314", advance_cutline="ATT-5314", repo_root=tmpdir,
                rank_fn=lambda _m, _b: (_ for _ in ()).throw(RuntimeError("HTTP 403 rank denied")),
                comment_fn=lambda _k, _b, _r: None, **base_seams,
            )
            self.assertFalse(ok_rf)
            self.assertIn(md_path, msg_rf)
            with open(json_path, "r", encoding="utf-8") as jf:
                disk_rf = json.load(jf)
            self.assertFalse(disk_rf["jira_actions"]["cutline_advanced"])
            self.assertEqual(disk_rf["jira_actions"]["commented_tickets"], [])
            self.assertTrue(disk_rf["jira_actions"]["jira_errors"])

            # 6. Two-phase truthfulness: comment SystemExit(1) after rank success -> exit 1, cutline_advanced=True, commented_tickets=[]
            ok_cf, _, _ = record_release_approval(
                "V5.0.0", cand_sha, "Rainer Blind (PO)", "APPROVED", rat, from_ref="V4.9.41",
                release_ticket="ATT-5314", advance_cutline="ATT-5314", repo_root=tmpdir,
                rank_fn=lambda _m, _b: None, comment_fn=lambda _k, _b, _r: (_ for _ in ()).throw(SystemExit(1)), **base_seams,
            )
            self.assertFalse(ok_cf)
            with open(json_path, "r", encoding="utf-8") as jf:
                disk_cf = json.load(jf)
            self.assertTrue(disk_cf["jira_actions"]["cutline_advanced"])
            self.assertEqual(disk_cf["jira_actions"]["commented_tickets"], [])

            # 7. REJECTED never advances cut-line and only comments on --release-ticket
            rej_ranks, rej_comments = [], []
            ok_rej, rep_rej, _ = record_release_approval(
                "V5.0.0", cand_sha, "Rainer Blind (PO)", "REJECTED", "Rejecting candidate pending extra Pixel 10 BLE soak verification.",
                from_ref="V4.9.41", release_ticket="ATT-1191", advance_cutline="ATT-5314", repo_root=tmpdir,
                rank_fn=lambda m, b: rej_ranks.append((m, b)), comment_fn=lambda k, _b, _r: rej_comments.append(k), **base_seams,
            )
            self.assertTrue(ok_rej)
            self.assertEqual(rej_ranks, [])
            self.assertEqual(rej_comments, ["ATT-1191"])
            self.assertFalse(rep_rej["jira_actions"]["cutline_advanced"])

    @tst("TST-PRO-163.4")
    def test_tst_pro_163_4_release_governance_docs_and_rule_8_10_contract(self):
        """TST-PRO-163.4 / ATT-10381: Release skill, release_plan, cm_plan & docs/releases/{README,TEMPLATE}.md codify SPL.2 approval with 0 new tools/*.py."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        checks = {
            os.path.join(".agents", "skills", "release-manager", "SKILL.md"): ("prepare-release-approval", "record-release-approval", "management_release_approval.md", "REQ-PRO-163", "TARGET_REF"),
            os.path.join("docs", "management", "release_plan.md"): ("REQ-PRO-163", "management_release_approval.md", "Strictly Non-Waivable", "Management-Waivable", "ATT-5314"),
            os.path.join("docs", "management", "cm_plan.md"): ("REQ-PRO-163", "management_release_approval.md", "TARGET_REF", "prepare-release-approval"),
            os.path.join("docs", "releases", "README.md"): ("REQ-PRO-163", "management_release_approval.md", "prepare-release-approval", "record-release-approval"),
            os.path.join("docs", "releases", "TEMPLATE.md"): ("REQ-PRO-163", "management_release_approval.md", "SPL.2 Management Release Approval"),
        }
        for rel, tokens in checks.items():
            with open(os.path.join(repo_root, rel), "r", encoding="utf-8") as f:
                txt = f.read()
            for tok in tokens:
                self.assertIn(tok, txt, f"{rel} missing expected SPL.2 token '{tok}'")


class TestDualFlavorReleaseAndDailyTooling(unittest.TestCase):
    """TST-PRO-168 / REQ-PRO-168 / ATT-10385: Flavor-qualified play defaults & dual Play AAB + Open Source APK release staging."""

    @tst("TST-PRO-168.1")
    def test_tst_pro_168_1_archive_apk_and_beta_bundle_play_flavor_defaults_and_fallbacks(self):
        """TST-PRO-168.1 / ATT-10385: archive_schicht_apk & stage_beta_bundle default to playDebug/playRelease with legacy mirror fallback."""
        import zipfile
        from baseline_manager import archive_schicht_apk, stage_beta_bundle

        with tempfile.TemporaryDirectory() as tmpdir, tempfile.TemporaryDirectory() as cache_dir:
            repo_dir = os.path.join(tmpdir, "repo")
            os.makedirs(os.path.join(repo_dir, "app"), exist_ok=True)
            _init_temp_git_repo(repo_dir)
            with open(os.path.join(repo_dir, "app", "build.gradle"), "w", encoding="utf-8") as f:
                f.write('defaultConfig {\n    versionName = "5.0.0-dev"\n    versionCode = 274\n}\n')

            # 1. archive_schicht_apk defaults to app/build/outputs/apk/play/debug/app-play-debug.apk
            play_apk = os.path.join(repo_dir, "app", "build", "outputs", "apk", "play", "debug", "app-play-debug.apk")
            os.makedirs(os.path.dirname(play_apk), exist_ok=True)
            with open(play_apk, "wb") as f:
                f.write(b"PK\x03\x04play-debug-apk")

            ok_play, rep_play, msg_play = archive_schicht_apk(
                schicht="2026-12-14_01_Früh",
                commit_sha="develop",
                cache_dir=cache_dir,
                repo_root=repo_dir,
            )
            self.assertTrue(ok_play, msg_play)
            self.assertTrue(os.path.isfile(rep_play["apk_path"]))

            # 2. Fallback to legacy mirrored path when play-qualified APK is absent
            os.unlink(play_apk)
            legacy_apk = os.path.join(repo_dir, "app", "build", "outputs", "apk", "debug", "app-debug.apk")
            os.makedirs(os.path.dirname(legacy_apk), exist_ok=True)
            with open(legacy_apk, "wb") as f:
                f.write(b"PK\x03\x04legacy-mirror-apk")
            ok_leg, _, msg_leg = archive_schicht_apk(
                schicht="2026-12-14_01_Früh",
                commit_sha="develop",
                cache_dir=cache_dir,
                repo_root=repo_dir,
            )
            self.assertTrue(ok_leg, msg_leg)

            # 3. Explicit missing APK path fails closed even if legacy exists
            ok_miss, _, _ = archive_schicht_apk(
                apk_path="app/build/outputs/apk/custom/missing.apk",
                schicht="2026-12-14_01_Früh",
                commit_sha="develop",
                cache_dir=cache_dir,
                repo_root=repo_dir,
            )
            self.assertFalse(ok_miss)

            # 4. stage_beta_bundle invokes :app:bundlePlayRelease and reads playRelease outputs natively
            beta_repo = os.path.join(tmpdir, "beta_repo")
            beta_cache = os.path.join(tmpdir, "beta_cache")
            os.makedirs(beta_repo, exist_ok=True)
            TestWeeklyBetaReleaseHelpers._init_beta_repo(self, beta_repo, version_code=275)
            TestWeeklyBetaReleaseHelpers._seed_beta_local_configs(self, beta_repo, commit_tracked=True)
            subprocess.check_call(["git", "checkout", "-B", "develop"], cwd=beta_repo, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.check_call(["git", "config", "user.name", "Test Bot"], cwd=beta_repo)
            subprocess.check_call(["git", "config", "user.email", "bot@example.com"], cwd=beta_repo)

            seen_cmds = []

            def _play_beta_build(cmd, cwd):
                seen_cmds.append(list(cmd))
                aab_out = os.path.join(cwd, "app", "build", "outputs", "bundle", "playRelease", "app-play-release.aab")
                map_out = os.path.join(cwd, "app", "build", "outputs", "mapping", "playRelease", "mapping.txt")
                os.makedirs(os.path.dirname(aab_out), exist_ok=True)
                os.makedirs(os.path.dirname(map_out), exist_ok=True)
                with zipfile.ZipFile(aab_out, "w") as zf:
                    zf.writestr("BundleConfig.pb", b"play-bundle")
                    zf.writestr("META-INF/ATRAININ.SF", b"sf")
                    zf.writestr("META-INF/ATRAININ.RSA", b"rsa")
                with open(map_out, "w", encoding="utf-8") as mf:
                    mf.write("com.atrainingtracker.Main -> a.b.c:\n")
                return subprocess.CompletedProcess(cmd, 0, stdout="BUILD SUCCESSFUL", stderr="")

            ok_beta, rep_beta, msg_beta = stage_beta_bundle(
                schicht_name="2026-12-14_01_Früh",
                ticket_key="ATT-10385",
                release_date="2026-12-14",
                cache_dir=beta_cache,
                repo_root=beta_repo,
                build_runner=_play_beta_build,
                secrets_checker=lambda _: (True, "clean"),
            )
            self.assertTrue(ok_beta, msg_beta)
            self.assertIn(":app:bundlePlayRelease", seen_cmds[0])
            self.assertTrue(rep_beta["signature_verified"])
            self.assertTrue(os.path.isfile(rep_beta["aab_path"]))

    @tst("TST-PRO-168.2")
    def test_tst_pro_168_2_stage_release_artifacts_dual_play_aab_and_opensource_apk_and_guards(self):
        """TST-PRO-168.2 / ATT-10385: stage_release_artifacts builds/verifies dual Play AAB + Open Source APK, writes .sha256 & manifest section, and fails closed on bad inputs."""
        import zipfile
        from baseline_manager import stage_release_artifacts

        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            os.makedirs(os.path.join(tmpdir, "docs", "management"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "test_evidence"), exist_ok=True)
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write("| [Core](requirements/req.md) | Scope | `PRO` | 1 | 1 | 0 | 0 |\n**Total Living Requirements**: 1 across 1 shards.\n")
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write("| [Core](tests/tst.md) | Scope | `PRO` | 1 | 1 | 0 | 0 |\n**Total Living Tests**: 1 across 1 shards.\n")
            with open(os.path.join(tmpdir, "docs", "engineering", "test_evidence", "V5.0.0.md"), "w", encoding="utf-8") as f:
                f.write("# Release Evidence\n**Overall Test Result**: **PASS**\n")

            # Reject -dev version
            ok_dev, _, msg_dev = stage_release_artifacts(version="5.0.0-dev", dry_run=True, repo_root=tmpdir)
            self.assertFalse(ok_dev)
            self.assertIn("-dev", msg_dev)

            # Dry-run succeeds with dual artifact plan
            ok_dry, dry_rep, _ = stage_release_artifacts(version="5.0.0", tag="V5.0.0", dry_run=True, repo_root=tmpdir)
            self.assertTrue(ok_dry)
            self.assertEqual(dry_rep["gradle_cmd"], ["./gradlew", ":app:bundlePlayRelease", ":app:assembleOpensourceRelease"])
            self.assertEqual(dry_rep["opensource_apk"]["filename"], "aTrainingTracker-v5.0.0-opensource.apk")

            seen_cmds = []

            def _dual_build(cmd, cwd):
                seen_cmds.append(list(cmd))
                aab_p = os.path.join(cwd, "app", "build", "outputs", "bundle", "playRelease", "app-play-release.aab")
                map_p = os.path.join(cwd, "app", "build", "outputs", "mapping", "playRelease", "mapping.txt")
                apk_p = os.path.join(cwd, "app", "build", "outputs", "apk", "opensource", "release", "app-opensource-release.apk")
                bc_p = os.path.join(cwd, "app", "build", "generated", "source", "buildConfig", "opensource", "release", "com", "atrainingtracker", "BuildConfig.java")
                for p in (aab_p, map_p, apk_p, bc_p):
                    os.makedirs(os.path.dirname(p), exist_ok=True)
                with zipfile.ZipFile(aab_p, "w") as zf:
                    zf.writestr("BundleConfig.pb", b"play-aab")
                    zf.writestr("META-INF/ATRAININ.SF", b"sf")
                    zf.writestr("META-INF/ATRAININ.RSA", b"rsa")
                with open(map_p, "w", encoding="utf-8") as f:
                    f.write("com.atrainingtracker.Main -> a.b.c:\n")
                with zipfile.ZipFile(apk_p, "w") as zf:
                    zf.writestr("AndroidManifest.xml", "com.atrainingtracker.opensource".encode("utf-16-le"))
                with open(bc_p, "w", encoding="utf-8") as f:
                    f.write('public final class BuildConfig { public static final boolean IS_OPEN_SOURCE_BUILD = true; }\n')
                return subprocess.CompletedProcess(cmd, 0, stdout="BUILD SUCCESSFUL", stderr="")

            def _apksigner_ok(cmd):
                return subprocess.CompletedProcess(cmd, 0, stdout="Verifies\nVerified using v2 scheme (APK Signature Scheme v2): true\nNumber of signers: 1\n", stderr="")

            ok_pass, rep, msg_pass = stage_release_artifacts(
                version="5.0.0",
                tag="V5.0.0",
                repo_root=tmpdir,
                build_runner=_dual_build,
                apksigner_runner=_apksigner_ok,
                apk_metadata_inspector=lambda _apk, _r: {"application_id": "com.atrainingtracker.opensource", "is_open_source_build": True},
            )
            self.assertTrue(ok_pass, msg_pass)
            self.assertEqual(seen_cmds[0], ["./gradlew", ":app:bundlePlayRelease", ":app:assembleOpensourceRelease"])
            self.assertTrue(os.path.isfile(rep["play_aab"]["path"]))
            self.assertTrue(os.path.isfile(rep["play_mapping"]["path"]))
            self.assertTrue(os.path.isfile(rep["opensource_apk"]["path"]))
            self.assertTrue(os.path.isfile(rep["opensource_apk"]["sha256_path"]))
            with open(rep["opensource_apk"]["sha256_path"], "r", encoding="utf-8") as sf:
                sha_line = sf.read().strip()
            self.assertEqual(sha_line, f"{rep['opensource_apk']['sha256']}  aTrainingTracker-v5.0.0-opensource.apk")
            self.assertIn("com.atrainingtracker.opensource", rep["jira_summary_comment"])
            self.assertIn("app-play-release.aab", rep["jira_summary_comment"])

            # Verify generate_baseline_manifest surfaces Dual-Flavor Release Artifacts automatically
            ok_man, man_path, msg_man = generate_baseline_manifest(
                "V5.0.0", target_ref="HEAD", governance_status="PASS (exit 0)", repo_root=tmpdir
            )
            self.assertTrue(ok_man, msg_man)
            with open(man_path, "r", encoding="utf-8") as mf:
                man_txt = mf.read()
            self.assertIn("Dual-Flavor Release Artifacts", man_txt)
            self.assertIn("aTrainingTracker-v5.0.0-opensource.apk", man_txt)
            self.assertIn(rep["opensource_apk"]["sha256"], man_txt)

            # Fail closed on apksigner failure
            ok_bad_sig, _, msg_bad_sig = stage_release_artifacts(
                version="5.0.0", tag="V5.0.0", skip_build=True, repo_root=tmpdir,
                apksigner_runner=lambda cmd: subprocess.CompletedProcess(cmd, 1, stdout="", stderr="DOES NOT VERIFY"),
                apk_metadata_inspector=lambda _apk, _r: {"application_id": "com.atrainingtracker.opensource", "is_open_source_build": True},
            )
            self.assertFalse(ok_bad_sig)
            self.assertIn("apksigner", msg_bad_sig)

            # Fail closed on wrong applicationId
            ok_bad_id, _, msg_bad_id = stage_release_artifacts(
                version="5.0.0", tag="V5.0.0", skip_build=True, repo_root=tmpdir,
                apksigner_runner=_apksigner_ok,
                apk_metadata_inspector=lambda _apk, _r: {"application_id": "com.atrainingtracker", "is_open_source_build": True},
            )
            self.assertFalse(ok_bad_id)
            self.assertIn("applicationId", msg_bad_id)

            # Fail closed on IS_OPEN_SOURCE_BUILD != true
            ok_bad_flag, _, msg_bad_flag = stage_release_artifacts(
                version="5.0.0", tag="V5.0.0", skip_build=True, repo_root=tmpdir,
                apksigner_runner=_apksigner_ok,
                apk_metadata_inspector=lambda _apk, _r: {"application_id": "com.atrainingtracker.opensource", "is_open_source_build": False},
            )
            self.assertFalse(ok_bad_flag)
            self.assertIn("IS_OPEN_SOURCE_BUILD", msg_bad_flag)

    @tst("TST-PRO-168.4")
    def test_tst_pro_168_4_release_and_schicht_governance_flavor_contracts(self):
        """TST-PRO-168.4 / ATT-10385: Governance rules and release/sprint/orchestrator skills align on playDebug daily and dual Play AAB + Open Source APK releases."""
        repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        expected = {
            os.path.join(".agents", "skills", "release-manager", "SKILL.md"): (
                "stage-release-artifacts", ":app:bundlePlayRelease", ":app:assembleOpensourceRelease",
                "app-play-release.aab", "aTrainingTracker-v", "-opensource.apk", "com.atrainingtracker.opensource",
            ),
            os.path.join(".agents", "skills", "sprint-planner", "SKILL.md"): (
                ":app:assemblePlayDebug", "app/build/outputs/apk/play/debug/app-play-debug.apk",
            ),
            os.path.join(".agents", "skills", "schicht-orchestrator", "SKILL.md"): (
                ":app:assemblePlayDebug", "app/build/outputs/apk/play/debug/app-play-debug.apk",
            ),
            os.path.join(".agents", "rules", "aspice_governance.md"): (
                ":app:assemblePlayDebug", ":app:bundlePlayRelease",
            ),
        }
        for rel, tokens in expected.items():
            with open(os.path.join(repo_root, rel), "r", encoding="utf-8") as f:
                txt = f.read()
            for tok in tokens:
                self.assertIn(tok, txt, f"{rel} missing expected flavor token '{tok}'")

    def test_att_10517_manifest_records_failing_diagnostics_and_origin_lag_warning(self):
        """ATT-10517 AC2 & AC3: manifest.md embeds failing governance diagnostics on non-zero exit and warns on >50 commit origin/develop lag."""
        import io
        from contextlib import redirect_stderr

        env = _git_env()
        with tempfile.TemporaryDirectory() as root_tmp:
            bare_remote = os.path.join(root_tmp, "origin.git")
            tmpdir = os.path.join(root_tmp, "repo")
            os.makedirs(bare_remote)
            os.makedirs(tmpdir)
            subprocess.check_call(["git", "init", "--bare", "-b", "develop", bare_remote], env=env, stdout=subprocess.DEVNULL)
            _init_temp_git_repo(tmpdir)
            os.makedirs(os.path.join(tmpdir, "docs"), exist_ok=True)
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write("| Domain | Total | Verified | Implemented | Planned |\n| :--- | :---: | :---: | :---: | :---: |\n| **Total** | **10** | **8** | **2** | **0** |\n")
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write("| Domain | Total | Verified | Implemented | Planned |\n| :--- | :---: | :---: | :---: | :---: |\n| **Total** | **10** | **8** | **2** | **0** |\n")
            subprocess.check_call(["git", "add", "docs"], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-10517: seed living docs"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
            subprocess.check_call(["git", "remote", "add", "origin", bare_remote], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "push", "-u", "origin", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # Advance local develop by 51 commits without pushing (> 50 lag threshold)
            for i in range(51):
                p = os.path.join(tmpdir, f"step_{i}.txt")
                with open(p, "w", encoding="utf-8") as f:
                    f.write(f"s{i}\n")
                subprocess.check_call(["git", "add", f"step_{i}.txt"], cwd=tmpdir, env=env)
                subprocess.check_call(["git", "commit", "-m", f"ATT-10517: step {i}"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "sprint_2026-99.8.md"), "w", encoding="utf-8") as f:
                f.write("**Overall Test Result**: **PASS**\n")

            os.makedirs(os.path.join(tmpdir, "tools"), exist_ok=True)
            gov_stub = os.path.join(tmpdir, "tools", "verify_requirement_governance.py")
            with open(gov_stub, "w", encoding="utf-8") as f:
                f.write(
                    "import sys\n"
                    "print('PASS: Living docs OK')\n"
                    "print('ERROR: Commit deadbeef missing mandatory agent trailer(s): Reviewed-by:', file=sys.stderr)\n"
                    "print('ERROR: Engineering PNG docs/engineering/walkthroughs/img/x.png is 500.0 KB (> 250 KB cap)')\n"
                    "sys.exit(1)\n"
                )

            # Refuses by default with diagnostics surfaced in refusal message
            ok_refuse, _, msg_refuse = generate_baseline_manifest(
                "sprint/2026-99.8", target_ref="HEAD", repo_root=tmpdir
            )
            self.assertFalse(ok_refuse)
            self.assertIn("ERROR: Commit deadbeef", msg_refuse)

            # With allow_failed_governance=True, writes inline diagnostics + >50 lag warning into manifest.md
            stderr_buf = io.StringIO()
            with redirect_stderr(stderr_buf):
                ok_allow, man_path, msg_allow = generate_baseline_manifest(
                    "sprint/2026-99.8",
                    target_ref="HEAD",
                    repo_root=tmpdir,
                    allow_failed_governance=True,
                )
            self.assertTrue(ok_allow, msg_allow)
            with open(man_path, "r", encoding="utf-8") as f:
                man_txt = f.read()
            self.assertIn("`FAIL (exit 1)`", man_txt)
            self.assertIn("**Governance Failure Diagnostics**:", man_txt)
            self.assertIn("ERROR: Commit deadbeef missing mandatory agent trailer(s)", man_txt)
            self.assertIn("ERROR: Engineering PNG docs/engineering/walkthroughs/img/x.png", man_txt)
            self.assertIn("Remote Sync Lag (`origin/develop`)", man_txt)
            self.assertIn("51", man_txt)
            self.assertIn("51 > 50", stderr_buf.getvalue())


class TestBaselineManagerSys5Sync(unittest.TestCase):
    """ATT-10792 (Q51-05): REQ-PRO-170.3 / TST-PRO-170.3."""

    @tst("TST-PRO-170.3")
    def test_baseline_manager_check_release_acceptance_forwards_offline_flag(self):
        """TST-PRO-170.3 / ATT-10792: baseline_manager check-release-acceptance forwards --offline cleanly."""
        with tempfile.TemporaryDirectory() as tmpdir:
            with patch("tools.jira_util.check_release_acceptance", return_value=(True, {"passed": True, "blocked_tickets": []})) as mock_cra:
                rc = baseline_main(["--repo-root", tmpdir, "check-release-acceptance", "--from-ref", "V4.9.41", "--to-ref", "HEAD", "--offline", "--json"])
                self.assertEqual(rc, 0)
                mock_cra.assert_called_once_with(
                    from_ref="V4.9.41",
                    to_ref="HEAD",
                    repo_root=tmpdir,
                    role="coordinator",
                    print_output=False,
                    offline=True,
                )


class TestBaselineManagerFailManifestDisposition(unittest.TestCase):
    """ATT-10795 (C51-05): REQ-PRO-171.4 / TST-PRO-171.4 FAIL manifest disposition."""

    @tst("TST-PRO-171.4")
    def test_tst_pro_171_4_fail_manifest_disposition_validation_and_emission(self):
        """TST-PRO-171.4: Validate accepted-deviation:<KEY>/fixed-by:<sha>, emit in FAIL manifest, and backfill KW51 manifests."""
        for good in ("accepted-deviation:ATT-9882", "fixed-by:2D4D7241", "accepted-deviation:ATT-9882, fixed-by:1a2b3c4"):
            ok, norm, err = parse_governance_disposition(good)
            self.assertTrue(ok, f"Expected valid disposition for '{good}': {err}")
            self.assertTrue(norm)

        for bad in ("", "TBD", "N/A", "accepted-deviation:BAD", "fixed-by:123", "manual-waiver"):
            ok, _, _ = parse_governance_disposition(bad)
            self.assertFalse(ok, f"Expected invalid disposition rejection for '{bad}'")

        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            # Invalid disposition fails closed before writing manifest
            rc_bad = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-99.9",
                "--governance-status", "FAIL (exit 1)",
                "--allow-failed-governance", "--allow-missing-evidence",
                "--governance-disposition", "TBD",
            ])
            self.assertNotEqual(rc_bad, 0)
            self.assertFalse(
                os.path.exists(os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.9", "manifest.md"))
            )

            # Valid disposition is emitted explicitly in manifest.md
            rc_ok = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-99.9",
                "--governance-status", "FAIL (exit 1)",
                "--allow-failed-governance", "--allow-missing-evidence",
                "--governance-disposition", "accepted-deviation:ATT-9882",
            ])
            self.assertEqual(rc_ok, 0)
            man_path = os.path.join(tmpdir, "docs", "releases", "sprint_2026-99.9", "manifest.md")
            with open(man_path, "r", encoding="utf-8") as fh:
                man_txt = fh.read()
            self.assertIn("- **Governance Disposition**: `accepted-deviation:ATT-9882`", man_txt)
            self.assertIn("[disposition: accepted-deviation:ATT-9882]", man_txt)

            # set-manifest-disposition updates disposition cleanly
            ok_set, _, msg_set = set_manifest_disposition("sprint/2026-99.9", "fixed-by:abcdef1", repo_root=tmpdir)
            self.assertTrue(ok_set, msg_set)
            with open(man_path, "r", encoding="utf-8") as fh:
                self.assertIn("- **Governance Disposition**: `fixed-by:abcdef1`", fh.read())

        # Live KW51 FAIL manifests carry valid dispositions
        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        for spr_dir, expected_disp in (
            ("sprint_2026-12-19_02_Spät", "accepted-deviation:ATT-9882"),
            ("sprint_2026-12-19_03_Nacht", "accepted-deviation:ATT-9882"),
            ("sprint_2026-12-20_01_Früh", "accepted-deviation:ATT-9882"),
            ("sprint_2026-12-20_02_Spät", "fixed-by:2d4d7241"),
        ):
            p = os.path.join(live_root, "docs", "releases", spr_dir, "manifest.md")
            with open(p, "r", encoding="utf-8") as fh:
                txt = fh.read()
            self.assertIn(f"- **Governance Disposition**: `{expected_disp}`", txt, p)


class TestAtt10664Tier2StateAndWeeklyBaseline(unittest.TestCase):
    """ATT-10664 / REQ-PRO-177.2, .3, .5 / TST-PRO-177.2, .3, .5."""

    def _init_repo(self, tmpdir):
        env = _git_env()
        subprocess.check_call(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        os.makedirs(os.path.join(tmpdir, "app", "src"), exist_ok=True)
        os.makedirs(os.path.join(tmpdir, "docs"), exist_ok=True)
        with open(os.path.join(tmpdir, "app", "src", "A.kt"), "w", encoding="utf-8") as fh:
            fh.write("class A\n")
        with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as fh:
            fh.write("| **Total** | **10** | **10** | **0** | **0** |\n")
        with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as fh:
            fh.write("| **Total** | **10** | **10** | **0** | **0** |\n")
        subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
        subprocess.check_call(["git", "commit", "-m", "ATT-10001: base"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)
        return env

    @tst("TST-PRO-177.2")
    def test_record_tier2_pass_state_recency_rollover_exclusion_and_host_isolation(self):
        import datetime
        from tools import baseline_manager as bm

        with tempfile.TemporaryDirectory() as tmpdir, tempfile.TemporaryDirectory() as other_dir:
            env = self._init_repo(tmpdir)
            env_other = self._init_repo(other_dir)
            with open(os.path.join(other_dir, "app", "src", "Foreign.kt"), "w", encoding="utf-8") as fh:
                fh.write("class Foreign\n")
            subprocess.check_call(["git", "add", "."], cwd=other_dir, env=env_other)
            subprocess.check_call(["git", "commit", "-m", "ATT-99999: foreign"], cwd=other_dir, env=env_other, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            other_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=other_dir, text=True).strip()
            self.assertNotEqual(base_sha, other_sha)
            state_path = os.path.join(tmpdir, ".state", "tier2_state.json")

            # 1. record-tier2-pass writes atomic JSON; merge-safety preserves last_daily
            rc = baseline_main([
                "--repo-root", tmpdir, "record-tier2-pass",
                "--schicht", "2026-12-24_02_Spät", "--mode", "daily",
                "--sha", base_sha, "--state-file", state_path,
            ])
            self.assertEqual(rc, 0)
            self.assertTrue(os.path.isfile(state_path))
            ok_ms, _, _ = bm.record_tier2_pass(
                schicht="2026-12-24_03_Nacht", mode="merge-safety", target_ref=base_sha,
                state_file=state_path, repo_root=tmpdir, recorded_utc="2026-12-25T04:00:00Z",
            )
            self.assertTrue(ok_ms)

            # Add new app/ commit on sprint branch
            subprocess.check_call(["git", "checkout", "-b", "sprint/2026-12-25_01_Früh"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(tmpdir, "app", "src", "A.kt"), "w", encoding="utf-8") as fh:
                fh.write("class A { val x = 1 }\n")
            subprocess.check_call(["git", "add", "."], cwd=tmpdir, env=env)
            subprocess.check_call(["git", "commit", "-m", "ATT-10002: app change"], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL)

            # Rewrite daily timestamp cleanly for deterministic <=24h and >24h checks
            bm.record_tier2_pass(
                schicht="2026-12-24_02_Spät", mode="daily", target_ref=base_sha,
                state_file=state_path, repo_root=tmpdir, recorded_utc="2026-12-24T21:00:00Z",
            )
            now_within = datetime.datetime(2026, 12, 25, 14, 0, 0, tzinfo=datetime.timezone.utc)
            rep_ms = bm.check_tier2_mode("2026-12-25_01_Früh", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=now_within, state_file=state_path)
            self.assertEqual(rep_ms["mode"], bm.TIER2_MODE_MERGE_SAFETY)
            self.assertEqual(rep_ms["cumulative_base_ref"], base_sha)

            now_over = datetime.datetime(2026, 12, 26, 4, 0, 0, tzinfo=datetime.timezone.utc)
            rep_roll = bm.check_tier2_mode("2026-12-26_03_Nacht", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=now_over, state_file=state_path)
            self.assertEqual(rep_roll["mode"], bm.TIER2_MODE_DAILY)
            self.assertTrue(rep_roll["rollover"])
            self.assertEqual(rep_roll["cumulative_base_ref"], base_sha)

            # 2. exclude_baseline skips matching tier2_state.json entry (with or without sprint/)
            self.assertIsNone(bm.find_latest_daily_tier2_baseline(repo_root=tmpdir, exclude_baseline="sprint/2026-12-24_02_Spät", state_file=state_path))

            # 3. Foreign-repo SHA in state file is ignored cleanly
            foreign_state = os.path.join(tmpdir, ".state", "foreign_state.json")
            bm.record_tier2_pass(schicht="2026-12-24_02_Spät", mode="daily", target_ref=other_sha, state_file=foreign_state, repo_root=other_dir, recorded_utc="2026-12-24T21:00:00Z")
            self.assertIsNone(bm.find_latest_daily_tier2_baseline(repo_root=tmpdir, state_file=foreign_state))

            # 4. generate_baseline_manifest on temp repo must NOT pollute live host default tier2_state.json
            host_state = bm.get_default_tier2_state_path()
            host_before = open(host_state, "rb").read() if os.path.isfile(host_state) else None
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "weekly_2026_KW52.json"), "w", encoding="utf-8") as fh:
                json.dump({"unit_tests": {"total": 10, "passed": 10, "failures": 0, "errors": 0}}, fh)
            ok_man, man_path, msg_man = bm.generate_baseline_manifest(
                "weekly/2026-KW52", target_ref="HEAD", governance_status="PASS (exit 0)", repo_root=tmpdir,
            )
            self.assertTrue(ok_man, msg_man)
            host_after = open(host_state, "rb").read() if os.path.isfile(host_state) else None
            self.assertEqual(host_before, host_after, "Temp-repo manifest generation must not touch live host tier2_state.json")

            # 5. _parse_manifest_metadata derives weekly/ baseline and is_daily_tier2=True for weekly_* manifests
            meta = bm._parse_manifest_metadata(man_path, tmpdir)
            self.assertEqual(meta["baseline"], "weekly/2026-KW52")
            self.assertTrue(meta["is_daily_tier2"])

    @tst("TST-PRO-177.3")
    def test_weekly_baseline_tag_manifest_and_hyphen_to_underscore_evidence(self):
        from tools import baseline_manager as bm

        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_repo(tmpdir)
            ev_dir = os.path.join(tmpdir, "docs", "engineering", "test_evidence")
            os.makedirs(ev_dir, exist_ok=True)
            with open(os.path.join(ev_dir, "weekly_2026_KW52.json"), "w", encoding="utf-8") as fh:
                json.dump({"unit_tests": {"total": 120, "passed": 120, "failures": 0, "errors": 0}}, fh)
            with open(os.path.join(ev_dir, "weekly_2026_KW52.md"), "w", encoding="utf-8") as fh:
                fh.write("# Weekly Evidence\n")

            ok_tag, msg_tag = bm.create_annotated_tag("weekly/2026-KW52", target_ref="HEAD", message="Weekly baseline", repo_root=tmpdir)
            self.assertTrue(ok_tag, msg_tag)
            ok_man, man_path, msg_man = bm.generate_baseline_manifest(
                "weekly/2026-KW52", target_ref="weekly/2026-KW52", governance_status="PASS (exit 0)", repo_root=tmpdir,
            )
            self.assertTrue(ok_man, msg_man)
            self.assertTrue(man_path.endswith(os.path.join("docs", "releases", "weekly_2026-KW52", "manifest.md")))
            with open(man_path, "r", encoding="utf-8") as fh:
                txt = fh.read()
            self.assertIn("(Type: `weekly`, Git Tag Type: `tag`)", txt)
            self.assertIn("docs/engineering/test_evidence/weekly_2026_KW52.md", txt)

    @tst("TST-PRO-177.5")
    def test_governance_skills_and_schichtbetrieb_streamlined_cadence_contracts(self):
        from tools import verify_requirement_governance as vrg

        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        for rel, tokens in (
            (".agents/rules/aspice_governance.md", ("post-schicht-handoff", "record-tier2-pass", "weekly/YYYY-KWww", "risk_register_archive_2026.md")),
            (".agents/skills/schicht-orchestrator/SKILL.md", ("post-schicht-handoff", "record-tier2-pass", "weekly/YYYY-KWww")),
            (".agents/skills/sprint-planner/SKILL.md", ("post-schicht-handoff", "record-tier2-pass", "weekly/YYYY-KWww", "weekly_audit_", "Mandatory Per-Sprint Risk Review", "No Change / Risks Monitored & Stable")),
            ("docs/management/schichtbetrieb.md", ("**Status**: Approved", "**Approver**: Rainer Blind (PO)", "post-schicht-handoff", "record-tier2-pass", "weekly/YYYY-KWww")),
        ):
            with open(os.path.join(live_root, rel), "r", encoding="utf-8") as fh:
                txt = fh.read()
            for tok in tokens:
                self.assertIn(tok, txt, f"{rel} missing expected ATT-10664 token: {tok}")
        with open(os.path.join(live_root, "docs", "management", "schichtbetrieb.md"), "r", encoding="utf-8") as fh:
            sb_hdr = vrg.parse_work_product_header(fh.read())
        parsed_base = vrg.parse_last_approved_baseline(sb_hdr.get("last_approved_baseline"))
        parsed_tip = vrg.parse_working_tip_state(sb_hdr.get("working_tip_state"))
        self.assertIsNotNone(parsed_base, f"schichtbetrieb.md invalid Last-Approved-Baseline: {sb_hdr}")
        self.assertIsNotNone(parsed_tip, f"schichtbetrieb.md invalid Working-Tip-State: {sb_hdr}")
        if parsed_tip[1] is not None:
            self.assertTrue(
                vrg._sha_prefix_match(parsed_tip[1], parsed_base[1]),
                f"schichtbetrieb.md Working-Tip-State SHA {parsed_tip[1]} must match baseline {parsed_base[1]}",
            )

        # Offline behavioral check (ATT-11021 / Rule 8.10.3): accept both Clean and Reviewed (delta since <sha>), reject malformed values
        clean_hdr = vrg.parse_work_product_header("**Working-Tip-State**: Clean\n")
        self.assertEqual(vrg.parse_working_tip_state(clean_hdr.get("working_tip_state")), ("Clean", None))
        delta_hdr = vrg.parse_work_product_header("**Working-Tip-State**: Reviewed (delta since 5c891d1c)\n")
        self.assertEqual(vrg.parse_working_tip_state(delta_hdr.get("working_tip_state")), ("Reviewed", "5c891d1c"))
        for bad_line in (
            "**Working-Tip-State**: Reviewed\n",
            "**Working-Tip-State**: Reviewed (delta since notasha)\n",
            "**Working-Tip-State**: Reviewed (delta since 1234)\n",
            "**Working-Tip-State**: Unknown\n",
            "",
        ):
            bad_hdr = vrg.parse_work_product_header(bad_line)
            self.assertIsNone(vrg.parse_working_tip_state(bad_hdr.get("working_tip_state")), bad_line)


    @tst("TST-PRO-180.2")
    def test_resolve_governance_status_omits_vacuous_head_base_ref_by_default(self):
        """TST-PRO-180.2 / ATT-10278 (G-02): Default base_ref=None must not pass vacuous --base-ref HEAD."""
        with tempfile.TemporaryDirectory() as tmp:
            os.makedirs(os.path.join(tmp, "tools"), exist_ok=True)
            gov = os.path.join(tmp, "tools", "verify_requirement_governance.py")
            with open(gov, "w", encoding="utf-8") as fh:
                fh.write("import sys; print('OK')\n")
            with patch("tools.baseline_manager.subprocess.run") as mock_run:
                mock_run.return_value = subprocess.CompletedProcess(args=[], returncode=0, stdout="PASS\n", stderr="")
                st = _resolve_governance_status(tmp)
            self.assertEqual(st, "PASS (exit 0)")
            cmd = mock_run.call_args.args[0]
            self.assertNotIn("--base-ref", cmd)
            self.assertNotIn("HEAD", cmd)


class TestAtt10279AdbInstallTimeout(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.3: Ceremony 2 adb install -r passes bounded timeout= and handles TimeoutExpired."""

    @tst("TST-PRO-181.3")
    def test_archive_schicht_apk_adb_install_passes_timeout_and_handles_timeout_expired(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_dir = os.path.join(tmpdir, "repo")
            cache_dir = os.path.join(tmpdir, "cache")
            os.makedirs(repo_dir, exist_ok=True)
            _init_temp_git_repo(repo_dir)
            src_apk = os.path.join(tmpdir, "app-play-debug.apk")
            with open(src_apk, "wb") as fh:
                fh.write(b"PK\x03\x04apk")

            real_run = subprocess.run
            adb_timeouts = []

            def _timeout_adb_run(cmd, *args, **kwargs):
                if cmd and cmd[0] == "adb" and "install" in cmd:
                    adb_timeouts.append(kwargs.get("timeout"))
                    raise subprocess.TimeoutExpired(cmd=cmd, timeout=kwargs.get("timeout", 60))
                return real_run(cmd, *args, **kwargs)

            with patch("tools.baseline_manager._detect_attached_physical_serials", return_value=["66020DLCR002FL"]), \
                 patch("tools.baseline_manager.subprocess.run", side_effect=_timeout_adb_run):
                ok, rep, msg = archive_schicht_apk(
                    apk_path=src_apk,
                    schicht="2026-12-25_02_Spät",
                    commit_sha="38ae16f1",
                    cache_dir=cache_dir,
                    install_if_attached=True,
                    repo_root=repo_dir,
                )
            self.assertFalse(ok)
            self.assertEqual(adb_timeouts, [60])
            self.assertEqual(rep["install_status"], "timeout")
            self.assertIn("timed out", msg.lower())


class TestAtt10508ManifestLintTracking(unittest.TestCase):
    """ATT-10508 (Q50-10): Tier-2 manifest.md lint_status, lint_errors, lint_seconds and fail-closed lint gate."""

    def _seed_manifest_repo(self, tmpdir):
        _init_temp_git_repo(tmpdir)
        os.makedirs(os.path.join(tmpdir, "docs", "engineering", "test_evidence"), exist_ok=True)
        with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
            f.write("| **Total** | **10** | **10** | **0** | **0** |\n")
        with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
            f.write("| **Total** | **10** | **10** | **0** | **0** |\n")
        ev_json = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "sprint_2026-12-26_02_Spät.json")
        ev_md = os.path.join(tmpdir, "docs", "engineering", "test_evidence", "sprint_2026-12-26_02_Spät.md")
        with open(ev_json, "w", encoding="utf-8") as f:
            json.dump({"unit_tests": {"total": 120, "passed": 120, "failures": 0, "errors": 0}}, f)
        with open(ev_md, "w", encoding="utf-8") as f:
            f.write("# Test Evidence\n- **Overall Test Result**: **PASS**\n")
        return ev_json, ev_md

    def test_manifest_defaults_to_not_run_and_records_explicit_lint_flags(self):
        from tools.baseline_manager import _parse_manifest_metadata

        with tempfile.TemporaryDirectory() as tmpdir:
            self._seed_manifest_repo(tmpdir)

            # 1. Backwards compatibility: no lint flags & no XML -> NOT_RUN, 0, N/A
            rc_def = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
            ])
            self.assertEqual(rc_def, 0)
            man_path = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-26_02_Spät", "manifest.md")
            with open(man_path, "r", encoding="utf-8") as f:
                txt_def = f.read()
            self.assertIn("- **lint_status**: `NOT_RUN`", txt_def)
            self.assertIn("- **lint_errors**: `0`", txt_def)
            self.assertIn("- **lint_seconds**: `N/A`", txt_def)

            # 2. Explicit CLI flags (--lint-status PASS --lint-errors 0 --lint-seconds 37.25)
            rc_exp = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
                "--lint-status", "PASS",
                "--lint-errors", "0",
                "--lint-seconds", "37.25",
            ])
            self.assertEqual(rc_exp, 0)
            with open(man_path, "r", encoding="utf-8") as f:
                txt_exp = f.read()
            self.assertIn("- **lint_status**: `PASS`", txt_exp)
            self.assertIn("- **lint_errors**: `0`", txt_exp)
            self.assertIn("- **lint_seconds**: `37.25`", txt_exp)
            meta = _parse_manifest_metadata(man_path, tmpdir)
            self.assertEqual(meta["lint_status"], "PASS")
            self.assertEqual(meta["lint_errors"], 0)
            self.assertEqual(meta["lint_seconds"], 37.25)

            # 3. SKIPPED status works cleanly
            rc_skip = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "merge-safety",
                "--allow-missing-evidence",
                "--lint-status", "SKIPPED",
                "--lint-seconds", "0",
            ])
            self.assertEqual(rc_skip, 0)
            with open(man_path, "r", encoding="utf-8") as f:
                txt_skip = f.read()
            self.assertIn("- **lint_status**: `SKIPPED`", txt_skip)
            self.assertIn("- **lint_seconds**: `0.00`", txt_skip)

    def test_manifest_auto_parses_lint_xml_inherits_evidence_and_fails_closed_on_errors(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            ev_json, _ = self._seed_manifest_repo(tmpdir)
            reports_dir = os.path.join(tmpdir, "app", "build", "reports")
            os.makedirs(reports_dir, exist_ok=True)
            play_xml = os.path.join(reports_dir, "lint-results-playDebug.xml")

            # 1. Warning-only XML auto-parsed -> PASS, 0 errors
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6">\n'
                    '  <issue id="UnusedResources" severity="Warning" message="Unused string">\n'
                    '    <location file="src/main/res/values/strings.xml" line="10"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )
            rc_ok = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
            ])
            self.assertEqual(rc_ok, 0)
            man_path = os.path.join(tmpdir, "docs", "releases", "sprint_2026-12-26_02_Spät", "manifest.md")
            with open(man_path, "r", encoding="utf-8") as f:
                self.assertIn("- **lint_status**: `PASS`", f.read())

            # 2. Error/Fatal outside lint-baseline.xml -> non-zero exit & refuses manifest write
            os.remove(man_path)
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6">\n'
                    '  <issue id="NewApi" severity="Error" message="Requires API 34">\n'
                    '    <location file="src/main/java/com/example/Foo.kt" line="21"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )
            rc_fail = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
                "--lint-seconds", "19.4",
            ])
            self.assertNotEqual(rc_fail, 0)
            self.assertFalse(os.path.exists(man_path))

            # 3. --allow-failure emits manifest with FAIL status + Open Release Deviation
            rc_allow = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
                "--lint-seconds", "19.4",
                "--allow-failure",
            ])
            self.assertEqual(rc_allow, 0)
            with open(man_path, "r", encoding="utf-8") as f:
                txt_allow = f.read()
            self.assertIn("- **lint_status**: `FAIL`", txt_allow)
            self.assertIn("- **lint_errors**: `1`", txt_allow)
            self.assertIn("- **lint_seconds**: `19.40`", txt_allow)
            self.assertIn("Android Lint failed (lint_status=FAIL, lint_errors=1) [override: --allow-failure]", txt_allow)

            # 4. Inherit lint fields from test_evidence/*.json when XML absent (and fail closed if JSON shows FAIL)
            os.remove(play_xml)
            os.remove(man_path)
            with open(ev_json, "w", encoding="utf-8") as f:
                json.dump({
                    "unit_tests": {"total": 120, "passed": 120, "failures": 0, "errors": 0},
                    "lint_status": "FAIL",
                    "lint_errors": 3,
                    "lint_seconds": 28.1,
                }, f)
            rc_inh_fail = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
            ])
            self.assertNotEqual(rc_inh_fail, 0)
            self.assertFalse(os.path.exists(man_path))

            with open(ev_json, "w", encoding="utf-8") as f:
                json.dump({
                    "unit_tests": {"total": 120, "passed": 120, "failures": 0, "errors": 0},
                    "lint_status": "PASS",
                    "lint_errors": 0,
                    "lint_seconds": 28.1,
                }, f)
            rc_inh_ok = baseline_main([
                "--repo-root", tmpdir, "manifest", "sprint/2026-12-26_02_Spät",
                "--governance-status", "PASS (exit 0)",
                "--tier2-mode", "daily",
            ])
            self.assertEqual(rc_inh_ok, 0)
            with open(man_path, "r", encoding="utf-8") as f:
                txt_inh = f.read()
            self.assertIn("- **lint_status**: `PASS`", txt_inh)
            self.assertIn("- **lint_errors**: `0`", txt_inh)
            self.assertIn("- **lint_seconds**: `28.10`", txt_inh)

    def test_merge_safety_gate_ignores_stale_lint_xml_and_records_skipped(self):
        """ATT-10508 Bounce 1 (Finding 1): Merge-Safety Gate defaults lint_status=SKIPPED without auto-parsing stale lint-results-*.xml."""
        from tools import baseline_manager as bm

        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            os.makedirs(os.path.join(tmpdir, "docs"), exist_ok=True)
            with open(os.path.join(tmpdir, "docs", "requirements.md"), "w", encoding="utf-8") as f:
                f.write("| **Total** | **10** | **10** | **0** | **0** |\n")
            with open(os.path.join(tmpdir, "docs", "tests.md"), "w", encoding="utf-8") as f:
                f.write("| **Total** | **10** | **10** | **0** | **0** |\n")

            # Seed prior Daily Tier-2 state within 24h so --tier2-mode auto resolves to merge-safety
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            state_path = os.path.join(tmpdir, ".state", "tier2_state.json")
            bm.record_tier2_pass(
                schicht="2026-12-25_02_Spät",
                mode="daily",
                target_ref=base_sha,
                state_file=state_path,
                repo_root=tmpdir,
            )

            # Place a stale failing lint-results-playDebug.xml on disk
            reports_dir = os.path.join(tmpdir, "app", "build", "reports")
            os.makedirs(reports_dir, exist_ok=True)
            play_xml = os.path.join(reports_dir, "lint-results-playDebug.xml")
            with open(play_xml, "w", encoding="utf-8") as f:
                f.write(
                    '<?xml version="1.0" encoding="UTF-8"?>\n'
                    '<issues format="6">\n'
                    '  <issue id="NewApi" severity="Error" message="Stale error">\n'
                    '    <location file="src/main/java/com/example/Stale.kt" line="9"/>\n'
                    '  </issue>\n'
                    '</issues>\n'
                )

            # Both --tier2-mode auto (resolving merge-safety) and explicit --tier2-mode merge-safety must succeed with SKIPPED
            for mode_arg, schicht_name in (
                ("auto", "sprint/2026-12-26_01_Früh"),
                ("merge-safety", "sprint/2026-12-26_03_Nacht"),
            ):
                rc = baseline_main([
                    "--repo-root", tmpdir, "manifest", schicht_name,
                    "--governance-status", "PASS (exit 0)",
                    "--tier2-mode", mode_arg,
                    "--state-file", state_path,
                ])
                self.assertEqual(rc, 0, f"Merge-Safety Gate ({mode_arg}) must not fail on stale lint XML")
                man_path = os.path.join(
                    tmpdir, "docs", "releases", bm.sanitize_baseline_dirname(schicht_name), "manifest.md"
                )
                with open(man_path, "r", encoding="utf-8") as f:
                    txt = f.read()
                self.assertIn("- **lint_status**: `SKIPPED`", txt)
                self.assertIn("- **lint_errors**: `0`", txt)
                self.assertIn("- **lint_seconds**: `N/A`", txt)


class TestAtt10665AsyncPoAwayAndMilestoneStamping(unittest.TestCase):
    """ATT-10665 / TST-PRO-190.2-.4: baseline_manager po-away CLI, milestone stamp-baseline CLI & governance doc parity."""

    @tst("TST-PRO-190.2")
    def test_po_away_cli_set_status_clear_and_validation(self):
        import io
        from contextlib import redirect_stdout

        with tempfile.TemporaryDirectory() as tmpdir:
            sessions = os.path.join(tmpdir, "docs", "engineering", "reviews", "po_sessions.jsonl")
            # Invalid date range fails closed
            rc_bad = baseline_main([
                "--repo-root", tmpdir, "po-away", "set",
                "--start", "2027-01-10", "--end", "2027-01-01",
                "--po-sessions", sessions,
            ])
            self.assertEqual(rc_bad, 1)

            buf_set = io.StringIO()
            with redirect_stdout(buf_set):
                rc_set = baseline_main([
                    "--repo-root", tmpdir, "po-away", "set",
                    "--start", "2026-12-28", "--end", "2027-01-10",
                    "--note", "Ski trip", "--po-sessions", sessions, "--json",
                ])
            self.assertEqual(rc_set, 0)
            payload_set = json.loads(buf_set.getvalue())
            self.assertEqual(payload_set["status"], "PLANNED_ABSENCE")
            self.assertIsNone(payload_set["approver"])

            buf_st = io.StringIO()
            with redirect_stdout(buf_st):
                rc_st = baseline_main([
                    "--repo-root", tmpdir, "po-away", "status",
                    "--date", "2026-12-30", "--po-sessions", sessions, "--json",
                ])
            self.assertEqual(rc_st, 0)
            st_obj = json.loads(buf_st.getvalue())
            self.assertTrue(st_obj["active"])
            self.assertEqual(st_obj["status"], "PLANNED_ABSENCE")

            rc_clr = baseline_main([
                "--repo-root", tmpdir, "po-away", "clear",
                "--date", "2027-01-04", "--note", "Back early", "--po-sessions", sessions,
            ])
            self.assertEqual(rc_clr, 0)

            buf_after = io.StringIO()
            with redirect_stdout(buf_after):
                rc_after = baseline_main([
                    "--repo-root", tmpdir, "po-away", "status",
                    "--date", "2027-01-04", "--po-sessions", sessions, "--json",
                ])
            self.assertEqual(rc_after, 0)
            self.assertFalse(json.loads(buf_after.getvalue())["active"])

    @tst("TST-PRO-190.3")
    def test_baseline_manager_stamp_baseline_milestone_cli_and_guards(self):
        import io
        from contextlib import redirect_stdout

        with tempfile.TemporaryDirectory() as tmpdir:
            _init_temp_git_repo(tmpdir)
            env = dict(os.environ)
            env.update({
                "GIT_AUTHOR_NAME": "Rainer Blind", "GIT_AUTHOR_EMAIL": "rainer.blind@gmail.com",
                "GIT_COMMITTER_NAME": "Rainer Blind", "GIT_COMMITTER_EMAIL": "rainer.blind@gmail.com",
            })
            doc_rel = "docs/coding_standards.md"
            doc_abs = os.path.join(tmpdir, doc_rel)
            os.makedirs(os.path.dirname(doc_abs), exist_ok=True)
            with open(doc_abs, "w", encoding="utf-8") as fh:
                fh.write(
                    "# Coding Standards\n\n"
                    "**Document ID**: `DOC-STD-CODING`  \n"
                    "**Version**: 1.0.7  \n"
                    "**Status**: Reviewed  \n"
                    "**Approver**: Pending PO Sign-Off  \n\n"
                    "## Change History\n| Version |\n| :--- |\n| `1.0.7` |\n"
                )
            subprocess.run(["git", "add", doc_rel], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-10665: seed doc"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            base_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            trailer = f"Human-Approved: Rainer Blind (PO) 2026-12-30 baseline={base_sha}"
            sessions_rel = os.path.join("docs", "engineering", "reviews", "po_sessions.jsonl")
            sessions_abs = os.path.join(tmpdir, sessions_rel)
            os.makedirs(os.path.dirname(sessions_abs), exist_ok=True)
            row = {
                "schema_version": "1.0.0", "iso_week": "2026-KW53", "milestone": "V5.0.0-rc1",
                "status": "APPROVED", "approver": "Rainer Blind (PO)", "baseline_sha": base_sha,
                "minutes": 20.0, "human_approved_trailer": trailer, "deviation": None,
                "notes": "Milestone RC1", "recorded_at": "2026-12-30T10:00:00+00:00",
            }
            with open(sessions_abs, "w", encoding="utf-8") as fh:
                fh.write(json.dumps(row, sort_keys=True) + "\n")
            subprocess.run(["git", "add", sessions_rel], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", f"ATT-10665: milestone approval\n\n{trailer}"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)

            # Fails closed without --confirm-human-po and for agent1
            self.assertEqual(baseline_main([
                "--repo-root", tmpdir, "stamp-baseline", "--milestone", "V5.0.0-rc1",
                "--baseline-sha", base_sha, "--approver", "Rainer Blind (PO)", "--doc", doc_rel,
            ]), 1)
            self.assertEqual(baseline_main([
                "--repo-root", tmpdir, "stamp-baseline", "--milestone", "V5.0.0-rc1",
                "--baseline-sha", base_sha, "--approver", "Rainer Blind (PO)", "--doc", doc_rel,
                "--confirm-human-po", "--as", "agent1",
            ]), 1)

            buf = io.StringIO()
            with redirect_stdout(buf):
                rc_ok = baseline_main([
                    "--repo-root", tmpdir, "stamp-baseline", "--milestone", "V5.0.0-rc1",
                    "--baseline-sha", base_sha, "--approver", "Rainer Blind (PO)", "--doc", doc_rel,
                    "--confirm-human-po", "--as", "human", "--json",
                ])
            self.assertEqual(rc_ok, 0)
            self.assertEqual(json.loads(buf.getvalue())["count"], 1)
            with open(doc_abs, "r", encoding="utf-8") as fh:
                stamped = fh.read()
            self.assertIn(f"**Last-Approved-Baseline**: V5.0.0-rc1 @ {base_sha[:8]}", stamped)
            self.assertIn("**Working-Tip-State**: Clean", stamped)

    @tst("TST-PRO-190.4")
    def test_governance_and_management_docs_att_10665_parity(self):
        from tools import verify_requirement_governance as vrg

        live_root = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
        for rel, tokens in (
            (".agents/rules/aspice_governance.md", ("ATT-10665", "ASYNC_ACTIVE", "PO_AWAY", "PLANNED_ABSENCE", "po-away", "stamp-baseline")),
            ("docs/management/schichtbetrieb.md", ("ATT-10665", "ASYNC_ACTIVE", "PO_AWAY", "PLANNED_ABSENCE", "Last-Approved-Baseline")),
            ("docs/management/cm_plan.md", ("ATT-10665", "ASYNC_ACTIVE", "PO_AWAY", "PLANNED_ABSENCE", "stamp-baseline")),
        ):
            with open(os.path.join(live_root, rel), "r", encoding="utf-8") as fh:
                txt = fh.read()
            for tok in tokens:
                self.assertIn(tok, txt, f"{rel} missing ATT-10665 token: {tok}")
            hdr = vrg.parse_work_product_header(txt)
            self.assertIsNotNone(vrg.parse_last_approved_baseline(hdr.get("last_approved_baseline")))
            self.assertIsNotNone(vrg.parse_working_tip_state(hdr.get("working_tip_state")))


class TestATT11087DailyTier2SlowCorpusTrigger(unittest.TestCase):
    """ATT-11087 / TST-PRO-194.2: Automatic Daily Tier-2 slow-corpus replay trigger on cumulative odometry diffs."""

    SLOW_FQCN = "com.atrainingtracker.banalservice.replay.OfflineTelemetryCorpusSlowReplayTest"

    @tst("TST-PRO-194.2")
    def test_daily_tier2_triggers_slow_corpus_iff_daily_and_odometry_cumulative_diff(self):
        import datetime as dt
        import io
        from contextlib import redirect_stdout
        from tools.baseline_manager import determine_tier2_gate_mode, record_tier2_pass
        env = _git_env()
        with tempfile.TemporaryDirectory() as tmpdir:
            base_sha = _init_temp_git_repo(tmpdir)
            state_file = os.path.join(tmpdir, "tier2_state.json")
            self.assertTrue(record_tier2_pass("2026-12-30_02_Spät", mode="daily", target_ref=base_sha, state_file=state_file, repo_root=tmpdir, recorded_utc="2026-12-30T21:00:00Z")[0])
            run_git = lambda *args: subprocess.check_call(["git", *args], cwd=tmpdir, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            def _commit(rel, content, msg, mode="w"):
                full = os.path.join(tmpdir, rel)
                os.makedirs(os.path.dirname(full), exist_ok=True)
                with open(full, mode, encoding="utf-8") as fh:
                    fh.write(content)
                run_git("add", ".")
                run_git("commit", "-m", msg)

            # 1. 01_Früh (merge-safety) with odometry commit -> run_slow_corpus_replay=False
            run_git("checkout", "-b", "sprint/2026-12-31_01_Früh")
            odo_rel = "app/src/main/java/com/atrainingtracker/banalservice/odometry/PhoneCarriageClassifier.kt"
            _commit(odo_rel, "class PhoneCarriageClassifier\n", "ATT-11010: odometry tweak")

            t_frueh = dt.datetime(2026, 12, 31, 14, 0, 0, tzinfo=dt.timezone.utc)
            rep_ms = determine_tier2_gate_mode("2026-12-31_01_Früh", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_frueh, state_file=state_file)
            self.assertEqual((rep_ms["mode"], rep_ms["run_slow_corpus_replay"], rep_ms["daily_extra_android_suites"], rep_ms["cumulative_odometry_replay_files"]), ("merge-safety", False, [], [odo_rel]))

            # 2. Merge 01_Früh -> develop; docs-only 02_Spät & >24h rollover trigger slow corpus
            run_git("checkout", "develop")
            run_git("merge", "--no-ff", "sprint/2026-12-31_01_Früh", "-m", "Merge 01_Früh")
            run_git("checkout", "-b", "sprint/2026-12-31_02_Spät")
            _commit("README.md", "docs\n", "ATT-11087: docs only", mode="a")

            rep_daily = determine_tier2_gate_mode("2026-12-31_02_Spät", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_frueh, state_file=state_file)
            self.assertEqual((rep_daily["mode"], rep_daily["run_slow_corpus_replay"], rep_daily["daily_extra_android_suites"]), ("daily", True, [self.SLOW_FQCN]))
            t_roll = dt.datetime(2026, 12, 31, 23, 0, 0, tzinfo=dt.timezone.utc)
            rep_roll = determine_tier2_gate_mode("2026-12-31_03_Nacht", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_roll, state_file=state_file)
            self.assertEqual((rep_roll["mode"], rep_roll["run_slow_corpus_replay"], rep_roll["daily_extra_android_suites"]), ("daily", True, [self.SLOW_FQCN]))

            buf = io.StringIO()
            with redirect_stdout(buf):
                self.assertEqual(baseline_main(["--repo-root", tmpdir, "check-tier2-mode", "2026-12-31_02_Spät", "--state-file", state_file]), 0)
            self.assertIn("run_slow_corpus_replay=True", buf.getvalue())

            # 3. Reset daily baseline + non-odometry app/ edit -> run_slow_corpus_replay=False
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=tmpdir, text=True).strip()
            record_tier2_pass("2026-12-31_02_Spät", mode="daily", target_ref=head_sha, state_file=state_file, repo_root=tmpdir, recorded_utc="2026-12-31T21:00:00Z")
            _commit("app/src/main/java/com/demo/repositories/Repo.kt", "class Repo\n", "ATT-11099: non-odometry")
            rep_non = determine_tier2_gate_mode("2027-01-01_02_Spät", target_ref="HEAD", develop_ref="develop", repo_root=tmpdir, now_utc=t_roll, state_file=state_file)
            self.assertEqual((rep_non["mode"], rep_non["run_slow_corpus_replay"], rep_non["daily_extra_android_suites"]), ("daily", False, []))


class TestATT11007WeeklyCloseoutOrchestration(unittest.TestCase):
    """ATT-11007 / REQ-PRO-197.3 / TST-PRO-197.3: Composite Monday weekly-closeout CLI & idempotency."""

    @tst("TST-PRO-197.3")
    def test_weekly_closeout_executes_pipeline_idempotently_and_fails_closed(self):
        import io
        from contextlib import redirect_stdout
        from baseline_manager import run_weekly_closeout, main as baseline_main

        with tempfile.TemporaryDirectory() as tmpdir:
            subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=tmpdir, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Test User"], cwd=tmpdir, check=True, capture_output=True)
            os.makedirs(os.path.join(tmpdir, "docs", "engineering", "qa_audits"), exist_ok=True)
            os.makedirs(os.path.join(tmpdir, "docs", "releases"), exist_ok=True)
            with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as fh:
                fh.write("# synth\n")
            subprocess.run(["git", "add", "."], cwd=tmpdir, check=True, capture_output=True)
            subprocess.run(["git", "commit", "-m", "ATT-11007: init"], cwd=tmpdir, check=True, capture_output=True)

            # 1. --dry-run mutates nothing and succeeds via CLI
            buf = io.StringIO()
            with redirect_stdout(buf):
                rc = baseline_main(["--repo-root", tmpdir, "weekly-closeout", "--week", "2026-KW52", "--target", "develop", "--dry-run", "--json"])
            self.assertEqual(rc, 0)
            dry_rep = json.loads(buf.getvalue())
            self.assertTrue(dry_rep["dry_run"])
            self.assertEqual(dry_rep["steps"]["weekly_tag"]["status"], "DRY_RUN")
            self.assertEqual(subprocess.run(["git", "tag", "-l", "weekly/2026-KW52"], cwd=tmpdir, text=True, capture_output=True).stdout.strip(), "")

            # 2. Full run executes backfill -> qa_audit -> scorecard -> annotated weekly/2026-KW52 tag + manifest
            call_order = []

            def fake_backfill(wk, role="coordinator", repo_root="."):
                call_order.append(("backfill", wk))
                return {"iso_week": wk, "recorded_count": 8, "skipped_count": 13}

            def fake_qa(weekly, role="qa", repo_root=".", model="", vendor="", allow_detached=True):
                call_order.append(("qa_audit", weekly, role))
                qa_path = os.path.join(repo_root, "docs", "engineering", "qa_audits", "weekly_audit_2026_KW52.md")
                with open(qa_path, "w", encoding="utf-8") as qf:
                    qf.write("# Weekly QA Audit\n")
                return qa_path

            def fake_scorecard(iso_week, repo_root=".", ref="develop", role="coordinator", post_jira=False):
                call_order.append(("scorecard", iso_week, post_jira))
                return {"iso_week": iso_week, "schichten_completed": 21}

            def fake_manifest(baseline, target_ref="HEAD", repo_root=".", **_kw):
                call_order.append(("manifest", baseline, target_ref))
                m_dir = os.path.join(repo_root, "docs", "releases", "weekly_2026-KW52")
                os.makedirs(m_dir, exist_ok=True)
                m_path = os.path.join(m_dir, "manifest.md")
                with open(m_path, "w", encoding="utf-8") as mf:
                    mf.write("# Weekly Manifest\n")
                return True, m_path, "OK"

            ok1, rep1, _msg1 = run_weekly_closeout(
                iso_week="2026-KW52", target_ref="develop", repo_root=tmpdir, post_jira=True,
                metrics_backfill_fn=fake_backfill, qa_audit_fn=fake_qa,
                scorecard_fn=fake_scorecard, manifest_fn=fake_manifest,
            )
            self.assertTrue(ok1)
            self.assertEqual([c[0] for c in call_order], ["backfill", "qa_audit", "scorecard", "manifest"])
            self.assertEqual(rep1["steps"]["weekly_tag"]["status"], "COMPLETED")
            tag_type = subprocess.check_output(["git", "cat-file", "-t", "refs/tags/weekly/2026-KW52"], cwd=tmpdir, text=True).strip()
            self.assertEqual(tag_type, "tag")

            # 3. Idempotent second run skips existing QA audit and immutable annotated tag without overwriting
            call_order.clear()
            ok2, rep2, _msg2 = run_weekly_closeout(
                iso_week="2026-KW52", target_ref="develop", repo_root=tmpdir,
                metrics_backfill_fn=fake_backfill, qa_audit_fn=fake_qa,
                scorecard_fn=fake_scorecard, manifest_fn=fake_manifest,
            )
            self.assertTrue(ok2)
            self.assertEqual(rep2["steps"]["qa_audit"]["status"], "SKIPPED_EXISTING")
            self.assertEqual(rep2["steps"]["weekly_tag"]["status"], "SKIPPED_EXISTING")
            self.assertEqual([c[0] for c in call_order], ["backfill", "scorecard", "manifest"])

            # 4. Fail-closed: metrics_backfill failure blocks method_scorecard, weekly_tag, and weekly_manifest
            call_order.clear()
            def failing_backfill(_wk, **_kw):
                raise RuntimeError("jira unavailable")

            ok3, rep3, _msg3 = run_weekly_closeout(
                iso_week="2026-KW53", target_ref="develop", repo_root=tmpdir, post_jira=True,
                metrics_backfill_fn=failing_backfill, qa_audit_fn=fake_qa,
                scorecard_fn=fake_scorecard, manifest_fn=fake_manifest,
            )
            self.assertFalse(ok3)
            self.assertEqual(rep3["steps"]["metrics_backfill"]["status"], "FAILED")
            self.assertEqual(rep3["steps"]["method_scorecard"]["status"], "BLOCKED_BY_PRIOR_ERROR")
            self.assertEqual(rep3["steps"]["weekly_tag"]["status"], "BLOCKED_BY_PRIOR_ERROR")
            self.assertEqual(rep3["steps"]["weekly_manifest"]["status"], "BLOCKED_BY_PRIOR_ERROR")
            self.assertNotIn("scorecard", [c[0] for c in call_order])
            self.assertEqual(subprocess.run(["git", "tag", "-l", "weekly/2026-KW53"], cwd=tmpdir, text=True, capture_output=True).stdout.strip(), "")


class TestATT11011PrepareReleaseApprovalFreshness(unittest.TestCase):
    """ATT-11011 / TST-PRO-200.2: prepare-release-approval embeds dossier_freshness telemetry & Markdown diagnostics."""

    @staticmethod
    def _git(cwd, *args):
        return subprocess.check_output(["git", *args], cwd=cwd, text=True, stderr=subprocess.STDOUT).strip()

    @tst("TST-PRO-200.2")
    def test_prepare_release_approval_surfaces_fresh_and_stale_dossier_telemetry(self):
        import datetime as _dt
        utc = _dt.timezone.utc
        now = _dt.datetime(2027, 1, 10, 12, 0, tzinfo=utc)
        with tempfile.TemporaryDirectory() as tmp:
            self._git(tmp, "init", "-b", "develop")
            self._git(tmp, "config", "user.email", "ci@example.com")
            self._git(tmp, "config", "user.name", "CI")
            with open(os.path.join(tmp, "f.txt"), "w", encoding="utf-8") as fh:
                fh.write("v1\n")
            self._git(tmp, "add", ".")
            self._git(tmp, "commit", "-m", "ATT-11011: init")
            c1 = self._git(tmp, "rev-parse", "HEAD")

            ddir = os.path.join(tmp, "docs", "releases", "V5.1.0")
            os.makedirs(ddir, exist_ok=True)
            with open(os.path.join(ddir, "system_integration_results.json"), "w", encoding="utf-8") as fh:
                json.dump({"timestamp_utc": "2027-01-08T12:00:00Z", "git_commit": c1, "overall_status": "PASS"}, fh)
            with open(os.path.join(ddir, "verification_summary.md"), "w", encoding="utf-8") as fh:
                fh.write(f"# V5.1.0\n**Baseline Commit**: `{c1}`\n**Generation Timestamp**: `2027-01-08 12:00:00 UTC`\n")

            seams = {
                "acceptance_checker": lambda *_a: (True, {"accepted_tickets": [], "blocked_tickets": [], "accepted_sp": 0.0}),
                "open_issues_fetcher": lambda: [],
                "governance_checker": lambda *_a: "PASS (exit 0)",
                "weekly_overdue_checker": lambda _r: {},
                "review_deviations_collector": lambda _r: [],
                "sys5_collector": lambda *_a: {"available": True, "deviations": [], "path": "docs/releases/V5.1.0/sys_verification_record.md"},
                "verification_gate_checker": lambda *_a: (True, ["PASS"]),
                "freshness_now": now,
            }
            # 1. Fresh dossier (absent pre-preview management_release_approval.md treated neutrally)
            ok_fresh, rep_fresh, md_fresh = prepare_release_approval("V5.1.0", c1, repo_root=tmp, **seams)
            self.assertTrue(ok_fresh, md_fresh)
            self.assertFalse(rep_fresh["dossier_freshness"]["stale"])
            self.assertEqual(rep_fresh["dossier_freshness"]["dossiers"][0]["artifacts"]["management_release_approval.md"]["status"], "missing")
            self.assertIn("| Release Dossier Freshness (`docs/releases/V5.1.0/`) | ADVISORY | `FRESH` |", md_fresh)

            # 2. Stale (>7d) dossier surfaces STALE warning in JSON & Markdown without failing preview
            with open(os.path.join(ddir, "system_integration_results.json"), "w", encoding="utf-8") as fh:
                json.dump({"timestamp_utc": "2026-12-20T12:00:00Z", "git_commit": c1, "overall_status": "PASS"}, fh)
            ok_stale, rep_stale, md_stale = prepare_release_approval("V5.1.0", c1, repo_root=tmp, **seams)
            self.assertTrue(ok_stale, md_stale)
            self.assertTrue(rep_stale["dossier_freshness"]["stale"])
            self.assertIn("| Release Dossier Freshness (`docs/releases/V5.1.0/`) | ADVISORY | `STALE` |", md_stale)
            self.assertIn("system_integration_results.json: stale age", md_stale)


if __name__ == "__main__":
    unittest.main()
