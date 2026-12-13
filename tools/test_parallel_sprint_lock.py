#!/usr/bin/env python3
"""
test_parallel_sprint_lock.py

Unit and integration tests for post-squash compile smoke checking and rollback
in tools/parallel_sprint_lock.py --merge-ticket (ATT-9898 / REQ-PRO-125 / TST-PRO-125).
"""

import importlib.util
import os
import stat
import subprocess
import sys
import tempfile
import unittest

_TOOLS_DIR = os.path.dirname(os.path.abspath(__file__))
if _TOOLS_DIR not in sys.path:
    sys.path.insert(0, _TOOLS_DIR)

_SIBLING_PSL_PATH = os.path.abspath(os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py"))
_cached_psl = sys.modules.get("parallel_sprint_lock")
if _cached_psl is not None and os.path.abspath(getattr(_cached_psl, "__file__", "") or "") == _SIBLING_PSL_PATH:
    _psl_mod = _cached_psl
else:
    _psl_spec = importlib.util.spec_from_file_location("_att_sibling_parallel_sprint_lock_smoke", _SIBLING_PSL_PATH)
    _psl_mod = importlib.util.module_from_spec(_psl_spec)
    _psl_spec.loader.exec_module(_psl_mod)

_has_kotlin_or_java_changes = _psl_mod._has_kotlin_or_java_changes
run_merge_ticket = _psl_mod.run_merge_ticket

from verify_requirement_governance import tst


class TestMergeTicketCompileSmokeCheck(unittest.TestCase):
    """ATT-9898: Validates incremental post-squash :app:compileDebugUnitTestKotlin smoke check and rollback."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_merge_smoke.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    def _init_git_repo(self, gradlew_exit_code=0, gradlew_output="BUILD SUCCESSFUL"):
        main_repo = os.path.join(self.temp_dir.name, "main_repo")
        os.makedirs(main_repo, exist_ok=True)
        subprocess.run(["git", "init", "-b", "sprint/2026-11-30_01_Früh"], cwd=main_repo, check=True, capture_output=True)
        subprocess.run(["git", "config", "user.name", "Test Agent"], cwd=main_repo, check=True)
        subprocess.run(["git", "config", "user.email", "test@atrainingtracker.local"], cwd=main_repo, check=True)

        with open(os.path.join(main_repo, "README.md"), "w", encoding="utf-8") as f:
            f.write("# Base Repo\n")
        with open(os.path.join(main_repo, ".gitignore"), "w", encoding="utf-8") as f:
            f.write("gradlew_args.log\nlocal.properties\n")

        gradlew_path = os.path.join(main_repo, "gradlew")
        with open(gradlew_path, "w", encoding="utf-8") as f:
            f.write(
                "#!/usr/bin/env bash\n"
                "echo \"$*\" >> \"$(dirname \"$0\")/gradlew_args.log\"\n"
                f"echo {gradlew_output!r} >&2\n"
                f"exit {int(gradlew_exit_code)}\n"
            )
        os.chmod(gradlew_path, os.stat(gradlew_path).st_mode | stat.S_IXUSR | stat.S_IRUSR)

        subprocess.run(["git", "add", "README.md", ".gitignore", "gradlew"], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "Initial sprint baseline"], cwd=main_repo, check=True, capture_output=True)
        return main_repo

    def test_has_kotlin_or_java_changes_helper(self):
        """Detects .kt and .java paths case-insensitively and ignores docs/python/xml."""
        self.assertTrue(_has_kotlin_or_java_changes(["app/src/test/java/FooTest.kt"]))
        self.assertTrue(_has_kotlin_or_java_changes(["docs/README.md", "app/src/main/java/Bar.java"]))
        self.assertTrue(_has_kotlin_or_java_changes(["app/src/main/java/Upper.KT"]))
        self.assertFalse(_has_kotlin_or_java_changes(["docs/README.md", "tools/parallel_sprint_lock.py", "app/src/main/res/values/strings.xml"]))
        self.assertFalse(_has_kotlin_or_java_changes([]))

    @tst("TST-PRO-125.1")
    def test_merge_ticket_runs_incremental_smoke_check_on_kotlin_change_and_passes(self):
        """Kotlin changes invoke ./gradlew :app:compileDebugUnitTestKotlin (without --rerun-tasks or -PstampGitHash=true) and squash cleanly."""
        main_repo = self._init_git_repo(gradlew_exit_code=0, gradlew_output="> Task :app:compileDebugUnitTestKotlin UP-TO-DATE")
        wt_feat = os.path.join(self.temp_dir.name, "wt_kt")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9898-KT", wt_feat, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "test", "java", "SmokePassTest.kt")
        os.makedirs(os.path.join(wt_feat, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt_feat, kt_rel), "w", encoding="utf-8") as f:
            f.write("class SmokePassTest\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9898-KT: add test"], cwd=wt_feat, check=True, capture_output=True)

        ret = run_merge_ticket(
            ticket_key="ATT-9898-KT",
            sprint="sprint/2026-11-30_01_Früh",
            summary="ATT-9898-KT: Kotlin smoke pass",
            cwd=main_repo,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
        )
        self.assertEqual(ret, 0)
        self.assertTrue(os.path.isfile(os.path.join(main_repo, kt_rel)))

        args_log = os.path.join(main_repo, "gradlew_args.log")
        self.assertTrue(os.path.isfile(args_log))
        with open(args_log, "r", encoding="utf-8") as f:
            recorded = f.read().strip()
        self.assertEqual(recorded, ":app:compileDebugUnitTestKotlin")
        self.assertNotIn("--rerun-tasks", recorded)
        self.assertNotIn("-PstampGitHash=true", recorded)

    def test_merge_ticket_runs_smoke_check_on_java_change_and_links_local_properties(self):
        """Java changes invoke ./gradlew :app:compileDebugUnitTestKotlin and link main_repo local.properties in cross-worktree cold invocations."""
        main_repo = self._init_git_repo(gradlew_exit_code=0, gradlew_output="BUILD SUCCESSFUL")
        with open(os.path.join(main_repo, "local.properties"), "w", encoding="utf-8") as f:
            f.write("sdk.dir=/fake/android/sdk\n")

        wt_feat = os.path.join(self.temp_dir.name, "wt_java")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9898-JAVA", wt_feat, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        java_rel = os.path.join("app", "src", "main", "java", "SmokeJava.java")
        os.makedirs(os.path.join(wt_feat, os.path.dirname(java_rel)), exist_ok=True)
        with open(os.path.join(wt_feat, java_rel), "w", encoding="utf-8") as f:
            f.write("public class SmokeJava {}\n")
        subprocess.run(["git", "add", java_rel], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9898-JAVA: add java"], cwd=wt_feat, check=True, capture_output=True)

        ret = run_merge_ticket(
            ticket_key="ATT-9898-JAVA",
            sprint="sprint/2026-11-30_01_Früh",
            summary="ATT-9898-JAVA: Java smoke pass",
            cwd=wt_feat,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
        )
        self.assertEqual(ret, 0)
        self.assertTrue(os.path.exists(os.path.join(wt_feat, "local.properties")))
        with open(os.path.join(wt_feat, "gradlew_args.log"), "r", encoding="utf-8") as f:
            self.assertEqual(f.read().strip(), ":app:compileDebugUnitTestKotlin")

    def test_merge_ticket_skips_compile_smoke_check_when_only_docs_or_python_changed(self):
        """Non-Kotlin/Java merges skip ./gradlew cleanly without invoking Gradle."""
        main_repo = self._init_git_repo(gradlew_exit_code=99, gradlew_output="MUST_NOT_RUN")
        wt_docs = os.path.join(self.temp_dir.name, "wt_docs")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9898-DOC", wt_docs, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_docs, "notes.md"), "w", encoding="utf-8") as f:
            f.write("docs only\n")
        subprocess.run(["git", "add", "notes.md"], cwd=wt_docs, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9898-DOC: docs"], cwd=wt_docs, check=True, capture_output=True)

        ret = run_merge_ticket(
            ticket_key="ATT-9898-DOC",
            sprint="sprint/2026-11-30_01_Früh",
            summary="ATT-9898-DOC: docs merge",
            cwd=main_repo,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
        )
        self.assertEqual(ret, 0)
        self.assertFalse(os.path.exists(os.path.join(main_repo, "gradlew_args.log")))
        self.assertTrue(os.path.isfile(os.path.join(main_repo, "notes.md")))

    def test_merge_ticket_rolls_back_cleanly_on_compile_failure_cross_worktree(self):
        """Compile failure aborts before committing, keeps sprint and feature branches intact, and leaves index/working tree clean."""
        main_repo = self._init_git_repo(
            gradlew_exit_code=1,
            gradlew_output="e: TrainingApplicationLapTest.kt:42:5 Conflicting overloads: getApplicationContext()",
        )
        sprint_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True
        ).strip()

        wt_feat = os.path.join(self.temp_dir.name, "wt_fail_cross")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9898-FAIL", wt_feat, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "test", "java", "BrokenLapTest.kt")
        os.makedirs(os.path.join(wt_feat, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt_feat, kt_rel), "w", encoding="utf-8") as f:
            f.write("class BrokenLapTest\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9898-FAIL: broken kt"], cwd=wt_feat, check=True, capture_output=True)
        feat_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/feature/ATT-9898-FAIL"], cwd=main_repo, text=True
        ).strip()

        with self.assertRaises(RuntimeError) as ctx:
            run_merge_ticket(
                ticket_key="ATT-9898-FAIL",
                sprint="sprint/2026-11-30_01_Früh",
                summary="ATT-9898-FAIL: broken squash",
                cwd=main_repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
            )
        self.assertIn(":app:compileDebugUnitTestKotlin", str(ctx.exception))
        self.assertIn("Conflicting overloads", str(ctx.exception))

        # Sprint and feature branches must be untouched
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True).strip(),
            sprint_before,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/feature/ATT-9898-FAIL"], cwd=main_repo, text=True).strip(),
            feat_before,
        )
        # Main worktree must be back on sprint branch with clean index and working tree
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=main_repo, text=True).strip(),
            "sprint/2026-11-30_01_Früh",
        )
        self.assertEqual(
            subprocess.check_output(["git", "diff", "--cached", "--name-only"], cwd=main_repo, text=True).strip(),
            "",
        )
        self.assertEqual(
            subprocess.check_output(["git", "status", "--porcelain"], cwd=main_repo, text=True).strip(),
            "",
        )
        self.assertFalse(os.path.exists(os.path.join(main_repo, kt_rel)))
        # Sibling feature worktree must be restored to feature branch cleanly
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=wt_feat, text=True).strip(),
            "feature/ATT-9898-FAIL",
        )

    def test_merge_ticket_rolls_back_cleanly_on_compile_failure_in_feature_worktree(self):
        """Compile failure inside the feature worktree restores feature/<KEY> cleanly and leaves sprint untouched."""
        main_repo = self._init_git_repo(
            gradlew_exit_code=1,
            gradlew_output="e: Compilation error",
        )
        sprint_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True
        ).strip()

        wt_feat = os.path.join(self.temp_dir.name, "wt_fail_infeat")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9898-INFEAT", wt_feat, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "main", "java", "BrokenMain.kt")
        os.makedirs(os.path.join(wt_feat, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt_feat, kt_rel), "w", encoding="utf-8") as f:
            f.write("class BrokenMain\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9898-INFEAT: broken"], cwd=wt_feat, check=True, capture_output=True)
        feat_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/feature/ATT-9898-INFEAT"], cwd=main_repo, text=True
        ).strip()

        with self.assertRaises(RuntimeError):
            run_merge_ticket(
                ticket_key="ATT-9898-INFEAT",
                sprint="sprint/2026-11-30_01_Früh",
                summary="ATT-9898-INFEAT: broken squash",
                cwd=wt_feat,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
            )

        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True).strip(),
            sprint_before,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/feature/ATT-9898-INFEAT"], cwd=main_repo, text=True).strip(),
            feat_before,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=wt_feat, text=True).strip(),
            "feature/ATT-9898-INFEAT",
        )
        self.assertEqual(
            subprocess.check_output(["git", "diff", "--cached", "--name-only"], cwd=wt_feat, text=True).strip(),
            "",
        )
        self.assertEqual(
            subprocess.check_output(["git", "status", "--porcelain"], cwd=wt_feat, text=True).strip(),
            "",
        )

    def test_cli_merge_ticket_exits_nonzero_on_compile_failure(self):
        """CLI --merge-ticket exits non-zero when post-squash compile smoke fails and leaves sprint untouched."""
        main_repo = self._init_git_repo(gradlew_exit_code=1, gradlew_output="e: CLI compile fail")
        sprint_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True
        ).strip()

        wt_feat = os.path.join(self.temp_dir.name, "wt_cli_fail")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9898-CLI", wt_feat, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "test", "java", "CliBrokenTest.kt")
        os.makedirs(os.path.join(wt_feat, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt_feat, kt_rel), "w", encoding="utf-8") as f:
            f.write("class CliBrokenTest\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9898-CLI: broken"], cwd=wt_feat, check=True, capture_output=True)

        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--skip-verdict-check",
                "--merge-ticket",
                "ATT-9898-CLI",
                "--sprint",
                "sprint/2026-11-30_01_Früh",
                "--summary",
                "ATT-9898-CLI: broken",
            ],
            cwd=main_repo,
            capture_output=True,
            text=True,
        )
        self.assertEqual(res.returncode, 1)
        self.assertIn(":app:compileDebugUnitTestKotlin", res.stderr)
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True).strip(),
            sprint_before,
        )

    def test_tst_pro_151_2_merge_ticket_rejects_ungated_keys_and_chore_code_smuggling(self):
        """ATT-9518 (C-04 AC 2): Refuse non-ATT keys, non-numeric Stage-6 bypass when Jira env exists, and chore(...) merges touching gated code/test files."""
        main_repo = self._init_git_repo(gradlew_exit_code=0)
        sprint_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True
        ).strip()

        # 1. Non-ATT ticket key rejected immediately
        with self.assertRaises(RuntimeError) as ctx_bad_key:
            run_merge_ticket(
                ticket_key="tier2-fixup",
                sprint="sprint/2026-11-30_01_Früh",
                summary="tier2-fixup: patch test",
                cwd=main_repo,
                lock_path=self.lock_file,
            )
        self.assertIn("invalid ticket key", str(ctx_bad_key.exception).lower())

        # 2. Non-numeric ATT-* key rejected when .env.jira is present (closes Stage-6 bypass)
        with open(os.path.join(main_repo, ".env.jira"), "w", encoding="utf-8") as f:
            f.write("JIRA_URL=https://example.invalid\n")
        with self.assertRaises(RuntimeError) as ctx_non_num:
            run_merge_ticket(
                ticket_key="ATT-FAKE",
                sprint="sprint/2026-11-30_01_Früh",
                summary="ATT-FAKE: bypass test",
                cwd=main_repo,
                lock_path=self.lock_file,
            )
        self.assertIn("non-numeric", str(ctx_non_num.exception).lower())
        os.unlink(os.path.join(main_repo, ".env.jira"))

        # 3. chore(...) summary touching app/src/test/ is rejected and rolled back cleanly
        wt_chore = os.path.join(self.temp_dir.name, "wt_chore_smuggle")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9518", wt_chore, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "test", "java", "SmuggledTest.kt")
        os.makedirs(os.path.join(wt_chore, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt_chore, kt_rel), "w", encoding="utf-8") as f:
            f.write("class SmuggledTest\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt_chore, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9518: add test"], cwd=wt_chore, check=True, capture_output=True)

        with self.assertRaises(RuntimeError) as ctx_chore:
            run_merge_ticket(
                ticket_key="ATT-9518",
                sprint="sprint/2026-11-30_01_Früh",
                summary="chore(ceremony2): ATT-9518 smuggle test edit",
                cwd=wt_chore,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
            )
        self.assertIn("chore(...)", str(ctx_chore.exception))
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/sprint/2026-11-30_01_Früh"], cwd=main_repo, text=True).strip(),
            sprint_before,
        )

    def test_att_9525_merge_ticket_preserves_rainer_blind_author_and_extracts_stage6_provenance(self):
        """
        ATT-9525 (AC 1 & AC 2): --merge-ticket preserves Rainer Blind as Git Author,
        auto-extracts Stage 6 reviewer vendor/model from Jira provenance, honors CLI flags
        (--agent-model, --reviewer-model, --reviewer-vendor), falls back to 'unspecified'
        instead of 'flash', and never emits synthetic Human-Approved.
        """
        from unittest.mock import patch

        main_repo = self._init_git_repo(gradlew_exit_code=0)
        subprocess.run(["git", "config", "user.name", "Rainer Blind"], cwd=main_repo, check=True)
        subprocess.run(["git", "config", "user.email", "rainer.blind@gmail.com"], cwd=main_repo, check=True)

        # 1. Auto-extraction from Jira [STAGE6-PROVENANCE] with unspecified author model (never 'flash')
        wt_auto = os.path.join(self.temp_dir.name, "wt_prov_auto")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9525", wt_auto, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_auto, "auto.txt"), "w", encoding="utf-8") as f:
            f.write("auto provenance\n")
        subprocess.run(["git", "add", "auto.txt"], cwd=wt_auto, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9525: work"], cwd=wt_auto, check=True, capture_output=True)

        clean_env = {
            k: v for k, v in os.environ.items()
            if k not in (
                "AGENT_ROLE", "JIRA_ACTOR", "AGENT_MODEL", "ATT_AGENT_MODEL",
                "REVIEWED_BY", "REVIEWER_MODEL", "REVIEWER_VENDOR",
                "STAGE6_REVIEWER_MODEL", "STAGE6_REVIEWER_VENDOR",
            )
        }
        with patch.dict(os.environ, clean_env, clear=True), \
             patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch(
                 "jira_util.get_stage6_provenance",
                 return_value={
                     "vendor": "anthropic",
                     "model": "claude-sonnet-5-5-high",
                     "author_vendor": "google",
                     "independent": "true",
                     "fallback": "none",
                 },
             ):
            rc = run_merge_ticket(
                ticket_key="ATT-9525",
                sprint="sprint/2026-11-30_01_Früh",
                summary="ATT-9525: Auto-extracted Stage 6 provenance",
                cwd=wt_auto,
                lock_path=self.lock_file,
                verify_stage6_verdict=True,
            )
            self.assertEqual(rc, 0)

        author_line = subprocess.check_output(
            ["git", "log", "-1", "--format=%an <%ae>", "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            text=True,
        ).strip()
        self.assertEqual(author_line, "Rainer Blind <rainer.blind@gmail.com>")
        commit_body = subprocess.check_output(
            ["git", "log", "-1", "--format=%B", "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            text=True,
        )
        self.assertIn("Agent-Role: agent1", commit_body)
        self.assertIn("Agent-Model: unspecified", commit_body)
        self.assertNotIn("Agent-Model: flash", commit_body)
        self.assertIn("Reviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)", commit_body)
        self.assertNotIn("Human-Approved:", commit_body)

        # 2. Explicit CLI flags (--agent-model, --reviewer-vendor, --reviewer-model)
        wt_cli = os.path.join(self.temp_dir.name, "wt_prov_cli")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-9526", wt_cli, "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_cli, "cli.txt"), "w", encoding="utf-8") as f:
            f.write("cli flags\n")
        subprocess.run(["git", "add", "cli.txt"], cwd=wt_cli, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-9526: cli"], cwd=wt_cli, check=True, capture_output=True)

        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--skip-verdict-check",
                "--merge-ticket",
                "ATT-9526",
                "--sprint",
                "sprint/2026-11-30_01_Früh",
                "--summary",
                "ATT-9526: Explicit Neon and Claude trailers",
                "--agent-role",
                "agent1",
                "--agent-model",
                "gemini-4-neon-high",
                "--reviewer-vendor",
                "anthropic",
                "--reviewer-model",
                "claude-sonnet-5-5-high",
            ],
            cwd=wt_cli,
            env=clean_env,
            capture_output=True,
            text=True,
        )
        self.assertEqual(res.returncode, 0, res.stderr)
        cli_author = subprocess.check_output(
            ["git", "log", "-1", "--format=%an <%ae>", "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            text=True,
        ).strip()
        self.assertEqual(cli_author, "Rainer Blind <rainer.blind@gmail.com>")
        cli_body = subprocess.check_output(
            ["git", "log", "-1", "--format=%B", "sprint/2026-11-30_01_Früh"],
            cwd=main_repo,
            text=True,
        )
        self.assertIn("Agent-Role: agent1", cli_body)
        self.assertIn("Agent-Model: gemini-4-neon-high", cli_body)
        self.assertIn("Reviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)", cli_body)
        self.assertNotIn("Human-Approved:", cli_body)

    @tst("TST-PRO-125.1")
    def test_merge_ticket_reconciles_per_ticket_and_weekly_evidence_with_integrated_commit_and_manifests(self):
        """ATT-10512 / AC 1: --merge-ticket stamps integrated_commit, weekly drift, and refreshed SHA-256 manifests while keeping 1 atomic commit."""
        import json
        import auto_gate
        import generate_test_evidence as gte
        import verify_requirement_governance as vrg

        main_repo = self._init_git_repo(gradlew_exit_code=0)
        sprint_name = "sprint/2026-11-30_01_Früh"
        app_main = os.path.join(main_repo, "app", "src", "main", "java", "com", "example")
        app_test = os.path.join(main_repo, "app", "src", "test", "java", "com", "example")
        os.makedirs(app_main, exist_ok=True)
        os.makedirs(app_test, exist_ok=True)
        with open(os.path.join(main_repo, ".gitignore"), "a", encoding="utf-8") as f:
            f.write("app/build/\n")
        with open(os.path.join(app_main, "Base.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass Base\n")
        with open(os.path.join(app_test, "BaseTest.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass BaseTest\n")
        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-0001: base code"], cwd=main_repo, check=True, capture_output=True)
        sprint_base = subprocess.check_output(["git", "rev-parse", sprint_name], cwd=main_repo, text=True).strip()

        wt_feat = os.path.join(self.temp_dir.name, "wt_att_10512")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10512", wt_feat, sprint_name],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )

        # Feature branch commits its code, a weekly baseline, and a per-ticket evidence bundle
        with open(os.path.join(wt_feat, "feature_note.md"), "w", encoding="utf-8") as f:
            f.write("feature change\n")
        res_dir = os.path.join(wt_feat, "app", "build", "test-results", "testDebugUnitTest")
        os.makedirs(res_dir, exist_ok=True)
        xml_path = os.path.join(res_dir, "TEST-com.example.BaseTest.xml")
        with open(xml_path, "w", encoding="utf-8") as f:
            f.write('<testsuite name="com.example.BaseTest" tests="1" failures="0" errors="0"><testcase classname="com.example.BaseTest" name="t0"/></testsuite>')
        subprocess.run(["git", "add", "feature_note.md"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10512: feature work"], cwd=wt_feat, check=True, capture_output=True)
        feat_code_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=wt_feat, text=True).strip()

        # Generate weekly_2026_KW50 on feature branch (bound to feat_code_sha)
        gte.generate_test_evidence(
            target_id="weekly_2026_KW50",
            target_type="generic",
            repo_root=wt_feat,
            results_dir=res_dir,
            skip_kover=True,
            min_tests=1,
            first_run_failures=2,
            targeted_rerun_suites=["BaseTest"],
        )
        # Generate per-ticket bundle bound to feat_code_sha
        ok_b, _, msgs_b = auto_gate.build_evidence_bundle({
            "ticket_key": "ATT-10512",
            "risk_tier": "tier-b",
            "commit_sha": feat_code_sha,
            "run_started_utc": "2026-12-13T16:10:00+00:00",
            "ui_touching": False,
            "verdict": "PASS",
            "android_xml_files": [xml_path],
            "android_test_summary": {"passed": True, "ran": 1},
            "python_test_summary": {"passed": True, "ran": 0},
            "checks": [],
        }, repo_root=wt_feat)
        self.assertTrue(ok_b, msgs_b)
        subprocess.run(["git", "add", "docs/engineering/test_evidence"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10512: add bundles"], cwd=wt_feat, check=True, capture_output=True)

        # Sibling commit lands on sprint branch modifying 1 app/src/main and 1 app/src/test file
        with open(os.path.join(app_main, "DriftMain.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass DriftMain\n")
        with open(os.path.join(app_test, "DriftTest.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass DriftTest\n")
        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-SIB: drift code"], cwd=main_repo, check=True, capture_output=True)
        sprint_pre_merge = subprocess.check_output(["git", "rev-parse", sprint_name], cwd=main_repo, text=True).strip()

        # Run --merge-ticket
        ret = run_merge_ticket(
            ticket_key="ATT-10512",
            sprint=sprint_name,
            summary="ATT-10512: Reconcile evidence at merge",
            cwd=wt_feat,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
            compile_smoke_check=False,
        )
        self.assertEqual(ret, 0)

        # Strictly 1 atomic squash commit after sprint_pre_merge, and feature/ATT-10512 deleted
        cnt = subprocess.check_output(
            ["git", "rev-list", "--count", f"{sprint_pre_merge}..{sprint_name}"],
            cwd=main_repo,
            text=True,
        ).strip()
        self.assertEqual(cnt, "1")
        ref_check = subprocess.run(
            ["git", "show-ref", "--verify", "refs/heads/feature/ATT-10512"],
            cwd=main_repo,
            capture_output=True,
        )
        self.assertNotEqual(ref_check.returncode, 0)

        # Per-ticket bundle passes strict ancestry + provenance verification on sprint HEAD
        ok_v, msgs_v = vrg.verify_ticket_evidence_bundle(
            "ATT-10512", repo_root=main_repo, require_provenance=True, require_ancestry=True
        )
        self.assertTrue(ok_v, msgs_v)
        with open(os.path.join(main_repo, "docs", "engineering", "test_evidence", "tickets", "ATT-10512", "evidence_summary.json"), "r", encoding="utf-8") as sf:
            es = json.load(sf)
        self.assertEqual(es["integrated_commit"], sprint_pre_merge)
        self.assertEqual(es["pre_squash_commit"], feat_code_sha)
        self.assertTrue(es["integration_ancestry_verified"])
        self.assertTrue(es["integrated_source_tree_sha"])

        # Weekly evidence passes ancestry + manifest verification and records exact drift
        ok_w, msgs_w = vrg.verify_test_evidence(
            target_id="weekly_2026_KW50", repo_root=main_repo, require_ancestry=True
        )
        self.assertTrue(ok_w, msgs_w)
        with open(os.path.join(main_repo, "docs", "engineering", "test_evidence", "weekly_2026_KW50.json"), "r", encoding="utf-8") as wf:
            wk = json.load(wf)
        with open(os.path.join(main_repo, "docs", "engineering", "test_evidence", "weekly_2026_KW50.md"), "r", encoding="utf-8") as mf:
            wk_md = mf.read()
        self.assertEqual(wk["integrated_commit"], sprint_pre_merge)
        self.assertEqual(wk["overall_result"], "PASS (reconciled)")
        self.assertEqual(wk["drift_since_baseline"]["app_src_main_changed_count"], 1)
        self.assertEqual(wk["drift_since_baseline"]["app_src_test_changed_count"], 1)
        self.assertEqual(wk["drift_since_baseline"]["target_ref"], sprint_pre_merge)
        self.assertNotIn("STAGED_INDEX", wk_md)
        self.assertNotIn("STAGED_INDEX", json.dumps(wk))
        self.assertIn(f"- **Integrated Commit**: `{sprint_pre_merge}`", wk_md)
        self.assertIn("`1` `app/src/main` file(s), `1` `app/src/test` file(s) changed", wk_md)

    @tst("TST-PRO-125.1")
    def test_merge_ticket_preserves_week_over_week_drift_and_never_clobbers_prior_weekly(self):
        """ATT-10512 Bounce 1: --merge-ticket preserves week-over-week drift_since_baseline, records pre_squash_integration_drift, and leaves untouched prior weekly files alone."""
        import json
        import generate_test_evidence as gte

        main_repo = self._init_git_repo(gradlew_exit_code=0)
        sprint_name = "sprint/2026-11-30_01_Früh"
        app_main = os.path.join(main_repo, "app", "src", "main", "java", "com", "example")
        os.makedirs(app_main, exist_ok=True)
        with open(os.path.join(main_repo, ".gitignore"), "a", encoding="utf-8") as f:
            f.write("app/build/\n")
        with open(os.path.join(app_main, "Base.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass Base\n")
        res_dir = os.path.join(main_repo, "app", "build", "test-results", "testDebugUnitTest")
        os.makedirs(res_dir, exist_ok=True)
        with open(os.path.join(res_dir, "TEST-com.example.BaseTest.xml"), "w", encoding="utf-8") as f:
            f.write('<testsuite name="com.example.BaseTest" tests="1" failures="0" errors="0"><testcase classname="com.example.BaseTest" name="t0"/></testsuite>')
        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-0001: base"], cwd=main_repo, check=True, capture_output=True)

        # Generate and commit prior weekly_2026_KW49 on sprint_name
        gte.generate_test_evidence(
            target_id="weekly_2026_KW49",
            target_type="generic",
            repo_root=main_repo,
            results_dir=res_dir,
            skip_kover=True,
            min_tests=1,
        )
        subprocess.run(["git", "add", "docs/engineering/test_evidence"], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-0002: KW49 baseline"], cwd=main_repo, check=True, capture_output=True)
        kw49_path = os.path.join(main_repo, "docs", "engineering", "test_evidence", "weekly_2026_KW49.json")
        with open(kw49_path, "r", encoding="utf-8") as f:
            kw49_before = f.read()

        # Create feature/ATT-10520 changing 1 main file and generating weekly_2026_KW50 (which captures KW49->feature drift)
        wt_feat = os.path.join(self.temp_dir.name, "wt_kw50")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10520", wt_feat, sprint_name],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        wt_main = os.path.join(wt_feat, "app", "src", "main", "java", "com", "example")
        with open(os.path.join(wt_main, "FeatMain.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass FeatMain\n")
        subprocess.run(["git", "add", "."], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10520: feat main"], cwd=wt_feat, check=True, capture_output=True)

        wt_res_dir = os.path.join(wt_feat, "app", "build", "test-results", "testDebugUnitTest")
        os.makedirs(wt_res_dir, exist_ok=True)
        with open(os.path.join(wt_res_dir, "TEST-com.example.BaseTest.xml"), "w", encoding="utf-8") as f:
            f.write('<testsuite name="com.example.BaseTest" tests="1" failures="0" errors="0"><testcase classname="com.example.BaseTest" name="t0"/></testsuite>')
        gte.generate_test_evidence(
            target_id="weekly_2026_KW50",
            target_type="generic",
            repo_root=wt_feat,
            results_dir=wt_res_dir,
            skip_kover=True,
            min_tests=1,
        )
        subprocess.run(["git", "add", "docs/engineering/test_evidence"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10520: KW50 baseline"], cwd=wt_feat, check=True, capture_output=True)

        # Sibling lands another main file on sprint_name before merge
        with open(os.path.join(app_main, "SiblingMain.kt"), "w", encoding="utf-8") as f:
            f.write("package com.example\nclass SiblingMain\n")
        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-SIB: sibling main"], cwd=main_repo, check=True, capture_output=True)
        sprint_pre_merge = subprocess.check_output(["git", "rev-parse", sprint_name], cwd=main_repo, text=True).strip()

        ret = run_merge_ticket(
            ticket_key="ATT-10520",
            sprint=sprint_name,
            summary="ATT-10520: Merge KW50",
            cwd=wt_feat,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
            compile_smoke_check=False,
        )
        self.assertEqual(ret, 0)

        # Prior weekly_2026_KW49.json must be untouched!
        with open(kw49_path, "r", encoding="utf-8") as f:
            self.assertEqual(f.read(), kw49_before)

        # KW50 drift_since_baseline must preserve weekly_2026_KW49 baseline (2 main files: FeatMain + SiblingMain)
        # while pre_squash_integration_drift captures only SiblingMain (1 main file) and zero STAGED_INDEX leakage
        with open(os.path.join(main_repo, "docs", "engineering", "test_evidence", "weekly_2026_KW50.json"), "r", encoding="utf-8") as f:
            kw50 = json.load(f)
        self.assertEqual(kw50["drift_since_baseline"]["baseline_target"], "weekly_2026_KW49")
        self.assertEqual(kw50["drift_since_baseline"]["app_src_main_changed_count"], 2)
        self.assertEqual(kw50["drift_since_baseline"]["target_ref"], sprint_pre_merge)
        self.assertEqual(kw50["pre_squash_integration_drift"]["app_src_main_changed_count"], 1)
        self.assertNotIn("STAGED_INDEX", json.dumps(kw50))


class TestMergeTicketRereviewQueueCarry(unittest.TestCase):
    """ATT-10501 (REQ-PRO-166.4): Cross-worktree --merge-ticket staged queue folding."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_merge_q.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    def _setup_rereview_queue_repo(self, name, ticket_key, multi_section=False):
        main_repo = os.path.join(self.temp_dir.name, f"main_{name}")
        wt_feat = os.path.join(self.temp_dir.name, f"wt_{name}")
        os.makedirs(os.path.join(main_repo, "docs", "engineering", "qa_audits"), exist_ok=True)
        sprint_name = "sprint/2026-12-13_03_Nacht"
        subprocess.run(["git", "init", "-b", sprint_name], cwd=main_repo, check=True, capture_output=True)
        subprocess.run(["git", "config", "user.name", "Test Agent"], cwd=main_repo, check=True, capture_output=True)
        subprocess.run(["git", "config", "user.email", "agent@example.com"], cwd=main_repo, check=True, capture_output=True)
        q_rel = os.path.join("docs", "engineering", "qa_audits", "post_hoc_claude_rereview_queue.md")
        q_abs_main = os.path.join(main_repo, q_rel)
        if multi_section:
            baseline_q = (
                "## 2026-KW50 Backfill Cohort\n\n"
                "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Stale Probe Note (S-01) | Status |\n"
                "| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                "| P0 | `ATT-9813` | `abc12345` | 2026-12-08 | `severity-critical` | `fallback` | `KW50 stale probe` | `PENDING` |\n\n"
                "## 2026-KW50 Forward Cohort\n\n"
                "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Status |\n"
                "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |\n\n"
                "---\n\n## Change History\n"
            )
        else:
            baseline_q = (
                "| Priority | Ticket | Squash SHA | Resolved | Risk Area | Reason | Status |\n"
                "| :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n"
                "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |\n\n"
                "---\n\n## Change History\n"
            )
        with open(q_abs_main, "w", encoding="utf-8") as fh:
            fh.write(baseline_q)
        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "Sprint baseline"], cwd=main_repo, check=True, capture_output=True)
        subprocess.run(["git", "worktree", "add", "-b", f"feature/{ticket_key}", wt_feat, sprint_name], cwd=main_repo, check=True, capture_output=True)
        with open(os.path.join(wt_feat, "README_FEAT.md"), "w", encoding="utf-8") as fh:
            fh.write(f"Feature {ticket_key} work\n")
        subprocess.run(["git", "add", "README_FEAT.md"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", f"{ticket_key}: feature work"], cwd=wt_feat, check=True, capture_output=True)
        return main_repo, wt_feat, sprint_name, q_rel, q_abs_main, baseline_q

    @tst("TST-PRO-166.4")
    def test_merge_ticket_folds_cross_worktree_staged_rereview_queue_row(self):
        """ATT-10501 (REQ-PRO-166.4): Cross-worktree --merge-ticket folds staged queue row into 7-col Forward Cohort only."""
        main_repo, _wt_feat, sprint_name, q_rel, q_abs_main, baseline_q = self._setup_rereview_queue_repo(
            "fold", "ATT-10905", multi_section=True
        )
        # Simulate final-review-verdict appending & staging the 7-col row in main_repo (sprint worktree)
        staged_q = baseline_q.replace(
            "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |",
            "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |\n"
            "| P0 | `ATT-10905` | `Pending merge` | 2026-12-13 | `severity-critical` · BLE | `anthropic_upstream_outage` | `PENDING` |",
        )
        with open(q_abs_main, "w", encoding="utf-8") as fh:
            fh.write(staged_q)
        subprocess.run(["git", "add", "--", q_rel], cwd=main_repo, check=True)

        ret = run_merge_ticket(
            ticket_key="ATT-10905",
            sprint=sprint_name,
            summary="ATT-10905: Critical BLE fix",
            cwd=main_repo,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
            compile_smoke_check=False,
        )
        self.assertEqual(ret, 0)
        with open(q_abs_main, "r", encoding="utf-8") as fh:
            final_q = fh.read()
        backfill_section = final_q.split("## 2026-KW50 Backfill Cohort", 1)[1].split("## 2026-KW50 Forward Cohort", 1)[0]
        forward_section = final_q.split("## 2026-KW50 Forward Cohort", 1)[1].split("## Change History", 1)[0]
        self.assertNotIn("ATT-10905", backfill_section)
        self.assertIn("ATT-10905", forward_section)
        self.assertIn("ATT-10425", forward_section)
        inserted = [ln for ln in forward_section.splitlines() if "ATT-10905" in ln]
        self.assertEqual(len(inserted), 1)
        self.assertEqual(len([c.strip() for c in inserted[0].strip("|").split("|")]), 7)
        status_clean = subprocess.check_output(["git", "status", "--porcelain"], cwd=main_repo, text=True).strip()
        self.assertEqual(status_clean, "")

    @tst("TST-PRO-166.4")
    def test_merge_ticket_refuses_and_preserves_unrelated_rereview_queue_edits(self):
        """ATT-10501 (REQ-PRO-166.4): --merge-ticket refuses and preserves unrelated dirty/staged queue edits."""
        main_repo, _wt_feat, sprint_name, q_rel, q_abs_main, baseline_q = self._setup_rereview_queue_repo(
            "dirty_guard", "ATT-10906", multi_section=True
        )
        # Case 1: Staged edit for a different ticket (ATT-9999) + unrelated note must NOT be discarded
        unrelated_content = baseline_q + "\nUnrelated operator note\n"
        unrelated_content = unrelated_content.replace(
            "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |",
            "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |\n"
            "| P1 | `ATT-9999` | `Pending merge` | 2026-12-13 | `severity-major` | `other` | `PENDING` |",
        )
        with open(q_abs_main, "w", encoding="utf-8") as fh:
            fh.write(unrelated_content)
        subprocess.run(["git", "add", "--", q_rel], cwd=main_repo, check=True)

        with self.assertRaises(RuntimeError):
            run_merge_ticket(
                ticket_key="ATT-10906",
                sprint=sprint_name,
                summary="ATT-10906: Guard test",
                cwd=main_repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
                compile_smoke_check=False,
            )
        with open(q_abs_main, "r", encoding="utf-8") as fh:
            self.assertEqual(fh.read(), unrelated_content)

        # Case 2: Target ticket row PLUS an unrelated edit must ALSO refuse and preserve both edits
        mixed_content = baseline_q.replace(
            "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |",
            "| P1 | `ATT-10425` | `216a71e6` | 2026-12-11 | `severity-major` | `anthropic_upstream_outage` | `PENDING` |\n"
            "| P0 | `ATT-10906` | `Pending merge` | 2026-12-13 | `severity-critical` | `anthropic_upstream_outage` | `PENDING` |",
        ) + "\nUnrelated operator note 2\n"
        with open(q_abs_main, "w", encoding="utf-8") as fh:
            fh.write(mixed_content)
        subprocess.run(["git", "add", "--", q_rel], cwd=main_repo, check=True)

        with self.assertRaises(RuntimeError):
            run_merge_ticket(
                ticket_key="ATT-10906",
                sprint=sprint_name,
                summary="ATT-10906: Mixed dirty guard test",
                cwd=main_repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
                compile_smoke_check=False,
            )
        with open(q_abs_main, "r", encoding="utf-8") as fh:
            self.assertEqual(fh.read(), mixed_content)


if __name__ == "__main__":
    unittest.main()
