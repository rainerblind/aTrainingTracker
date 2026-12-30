#!/usr/bin/env python3
"""
test_flock_serialization.py

Unit and integration tests for parallel_sprint_lock.py / locked_build_merge.py (REQ-PRO-041.2, TST-PRO-041.2).
Validates exclusive POSIX flock serialization, timeout handling, exit code propagation,
automatic cleanup on normal and exceptional terminations, and deterministic multi-worktree --merge-ticket execution.
"""

import fcntl
import importlib.util
import json
import os
import pty
import select
import shutil
import signal
import subprocess
import sys
import tempfile
import termios
import threading
import time
import unittest

_TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if _TOOLS_DIR not in sys.path:
    sys.path.insert(0, _TOOLS_DIR)

_SIBLING_PSL_PATH = os.path.abspath(os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py"))
_cached_psl = sys.modules.get("parallel_sprint_lock")
if _cached_psl is not None and os.path.abspath(getattr(_cached_psl, "__file__", "") or "") == _SIBLING_PSL_PATH:
    _psl_mod = _cached_psl
else:
    _psl_spec = importlib.util.spec_from_file_location("_att_sibling_parallel_sprint_lock", _SIBLING_PSL_PATH)
    _psl_mod = importlib.util.module_from_spec(_psl_spec)
    _psl_spec.loader.exec_module(_psl_mod)

cleanup_orphaned_gradle = _psl_mod.cleanup_orphaned_gradle
collect_ancestor_pids = _psl_mod.collect_ancestor_pids
format_commit_with_trailers = _psl_mod.format_commit_with_trailers
is_lock_busy = _psl_mod.is_lock_busy
is_repo_gradle_process = _psl_mod.is_repo_gradle_process
prepare_warm_verify_worktree = _psl_mod.prepare_warm_verify_worktree
run_in_warm_worktree = _psl_mod.run_in_warm_worktree
run_locked = _psl_mod.run_locked
run_merge_ticket = _psl_mod.run_merge_ticket
scan_orphaned_gradle_processes = _psl_mod.scan_orphaned_gradle_processes
sprint_lock = _psl_mod.sprint_lock
validate_commit_trailers = _psl_mod.validate_commit_trailers

from verify_requirement_governance import tst


class TestFlockSerialization(unittest.TestCase):

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_sprint.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_run_locked_success(self):
        """Verifies successful command execution under lock."""
        ret = run_locked([sys.executable, "-c", "import sys; sys.exit(0)"], lock_path=self.lock_file)
        self.assertEqual(ret, 0)
        self.assertFalse(is_lock_busy(self.lock_file))

    def test_run_locked_exit_code_propagation(self):
        """Verifies that non-zero exit codes are cleanly propagated."""
        ret = run_locked([sys.executable, "-c", "import sys; sys.exit(42)"], lock_path=self.lock_file)
        self.assertEqual(ret, 42)
        self.assertFalse(is_lock_busy(self.lock_file))

    def test_context_manager_lifecycle(self):
        """Verifies that lock is reported busy while held and free after release."""
        self.assertFalse(is_lock_busy(self.lock_file))
        with sprint_lock(lock_path=self.lock_file):
            self.assertTrue(is_lock_busy(self.lock_file))
        self.assertFalse(is_lock_busy(self.lock_file))

    def test_exception_releases_lock(self):
        """Verifies that an unhandled exception inside the context block releases the lock."""
        with self.assertRaises(ValueError):
            with sprint_lock(lock_path=self.lock_file):
                raise ValueError("Forced error inside locked block")
        self.assertFalse(is_lock_busy(self.lock_file))

    def test_timeout_on_contention(self):
        """Verifies that TimeoutError is raised when another process holds the lock beyond timeout."""
        with sprint_lock(lock_path=self.lock_file):
            with self.assertRaises(TimeoutError):
                run_locked([sys.executable, "-c", "print('should not run')"], lock_path=self.lock_file, timeout_sec=0.4)

    def test_concurrent_serialization(self):
        """
        Verifies that two competing processes execute sequentially and serialize cleanly.
        Process 1 writes timestamp A1 and sleeps 0.6s, then writes A2.
        Process 2 writes timestamp B1 and sleeps 0.2s, then writes B2.
        Timestamp sequence must show non-overlapping execution (B1 >= A2).
        """
        trace_file = os.path.join(self.temp_dir.name, "trace.log")
        script = (
            "import sys, time\n"
            "tag, sleep_dur, trace_path = sys.argv[1], float(sys.argv[2]), sys.argv[3]\n"
            "with open(trace_path, 'a') as f:\n"
            "    f.write(f'{tag}_START:{time.time()}\\n')\n"
            "time.sleep(sleep_dur)\n"
            "with open(trace_path, 'a') as f:\n"
            "    f.write(f'{tag}_END:{time.time()}\\n')\n"
        )

        p1_cmd = [
            sys.executable,
            os.path.join(os.path.dirname(__file__), "parallel_sprint_lock.py"),
            "--lock-file",
            self.lock_file,
            "--",
            sys.executable,
            "-c",
            script,
            "PROC1",
            "0.6",
            trace_file,
        ]
        p2_cmd = [
            sys.executable,
            os.path.join(os.path.dirname(__file__), "parallel_sprint_lock.py"),
            "--lock-file",
            self.lock_file,
            "--",
            sys.executable,
            "-c",
            script,
            "PROC2",
            "0.2",
            trace_file,
        ]

        # Launch p1, wait briefly, launch p2
        proc1 = subprocess.Popen(p1_cmd)
        time.sleep(0.15)
        proc2 = subprocess.Popen(p2_cmd)

        proc1.wait(timeout=10)
        proc2.wait(timeout=10)

        self.assertEqual(proc1.returncode, 0)
        self.assertEqual(proc2.returncode, 0)

        with open(trace_file, "r") as f:
            lines = [line.strip().split(":") for line in f.readlines()]

        events = {k: float(v) for k, v in lines}
        self.assertIn("PROC1_START", events)
        self.assertIn("PROC1_END", events)
        self.assertIn("PROC2_START", events)
        self.assertIn("PROC2_END", events)

        # PROC2 must have started after PROC1 ended
        self.assertGreaterEqual(events["PROC2_START"], events["PROC1_END"])

    def test_cli_check_status(self):
        """Verifies CLI --check-status return codes."""
        cli_path = os.path.join(os.path.dirname(__file__), "parallel_sprint_lock.py")

        # Unlocked: exit 0
        res = subprocess.run([sys.executable, cli_path, "--lock-file", self.lock_file, "--check-status"])
        self.assertEqual(res.returncode, 0)

        # Locked: exit 1
        with sprint_lock(lock_path=self.lock_file):
            res = subprocess.run([sys.executable, cli_path, "--lock-file", self.lock_file, "--check-status"])
            self.assertEqual(res.returncode, 1)

    def _init_git_repo(self, sprint_branch="sprint/2026-46.3"):
        """Creates a temporary git repository with initial commit on sprint_branch."""
        repo_dir = os.path.join(self.temp_dir.name, "main_repo")
        os.makedirs(repo_dir, exist_ok=True)
        subprocess.run(["git", "init", "-b", sprint_branch, repo_dir], check=True, capture_output=True)
        subprocess.run(["git", "config", "user.name", "Tester"], cwd=repo_dir, check=True)
        subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=repo_dir, check=True)
        readme = os.path.join(repo_dir, "README.md")
        with open(readme, "w") as f:
            f.write("# Main Repo\n")
        subprocess.run(["git", "add", "README.md"], cwd=repo_dir, check=True)
        subprocess.run(["git", "commit", "-m", "Initial commit"], cwd=repo_dir, check=True, capture_output=True)
        return repo_dir

    def test_merge_ticket_multi_worktree_success(self):
        """
        Verifies that --merge-ticket merges changes from a child worktree into local sprint branch
        without branch checkout collisions, deletes the feature branch, and fast-forwards the main repo.
        """
        main_repo = self._init_git_repo()
        wt1 = os.path.join(self.temp_dir.name, "wt1")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-TEST1", wt1, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        # Create changes in wt1
        doc_file = os.path.join(wt1, "feature1.txt")
        with open(doc_file, "w") as f:
            f.write("Feature 1 implementation\n")

        ret = run_merge_ticket(
            ticket_key="ATT-TEST1",
            sprint="sprint/2026-46.3",
            summary="ATT-TEST1: Add feature 1",
            cwd=wt1,
            lock_path=self.lock_file,
        )
        self.assertEqual(ret, 0)

        # Main repo must have received the commit and the file
        log_res = subprocess.run(
            ["git", "log", "--oneline", "-n", "1"],
            cwd=main_repo,
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertIn("ATT-TEST1: Add feature 1", log_res.stdout)
        self.assertTrue(os.path.exists(os.path.join(main_repo, "feature1.txt")))

        # feature/ATT-TEST1 branch must be deleted
        ref_check = subprocess.run(
            ["git", "show-ref", "--verify", "refs/heads/feature/ATT-TEST1"],
            cwd=main_repo,
            capture_output=True,
        )
        self.assertNotEqual(ref_check.returncode, 0)

    def test_merge_ticket_from_main_repo(self):
        """
        Verifies that --merge-ticket executed directly from the main repository worktree
        (where sprint branch is currently checked out) collapses changes to a single commit
        with the requested summary without advancing sprint prematurely with wip.
        """
        main_repo = self._init_git_repo()
        doc_file = os.path.join(main_repo, "main_change.txt")
        with open(doc_file, "w") as f:
            f.write("Change directly in main repo\n")

        ret = run_merge_ticket(
            ticket_key="ATT-MAIN",
            sprint="sprint/2026-46.3",
            summary="ATT-MAIN: Direct commit summary",
            cwd=main_repo,
            lock_path=self.lock_file,
        )
        self.assertEqual(ret, 0)

        # Check commit summary in main repo
        log_res = subprocess.run(
            ["git", "log", "--oneline", "-n", "1"],
            cwd=main_repo,
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertIn("ATT-MAIN: Direct commit summary", log_res.stdout)
        self.assertNotIn("wip(ATT-MAIN)", log_res.stdout)

    def test_merge_ticket_concurrent_worktrees_serialization(self):
        """
        Verifies that two worktrees executing --merge-ticket under POSIX flock serialize cleanly,
        rebase disjoint changes linearly onto the sprint branch, delete both feature branches,
        and leave zero checkout conflicts.
        """
        main_repo = self._init_git_repo()
        cli_path = os.path.join(os.path.dirname(__file__), "parallel_sprint_lock.py")

        wt1 = os.path.join(self.temp_dir.name, "wt1")
        wt2 = os.path.join(self.temp_dir.name, "wt2")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-101", wt1, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-102", wt2, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        with open(os.path.join(wt1, "mod1.txt"), "w") as f:
            f.write("Changes 101\n")
        with open(os.path.join(wt2, "mod2.txt"), "w") as f:
            f.write("Changes 102\n")

        p1_cmd = [
            sys.executable,
            cli_path,
            "--lock-file",
            self.lock_file,
            "--merge-ticket",
            "ATT-101",
            "--sprint",
            "sprint/2026-46.3",
            "--summary",
            "ATT-101: Add mod1",
        ]
        p2_cmd = [
            sys.executable,
            cli_path,
            "--lock-file",
            self.lock_file,
            "--merge-ticket",
            "ATT-102",
            "--sprint",
            "sprint/2026-46.3",
            "--summary",
            "ATT-102: Add mod2",
        ]

        proc1 = subprocess.Popen(p1_cmd, cwd=wt1)
        time.sleep(0.1)
        proc2 = subprocess.Popen(p2_cmd, cwd=wt2)

        proc1.wait(timeout=15)
        proc2.wait(timeout=15)

        self.assertEqual(proc1.returncode, 0)
        self.assertEqual(proc2.returncode, 0)

        # Both files must exist in the main repository
        self.assertTrue(os.path.exists(os.path.join(main_repo, "mod1.txt")))
        self.assertTrue(os.path.exists(os.path.join(main_repo, "mod2.txt")))

        # Check git log in main repo
        log_res = subprocess.run(
            ["git", "log", "--oneline", "-n", "3"],
            cwd=main_repo,
            capture_output=True,
            text=True,
            check=True,
        )
        self.assertIn("ATT-101: Add mod1", log_res.stdout)
        self.assertIn("ATT-102: Add mod2", log_res.stdout)

        # Neither feature branch should exist
        ref1 = subprocess.run(["git", "show-ref", "--verify", "refs/heads/feature/ATT-101"], cwd=main_repo, capture_output=True)
        ref2 = subprocess.run(["git", "show-ref", "--verify", "refs/heads/feature/ATT-102"], cwd=main_repo, capture_output=True)
        self.assertNotEqual(ref1.returncode, 0)
        self.assertNotEqual(ref2.returncode, 0)

    def test_merge_ticket_with_agent_trailers(self):
        """Verifies that format_commit_with_trailers properly appends mandatory commit trailers (REQ-PRO-108.3)."""
        msg = format_commit_with_trailers(
            "ATT-8151: Fix role separation",
            agent_role="agent1",
            agent_model="pro",
            reviewed_by="Agent 2 (Reviewer) <agent2@atrainingtracker.local>",
        )
        self.assertIn("ATT-8151: Fix role separation", msg)
        self.assertIn("Agent-Role: agent1", msg)
        self.assertIn("Agent-Model: pro", msg)
        self.assertIn("Reviewed-by: Agent 2 (Reviewer) <agent2@atrainingtracker.local>", msg)
        is_valid, missing = validate_commit_trailers(msg)
        self.assertTrue(is_valid)
        self.assertEqual(missing, [])

    def test_att_9525_trailer_builder_accurate_models_no_flash_default_no_shift_no_synthetic_human(self):
        """
        ATT-9525 (AC 1 & AC 2): Verifies format_commit_with_trailers and validate_commit_trailers:
        - eliminates hardcoded 'flash' fallback (defaults to 'unspecified')
        - records actual non-flash author & reviewer models (gemini-4-neon-high, claude-sonnet-5-5-high)
        - rejects shifted/misaligned trailer fields (104a028f pattern & role/model swaps)
        - emits Human-Approved strictly when genuine human PO approval is provided (rejecting synthetic)
        """
        from unittest.mock import patch

        clean_env = {
            k: v for k, v in os.environ.items()
            if k not in (
                "AGENT_ROLE", "JIRA_ACTOR", "AGENT_MODEL", "ATT_AGENT_MODEL",
                "REVIEWED_BY", "REVIEWER_MODEL", "REVIEWER_VENDOR",
                "STAGE6_REVIEWER_MODEL", "STAGE6_REVIEWER_VENDOR",
            )
        }
        with patch.dict(os.environ, clean_env, clear=True):
            # 1. Unspecified fallback — never falsely claims 'flash', never emits Human-Approved
            msg_unspec = format_commit_with_trailers("ATT-9525: Default fallback check")
            self.assertIn("Agent-Role: agent1", msg_unspec)
            self.assertIn("Agent-Model: unspecified", msg_unspec)
            self.assertIn("Reviewed-by: Agent 2 (Reviewer, unspecified)", msg_unspec)
            self.assertNotIn("Agent-Model: flash", msg_unspec)
            self.assertNotIn("Human-Approved:", msg_unspec)
            self.assertEqual(validate_commit_trailers(msg_unspec), (True, []))

            # 2. Explicit non-flash author & Stage 6 second-vendor reviewer models
            msg_real = format_commit_with_trailers(
                "ATT-9525: Fix trailers",
                agent_role="agent1",
                agent_model="gemini-4-neon-high",
                reviewer_vendor="anthropic",
                reviewer_model="claude-sonnet-5-5-high",
            )
            self.assertIn("Agent-Role: agent1", msg_real)
            self.assertIn("Agent-Model: gemini-4-neon-high", msg_real)
            self.assertIn("Reviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)", msg_real)
            self.assertNotIn("Human-Approved:", msg_real)
            self.assertEqual(validate_commit_trailers(msg_real), (True, []))

            # 3. Genuine PO approval emits Human-Approved; synthetic approvers are rejected
            msg_po = format_commit_with_trailers(
                "ATT-9525: Approved baseline",
                agent_role="agent1",
                agent_model="gemini-4-neon-high",
                reviewer_vendor="anthropic",
                reviewer_model="claude-sonnet-5-5-high",
                human_approved="Rainer Blind (PO) 2026-12-06",
            )
            self.assertIn("Human-Approved: Rainer Blind (PO) 2026-12-06", msg_po)
            self.assertEqual(validate_commit_trailers(msg_po), (True, []))

            for bad_po in ("agent1", "auto", "AI", "flash", "unspecified"):
                with self.assertRaises(ValueError):
                    format_commit_with_trailers(
                        "ATT-9525: Synthetic PO",
                        agent_model="gemini-4-neon-high",
                        human_approved=bad_po,
                    )

            # 4. Shifted / misaligned fields fail closed in both builder and validator
            shifted_cases = [
                {"agent_role": "ATT-9161", "agent_model": "gemini-4-neon-high"},
                {"agent_role": "agent1", "agent_model": ["REQ-CON-053"]},
                {"agent_role": "agent1", "agent_model": "['REQ-CON-053']"},
                {"agent_role": "agent1", "agent_model": "gemini-4-neon-high", "reviewed_by": "['TST-CON-053']"},
                {"agent_role": "flash", "agent_model": "gemini-4-neon-high"},
                {"agent_role": "agent1", "agent_model": "agent2"},
            ]
            for kwargs in shifted_cases:
                with self.assertRaises(ValueError):
                    format_commit_with_trailers("ATT-9525: Shifted test", **kwargs)

        shifted_raw = (
            "ATT-9161: Legacy shifted commit\n\n"
            "Agent-Role: ATT-9161\n"
            "Agent-Model: ['REQ-CON-053']\n"
            "Reviewed-by: ['TST-CON-053']"
        )
        ok_shifted, errs_shifted = validate_commit_trailers(shifted_raw)
        self.assertFalse(ok_shifted)
        self.assertEqual(len(errs_shifted), 3)

        synth_raw = (
            "ATT-9525: Synthetic approval\n\n"
            "Agent-Role: agent1\n"
            "Agent-Model: gemini-4-neon-high\n"
            "Reviewed-by: Agent 2 (Reviewer, google/gemini-4-flash)\n"
            "Human-Approved: agent1"
        )
        ok_synth, errs_synth = validate_commit_trailers(synth_raw)
        self.assertFalse(ok_synth)
        self.assertTrue(any("Human-Approved" in e for e in errs_synth))

    def test_merge_ticket_cross_worktree_post_stage6_and_dirty_guard(self):
        """
        TST-PRO-125.1: Verifies --merge-ticket invoked post-Stage-6 from a separate worktree
        fails fast if that worktree is dirty, and succeeds cleanly when clean without blind git add -A.
        """
        main_repo = self._init_git_repo()
        wt_feat = os.path.join(self.temp_dir.name, "wt_feat")
        wt_cold = os.path.join(self.temp_dir.name, "wt_cold")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-8207-X", wt_feat, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        subprocess.run(
            ["git", "worktree", "add", "--detach", wt_cold, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        with open(os.path.join(wt_feat, "stage6_ok.txt"), "w") as f:
            f.write("Verified feature branch change\n")
        subprocess.run(["git", "add", "stage6_ok.txt"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-8207-X: Stage 5 verified"], cwd=wt_feat, check=True, capture_output=True)

        # Dirty unrelated worktree must fail fast (never blindly staged)
        dirty_file = os.path.join(wt_cold, "stray_untracked.txt")
        with open(dirty_file, "w") as f:
            f.write("unrelated\n")
        with self.assertRaises(RuntimeError):
            run_merge_ticket(
                ticket_key="ATT-8207-X",
                sprint="sprint/2026-46.3",
                summary="ATT-8207-X: Post-Stage-6 squash",
                cwd=wt_cold,
                lock_path=self.lock_file,
            )
        os.remove(dirty_file)

        # Clean cross-worktree post-PASS merge succeeds and deletes feature branch
        ret = run_merge_ticket(
            ticket_key="ATT-8207-X",
            sprint="sprint/2026-46.3",
            summary="ATT-8207-X: Post-Stage-6 squash",
            cwd=wt_cold,
            lock_path=self.lock_file,
        )
        self.assertEqual(ret, 0)
        self.assertTrue(os.path.exists(os.path.join(main_repo, "stage6_ok.txt")))
        ref_check = subprocess.run(
            ["git", "show-ref", "--verify", "refs/heads/feature/ATT-8207-X"],
            cwd=main_repo,
            capture_output=True,
        )
        self.assertNotEqual(ref_check.returncode, 0)

    def test_merge_ticket_resolves_master_index_rebase_conflicts_and_runs_sync_indexes(self):
        """
        TST-PRO-125.1/.2: Verifies that when sprint/<SPRINT> advances docs/requirements.md and
        docs/tests.md while a feature branch awaits Stage 6, --merge-ticket auto-resolves
        index conflicts, runs --sync-indexes, and aborts on non-index conflicts.
        """
        main_repo = self._init_git_repo()
        os.makedirs(os.path.join(main_repo, "docs"), exist_ok=True)
        os.makedirs(os.path.join(main_repo, "tools"), exist_ok=True)
        with open(os.path.join(main_repo, "docs", "requirements.md"), "w") as f:
            f.write("**Total Living Requirements**: 10 across 9 domain shards.\n")
        with open(os.path.join(main_repo, "docs", "tests.md"), "w") as f:
            f.write("**Total Living Tests**: 10 across 9 domain shards.\n")
        with open(os.path.join(main_repo, "shared.txt"), "w") as f:
            f.write("base\n")
        with open(os.path.join(main_repo, "tools", "verify_requirement_governance.py"), "w") as f:
            f.write(
                "import sys\n"
                "if '--sync-indexes' in sys.argv:\n"
                "    open('docs/requirements.md', 'w').write('**Total Living Requirements**: 12 across 9 domain shards.\\n')\n"
                "    open('docs/tests.md', 'w').write('**Total Living Tests**: 12 across 9 domain shards.\\n')\n"
            )
        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "Add index baseline"], cwd=main_repo, check=True, capture_output=True)

        wt_feat = os.path.join(self.temp_dir.name, "wt_idx")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-IDX", wt_feat, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        # Sibling merges on sprint/2026-46.3 updating master indexes
        with open(os.path.join(main_repo, "docs", "requirements.md"), "w") as f:
            f.write("**Total Living Requirements**: 11 across 9 domain shards.\n")
        with open(os.path.join(main_repo, "docs", "tests.md"), "w") as f:
            f.write("**Total Living Tests**: 11 across 9 domain shards.\n")
        subprocess.run(["git", "add", "docs/requirements.md", "docs/tests.md"], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-SIB: Sibling index update"], cwd=main_repo, check=True, capture_output=True)

        # Feature branch modifies same index lines + feature file
        with open(os.path.join(wt_feat, "docs", "requirements.md"), "w") as f:
            f.write("**Total Living Requirements**: 11-feature across 9 domain shards.\n")
        with open(os.path.join(wt_feat, "docs", "tests.md"), "w") as f:
            f.write("**Total Living Tests**: 11-feature across 9 domain shards.\n")
        with open(os.path.join(wt_feat, "feature_idx.txt"), "w") as f:
            f.write("idx feature\n")
        subprocess.run(["git", "add", "."], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-IDX: Stage 5 verified"], cwd=wt_feat, check=True, capture_output=True)

        ret = run_merge_ticket(
            ticket_key="ATT-IDX",
            sprint="sprint/2026-46.3",
            summary="ATT-IDX: Index conflict safe merge",
            cwd=wt_feat,
            lock_path=self.lock_file,
        )
        self.assertEqual(ret, 0)
        self.assertTrue(os.path.exists(os.path.join(main_repo, "feature_idx.txt")))
        with open(os.path.join(main_repo, "docs", "requirements.md")) as f:
            self.assertIn("12 across 9", f.read())

        # Non-index conflict must abort rebase cleanly and raise RuntimeError
        wt_bad = os.path.join(self.temp_dir.name, "wt_bad")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-BAD", wt_bad, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(main_repo, "shared.txt"), "w") as f:
            f.write("sprint side\n")
        subprocess.run(["git", "add", "shared.txt"], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-SIB2: edit shared"], cwd=main_repo, check=True, capture_output=True)

        with open(os.path.join(wt_bad, "shared.txt"), "w") as f:
            f.write("feature side\n")
        subprocess.run(["git", "add", "shared.txt"], cwd=wt_bad, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-BAD: edit shared"], cwd=wt_bad, check=True, capture_output=True)

        with self.assertRaises(RuntimeError):
            run_merge_ticket(
                ticket_key="ATT-BAD",
                sprint="sprint/2026-46.3",
                summary="ATT-BAD: Should abort",
                cwd=wt_bad,
                lock_path=self.lock_file,
            )
        self.assertFalse(os.path.exists(os.path.join(wt_bad, ".git", "rebase-merge")))

    def test_merge_ticket_requires_stage6_pass_verdict_when_enforced(self):
        """ATT-9519 / Finding C-05: Refuse squash-merge unless [FINAL REVIEW (AGENT) — PASS] exists in Jira."""
        from unittest.mock import patch

        main_repo = self._init_git_repo()
        wt_feat = os.path.join(self.temp_dir.name, "wt_stage6_guard")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9519", wt_feat, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_feat, "guard.txt"), "w") as f:
            f.write("verified\n")
        subprocess.run(["git", "add", "guard.txt"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9519: work"], cwd=wt_feat, check=True, capture_output=True)

        # Missing Stage 6 PASS verdict -> RuntimeError, sprint branch unchanged
        with patch("jira_util.verify_stage6_pass_verdict", return_value=(False, "No [FINAL REVIEW (AGENT) — PASS] verdict comment found on ATT-9519.")):
            with self.assertRaises(RuntimeError) as ctx:
                run_merge_ticket(
                    ticket_key="ATT-9519",
                    sprint="sprint/2026-46.3",
                    summary="ATT-9519: Guarded merge",
                    cwd=wt_feat,
                    lock_path=self.lock_file,
                    verify_stage6_verdict=True,
                )
            self.assertIn("FINAL REVIEW (AGENT)", str(ctx.exception))
        self.assertFalse(os.path.exists(os.path.join(main_repo, "guard.txt")))

        # With Stage 6 PASS verdict -> merge succeeds
        with patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified Stage 6 PASS verdict record on ATT-9519.")):
            ret = run_merge_ticket(
                ticket_key="ATT-9519",
                sprint="sprint/2026-46.3",
                summary="ATT-9519: Guarded merge",
                cwd=wt_feat,
                lock_path=self.lock_file,
                verify_stage6_verdict=True,
            )
            self.assertEqual(ret, 0)
        self.assertTrue(os.path.exists(os.path.join(main_repo, "guard.txt")))

    def test_warm_verify_worktree_reuses_build_cache_and_preserves_branches(self):
        """
        ATT-9581: Verifies persistent warm verify worktree checks out feature/<KEY> in
        detached HEAD, preserves ignored app/build/ caches across reviews, cleans stray
        untracked files, links local.properties, and never corrupts feature/* or sprint/*.
        """
        main_repo = self._init_git_repo()
        with open(os.path.join(main_repo, ".gitignore"), "w") as f:
            f.write("/app/build/\n.gradle/\nlocal.properties\n")
        with open(os.path.join(main_repo, "local.properties"), "w") as f:
            f.write("sdk.dir=/fake/sdk\n")
        subprocess.run(["git", "add", ".gitignore"], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "Add gitignore"], cwd=main_repo, check=True, capture_output=True)

        sprint_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/sprint/2026-46.3"], cwd=main_repo, text=True
        ).strip()

        wt1 = os.path.join(self.temp_dir.name, "wt_feat1")
        wt2 = os.path.join(self.temp_dir.name, "wt_feat2")
        warm_dir = os.path.join(self.temp_dir.name, "warm_verify")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-W1", wt1, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-W2", wt2, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        with open(os.path.join(wt1, "w1.txt"), "w") as f:
            f.write("ticket 1\n")
        subprocess.run(["git", "add", "w1.txt"], cwd=wt1, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-W1 commit"], cwd=wt1, check=True, capture_output=True)
        w1_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=wt1, text=True).strip()

        with open(os.path.join(wt2, "w2.txt"), "w") as f:
            f.write("ticket 2\n")
        subprocess.run(["git", "add", "w2.txt"], cwd=wt2, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-W2 commit"], cwd=wt2, check=True, capture_output=True)
        w2_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=wt2, text=True).strip()

        # First Stage 6 verification on feature/ATT-W1
        rc1 = run_in_warm_worktree(
            cmd=[
                sys.executable,
                "-c",
                "import os; open('app/build/warm.bin', 'w').write('cached') if os.path.isdir('app/build') else (os.makedirs('app/build'), open('app/build/warm.bin', 'w').write('cached'))",
            ],
            ref="feature/ATT-W1",
            warm_dir=warm_dir,
            cwd=wt1,
            lock_path=self.lock_file,
        )
        self.assertEqual(rc1, 0)
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=warm_dir, text=True).strip(),
            w1_sha,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=warm_dir, text=True).strip(),
            "HEAD",
        )
        self.assertTrue(os.path.exists(os.path.join(warm_dir, "local.properties")))
        self.assertTrue(os.path.isfile(os.path.join(warm_dir, "app", "build", "warm.bin")))

        # Simulate leftover untracked file and dirty tracked file inside warm_dir
        with open(os.path.join(warm_dir, "stray.tmp"), "w") as f:
            f.write("junk\n")
        with open(os.path.join(warm_dir, "README.md"), "a") as f:
            f.write("dirty edit\n")

        # Second Stage 6 verification on feature/ATT-W2 reuses warm_dir and keeps app/build/
        rc2 = run_in_warm_worktree(
            cmd=[sys.executable, "-c", "import os, sys; sys.exit(0 if os.path.isfile('w2.txt') and not os.path.exists('w1.txt') else 1)"],
            ref="feature/ATT-W2",
            warm_dir=warm_dir,
            cwd=wt2,
            lock_path=self.lock_file,
        )
        self.assertEqual(rc2, 0)
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=warm_dir, text=True).strip(),
            w2_sha,
        )
        self.assertFalse(os.path.exists(os.path.join(warm_dir, "stray.tmp")))
        with open(os.path.join(warm_dir, "app", "build", "warm.bin"), "r") as f:
            self.assertEqual(f.read(), "cached")

        # feature/* and sprint/* refs must remain untouched
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/sprint/2026-46.3"], cwd=main_repo, text=True).strip(),
            sprint_before,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/feature/ATT-W1"], cwd=main_repo, text=True).strip(),
            w1_sha,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/feature/ATT-W2"], cwd=main_repo, text=True).strip(),
            w2_sha,
        )

    def test_warm_verify_worktree_guards_branch_worktree_and_symlinks(self):
        """
        ATT-9581: Refuses to overwrite main/branch worktrees and cleans ANT-Android-SDKs symlinks.
        """
        main_repo = self._init_git_repo()
        wt1 = os.path.join(self.temp_dir.name, "wt_branch")
        warm_dir = os.path.join(self.temp_dir.name, "warm_guard")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-GUARD", wt1, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        # Must refuse branch-attached worktree or main_repo
        with sprint_lock(lock_path=self.lock_file):
            with self.assertRaises(RuntimeError):
                prepare_warm_verify_worktree(ref="HEAD", warm_dir=main_repo, cwd=wt1)
            with self.assertRaises(RuntimeError):
                prepare_warm_verify_worktree(ref="HEAD", warm_dir=wt1, cwd=main_repo)

            info = prepare_warm_verify_worktree(ref="feature/ATT-GUARD", warm_dir=warm_dir, cwd=main_repo)
            self.assertEqual(os.path.realpath(info["warm_dir"]), os.path.realpath(warm_dir))

            # Simulate stray symlink at ANT-Android-SDKs
            sdk_link = os.path.join(warm_dir, "ANT-Android-SDKs")
            os.symlink("/tmp", sdk_link)
            self.assertTrue(os.path.islink(sdk_link))
            prepare_warm_verify_worktree(ref="feature/ATT-GUARD", warm_dir=warm_dir, cwd=main_repo)
            self.assertFalse(os.path.islink(sdk_link))

    def test_cli_verify_warm_executes_and_propagates_exit_code(self):
        """ATT-9581: CLI --verify-warm --ref executes command inside warm worktree under flock."""
        main_repo = self._init_git_repo()
        wt1 = os.path.join(self.temp_dir.name, "wt_cli")
        warm_dir = os.path.join(self.temp_dir.name, "warm_cli")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-CLI", wt1, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt1, "cli_marker.txt"), "w") as f:
            f.write("ok\n")
        subprocess.run(["git", "add", "cli_marker.txt"], cwd=wt1, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-CLI marker"], cwd=wt1, check=True, capture_output=True)

        cli_path = os.path.join(os.path.dirname(__file__), "parallel_sprint_lock.py")
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--verify-warm",
                "--ref",
                "feature/ATT-CLI",
                "--warm-dir",
                warm_dir,
                "--",
                sys.executable,
                "-c",
                "import os, sys; sys.exit(0 if os.path.isfile('cli_marker.txt') else 9)",
            ],
            cwd=main_repo,
            capture_output=True,
            text=True,
        )
        self.assertEqual(res.returncode, 0, res.stderr)

    @tst("TST-PRO-188.3")
    def test_fair_blocking_flock_prevents_poll_starvation(self):
        """
        ATT-9966 / ATT-10282: Verifies blocking kernel LOCK_EX wakes immediately on holder release
        (discriminating blocking kernel wakeup from 0.25s/0.5s sleep-polling via median of 3 pure-lock
        trials using a real '[flock] Waiting for lock' blocked-waiter handshake) and serializes fairly
        alongside blocking flock(1) workers with zero overlapping execution.
        """
        import statistics

        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")

        holder_script = (
            "import fcntl, os, sys, time\n"
            "lock_path, trace_path, ready_path, gate_path = sys.argv[1:5]\n"
            "fd = os.open(lock_path, os.O_CREAT | os.O_RDWR, 0o666)\n"
            "fcntl.flock(fd, fcntl.LOCK_EX)\n"
            "with open(trace_path, 'a') as f:\n"
            "    f.write(f'HOLDER_START:{time.monotonic():.6f}\\n')\n"
            "with open(ready_path, 'w') as rf:\n"
            "    rf.write('ready')\n"
            "deadline = time.monotonic() + 10.0\n"
            "while not os.path.exists(gate_path) and time.monotonic() < deadline:\n"
            "    time.sleep(0.005)\n"
            "with open(trace_path, 'a') as f:\n"
            "    f.write(f'HOLDER_RELEASE:{time.monotonic():.6f}\\n')\n"
            "fcntl.flock(fd, fcntl.LOCK_UN)\n"
            "os.close(fd)\n"
        )
        # Pure lock-wakeup waiter: calls parallel_sprint_lock.acquire_lock directly so wake
        # latency measures real kernel LOCK_EX wake (not a nested Python interpreter spawn).
        direct_waiter_script = (
            "import os, sys, time\n"
            "tools_dir, lock_path, trace_path = sys.argv[1:4]\n"
            "sys.path.insert(0, tools_dir)\n"
            "import parallel_sprint_lock as psl\n"
            "with psl.sprint_lock(lock_path=lock_path, timeout_sec=10.0):\n"
            "    with open(trace_path, 'a') as f:\n"
            "        f.write(f'PSL_ACQUIRE:{time.monotonic():.6f}\\n')\n"
        )

        # Part 1: 3-trial median latency discrimination proving blocking kernel wake (< 0.15s vs >= 0.25s sleep-poll)
        wake_latencies = []
        for trial in range(3):
            t_trace = os.path.join(self.temp_dir.name, f"wake_trace_{trial}.log")
            t_ready = os.path.join(self.temp_dir.name, f"holder_{trial}.ready")
            t_gate = os.path.join(self.temp_dir.name, f"holder_{trial}.release")
            holder = subprocess.Popen(
                [sys.executable, "-c", holder_script, self.lock_file, t_trace, t_ready, t_gate]
            )
            deadline = time.monotonic() + 10.0
            while not os.path.exists(t_ready):
                self.assertLess(time.monotonic(), deadline, "Holder failed to signal lock acquisition")
                time.sleep(0.005)

            waiter = subprocess.Popen(
                [sys.executable, "-u", "-c", direct_waiter_script, _TOOLS_DIR, self.lock_file, t_trace],
                stderr=subprocess.PIPE,
                text=True,
                bufsize=1,
            )
            # Real blocked-waiter handshake: wait until parallel_sprint_lock emits '[flock] Waiting for lock'
            saw_waiting = False
            stderr_lines = []
            while True:
                line = waiter.stderr.readline()
                if not line:
                    break
                stderr_lines.append(line)
                if "[flock] Waiting for lock" in line:
                    saw_waiting = True
                    break
            self.assertTrue(saw_waiting, f"Trial {trial}: waiter never entered contended flock wait: {stderr_lines}")
            # Brief yield so waiter executes fcntl.flock(fd, LOCK_EX) right after flushing stderr line
            time.sleep(0.02)

            with open(t_gate, "w", encoding="utf-8") as gf:
                gf.write("go")
            holder.wait(timeout=15)
            waiter_rc = waiter.wait(timeout=15)
            waiter.stderr.close()
            self.assertEqual(holder.returncode, 0)
            self.assertEqual(waiter_rc, 0, "".join(stderr_lines))

            ev = {}
            with open(t_trace, "r", encoding="utf-8") as f:
                for line in f:
                    k, v = line.strip().split(":", 1)
                    ev[k] = float(v)
            self.assertGreaterEqual(ev["PSL_ACQUIRE"], ev["HOLDER_RELEASE"])
            wake_latencies.append(ev["PSL_ACQUIRE"] - ev["HOLDER_RELEASE"])

        median_wake = statistics.median(wake_latencies)
        self.assertLess(
            median_wake,
            0.15,
            f"Median blocking LOCK_EX wake latency {median_wake:.3f}s (trials={wake_latencies}) "
            "indicates sleep-polling regression (>= 0.15s)",
        )

        # Part 2: CLI parallel_sprint_lock.py + flock(1) mutual exclusion & fairness under contention
        trace_file = os.path.join(self.temp_dir.name, "fair_trace.log")
        holder_ready_file = os.path.join(self.temp_dir.name, "holder_cli.ready")
        release_gate_file = os.path.join(self.temp_dir.name, "holder_cli.release")
        waiter_script = (
            "import sys, time\n"
            "tag, trace_path = sys.argv[1], sys.argv[2]\n"
            "with open(trace_path, 'a') as f:\n"
            "    f.write(f'{tag}_ACQUIRE:{time.monotonic():.6f}\\n')\n"
            "time.sleep(0.03)\n"
            "with open(trace_path, 'a') as f:\n"
            "    f.write(f'{tag}_END:{time.monotonic():.6f}\\n')\n"
        )

        holder = subprocess.Popen(
            [sys.executable, "-c", holder_script, self.lock_file, trace_file, holder_ready_file, release_gate_file]
        )
        deadline = time.monotonic() + 10.0
        while not os.path.exists(holder_ready_file):
            self.assertLess(time.monotonic(), deadline, "Holder failed to acquire lock and signal readiness")
            time.sleep(0.005)

        psl_waiter = subprocess.Popen(
            [
                sys.executable,
                "-u",
                cli_path,
                "--lock-file",
                self.lock_file,
                "--timeout",
                "10",
                "--",
                sys.executable,
                "-c",
                waiter_script,
                "PSL",
                trace_file,
            ],
            stderr=subprocess.PIPE,
            text=True,
            bufsize=1,
        )

        flock_bin = shutil.which("flock")
        flock_proc = None
        if flock_bin:
            flock_proc = subprocess.Popen(
                [
                    flock_bin,
                    "-w",
                    "10",
                    self.lock_file,
                    sys.executable,
                    "-c",
                    waiter_script,
                    "FLOCK",
                    trace_file,
                ]
            )

        # Real blocked-waiter handshake on CLI waiter stderr before releasing holder
        cli_saw_waiting = False
        cli_stderr_chunks = []
        while True:
            line = psl_waiter.stderr.readline()
            if not line:
                break
            cli_stderr_chunks.append(line)
            if "[flock] Waiting for lock" in line:
                cli_saw_waiting = True
                break
        self.assertTrue(cli_saw_waiting, f"CLI waiter never entered contended flock wait: {cli_stderr_chunks}")
        time.sleep(0.02)

        with open(release_gate_file, "w", encoding="utf-8") as gf:
            gf.write("go")

        holder.wait(timeout=15)
        psl_rc = psl_waiter.wait(timeout=15)
        psl_stderr = "".join(cli_stderr_chunks) + psl_waiter.stderr.read()
        psl_waiter.stderr.close()
        self.assertEqual(holder.returncode, 0)
        self.assertEqual(psl_rc, 0, psl_stderr)
        if flock_proc is not None:
            flock_proc.wait(timeout=15)
            self.assertEqual(flock_proc.returncode, 0)

        with open(trace_file, "r", encoding="utf-8") as f:
            events = {}
            for line in f:
                k, v = line.strip().split(":", 1)
                events[k] = float(v)

        self.assertGreaterEqual(events["PSL_ACQUIRE"], events["HOLDER_RELEASE"])
        self.assertGreaterEqual(events["PSL_END"], events["PSL_ACQUIRE"])
        if flock_proc is not None:
            self.assertGreaterEqual(events["FLOCK_ACQUIRE"], events["HOLDER_RELEASE"])
            non_overlapping = (
                events["FLOCK_ACQUIRE"] >= events["PSL_END"]
                or events["PSL_ACQUIRE"] >= events["FLOCK_END"]
            )
            self.assertTrue(non_overlapping, f"Overlapping lock execution detected: {events}")

    def test_sigalrm_handler_and_itimer_restored_after_contention_and_timeout(self):
        """
        ATT-9966: Verifies prior SIGALRM handler and ITIMER_REAL are saved and restored
        cleanly both after contended lock timeout and after contended acquisition.
        """
        orig_handler = signal.getsignal(signal.SIGALRM)
        orig_itimer = signal.getitimer(signal.ITIMER_REAL)
        custom_fired = []

        def _custom_handler(_signum, _frame):
            custom_fired.append(time.monotonic())

        holder_script = (
            "import fcntl, os, sys, time\n"
            "fd = os.open(sys.argv[1], os.O_CREAT | os.O_RDWR, 0o666)\n"
            "fcntl.flock(fd, fcntl.LOCK_EX)\n"
            "time.sleep(float(sys.argv[2]))\n"
            "fcntl.flock(fd, fcntl.LOCK_UN)\n"
            "os.close(fd)\n"
        )

        try:
            signal.signal(signal.SIGALRM, _custom_handler)
            signal.setitimer(signal.ITIMER_REAL, 0.8)

            # 1. Contended timeout path must restore handler & remaining itimer
            holder1 = subprocess.Popen([sys.executable, "-c", holder_script, self.lock_file, "0.45"])
            time.sleep(0.08)
            try:
                with self.assertRaises(TimeoutError):
                    run_locked([sys.executable, "-c", "pass"], lock_path=self.lock_file, timeout_sec=0.12)
                self.assertIs(signal.getsignal(signal.SIGALRM), _custom_handler)
                rem_after_timeout, _ = signal.getitimer(signal.ITIMER_REAL)
                self.assertGreater(rem_after_timeout, 0.0)
            finally:
                holder1.wait(timeout=5)

            # 2. Contended acquisition path must restore handler & let original itimer fire
            signal.setitimer(signal.ITIMER_REAL, 0.35)
            holder2 = subprocess.Popen([sys.executable, "-c", holder_script, self.lock_file, "0.15"])
            time.sleep(0.05)
            try:
                rc = run_locked([sys.executable, "-c", "import sys; sys.exit(0)"], lock_path=self.lock_file, timeout_sec=2.0)
                self.assertEqual(rc, 0)
                self.assertIs(signal.getsignal(signal.SIGALRM), _custom_handler)
            finally:
                holder2.wait(timeout=5)

            deadline = time.monotonic() + 1.0
            while not custom_fired and time.monotonic() < deadline:
                time.sleep(0.02)
            self.assertTrue(custom_fired, "Previously armed ITIMER_REAL did not fire after sprint_lock restored it.")
        finally:
            signal.setitimer(signal.ITIMER_REAL, 0.0, 0.0)
            signal.signal(signal.SIGALRM, orig_handler)
            if orig_itimer[0] > 0.0 or orig_itimer[1] > 0.0:
                signal.setitimer(signal.ITIMER_REAL, orig_itimer[0], orig_itimer[1])

    def test_non_main_thread_sprint_lock_contention_and_timeout(self):
        """
        ATT-9966: Verifies sprint_lock works safely from non-main threads without
        SIGALRM registration errors on both timeout and contended acquisition.
        """
        holder_script = (
            "import fcntl, os, sys, time\n"
            "fd = os.open(sys.argv[1], os.O_CREAT | os.O_RDWR, 0o666)\n"
            "fcntl.flock(fd, fcntl.LOCK_EX)\n"
            "time.sleep(float(sys.argv[2]))\n"
            "fcntl.flock(fd, fcntl.LOCK_UN)\n"
            "os.close(fd)\n"
        )

        # Timeout off main thread
        holder1 = subprocess.Popen([sys.executable, "-c", holder_script, self.lock_file, "0.4"])
        time.sleep(0.08)
        results = {}
        try:
            def _worker_timeout():
                try:
                    run_locked([sys.executable, "-c", "pass"], lock_path=self.lock_file, timeout_sec=0.12)
                    results["timeout"] = "NO_TIMEOUT"
                except Exception as exc:
                    results["timeout"] = exc

            t1 = threading.Thread(target=_worker_timeout)
            t1.start()
            t1.join(timeout=5)
            self.assertIsInstance(results.get("timeout"), TimeoutError)
        finally:
            holder1.wait(timeout=5)

        # Contended acquisition off main thread
        holder2 = subprocess.Popen([sys.executable, "-c", holder_script, self.lock_file, "0.18"])
        time.sleep(0.06)
        try:
            def _worker_acquire():
                try:
                    results["acquire"] = run_locked(
                        [sys.executable, "-c", "import sys; sys.exit(7)"],
                        lock_path=self.lock_file,
                        timeout_sec=2.0,
                    )
                except Exception as exc:
                    results["acquire"] = exc

            t2 = threading.Thread(target=_worker_acquire)
            t2.start()
            t2.join(timeout=5)
            self.assertEqual(results.get("acquire"), 7)
        finally:
            holder2.wait(timeout=5)
        self.assertFalse(is_lock_busy(self.lock_file))

    def test_cli_cmd_timeout_terminates_process_tree_returns_124_and_releases_lock(self):
        """
        ATT-9966: Verifies --cmd-timeout terminates the entire child process tree,
        returns exit code 124, and releases the flock cleanly.
        """
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        pid_file = os.path.join(self.temp_dir.name, "grandchild.pid")
        spawner = (
            "import subprocess, sys, time\n"
            "p = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(30)'])\n"
            "with open(sys.argv[1], 'w') as f:\n"
            "    f.write(str(p.pid))\n"
            "p.wait()\n"
        )

        t0 = time.monotonic()
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--cmd-timeout",
                "0.35",
                "--",
                sys.executable,
                "-c",
                spawner,
                pid_file,
            ],
            capture_output=True,
            text=True,
            timeout=10,
        )
        elapsed = time.monotonic() - t0

        self.assertEqual(res.returncode, 124)
        self.assertLess(elapsed, 4.0)
        self.assertIn("[cmd-timeout]", res.stderr)
        self.assertFalse(is_lock_busy(self.lock_file))

        self.assertTrue(os.path.isfile(pid_file))
        with open(pid_file, "r", encoding="utf-8") as f:
            grandchild_pid = int(f.read().strip())
        # Grandchild process must no longer be alive
        with self.assertRaises(ProcessLookupError):
            os.kill(grandchild_pid, 0)

    def test_cli_verify_warm_cmd_timeout_returns_124_and_releases_lock(self):
        """
        ATT-9966: Verifies --verify-warm --cmd-timeout returns 124 and releases flock on timeout.
        """
        main_repo = self._init_git_repo()
        wt1 = os.path.join(self.temp_dir.name, "wt_warm_to")
        warm_dir = os.path.join(self.temp_dir.name, "warm_to")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-WARM-TO", wt1, "sprint/2026-46.3"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        t0 = time.monotonic()
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--verify-warm",
                "--ref",
                "feature/ATT-WARM-TO",
                "--warm-dir",
                warm_dir,
                "--cmd-timeout",
                "0.35",
                "--",
                sys.executable,
                "-c",
                "import time; time.sleep(30)",
            ],
            cwd=main_repo,
            capture_output=True,
            text=True,
            timeout=10,
        )
        self.assertEqual(res.returncode, 124)
        self.assertLess(time.monotonic() - t0, 4.0)
        self.assertIn("[cmd-timeout]", res.stderr)
        self.assertFalse(is_lock_busy(self.lock_file))

    def test_pty_tostop_no_sigttou_suspension_and_lock_release(self):
        """
        ATT-9966: Verifies running under a PTY with TOSTOP never triggers SIGTTOU
        suspension and releases the flock cleanly both on success and on --cmd-timeout.
        """
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        master_fd, slave_fd = pty.openpty()
        try:
            attrs = termios.tcgetattr(slave_fd)
            attrs[3] |= termios.TOSTOP
            termios.tcsetattr(slave_fd, termios.TCSANOW, attrs)

            def _attach_controlling_pty():
                os.setsid()
                fcntl.ioctl(slave_fd, termios.TIOCSCTTY, 0)

            ok_res = subprocess.run(
                [
                    sys.executable,
                    cli_path,
                    "--lock-file",
                    self.lock_file,
                    "--cmd-timeout",
                    "3.0",
                    "--",
                    "bash",
                    "-c",
                    "echo pty_ok_marker",
                ],
                stdin=slave_fd,
                stdout=slave_fd,
                stderr=slave_fd,
                preexec_fn=_attach_controlling_pty,
                timeout=8,
            )
            self.assertEqual(ok_res.returncode, 0)
            self.assertFalse(is_lock_busy(self.lock_file))

            t0 = time.monotonic()
            to_res = subprocess.run(
                [
                    sys.executable,
                    cli_path,
                    "--lock-file",
                    self.lock_file,
                    "--cmd-timeout",
                    "0.35",
                    "--",
                    "bash",
                    "-c",
                    "echo pty_timeout_marker; sleep 30",
                ],
                stdin=slave_fd,
                stdout=slave_fd,
                stderr=slave_fd,
                preexec_fn=_attach_controlling_pty,
                timeout=8,
            )
            self.assertEqual(to_res.returncode, 124)
            self.assertLess(time.monotonic() - t0, 4.0)
            self.assertFalse(is_lock_busy(self.lock_file))

            # Drain PTY master output and confirm both markers appeared without SIGTTOU freeze
            os.close(slave_fd)
            slave_fd = None
            chunks = []
            while True:
                rlist, _, _ = select.select([master_fd], [], [], 0.2)
                if not rlist:
                    break
                try:
                    data = os.read(master_fd, 4096)
                except OSError:
                    break
                if not data:
                    break
                chunks.append(data.decode("utf-8", errors="replace"))
            pty_output = "".join(chunks)
            self.assertIn("pty_ok_marker", pty_output)
            self.assertIn("pty_timeout_marker", pty_output)
        finally:
            if slave_fd is not None:
                os.close(slave_fd)
            os.close(master_fd)

    @tst("TST-PRO-156.1")
    def test_sigterm_propagates_to_child_process_group_and_releases_lock(self):
        """
        ATT-10390: Verifies SIGTERM sent to parallel_sprint_lock.py terminates the entire
        child + grandchild process group without leaving orphans and releases the flock.
        """
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        child_pid_file = os.path.join(self.temp_dir.name, "child.pid")
        grandchild_pid_file = os.path.join(self.temp_dir.name, "grandchild.pid")
        spawner = (
            "import os, subprocess, sys, time\n"
            "with open(sys.argv[1], 'w') as f:\n"
            "    f.write(str(os.getpid()))\n"
            "p = subprocess.Popen([sys.executable, '-c', 'import time; time.sleep(30)'])\n"
            "with open(sys.argv[2], 'w') as f:\n"
            "    f.write(str(p.pid))\n"
            "p.wait()\n"
        )
        wrapper = subprocess.Popen(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--",
                sys.executable,
                "-c",
                spawner,
                child_pid_file,
                grandchild_pid_file,
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        )
        try:
            deadline = time.monotonic() + 5.0
            while time.monotonic() < deadline:
                if os.path.isfile(child_pid_file) and os.path.isfile(grandchild_pid_file):
                    with open(grandchild_pid_file, "r", encoding="utf-8") as gf:
                        if gf.read().strip():
                            break
                time.sleep(0.02)

            self.assertTrue(os.path.isfile(child_pid_file))
            self.assertTrue(os.path.isfile(grandchild_pid_file))
            self.assertTrue(is_lock_busy(self.lock_file))

            with open(child_pid_file, "r", encoding="utf-8") as cf:
                child_pid = int(cf.read().strip())
            with open(grandchild_pid_file, "r", encoding="utf-8") as gf:
                grandchild_pid = int(gf.read().strip())

            wrapper.send_signal(signal.SIGTERM)
            rc = wrapper.wait(timeout=5)
            self.assertEqual(rc, 128 + signal.SIGTERM)
            self.assertFalse(is_lock_busy(self.lock_file))

            for pid in (child_pid, grandchild_pid):
                with self.assertRaises(ProcessLookupError):
                    os.kill(pid, 0)
        finally:
            if wrapper.poll() is None:
                wrapper.kill()
                wrapper.wait(timeout=5)
            wrapper.stdout.close()
            wrapper.stderr.close()

    @tst("TST-PRO-156.1")
    def test_sigterm_reaps_stubborn_grandchild_even_when_leader_exits_immediately(self):
        """
        ATT-10390 (Bounce 1/5): Verifies _terminate_process_group keeps polling pgid liveness
        and falls back to SIGKILL even when the direct child leader exits immediately on SIGTERM
        while a grandchild ignores SIGTERM.
        """
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        grandchild_pid_file = os.path.join(self.temp_dir.name, "stubborn_grandchild.pid")
        spawner = (
            "import signal, subprocess, sys, time\n"
            "gc_code = 'import signal, time; signal.signal(signal.SIGTERM, signal.SIG_IGN); time.sleep(30)'\n"
            "p = subprocess.Popen([sys.executable, '-c', gc_code])\n"
            "with open(sys.argv[1], 'w') as f:\n"
            "    f.write(str(p.pid))\n"
            "def _exit_now(_s, _f):\n"
            "    sys.exit(0)\n"
            "signal.signal(signal.SIGTERM, _exit_now)\n"
            "while True:\n"
            "    time.sleep(0.5)\n"
        )
        wrapper = subprocess.Popen(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--",
                sys.executable,
                "-c",
                spawner,
                grandchild_pid_file,
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
        )
        try:
            deadline = time.monotonic() + 5.0
            while time.monotonic() < deadline:
                if os.path.isfile(grandchild_pid_file):
                    with open(grandchild_pid_file, "r", encoding="utf-8") as gf:
                        if gf.read().strip():
                            break
                time.sleep(0.02)

            self.assertTrue(os.path.isfile(grandchild_pid_file))
            with open(grandchild_pid_file, "r", encoding="utf-8") as gf:
                grandchild_pid = int(gf.read().strip())

            wrapper.send_signal(signal.SIGTERM)
            rc = wrapper.wait(timeout=6)
            self.assertEqual(rc, 128 + signal.SIGTERM)
            self.assertFalse(is_lock_busy(self.lock_file))

            # Give kernel a brief moment to reap killed grandchild
            dead = False
            for _ in range(25):
                try:
                    os.kill(grandchild_pid, 0)
                    time.sleep(0.02)
                except ProcessLookupError:
                    dead = True
                    break
            self.assertTrue(dead, f"Stubborn grandchild PID {grandchild_pid} survived process-group SIGKILL")
        finally:
            if wrapper.poll() is None:
                wrapper.kill()
                wrapper.wait(timeout=5)
            wrapper.stdout.close()
            wrapper.stderr.close()

    @tst("TST-PRO-156.1")
    def test_sigterm_and_sigint_handlers_restored_after_run_locked(self):
        """ATT-10390: Verifies prior SIGTERM and SIGINT handlers are restored in finally."""
        orig_term = signal.getsignal(signal.SIGTERM)
        orig_int = signal.getsignal(signal.SIGINT)
        sentinel_term = lambda _s, _f: None
        sentinel_int = lambda _s, _f: None
        try:
            signal.signal(signal.SIGTERM, sentinel_term)
            signal.signal(signal.SIGINT, sentinel_int)
            rc = run_locked([sys.executable, "-c", "import sys; sys.exit(0)"], lock_path=self.lock_file)
            self.assertEqual(rc, 0)
            self.assertIs(signal.getsignal(signal.SIGTERM), sentinel_term)
            self.assertIs(signal.getsignal(signal.SIGINT), sentinel_int)
        finally:
            signal.signal(signal.SIGTERM, orig_term)
            signal.signal(signal.SIGINT, orig_int)

    def _write_fake_proc_entry(self, proc_root, pid, ppid, cmdline_args, comm="java"):
        pid_dir = os.path.join(proc_root, str(pid))
        os.makedirs(pid_dir, exist_ok=True)
        with open(os.path.join(pid_dir, "stat"), "w", encoding="utf-8") as sf:
            sf.write(f"{pid} ({comm}) S {ppid} 1 1 0 -1 0 0 0 0 0 0 0 0 20 0 1 0 1 0 0 0\n")
        with open(os.path.join(pid_dir, "cmdline"), "wb") as cf:
            cf.write(b"\x00".join(arg.encode("utf-8") for arg in cmdline_args) + b"\x00")

    @tst("TST-PRO-156.2")
    def test_cleanup_orphaned_gradle_reaps_only_repo_gradle_and_stops_daemon(self):
        """
        ATT-10390: Verifies --cleanup-orphaned-gradle scans mocked /proc, targets only
        repo-scoped Gradle wrapper/worker processes, spares caller/ancestors/unrelated Java,
        uses SIGTERM + SIGKILL fallback, and runs ./gradlew --stop under flock.
        """
        proc_root = os.path.join(self.temp_dir.name, "proc")
        os.makedirs(proc_root, exist_ok=True)

        # Caller + ancestors mentioning repo/Gradle (MUST NEVER be reaped)
        self._write_fake_proc_entry(
            proc_root, 100, 1,
            ["bash", "-c", "/home/rainer/AndroidStudioProjects/aTrainingTracker/gradlew"],
            comm="bash",
        )
        self._write_fake_proc_entry(
            proc_root, 200, 100,
            ["python3", "-m", "unittest", "att_wt_verify_warm", "GradleWorkerMain"],
            comm="python3",
        )
        self._write_fake_proc_entry(
            proc_root, 300, 200,
            ["python3", "tools/parallel_sprint_lock.py", "--cleanup-orphaned-gradle"],
            comm="python3",
        )

        # Repo-scoped orphaned Gradle processes (MUST be reaped)
        self._write_fake_proc_entry(
            proc_root, 401, 3745,
            ["/bin/sh", "/home/rainer/.cache/att_wt_verify_warm/gradlew", ":app:testDebugUnitTest"],
            comm="sh",
        )
        self._write_fake_proc_entry(
            proc_root, 402, 401,
            [
                "java",
                "-Dorg.gradle.internal.worker.tmpdir=/home/rainer/.gemini/antigravity/worktrees/abc/app/build/tmp",
                "worker.org.gradle.process.internal.worker.GradleWorkerMain",
                "'Gradle Test Executor 58'",
            ],
            comm="java",
        )
        self._write_fake_proc_entry(
            proc_root, 403, 1,
            [
                "java",
                "-classpath",
                "/home/rainer/AndroidStudioProjects/aTrainingTracker/gradle/wrapper/gradle-wrapper.jar",
                "org.gradle.wrapper.GradleWrapperMain",
                ":app:lintDebug",
            ],
            comm="java",
        )

        # Unrelated Java, other-repo Gradle, and non-Gradle repo grep (MUST BE IMMUNE)
        self._write_fake_proc_entry(
            proc_root, 501, 1,
            ["java", "-jar", "/opt/elasticsearch/lib/elasticsearch.jar"],
            comm="java",
        )
        self._write_fake_proc_entry(
            proc_root, 502, 1,
            [
                "java",
                "-classpath",
                "/tmp/unrelated-app/gradle/wrapper/gradle-wrapper.jar",
                "org.gradle.wrapper.GradleWrapperMain",
                "test",
            ],
            comm="java",
        )
        self._write_fake_proc_entry(
            proc_root, 503, 1,
            ["rg", "gradlew", "/home/rainer/AndroidStudioProjects/aTrainingTracker"],
            comm="rg",
        )

        ancestors = collect_ancestor_pids(pid=300, proc_root=proc_root)
        self.assertEqual(ancestors, {1, 100, 200, 300})

        repo_markers = ["att_wt_verify_warm", "aTrainingTracker", ".gemini/antigravity/worktrees/"]
        scanned = scan_orphaned_gradle_processes(
            proc_root=proc_root,
            repo_markers=repo_markers,
            self_pid=300,
            ancestor_pids=ancestors,
        )
        self.assertEqual([item["pid"] for item in scanned], [401, 402, 403])

        # Dry run must not signal or stop daemon
        dry_calls = []
        dry_summary = cleanup_orphaned_gradle(
            lock_path=self.lock_file,
            proc_root=proc_root,
            repo_markers=repo_markers,
            dry_run=True,
            kill_fn=lambda pid, sig: dry_calls.append((pid, sig)),
            stop_daemon_fn=lambda _root: (_ for _ in ()).throw(AssertionError("must not stop on dry-run")),
            self_pid=300,
            ancestor_pids=ancestors,
        )
        self.assertTrue(dry_summary["dry_run"])
        self.assertEqual(dry_summary["matched_pids"], [401, 402, 403])
        self.assertEqual(dry_summary["reaped_pids"], [])
        self.assertFalse(dry_summary["daemon_stop_invoked"])
        self.assertEqual(dry_calls, [])

        # Live cleanup: 401 & 402 exit on SIGTERM; 403 ignores SIGTERM and gets SIGKILL
        alive = {100, 200, 300, 401, 402, 403, 501, 502, 503}
        kill_events = []
        daemon_stop_locks = []

        def _fake_kill(pid, sig):
            kill_events.append((pid, sig))
            if pid not in alive:
                raise ProcessLookupError(pid)
            if sig == 0:
                return
            if sig == signal.SIGTERM and pid in (401, 402):
                alive.remove(pid)
            elif sig == signal.SIGKILL:
                alive.discard(pid)

        def _fake_stop_daemon(_root):
            daemon_stop_locks.append(is_lock_busy(self.lock_file))
            return 0

        summary = cleanup_orphaned_gradle(
            lock_path=self.lock_file,
            proc_root=proc_root,
            repo_markers=repo_markers,
            dry_run=False,
            grace_sec=0.08,
            kill_fn=_fake_kill,
            stop_daemon_fn=_fake_stop_daemon,
            self_pid=300,
            ancestor_pids=ancestors,
        )
        self.assertFalse(summary["dry_run"])
        self.assertEqual(summary["reaped_pids"], [401, 402, 403])
        self.assertEqual(summary["sigkilled_pids"], [403])
        self.assertTrue(summary["daemon_stop_invoked"])
        self.assertEqual(summary["daemon_stop_rc"], 0)
        self.assertEqual(daemon_stop_locks, [True])
        self.assertFalse(is_lock_busy(self.lock_file))
        self.assertEqual(alive, {100, 200, 300, 501, 502, 503})
        self.assertIn((403, signal.SIGTERM), kill_events)
        self.assertIn((403, signal.SIGKILL), kill_events)
        for immune_pid in (100, 200, 300, 501, 502, 503):
            self.assertFalse(any(p == immune_pid for p, _ in kill_events))

    @tst("TST-PRO-156.2")
    def test_cli_cleanup_orphaned_gradle_dry_run_outputs_json(self):
        """ATT-10390: Verifies CLI --cleanup-orphaned-gradle --dry-run emits valid JSON safely."""
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--cleanup-orphaned-gradle",
                "--dry-run",
            ],
            capture_output=True,
            text=True,
            timeout=10,
        )
        self.assertEqual(res.returncode, 0, res.stderr)
        payload = json.loads(res.stdout)
        self.assertTrue(payload["dry_run"])
        self.assertEqual(payload["reaped_pids"], [])
        self.assertFalse(payload["daemon_stop_invoked"])
        self.assertFalse(is_lock_busy(self.lock_file))

    @tst("TST-PRO-156.2")
    def test_cleanup_orphaned_gradle_reaps_lock_holder_without_deadlock_and_dry_run_never_locks(self):
        """
        ATT-10390 (Bounce 1/5): Verifies cleanup_orphaned_gradle reaps orphans BEFORE acquiring
        sprint_lock (so an orphan holding /tmp/att_build_merge.lock never deadlocks cleanup),
        and --dry-run never waits on the lock.
        """
        holder_ready = os.path.join(self.temp_dir.name, "holder_ready")
        holder_script = (
            "import fcntl, os, sys, time\n"
            "fd = os.open(sys.argv[1], os.O_CREAT | os.O_RDWR, 0o666)\n"
            "fcntl.flock(fd, fcntl.LOCK_EX)\n"
            "with open(sys.argv[2], 'w') as f:\n"
            "    f.write('locked')\n"
            "time.sleep(30)\n"
        )
        holder = subprocess.Popen(
            [sys.executable, "-c", holder_script, self.lock_file, holder_ready],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        try:
            deadline = time.monotonic() + 5.0
            while time.monotonic() < deadline and not os.path.isfile(holder_ready):
                time.sleep(0.02)
            self.assertTrue(is_lock_busy(self.lock_file))

            proc_root = os.path.join(self.temp_dir.name, "proc_lock_holder")
            self._write_fake_proc_entry(
                proc_root,
                holder.pid,
                1,
                ["/bin/sh", "/home/rainer/.cache/att_wt_verify_warm/gradlew", ":app:testDebugUnitTest"],
                comm="sh",
            )
            markers = ["att_wt_verify_warm", "aTrainingTracker"]

            # 1. --dry-run must NOT wait on held lock
            dry_summary = cleanup_orphaned_gradle(
                lock_path=self.lock_file,
                timeout_sec=0.05,
                proc_root=proc_root,
                repo_markers=markers,
                dry_run=True,
                self_pid=999998,
                ancestor_pids={1, 999998},
            )
            self.assertEqual(dry_summary["matched_pids"], [holder.pid])
            self.assertFalse(dry_summary["daemon_stop_invoked"])
            self.assertTrue(is_lock_busy(self.lock_file))

            # 2. Live cleanup must reap lock-holding orphan BEFORE acquiring lock for --stop
            stop_locks = []
            summary = cleanup_orphaned_gradle(
                lock_path=self.lock_file,
                timeout_sec=1.0,
                proc_root=proc_root,
                repo_markers=markers,
                dry_run=False,
                grace_sec=0.5,
                stop_daemon_fn=lambda _root: (stop_locks.append(is_lock_busy(self.lock_file)) or 0),
                self_pid=999998,
                ancestor_pids={1, 999998},
            )
            holder.wait(timeout=5)
            self.assertEqual(summary["reaped_pids"], [holder.pid])
            self.assertTrue(summary["daemon_stop_invoked"])
            self.assertEqual(stop_locks, [True])
            self.assertFalse(is_lock_busy(self.lock_file))
        finally:
            if holder.poll() is None:
                holder.kill()
                holder.wait(timeout=5)
            holder.stdout.close()
            holder.stderr.close()

    @tst("TST-PRO-156.2")
    def test_is_repo_gradle_process_rejects_non_gradle_tools_mentioning_repo_or_gradlew(self):
        """
        ATT-10390 (Bounce 1/5): Verifies tightened executable/JVM matching rejects editors,
        git, rg, bash -c, and non-Gradle Java tools while matching authentic Gradle wrappers/workers.
        """
        markers = ["att_wt_verify_warm", "aTrainingTracker", ".gemini/antigravity/worktrees/"]
        self.assertTrue(
            is_repo_gradle_process(
                ["/home/rainer/.cache/att_wt_verify_warm/gradlew", ":app:testDebugUnitTest"],
                repo_markers=markers,
            )
        )
        self.assertTrue(
            is_repo_gradle_process(
                [
                    "flock",
                    "-w",
                    "600",
                    "/tmp/att_build_merge.lock",
                    "java",
                    "-classpath",
                    "/home/rainer/AndroidStudioProjects/aTrainingTracker/gradle/wrapper/gradle-wrapper.jar",
                    "org.gradle.wrapper.GradleWrapperMain",
                    ":app:lintDebug",
                ],
                repo_markers=markers,
            )
        )
        for non_gradle in (
            ["vim", "/home/rainer/AndroidStudioProjects/aTrainingTracker/gradlew"],
            ["git", "commit", "-m", "ATT-10390 gradlew aTrainingTracker"],
            ["bash", "-c", "echo /home/rainer/AndroidStudioProjects/aTrainingTracker/gradlew"],
            ["python3", "-m", "unittest", "att_wt_verify_warm", "GradleWorkerMain"],
            ["java", "-jar", "/opt/tools/aTrainingTracker-helper.jar"],
        ):
            self.assertFalse(is_repo_gradle_process(non_gradle, repo_markers=markers), non_gradle)

    @tst("TST-PRO-156.2")
    def test_has_repo_worktree_path_strict_boundaries_for_absolute_markers(self):
        """
        ATT-10390 (Bounce 2/5): Verifies absolute discovered worktree markers without trailing
        slashes enforce strict path boundaries (rejecting sibling prefixes like
        aTrainingTracker-other or att_wt_verify_warm2 while accepting authentic repo paths).
        """
        abs_markers = [
            "/home/rainer/AndroidStudioProjects/aTrainingTracker",
            "/home/rainer/.cache/att_wt_verify_warm",
            ".gemini/antigravity/worktrees/",
        ]
        self.assertTrue(
            is_repo_gradle_process(
                ["/home/rainer/AndroidStudioProjects/aTrainingTracker/gradlew", ":app:testDebugUnitTest"],
                repo_markers=abs_markers,
            )
        )
        self.assertTrue(
            is_repo_gradle_process(
                ["/home/rainer/.cache/att_wt_verify_warm/gradlew", ":app:testDebugUnitTest"],
                repo_markers=abs_markers,
            )
        )
        self.assertFalse(
            is_repo_gradle_process(
                ["/home/rainer/AndroidStudioProjects/aTrainingTracker-other/gradlew", ":app:testDebugUnitTest"],
                repo_markers=abs_markers,
            )
        )
        self.assertFalse(
            is_repo_gradle_process(
                ["/home/rainer/.cache/att_wt_verify_warm2/gradlew", ":app:testDebugUnitTest"],
                repo_markers=abs_markers,
            )
        )

    @tst("TST-PRO-156.3")
    def test_pre_ceremony2_cleanup_wiring_and_skill_governance_contracts(self):
        """
        ATT-10390: Verifies schicht-orchestrator, sprint-planner, and aspice_governance.md
        place --cleanup-orphaned-gradle and agent_emulator.py shutdown after kill_all and before
        Lean Tier-2 Gate (:app:lintDebug) while preserving end-of-Ceremony-2 ./gradlew --stop.
        """
        repo_root = os.path.abspath(os.path.join(_TOOLS_DIR, ".."))
        checks = [
            os.path.join(repo_root, ".agents", "skills", "schicht-orchestrator", "SKILL.md"),
            os.path.join(repo_root, ".agents", "skills", "sprint-planner", "SKILL.md"),
        ]
        for path in checks:
            with open(path, "r", encoding="utf-8") as fh:
                text = fh.read()
            self.assertIn("parallel_sprint_lock.py --cleanup-orphaned-gradle", text, path)
            self.assertIn("agent_emulator.py shutdown", text, path)
            self.assertIn("./gradlew --stop", text, path)

            kill_positions = [
                pos
                for pat in ('Action="kill_all"', "Action='kill_all'")
                for pos in [text.find(pat)]
                if pos != -1
            ]
            self.assertTrue(kill_positions, path)
            kill_idx = min(kill_positions)
            cleanup_idx = text.find("--cleanup-orphaned-gradle")
            emu_idx = text.find("agent_emulator.py shutdown", cleanup_idx)
            tier2_idx = min(
                pos
                for pat in (":app:lintDebug", "Lean Tier-2 Gate", "Tier-2 Gate")
                for pos in [text.find(pat, cleanup_idx)]
                if pos != -1
            )

            self.assertNotEqual(cleanup_idx, -1, path)
            self.assertNotEqual(emu_idx, -1, path)
            self.assertLess(kill_idx, cleanup_idx, path)
            self.assertLess(cleanup_idx, emu_idx, path)
            self.assertLess(emu_idx, tier2_idx, path)

        gov_path = os.path.join(repo_root, ".agents", "rules", "aspice_governance.md")
        with open(gov_path, "r", encoding="utf-8") as fh:
            gov = fh.read()
        self.assertIn("orphaned Gradle", gov)
        import re as _re
        ver_match = _re.search(r"\*\*Version\*\*:\s*(\d+)\.(\d+)\.(\d+)", gov)
        self.assertIsNotNone(ver_match)
        self.assertGreaterEqual(tuple(int(x) for x in ver_match.groups()), (1, 0, 46))


class TestAtt10279FlockHardening(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.1: PID-bound sprint_lock re-entrancy, realpath compare, 0o600 mode & default-path scoping."""

    @tst("TST-PRO-181.1")
    def test_sprint_lock_pid_bound_reentrancy_realpath_0600_and_default_path_scoping(self):
        import stat
        from unittest.mock import patch
        import parallel_sprint_lock as psl

        with tempfile.TemporaryDirectory() as tmpdir:
            real_lock = os.path.join(tmpdir, "sprint_default.lock")
            link_lock = os.path.join(tmpdir, "sprint_symlink.lock")
            custom_lock = os.path.join(tmpdir, "custom_temp.lock")
            os.symlink(real_lock, link_lock)

            # Custom temp lock creates 0o600 file and does NOT export ATT_SPRINT_LOCK_* env vars
            with patch.dict(os.environ, {}, clear=False):
                for k in ("ATT_SPRINT_LOCK_HELD", "ATT_SPRINT_LOCK_OWNER_PID", "ATT_SPRINT_LOCK_PATH"):
                    os.environ.pop(k, None)
                with psl.sprint_lock(lock_path=custom_lock, timeout_sec=1.0):
                    self.assertNotIn("ATT_SPRINT_LOCK_HELD", os.environ)
                    self.assertNotIn("ATT_SPRINT_LOCK_OWNER_PID", os.environ)
                self.assertEqual(stat.S_IMODE(os.stat(custom_lock).st_mode), 0o600)

            # Default lock exports PID-bound env vars (preserving ATT_SPRINT_LOCK_HELD="1" for ./gradlew)
            with patch.object(psl, "DEFAULT_LOCK_FILE", real_lock), patch.dict(os.environ, {}, clear=False):
                for k in ("ATT_SPRINT_LOCK_HELD", "ATT_SPRINT_LOCK_OWNER_PID", "ATT_SPRINT_LOCK_PATH"):
                    os.environ.pop(k, None)
                with psl.sprint_lock(lock_path=link_lock, timeout_sec=1.0):
                    self.assertEqual(os.environ.get("ATT_SPRINT_LOCK_HELD"), "1")
                    self.assertEqual(os.environ.get("ATT_SPRINT_LOCK_OWNER_PID"), str(os.getpid()))
                    self.assertEqual(os.environ.get("ATT_SPRINT_LOCK_PATH"), os.path.realpath(real_lock))
                    # Nested call via symlink path succeeds re-entrantly
                    with psl.sprint_lock(lock_path=link_lock, timeout_sec=0.1) as nested_fd:
                        self.assertEqual(nested_fd, -1)
                    # Active child subprocess inherits valid ancestor PID + live flock -> re-entrant
                    child_res = subprocess.run(
                        [
                            sys.executable,
                            "-c",
                            (
                                "import sys; sys.path.insert(0, 'tools'); "
                                "import parallel_sprint_lock as p; "
                                f"p.DEFAULT_LOCK_FILE = {real_lock!r}; "
                                f"cm = p.sprint_lock(lock_path={link_lock!r}, timeout_sec=0.1); "
                                "fd = cm.__enter__(); cm.__exit__(None, None, None); "
                                "assert fd == -1, f'expected -1 got {fd}'"
                            ),
                        ],
                        capture_output=True,
                        text=True,
                        timeout=10,
                    )
                    self.assertEqual(child_res.returncode, 0, child_res.stderr)
                self.assertNotIn("ATT_SPRINT_LOCK_HELD", os.environ)
                self.assertNotIn("ATT_SPRINT_LOCK_OWNER_PID", os.environ)

            # Bare ATT_SPRINT_LOCK_HELD=1 or stale PID must NOT bypass an externally held flock
            holder_code = (
                "import fcntl, os, sys, time\n"
                "fd = os.open(sys.argv[1], os.O_CREAT | os.O_RDWR, 0o600)\n"
                "fcntl.flock(fd, fcntl.LOCK_EX)\n"
                "print('READY', flush=True)\n"
                "time.sleep(10)\n"
            )
            holder = subprocess.Popen(
                [sys.executable, "-c", holder_code, real_lock],
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                text=True,
            )
            try:
                self.assertEqual(holder.stdout.readline().strip(), "READY")
                with patch.object(psl, "DEFAULT_LOCK_FILE", real_lock):
                    with patch.dict(os.environ, {"ATT_SPRINT_LOCK_HELD": "1"}, clear=False):
                        os.environ.pop("ATT_SPRINT_LOCK_OWNER_PID", None)
                        with self.assertRaises(TimeoutError):
                            with psl.sprint_lock(lock_path=link_lock, timeout_sec=0.12):
                                pass
                    with patch.dict(
                        os.environ,
                        {"ATT_SPRINT_LOCK_HELD": "1", "ATT_SPRINT_LOCK_OWNER_PID": "999999"},
                        clear=False,
                    ):
                        with self.assertRaises(TimeoutError):
                            with psl.sprint_lock(lock_path=link_lock, timeout_sec=0.12):
                                pass
            finally:
                holder.terminate()
                holder.wait(timeout=5)
                holder.stdout.close()
                holder.stderr.close()

    @tst("TST-PRO-125.1")
    def test_att_11029_merge_ticket_fast_skip_and_timeout_lock_release(self):
        """
        ATT-11029: Under flock, unchanged-sprint-HEAD Stage-6-verified merge skips Gradle,
        whereas timeout via --cmd-timeout rolls back cleanly and releases the flock.
        """
        from unittest.mock import patch

        with tempfile.TemporaryDirectory() as tmpdir:
            lock_f = os.path.join(tmpdir, "att11029.lock")
            repo = os.path.join(tmpdir, "repo")
            os.makedirs(repo, exist_ok=True)
            sprint_branch = "sprint/2026-12-30_02_Spät"
            subprocess.run(["git", "init", "-b", sprint_branch], cwd=repo, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.name", "Tester"], cwd=repo, check=True)
            subprocess.run(["git", "config", "user.email", "tester@example.com"], cwd=repo, check=True)
            with open(os.path.join(repo, ".gitignore"), "w", encoding="utf-8") as fh:
                fh.write("gradlew_args.log\n")
            gradlew = os.path.join(repo, "gradlew")
            with open(gradlew, "w", encoding="utf-8") as fh:
                fh.write("#!/usr/bin/env bash\necho \"$*\" >> \"$(dirname \"$0\")/gradlew_args.log\"\nsleep 30\n")
            os.chmod(gradlew, 0o755)
            subprocess.run(["git", "add", ".gitignore", "gradlew"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-m", "Init"], cwd=repo, check=True, capture_output=True)

            wt = os.path.join(tmpdir, "wt_feat")
            subprocess.run(
                ["git", "worktree", "add", "-b", "feature/ATT-11029", wt, sprint_branch],
                cwd=repo,
                check=True,
                capture_output=True,
            )
            kt_rel = os.path.join("app", "src", "main", "java", "FlockFast.kt")
            os.makedirs(os.path.join(wt, os.path.dirname(kt_rel)), exist_ok=True)
            with open(os.path.join(wt, kt_rel), "w", encoding="utf-8") as fh:
                fh.write("class FlockFast\n")
            subprocess.run(["git", "add", kt_rel], cwd=wt, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-11029: kt"], cwd=wt, check=True, capture_output=True)

            # With --skip-verdict-check (verify_stage6_verdict=False) and short cmd_timeout_sec,
            # smoke check runs, times out, rolls back, and releases the flock.
            with self.assertRaises(RuntimeError) as ctx:
                run_merge_ticket(
                    ticket_key="ATT-11029",
                    sprint=sprint_branch,
                    summary="ATT-11029: timeout under flock",
                    cwd=repo,
                    lock_path=lock_f,
                    verify_stage6_verdict=False,
                    cmd_timeout_sec=0.25,
                )
            self.assertIn(":app:compilePlayDebugUnitTestKotlin timed out", str(ctx.exception))
            self.assertFalse(is_lock_busy(lock_f))

            # With Stage 6 PASS verified and unchanged sprint HEAD, fast-path skips sleeping gradlew and merges cleanly
            with patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
                 patch("jira_util.get_actor_provenance", return_value={}), \
                 patch("jira_util.get_stage6_provenance", return_value={}):
                rc = run_merge_ticket(
                    ticket_key="ATT-11029",
                    sprint=sprint_branch,
                    summary="ATT-11029: fast skip under flock",
                    cwd=repo,
                    lock_path=lock_f,
                    verify_stage6_verdict=True,
                )
            self.assertEqual(rc, 0)
            self.assertFalse(is_lock_busy(lock_f))
            self.assertTrue(os.path.isfile(os.path.join(repo, kt_rel)))


if __name__ == "__main__":
    unittest.main()
