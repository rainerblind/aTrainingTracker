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
    """ATT-9898 / ATT-11029: Validates incremental post-squash :app:compilePlayDebugUnitTestKotlin smoke check, fast-skip, timeout forwarding & rollback."""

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
        """Kotlin changes invoke ./gradlew :app:compilePlayDebugUnitTestKotlin --max-workers=1 (without --rerun-tasks or -PstampGitHash=true) and squash cleanly."""
        main_repo = self._init_git_repo(gradlew_exit_code=0, gradlew_output="> Task :app:compilePlayDebugUnitTestKotlin UP-TO-DATE")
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
        self.assertEqual(recorded, ":app:compilePlayDebugUnitTestKotlin --max-workers=1")
        self.assertNotIn("--rerun-tasks", recorded)
        self.assertNotIn("-PstampGitHash=true", recorded)

    def test_merge_ticket_runs_smoke_check_on_java_change_and_links_local_properties(self):
        """Java changes invoke ./gradlew :app:compilePlayDebugUnitTestKotlin --max-workers=1 and link main_repo local.properties in cross-worktree cold invocations."""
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
            self.assertEqual(f.read().strip(), ":app:compilePlayDebugUnitTestKotlin --max-workers=1")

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
        self.assertIn(":app:compilePlayDebugUnitTestKotlin", str(ctx.exception))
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
        self.assertIn(":app:compilePlayDebugUnitTestKotlin", res.stderr)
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
                "ANTIGRAVITY_CONVERSATION_ID", "ANTIGRAVITY_SOURCE_METADATA",
            )
        }
        with patch.dict(os.environ, clean_env, clear=True), \
             patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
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


class TestKotlinCompileDaemonGuard(unittest.TestCase):
    """ATT-10578 (REQ-PRO-169 / TST-PRO-169): KotlinCompileDaemon sizing, orphan reaper & jstat thrash guard."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_kt_guard.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    @staticmethod
    def _write_fake_proc_entry(proc_root, pid, ppid, cmdline_args, comm="java", uid=1000):
        pid_dir = os.path.join(proc_root, str(pid))
        os.makedirs(pid_dir, exist_ok=True)
        with open(os.path.join(pid_dir, "stat"), "w", encoding="utf-8") as fh:
            fh.write(f"{pid} ({comm}) S {ppid} {pid} {pid} 0 -1 4194304 0 0 0 0 0 0 0 0 20 0 1 0 100 0 0\n")
        with open(os.path.join(pid_dir, "cmdline"), "wb") as fh:
            fh.write(b"\x00".join(arg.encode("utf-8") for arg in cmdline_args) + b"\x00")
        with open(os.path.join(pid_dir, "status"), "w", encoding="utf-8") as fh:
            fh.write(f"Name:\t{comm}\nUid:\t{uid}\t{uid}\t{uid}\t{uid}\n")

    @tst("TST-PRO-169.1")
    def test_gradle_properties_and_rule_8_6_kotlin_daemon_config_parity(self):
        """ATT-10578: gradle.properties and Rule 8.6 configure -Xmx6144m, -XX:+UseG1GC, and -XX:+ExitOnOutOfMemoryError consistently."""
        repo_root = os.path.abspath(os.path.join(_TOOLS_DIR, ".."))
        props_path = os.path.join(repo_root, "gradle.properties")
        gov_path = os.path.join(repo_root, ".agents", "rules", "aspice_governance.md")

        props = {}
        with open(props_path, "r", encoding="utf-8") as fh:
            for raw in fh:
                line = raw.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                k, v = line.split("=", 1)
                props[k.strip()] = v.strip()

        kt_args = props.get("kotlin.daemon.jvmargs", "")
        gradle_args = props.get("org.gradle.jvmargs", "")
        self.assertIn("-Xmx6144m", kt_args)
        self.assertIn("-XX:+UseG1GC", kt_args)
        self.assertIn("-XX:+ExitOnOutOfMemoryError", kt_args)
        self.assertNotIn("-Xmx3072m", kt_args)
        self.assertIn('-Dkotlin.daemon.jvm.options\\="-Xmx6144m,-XX:+UseG1GC,-XX:+ExitOnOutOfMemoryError"', gradle_args)
        self.assertNotIn("-Xmx3072m", gradle_args)

        with open(gov_path, "r", encoding="utf-8") as fh:
            gov_text = fh.read()
        self.assertIn("kotlin.daemon.jvmargs=-Xmx6144m -XX:+UseG1GC -XX:+ExitOnOutOfMemoryError", gov_text)

    @tst("TST-PRO-169.2")
    def test_orphaned_kotlin_compile_daemon_reaped_while_healthy_and_unrelated_jvms_untouched(self):
        """ATT-10578: Reaps orphaned KotlinCompileDaemons (PPID=1 or non-Gradle parent) while leaving parented daemons, ancestors, and unrelated JVMs untouched."""
        import signal

        proc_root = os.path.join(self.temp_dir.name, "proc_kt_orphan")
        self._write_fake_proc_entry(proc_root, 100, 1, ["bash"], comm="bash", uid=1000)
        self._write_fake_proc_entry(proc_root, 200, 100, ["python3", "tools/parallel_sprint_lock.py"], comm="python3", uid=1000)
        self._write_fake_proc_entry(
            proc_root, 300, 1,
            ["/jdk/bin/java", "-Xmx4096m", "org.gradle.launcher.daemon.bootstrap.GradleDaemon", "9.6.0"],
            uid=1000,
        )
        # Healthy KotlinCompileDaemon parented by live GradleDaemon 300
        self._write_fake_proc_entry(
            proc_root, 301, 300,
            ["/jdk/bin/java", "-Xmx6144m", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"],
            uid=1000,
        )
        # Orphaned KotlinCompileDaemon reparented to PID 1
        self._write_fake_proc_entry(
            proc_root, 401, 1,
            ["/jdk/bin/java", "-Xmx3072m", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"],
            uid=1000,
        )
        # Orphaned KotlinCompileDaemon reparented to systemd --user (PID 3745, not a Gradle process)
        self._write_fake_proc_entry(proc_root, 3745, 1, ["/usr/lib/systemd/systemd", "--user"], comm="systemd", uid=1000)
        self._write_fake_proc_entry(
            proc_root, 402, 3745,
            ["/jdk/bin/java", "-Xmx3072m", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"],
            uid=1000,
        )
        # Unrelated non-repo host JVM & other-UID Kotlin daemon (MUST BE IMMUNE)
        self._write_fake_proc_entry(proc_root, 501, 1, ["java", "-jar", "/opt/elasticsearch/elasticsearch.jar"], uid=1000)
        self._write_fake_proc_entry(
            proc_root, 502, 1,
            ["/jdk/bin/java", "-Xmx3072m", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"],
            uid=9999,
        )

        scanned = _psl_mod.scan_kotlin_compile_daemons(
            proc_root=proc_root, self_pid=200, ancestor_pids={1, 100, 200}, owner_uid=1000,
        )
        self.assertEqual([(d["pid"], d["orphaned"]) for d in scanned], [(301, False), (401, True), (402, True)])

        alive = {100, 200, 300, 301, 401, 402, 501, 502, 3745}
        kill_events = []

        def _fake_kill(pid, sig):
            kill_events.append((pid, sig))
            if pid not in alive:
                raise ProcessLookupError(pid)
            if sig == 0:
                return
            if sig == signal.SIGTERM and pid == 401:
                alive.remove(pid)
            elif sig == signal.SIGKILL:
                alive.discard(pid)

        summary = _psl_mod.guard_kotlin_compile_daemons(
            proc_root=proc_root,
            check_thrash=False,
            grace_sec=0.05,
            kill_fn=_fake_kill,
            self_pid=200,
            ancestor_pids={1, 100, 200},
            owner_uid=1000,
        )
        self.assertEqual(summary["orphaned_pids"], [401, 402])
        self.assertEqual(summary["reaped_pids"], [401, 402])
        self.assertEqual(summary["sigkilled_pids"], [402])
        self.assertEqual(alive, {100, 200, 300, 301, 501, 502, 3745})
        for immune in (300, 301, 501, 502, 3745):
            self.assertFalse(any(p == immune for p, _ in kill_events))

    @tst("TST-PRO-169.3")
    def test_jstat_parsing_thrash_detection_and_missing_jstat_fail_open(self):
        """ATT-10578: Parses Parallel/G1/comma jstat output, kills FGC-thrashing daemons, preserves healthy spikes, and fails open when jstat is absent."""
        import signal
        from unittest.mock import patch

        # 1. German comma decimal ParallelGC output + G1GC '-' columns
        par_out = (
            "  S0     S1     E      O      M     CCS    YGC     YGCT    FGC    FGCT     CGC    CGCT       GCT   \n"
            " 28,99   0,00  54,14  99,98  99,60  98,08     99     7,410   369   632,100     -         -   639,510\n"
        )
        parsed_par = _psl_mod.parse_jstat_gcutil_output(par_out)
        self.assertEqual(parsed_par["old_pct"], 99.98)
        self.assertEqual(parsed_par["fgc"], 369)
        self.assertEqual(parsed_par["fgct"], 632.1)

        g1_out = (
            "  S0     S1     E      O      M     CCS    YGC     YGCT    FGC    FGCT     CGC    CGCT       GCT   \n"
            "  -     100.0  42.10  23.34  98.10  95.00     12     0.410     0     0.000     4     0.120     0.530\n"
        )
        parsed_g1 = _psl_mod.parse_jstat_gcutil_output(g1_out)
        self.assertEqual(parsed_g1["old_pct"], 23.34)
        self.assertEqual(parsed_g1["fgc"], 0)
        self.assertIsNone(_psl_mod.parse_jstat_gcutil_output("bad output"))

        # 2. Sibling <jdk>/bin/jstat discovery when PATH has no jstat
        fake_jdk_bin = os.path.join(self.temp_dir.name, "jbr", "bin")
        os.makedirs(fake_jdk_bin, exist_ok=True)
        fake_jstat = os.path.join(fake_jdk_bin, "jstat")
        with open(fake_jstat, "w", encoding="utf-8") as fh:
            fh.write("#!/bin/sh\nexit 0\n")
        os.chmod(fake_jstat, 0o755)
        with patch("shutil.which", return_value=None), patch.dict(os.environ, {"JAVA_HOME": ""}):
            self.assertEqual(
                _psl_mod.resolve_jstat_binary([os.path.join(fake_jdk_bin, "java"), _psl_mod.KOTLIN_COMPILE_DAEMON_MAIN_CLASS]),
                fake_jstat,
            )
            self.assertIsNone(_psl_mod.resolve_jstat_binary(["/no/such/dir/java", _psl_mod.KOTLIN_COMPILE_DAEMON_MAIN_CLASS]))

        # 3. Thrashing vs. healthy daemon + missing jstat fail-open in guard_kotlin_compile_daemons
        proc_root = os.path.join(self.temp_dir.name, "proc_kt_thrash")
        self._write_fake_proc_entry(proc_root, 300, 1, ["java", "org.gradle.launcher.daemon.bootstrap.GradleDaemon", "9.6.0"], uid=1000)
        self._write_fake_proc_entry(proc_root, 301, 300, ["java", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"], uid=1000)
        self._write_fake_proc_entry(proc_root, 302, 300, ["java", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"], uid=1000)

        # Missing jstat -> fail-open (zero errors, zero kills)
        with patch("shutil.which", return_value=None), patch.dict(os.environ, {"JAVA_HOME": ""}):
            fail_open = _psl_mod.guard_kotlin_compile_daemons(
                proc_root=proc_root,
                jstat_bin="",
                kill_fn=lambda *_a: (_ for _ in ()).throw(AssertionError("must not kill when jstat absent")),
                self_pid=999,
                ancestor_pids={1, 999},
                owner_uid=1000,
            )
        self.assertEqual(fail_open["thrashing_pids"], [])
        self.assertEqual(fail_open["reaped_pids"], [])
        self.assertFalse(fail_open["jstat_available"])

        # PID 301 is thrashing (O=99.98->99.99, FGC=130->132, FGCT=246.6->250.2);
        # PID 302 has a transient spike (O=98.5, FGC=10->11 then recovers to O=52.0) -> MUST stay alive
        seq_301 = iter([
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  0  0  100.0  99.98  99.0  95.0  50  5.0  130  246.6  -  -  251.6\n",
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  0  0  100.0  99.99  99.0  95.0  50  5.0  132  250.2  -  -  255.2\n",
        ])
        seq_302 = iter([
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  0  0  80.0  98.50  95.0  90.0  20  2.0  10  5.0  -  -  7.0\n",
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  0  0  20.0  52.00  95.0  90.0  20  2.0  11  5.8  -  -  7.8\n",
        ])

        class _FakeRes:
            def __init__(self, stdout):
                self.returncode = 0
                self.stdout = stdout

        def _fake_jstat_run(cmd, **_kwargs):
            pid_str = cmd[-1]
            return _FakeRes(next(seq_301) if pid_str == "301" else next(seq_302))

        alive = {300, 301, 302}

        def _fake_kill(pid, sig):
            if pid not in alive:
                raise ProcessLookupError(pid)
            if sig in (signal.SIGTERM, signal.SIGKILL):
                alive.discard(pid)

        res = _psl_mod.guard_kotlin_compile_daemons(
            proc_root=proc_root,
            jstat_bin="/fake/jstat",
            run_fn=_fake_jstat_run,
            sleep_fn=lambda _s: None,
            kill_fn=_fake_kill,
            sample_interval_sec=0.0,
            self_pid=999,
            ancestor_pids={1, 999},
            owner_uid=1000,
        )
        self.assertEqual(res["thrashing_pids"], [301])
        self.assertEqual(res["reaped_pids"], [301])
        self.assertEqual(alive, {300, 302})

    @tst("TST-PRO-169.4")
    def test_watchdog_terminates_thrashing_daemon_during_locked_gradle_command(self):
        """ATT-10578: Background watchdog terminates thrashing KotlinCompileDaemon mid-command, and run_locked guards Gradle commands only."""
        import signal
        from unittest.mock import patch

        proc_root = os.path.join(self.temp_dir.name, "proc_kt_wd")
        self._write_fake_proc_entry(proc_root, 300, 1, ["java", "org.gradle.launcher.daemon.bootstrap.GradleDaemon", "9.6.0"], uid=1000)
        self._write_fake_proc_entry(proc_root, 301, 300, ["java", "org.jetbrains.kotlin.daemon.KotlinCompileDaemon"], uid=1000)

        samples = iter([
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  -  100  99  99.90  98  95  10  1.0  10  10.0  2  0.1  11.1\n",
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  -  100  99  99.95  98  95  10  1.0  11  12.0  2  0.1  13.1\n",
            "  S0  S1  E  O  M  CCS  YGC  YGCT  FGC  FGCT  CGC  CGCT  GCT\n  -  100  99  99.99  98  95  10  1.0  13  15.5  2  0.1  16.6\n",
        ])

        class _FakeRes:
            def __init__(self, stdout):
                self.returncode = 0
                self.stdout = stdout

        killed = []
        alive = {301}

        def _fake_kill_stateful(pid, sig):
            killed.append((pid, sig))
            if pid not in alive:
                raise ProcessLookupError(pid)
            if sig in (signal.SIGTERM, signal.SIGKILL):
                alive.discard(pid)

        rc = _psl_mod._run_subprocess(
            [sys.executable, "-c", "import time; time.sleep(0.35)"],
            kotlin_watchdog=True,
            watchdog_poll_sec=0.04,
            watchdog_min_samples=3,
            watchdog_min_fgc_delta=2,
            watchdog_proc_root=proc_root,
            watchdog_jstat_bin="/fake/jstat",
            watchdog_run_fn=lambda _cmd, **_kw: _FakeRes(next(samples)),
            watchdog_kill_fn=_fake_kill_stateful,
        )
        self.assertEqual(rc, 0)
        self.assertIn((301, signal.SIGTERM), killed)
        self.assertNotIn(301, alive)

        # Verify run_locked invokes guard_kotlin_compile_daemons for gradlew commands and skips for python commands
        with patch.object(_psl_mod, "guard_kotlin_compile_daemons") as mock_guard, \
             patch.object(_psl_mod, "_run_subprocess", return_value=0):
            self.assertEqual(_psl_mod.run_locked(["./gradlew", "--version"], lock_path=self.lock_file), 0)
            self.assertEqual(mock_guard.call_count, 2)  # pre-run + post-run
            mock_guard.reset_mock()
            self.assertEqual(_psl_mod.run_locked([sys.executable, "-c", "pass"], lock_path=self.lock_file), 0)
            self.assertEqual(mock_guard.call_count, 0)


class TestAtt10298BranchCleanup(unittest.TestCase):
    """ATT-10298: Automated post-merge and Ceremony 2 cleanup of merged feature/ATT-* and review/ATT-* branches."""

    def _init_repo(self, tmpdir):
        env = {
            **os.environ,
            "GIT_AUTHOR_NAME": "Test Author",
            "GIT_AUTHOR_EMAIL": "test@example.com",
            "GIT_COMMITTER_NAME": "Test Author",
            "GIT_COMMITTER_EMAIL": "test@example.com",
        }
        subprocess.run(["git", "init", "-b", "develop"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
        with open(os.path.join(tmpdir, "README.md"), "w", encoding="utf-8") as f:
            f.write("init\n")
        subprocess.run(["git", "add", "README.md"], cwd=tmpdir, check=True)
        subprocess.run(["git", "commit", "-m", "chore(baseline): init"], cwd=tmpdir, env=env, check=True, stdout=subprocess.DEVNULL)
        return env

    def test_cleanup_merged_branches_prunes_merged_and_preserves_wip_reopened_worktree_and_non_att(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            repo = os.path.join(tmpdir, "repo")
            wt_dir = os.path.join(tmpdir, "wt_active")
            os.makedirs(repo)
            env = self._init_repo(repo)

            # 1. Squash-merged ticket ATT-8105 (branch commit older than develop squash commit)
            old_env = {**env, "GIT_AUTHOR_DATE": "1700000000 +0000", "GIT_COMMITTER_DATE": "1700000000 +0000"}
            merged_env = {**env, "GIT_AUTHOR_DATE": "1700000500 +0000", "GIT_COMMITTER_DATE": "1700000500 +0000"}
            reopened_env = {**env, "GIT_AUTHOR_DATE": "1700005000 +0000", "GIT_COMMITTER_DATE": "1700005000 +0000"}

            subprocess.run(["git", "checkout", "-b", "feature/ATT-8105"], cwd=repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(repo, "f8105.txt"), "w", encoding="utf-8") as f:
                f.write("v1\n")
            subprocess.run(["git", "add", "f8105.txt"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-8105: work"], cwd=repo, env=old_env, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "branch", "feature/ATT-8105-heal1"], cwd=repo, check=True)
            subprocess.run(["git", "branch", "review/ATT-8105"], cwd=repo, check=True)

            # Squash-merge ATT-8105 onto develop
            subprocess.run(["git", "checkout", "develop"], cwd=repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "merge", "--squash", "feature/ATT-8105"], cwd=repo, check=True, stdout=subprocess.DEVNULL)
            subprocess.run(["git", "commit", "-m", "ATT-8105: Squashed fix"], cwd=repo, env=merged_env, check=True, stdout=subprocess.DEVNULL)

            # 2. Ancestor branch ATT-8106
            subprocess.run(["git", "branch", "feature/ATT-8106"], cwd=repo, check=True)

            # 3. Unmerged WIP branch ATT-9991 (never landed on develop)
            subprocess.run(["git", "checkout", "-b", "feature/ATT-9991"], cwd=repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(repo, "wip.txt"), "w", encoding="utf-8") as f:
                f.write("wip\n")
            subprocess.run(["git", "add", "wip.txt"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-9991: unmerged wip"], cwd=repo, env=merged_env, check=True, stdout=subprocess.DEVNULL)

            # 4. Reopened branch ATT-8105-reopened (newer commit after develop squash -> MUST preserve)
            subprocess.run(["git", "checkout", "-b", "feature/ATT-8105-reopened", "develop"], cwd=repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            with open(os.path.join(repo, "reopen.txt"), "w", encoding="utf-8") as f:
                f.write("new work\n")
            subprocess.run(["git", "add", "reopen.txt"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-8105: reopened fix"], cwd=repo, env=reopened_env, check=True, stdout=subprocess.DEVNULL)

            # 5. Non-ATT legacy branch feature/runkeeper -> MUST preserve
            subprocess.run(["git", "checkout", "develop"], cwd=repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            subprocess.run(["git", "branch", "feature/runkeeper"], cwd=repo, check=True)

            # 6. Checked-out active worktree branch feature/ATT-8106-active -> MUST preserve
            subprocess.run(["git", "worktree", "add", "-b", "feature/ATT-8107", wt_dir, "develop"], cwd=repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

            # Dry-run first: zero mutations
            dry = _psl_mod.cleanup_merged_branches(cwd=repo, base_ref="develop", dry_run=True)
            self.assertEqual(dry["deleted"], [])
            would_names = {e["branch"] for e in dry["would_delete"]}
            self.assertEqual(
                would_names,
                {"feature/ATT-8105", "feature/ATT-8105-heal1", "review/ATT-8105", "feature/ATT-8106"},
            )

            # Execute cleanup
            res = _psl_mod.cleanup_merged_branches(cwd=repo, base_ref="develop", dry_run=False)
            deleted_names = {e["branch"] for e in res["deleted"]}
            self.assertEqual(
                deleted_names,
                {"feature/ATT-8105", "feature/ATT-8105-heal1", "review/ATT-8105", "feature/ATT-8106"},
            )
            preserved_map = {e["branch"]: e["reason"] for e in res["preserved"]}
            self.assertEqual(preserved_map.get("feature/ATT-9991"), "unmerged_wip")
            self.assertEqual(preserved_map.get("feature/ATT-8105-reopened"), "newer_commits_after_merge")
            self.assertEqual(preserved_map.get("feature/runkeeper"), "non_att_branch")
            self.assertEqual(preserved_map.get("feature/ATT-8107"), "active_worktree_or_wip")

            subprocess.run(["git", "worktree", "remove", "--force", wt_dir], cwd=repo, check=True, stdout=subprocess.DEVNULL)

    def test_collect_ticket_helper_branches_matches_only_target_ticket(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            self._init_repo(tmpdir)
            for b in (
                "feature/ATT-8207",
                "feature/ATT-8207-stage2",
                "review/ATT-8207",
                "review/ATT-8207-r2",
                "feature/ATT-82070",
                "feature/runkeeper",
            ):
                subprocess.run(["git", "branch", b], cwd=tmpdir, check=True)
            matched = _psl_mod._collect_ticket_helper_branches("ATT-8207", cwd=tmpdir)
            self.assertEqual(
                matched,
                ["feature/ATT-8207", "feature/ATT-8207-stage2", "review/ATT-8207", "review/ATT-8207-r2"],
            )


class TestATT10510CommitTrailerProvenance(unittest.TestCase):
    """ATT-10510 / Q50-12: Default Agent-Model & Reviewed-by from agentapi metadata and reject unspecified on tier-a."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_att10510.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    def _init_repo(self, name="repo"):
        main_repo = os.path.join(self.temp_dir.name, name)
        os.makedirs(main_repo, exist_ok=True)
        env = dict(
            os.environ,
            GIT_AUTHOR_NAME="Rainer Blind",
            GIT_AUTHOR_EMAIL="rainer.blind@gmail.com",
            GIT_COMMITTER_NAME="Rainer Blind",
            GIT_COMMITTER_EMAIL="rainer.blind@gmail.com",
        )
        subprocess.run(["git", "init", "-b", "develop"], cwd=main_repo, env=env, check=True, stdout=subprocess.DEVNULL)
        subprocess.run(["git", "config", "user.name", "Rainer Blind"], cwd=main_repo, check=True)
        subprocess.run(["git", "config", "user.email", "rainer.blind@gmail.com"], cwd=main_repo, check=True)
        with open(os.path.join(main_repo, "README.md"), "w", encoding="utf-8") as f:
            f.write("# Repo\n")
        subprocess.run(["git", "add", "README.md"], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-1000: init"], cwd=main_repo, env=env, check=True, stdout=subprocess.DEVNULL)
        subprocess.run(["git", "checkout", "-b", "sprint/2026-12-21_02_Spät"], cwd=main_repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return main_repo

    def test_validate_commit_trailers_tier_a_strict_explicit_and_vendor_rules(self):
        from tools.parallel_sprint_lock import format_commit_with_trailers, validate_commit_trailers

        # 1. Non-tier-a (default require_explicit_models=False) still allows unspecified fallback
        msg_unspec = format_commit_with_trailers("ATT-10510: Routine tooling", agent_model=None)
        self.assertEqual(validate_commit_trailers(msg_unspec), (True, []))

        # 2. Vendor inference in format_commit_with_trailers when reviewer_model has no explicit vendor
        msg_inferred = format_commit_with_trailers(
            "ATT-10510: Infer vendor",
            agent_model="gemini-4-flash",
            reviewer_model="gemini-4-flash",
        )
        self.assertIn("Reviewed-by: Agent 2 (Reviewer, google/gemini-4-flash)", msg_inferred)
        self.assertEqual(validate_commit_trailers(msg_inferred, require_explicit_models=True), (True, []))

        # 3. Tier-A rejects Agent-Model: unspecified and vendorless Reviewed-by variants
        bad_msgs = [
            "ATT-10511: Tier A bad model\n\nAgent-Role: agent1\nAgent-Model: unspecified\nReviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)",
            "ATT-10511: Tier A bare reviewer\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer)",
            "ATT-10511: Tier A unspecified reviewer\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, unspecified)",
            "ATT-10511: Tier A vendorless model reviewer\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, claude-sonnet-5-5-high)",
            "ATT-10511: Tier A partial unspecified vendor\n\nAgent-Role: agent1\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer, google/unspecified)",
        ]
        for bad in bad_msgs:
            ok, issues = validate_commit_trailers(bad, require_explicit_models=True)
            self.assertFalse(ok, f"Expected Tier-A rejection for:\n{bad}")
            self.assertTrue(len(issues) >= 1)

        # 4. Interactive-PO with explicit Agent-Model passes strict mode without Reviewed-by
        ok_ipo, issues_ipo = validate_commit_trailers(
            "ATT-10511: Live PO edit\n\nAgent-Role: coordinator\nAgent-Model: gemini-4-neon-high\nReviewed-by: Agent 2 (Reviewer)\nInteractive-PO: Rainer Blind (PO)",
            require_explicit_models=True,
        )
        self.assertTrue(ok_ipo, issues_ipo)

    def test_merge_ticket_populates_from_agentapi_evidence_and_rejects_tier_a_unspecified(self):
        import json
        from unittest.mock import patch

        main_repo = self._init_repo("merge_att10510")
        sprint_name = "sprint/2026-12-21_02_Spät"

        # Case 1: Tier-A ticket where actor agentapi metadata supplies Agent-Model + Jira provenance supplies Stage 6 Claude
        wt1 = os.path.join(self.temp_dir.name, "wt_a1")
        subprocess.run(["git", "worktree", "add", "-b", "feature/ATT-10901", wt1, sprint_name], cwd=main_repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        os.makedirs(os.path.join(wt1, "docs", "engineering", "analysis"), exist_ok=True)
        with open(os.path.join(wt1, "docs", "engineering", "analysis", "ATT-10901_analysis.md"), "w", encoding="utf-8") as f:
            f.write("# Analysis\n")
        subprocess.run(["git", "add", "."], cwd=wt1, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10901: tier-a work"], cwd=wt1, check=True, stdout=subprocess.DEVNULL)

        clean_env = {
            k: v for k, v in os.environ.items()
            if k not in (
                "AGENT_ROLE", "JIRA_ACTOR", "AGENT_MODEL", "ATT_AGENT_MODEL",
                "REVIEWED_BY", "REVIEWER_MODEL", "REVIEWER_VENDOR",
                "STAGE6_REVIEWER_MODEL", "STAGE6_REVIEWER_VENDOR",
                "ANTIGRAVITY_CONVERSATION_ID", "ANTIGRAVITY_SOURCE_METADATA",
            )
        }
        with patch.dict(os.environ, {**clean_env, "ANTIGRAVITY_CONVERSATION_ID": "conv-author-neon"}, clear=True), \
             patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
             patch(
                 "jira_util.get_stage6_provenance",
                 return_value={
                     "vendor": "anthropic",
                     "plan_model": "MODEL_PLACEHOLDER_M405",
                     "author_vendor": "google",
                     "independent": "true",
                     "fallback": "none",
                 },
             ), \
             patch(
                 "jira_util.resolve_actor_agentapi_metadata",
                 return_value={
                     "conv_id": "conv-author-neon",
                     "plan_model": "MODEL_PLACEHOLDER_M532",
                     "requested_model": None,
                     "model": "gemini-4-neon-high",
                     "vendor": "google",
                 },
             ):
            rc = run_merge_ticket(
                ticket_key="ATT-10901",
                sprint=sprint_name,
                summary="ATT-10901: Tier-A agentapi populated",
                cwd=wt1,
                lock_path=self.lock_file,
                verify_stage6_verdict=True,
                compile_smoke_check=False,
            )
            self.assertEqual(rc, 0)

        body1 = subprocess.check_output(["git", "log", "-1", "--format=%B", sprint_name], cwd=main_repo, text=True)
        self.assertIn("Agent-Model: gemini-4-neon-high", body1)
        self.assertIn("Reviewed-by: Agent 2 (Reviewer, anthropic/claude-sonnet-5-5-high)", body1)

        # Case 2: Tier-A ticket offline with NO agentapi metadata -> must FAIL closed and rollback cleanly
        wt2 = os.path.join(self.temp_dir.name, "wt_a2")
        subprocess.run(["git", "worktree", "add", "-b", "feature/ATT-10902", wt2, sprint_name], cwd=main_repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        os.makedirs(os.path.join(wt2, "docs", "engineering", "analysis"), exist_ok=True)
        with open(os.path.join(wt2, "docs", "engineering", "analysis", "ATT-10902_analysis.md"), "w", encoding="utf-8") as f:
            f.write("# Analysis\n")
        subprocess.run(["git", "add", "."], cwd=wt2, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10902: tier-a unspecified"], cwd=wt2, check=True, stdout=subprocess.DEVNULL)
        pre_fail_sprint_sha = subprocess.check_output(["git", "rev-parse", sprint_name], cwd=main_repo, text=True).strip()

        with patch.dict(os.environ, clean_env, clear=True), \
             patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
             patch("jira_util.get_stage6_provenance", return_value={"vendor": "anthropic", "model": "claude-sonnet-5-5-high"}), \
             patch("jira_util.resolve_actor_agentapi_metadata", return_value={}):
            with self.assertRaises(RuntimeError) as ctx:
                run_merge_ticket(
                    ticket_key="ATT-10902",
                    sprint=sprint_name,
                    summary="ATT-10902: Should fail unspecified",
                    cwd=wt2,
                    lock_path=self.lock_file,
                    verify_stage6_verdict=True,
                    compile_smoke_check=False,
                )
            self.assertIn("Tier-A commit trailer check failed", str(ctx.exception))
        post_fail_sprint_sha = subprocess.check_output(["git", "rev-parse", sprint_name], cwd=main_repo, text=True).strip()
        self.assertEqual(pre_fail_sprint_sha, post_fail_sprint_sha)

        # Case 3: Tier-B/Tier-C ticket with evidence_summary.json author_model + agent2 merging -> preserves agent1's model!
        wt3 = os.path.join(self.temp_dir.name, "wt_c3")
        subprocess.run(["git", "worktree", "add", "-b", "feature/ATT-10903", wt3, sprint_name], cwd=main_repo, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        ev_dir = os.path.join(wt3, "docs", "engineering", "test_evidence", "tickets", "ATT-10903")
        os.makedirs(ev_dir, exist_ok=True)
        with open(os.path.join(ev_dir, "evidence_summary.json"), "w", encoding="utf-8") as f:
            json.dump({"ticket_key": "ATT-10903", "risk_tier": "tier-c", "author_model": "gemini-4-flash"}, f)
        with open(os.path.join(ev_dir, "manifest.json"), "w", encoding="utf-8") as f:
            json.dump({"ticket_key": "ATT-10903", "files": {}}, f)
        subprocess.run(["git", "add", "."], cwd=wt3, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10903: tier-c with evidence author_model"], cwd=wt3, check=True, stdout=subprocess.DEVNULL)

        with patch.dict(os.environ, {**clean_env, "AGENT_ROLE": "agent2", "ANTIGRAVITY_CONVERSATION_ID": "conv-rev-flash"}, clear=True), \
             patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
             patch("jira_util.get_stage6_provenance", return_value={}), \
             patch(
                 "jira_util.resolve_actor_agentapi_metadata",
                 return_value={
                     "conv_id": "conv-rev-flash",
                     "plan_model": "MODEL_PLACEHOLDER_M530",
                     "model": "gemini-4-flash",
                     "vendor": "google",
                 },
             ):
            rc3 = run_merge_ticket(
                ticket_key="ATT-10903",
                sprint=sprint_name,
                summary="ATT-10903: Tier-C evidence + agent2 metadata",
                cwd=wt3,
                lock_path=self.lock_file,
                agent_role="agent2",
                verify_stage6_verdict=True,
                compile_smoke_check=False,
            )
            self.assertEqual(rc3, 0)
        body3 = subprocess.check_output(["git", "log", "-1", "--format=%B", sprint_name], cwd=main_repo, text=True)
        self.assertIn("Agent-Model: gemini-4-flash", body3)
        self.assertIn("Reviewed-by: Agent 2 (Reviewer, google/gemini-4-flash)", body3)


class TestATT10296MergeTicketHardening(unittest.TestCase):
    """ATT-10296: 1800s --merge-ticket default timeout, pre-merge worktree prune, and tier_changes.jsonl isolation."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_att10296.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    def _init_repo(self, name="repo", sprint_name="sprint/2026-12-25_01_Früh", gradlew_exit_code=0):
        import json

        main_repo = os.path.join(self.temp_dir.name, name)
        os.makedirs(os.path.join(main_repo, "docs", "engineering", "metrics"), exist_ok=True)
        subprocess.run(["git", "init", "-b", sprint_name], cwd=main_repo, check=True, capture_output=True)
        subprocess.run(["git", "config", "user.name", "Rainer Blind"], cwd=main_repo, check=True)
        subprocess.run(["git", "config", "user.email", "rainer.blind@gmail.com"], cwd=main_repo, check=True)

        tier_rel = os.path.join("docs", "engineering", "metrics", "tier_changes.jsonl")
        with open(os.path.join(main_repo, tier_rel), "w", encoding="utf-8") as fh:
            fh.write(
                json.dumps(
                    {
                        "action": "assign",
                        "actor_role": "coordinator",
                        "issue_key": "ATT-1000",
                        "issue_summary": "Baseline ticket",
                        "new_tier": "tier-b",
                        "po_override": False,
                        "previous_tier": None,
                        "reason": None,
                        "timestamp_utc": "2026-12-25T05:00:00+00:00",
                    },
                    sort_keys=True,
                )
                + "\n"
            )
        gradlew_path = os.path.join(main_repo, "gradlew")
        with open(gradlew_path, "w", encoding="utf-8") as fh:
            fh.write(f"#!/usr/bin/env bash\nexit {int(gradlew_exit_code)}\n")
        os.chmod(gradlew_path, os.stat(gradlew_path).st_mode | stat.S_IXUSR | stat.S_IRUSR)

        subprocess.run(["git", "add", "."], cwd=main_repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-1000: sprint baseline"], cwd=main_repo, check=True, capture_output=True)
        return main_repo, sprint_name, tier_rel

    def test_att_10296_merge_ticket_default_timeout_1800_and_explicit_override(self):
        """ATT-10296 AC 1: --merge-ticket defaults lock wait timeout to 1800s while preserving explicit --timeout overrides."""
        import inspect
        from unittest.mock import patch

        self.assertEqual(_psl_mod.DEFAULT_TIMEOUT_SEC, 600.0)
        self.assertEqual(_psl_mod.DEFAULT_MERGE_TIMEOUT_SEC, 1800.0)
        self.assertEqual(
            inspect.signature(_psl_mod.run_merge_ticket).parameters["timeout_sec"].default,
            1800.0,
        )

        clean_env = {k: v for k, v in os.environ.items() if k != "ATT_LOCK_TIMEOUT"}

        # 1. CLI --merge-ticket without --timeout defaults to 1800.0s
        with patch.dict(os.environ, clean_env, clear=True), \
             patch.object(sys, "argv", ["parallel_sprint_lock.py", "--merge-ticket", "ATT-10296"]), \
             patch.object(_psl_mod, "run_merge_ticket", return_value=0) as mock_merge:
            with self.assertRaises(SystemExit) as cm:
                _psl_mod.main()
            self.assertEqual(cm.exception.code, 0)
            self.assertEqual(mock_merge.call_args.kwargs["timeout_sec"], 1800.0)

        # 2. Explicit --timeout 600 and --timeout 42 override the 1800s default
        for explicit_val in ("600", "42"):
            with patch.dict(os.environ, {**clean_env, "ATT_LOCK_TIMEOUT": "900"}, clear=True), \
                 patch.object(
                     sys, "argv",
                     ["parallel_sprint_lock.py", "--timeout", explicit_val, "--merge-ticket", "ATT-10296"],
                 ), \
                 patch.object(_psl_mod, "run_merge_ticket", return_value=0) as mock_merge:
                with self.assertRaises(SystemExit) as cm:
                    _psl_mod.main()
                self.assertEqual(cm.exception.code, 0)
                self.assertEqual(mock_merge.call_args.kwargs["timeout_sec"], float(explicit_val))

        # 3. $ATT_LOCK_TIMEOUT is honored when --timeout is omitted
        with patch.dict(os.environ, {**clean_env, "ATT_LOCK_TIMEOUT": "900"}, clear=True), \
             patch.object(sys, "argv", ["parallel_sprint_lock.py", "--merge-ticket", "ATT-10296"]), \
             patch.object(_psl_mod, "run_merge_ticket", return_value=0) as mock_merge:
            with self.assertRaises(SystemExit) as cm:
                _psl_mod.main()
            self.assertEqual(cm.exception.code, 0)
            self.assertEqual(mock_merge.call_args.kwargs["timeout_sec"], 900.0)

        # 4. Non-merge commands keep 600.0s default
        with patch.dict(os.environ, clean_env, clear=True), \
             patch.object(sys, "argv", ["parallel_sprint_lock.py", "--", "echo", "hi"]), \
             patch.object(_psl_mod, "run_locked", return_value=0) as mock_locked:
            with self.assertRaises(SystemExit) as cm:
                _psl_mod.main()
            self.assertEqual(cm.exception.code, 0)
            self.assertEqual(mock_locked.call_args.kwargs["timeout_sec"], 600.0)

        # 5. End-to-end CLI contention with explicit --timeout 0.25 exits 124 instead of waiting 1800s
        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        with _psl_mod.sprint_lock(lock_path=self.lock_file):
            res = subprocess.run(
                [
                    sys.executable,
                    cli_path,
                    "--lock-file",
                    self.lock_file,
                    "--timeout",
                    "0.25",
                    "--skip-verdict-check",
                    "--merge-ticket",
                    "ATT-10296",
                ],
                capture_output=True,
                text=True,
                timeout=5,
            )
        self.assertEqual(res.returncode, 124)

    def test_att_10296_merge_ticket_prunes_stale_deleted_subagent_worktree(self):
        """ATT-10296 AC 2: Defensive git worktree prune runs before worktree inspection so killed subagent dirs never fail with Errno 2."""
        import shutil
        from unittest.mock import patch

        main_repo, sprint_name, _ = self._init_repo("repo_prune")
        wt_dead = os.path.join(self.temp_dir.name, "wt_killed_subagent")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10296-PRUNE", wt_dead, sprint_name],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_dead, "feature_prune.txt"), "w", encoding="utf-8") as fh:
            fh.write("done before kill\n")
        subprocess.run(["git", "add", "feature_prune.txt"], cwd=wt_dead, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10296-PRUNE: work"], cwd=wt_dead, check=True, capture_output=True)

        # Simulate subagent worktree directory deleted on disk right before --merge-ticket (stale .git/worktrees entry)
        shutil.rmtree(wt_dead)
        porcelain_before = subprocess.check_output(["git", "worktree", "list", "--porcelain"], cwd=main_repo, text=True)
        self.assertIn("wt_killed_subagent", porcelain_before)

        prune_calls = []
        orig_git_cmd = _psl_mod.git_cmd

        def _spy_git_cmd(args, cwd=None, check=True):
            if list(args[:2]) == ["worktree", "prune"]:
                prune_calls.append(cwd)
            elif list(args[:2]) == ["worktree", "list"] and not prune_calls:
                raise AssertionError("git worktree prune must run before git worktree list")
            return orig_git_cmd(args, cwd=cwd, check=check)

        with patch.object(_psl_mod, "git_cmd", side_effect=_spy_git_cmd):
            rc = run_merge_ticket(
                ticket_key="ATT-10296-PRUNE",
                sprint=sprint_name,
                summary="ATT-10296-PRUNE: Prune stale subagent worktree",
                cwd=main_repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
                compile_smoke_check=False,
            )

        self.assertEqual(rc, 0)
        self.assertGreaterEqual(len(prune_calls), 1)
        self.assertTrue(os.path.isfile(os.path.join(main_repo, "feature_prune.txt")))
        porcelain_after = subprocess.check_output(["git", "worktree", "list", "--porcelain"], cwd=main_repo, text=True)
        self.assertNotIn("wt_killed_subagent", porcelain_after)
        ref_check = subprocess.run(
            ["git", "show-ref", "--verify", "refs/heads/feature/ATT-10296-PRUNE"],
            cwd=main_repo,
            capture_output=True,
        )
        self.assertNotEqual(ref_check.returncode, 0)

    def test_att_10296_concurrent_tier_changes_jsonl_isolated_and_preserved(self):
        """ATT-10296 AC 3: Concurrent clean append-only tier_changes.jsonl neither blocks --merge-ticket nor gets clobbered or squashed into ticket commits."""
        import json

        # 1. Cross-worktree merge from main_repo while main_repo has concurrent PO set-tier append
        main_repo, sprint_name, tier_rel = self._init_repo("repo_tier_cross")
        tier_main = os.path.join(main_repo, tier_rel)

        wt_feat = os.path.join(self.temp_dir.name, "wt_tier_cross")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10296-T1", wt_feat, sprint_name],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_feat, "feat_t1.txt"), "w", encoding="utf-8") as fh:
            fh.write("feature T1\n")
        subprocess.run(["git", "add", "feat_t1.txt"], cwd=wt_feat, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10296-T1: feature"], cwd=wt_feat, check=True, capture_output=True)

        po_line_1 = json.dumps(
            {
                "action": "escalate",
                "actor_role": "coordinator",
                "issue_key": "ATT-9991",
                "issue_summary": "Concurrent PO ticket",
                "new_tier": "tier-a",
                "po_override": False,
                "previous_tier": "tier-b",
                "reason": "PO review",
                "timestamp_utc": "2026-12-25T06:05:00+00:00",
            },
            sort_keys=True,
        ) + "\n"
        with open(tier_main, "a", encoding="utf-8") as fh:
            fh.write(po_line_1)

        rc1 = run_merge_ticket(
            ticket_key="ATT-10296-T1",
            sprint=sprint_name,
            summary="ATT-10296-T1: Cross-worktree with concurrent PO tier_changes",
            cwd=main_repo,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
            compile_smoke_check=False,
        )
        self.assertEqual(rc1, 0)

        committed_files_1 = subprocess.check_output(
            ["git", "show", "--pretty=", "--name-only", "HEAD"],
            cwd=main_repo,
            text=True,
        ).splitlines()
        self.assertEqual(committed_files_1, ["feat_t1.txt"])
        self.assertNotIn("docs/engineering/metrics/tier_changes.jsonl", committed_files_1)
        with open(tier_main, "r", encoding="utf-8") as fh:
            main_content_1 = fh.read()
        self.assertIn("ATT-1000", main_content_1)
        self.assertIn("ATT-9991", main_content_1)

        # 2. In-worktree merge from wt_feat2 (with dirty tier_changes.jsonl in BOTH wt_feat2 and main_repo)
        #    while feature branch also committed its own distinct tier_changes record -> zero conflict, zero leak
        wt_feat2 = os.path.join(self.temp_dir.name, "wt_tier_infeat")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10296-T2", wt_feat2, sprint_name],
            cwd=main_repo,
            check=True,
            capture_output=True,
        )
        tier_feat2 = os.path.join(wt_feat2, tier_rel)
        feat_committed_line = json.dumps(
            {
                "action": "escalate",
                "actor_role": "agent1",
                "issue_key": "ATT-10296",
                "issue_summary": "Ticket committed tier",
                "new_tier": "tier-b",
                "po_override": False,
                "previous_tier": "tier-c",
                "reason": "Ticket own change",
                "timestamp_utc": "2026-12-25T06:10:00+00:00",
            },
            sort_keys=True,
        ) + "\n"
        with open(tier_feat2, "a", encoding="utf-8") as fh:
            fh.write(feat_committed_line)
        with open(os.path.join(wt_feat2, "feat_t2.txt"), "w", encoding="utf-8") as fh:
            fh.write("feature T2\n")
        subprocess.run(["git", "add", "."], cwd=wt_feat2, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10296-T2: committed work"], cwd=wt_feat2, check=True, capture_output=True)

        # Now dirty wt_feat2 with an uncommitted concurrent set-tier line (and also a staged-style modification)
        wt_uncommitted_line = json.dumps(
            {
                "action": "assign",
                "actor_role": "coordinator",
                "issue_key": "ATT-9992",
                "issue_summary": "Concurrent in wt",
                "new_tier": "tier-c",
                "po_override": False,
                "previous_tier": None,
                "reason": None,
                "timestamp_utc": "2026-12-25T06:12:00+00:00",
            },
            sort_keys=True,
        ) + "\n"
        with open(tier_feat2, "a", encoding="utf-8") as fh:
            fh.write(wt_uncommitted_line)

        rc2 = run_merge_ticket(
            ticket_key="ATT-10296-T2",
            sprint=sprint_name,
            summary="ATT-10296-T2: In-worktree isolation",
            cwd=wt_feat2,
            lock_path=self.lock_file,
            verify_stage6_verdict=False,
            compile_smoke_check=False,
        )
        self.assertEqual(rc2, 0)

        committed_tier_at_sprint = subprocess.check_output(
            ["git", "show", f"{sprint_name}:docs/engineering/metrics/tier_changes.jsonl"],
            cwd=main_repo,
            text=True,
        )
        self.assertIn("ATT-10296", committed_tier_at_sprint)
        self.assertNotIn("ATT-9991", committed_tier_at_sprint)
        self.assertNotIn("ATT-9992", committed_tier_at_sprint)

        with open(tier_main, "r", encoding="utf-8") as fh:
            main_content_2 = fh.read()
        self.assertIn("ATT-10296", main_content_2)
        self.assertIn("ATT-9991", main_content_2)
        with open(tier_feat2, "r", encoding="utf-8") as fh:
            wt2_content = fh.read()
        self.assertIn("ATT-9992", wt2_content)

        # 3. Rollback on compile failure still preserves main_repo's concurrent PO tier_changes.jsonl
        fail_repo, fail_sprint, fail_tier_rel = self._init_repo("repo_tier_rollback", gradlew_exit_code=1)
        fail_tier_main = os.path.join(fail_repo, fail_tier_rel)
        wt_fail = os.path.join(self.temp_dir.name, "wt_tier_fail")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10296-FAIL", wt_fail, fail_sprint],
            cwd=fail_repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "test", "java", "FailTest.kt")
        os.makedirs(os.path.join(wt_fail, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt_fail, kt_rel), "w", encoding="utf-8") as fh:
            fh.write("class FailTest\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt_fail, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10296-FAIL: kt"], cwd=wt_fail, check=True, capture_output=True)

        with open(fail_tier_main, "a", encoding="utf-8") as fh:
            fh.write(po_line_1)

        with self.assertRaises(RuntimeError):
            run_merge_ticket(
                ticket_key="ATT-10296-FAIL",
                sprint=fail_sprint,
                summary="ATT-10296-FAIL: Compile rollback",
                cwd=fail_repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
                compile_smoke_check=True,
            )
        with open(fail_tier_main, "r", encoding="utf-8") as fh:
            self.assertIn("ATT-9991", fh.read())

        # 4. Non-append-only (corrupt or line-deleting) edit in tier_changes.jsonl is still refused and preserved
        bad_repo, bad_sprint, bad_tier_rel = self._init_repo("repo_tier_bad")
        bad_tier_main = os.path.join(bad_repo, bad_tier_rel)
        wt_bad = os.path.join(self.temp_dir.name, "wt_tier_bad")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-10296-BAD", wt_bad, bad_sprint],
            cwd=bad_repo,
            check=True,
            capture_output=True,
        )
        with open(os.path.join(wt_bad, "bad_ok.txt"), "w", encoding="utf-8") as fh:
            fh.write("ok\n")
        subprocess.run(["git", "add", "bad_ok.txt"], cwd=wt_bad, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-10296-BAD: ok"], cwd=wt_bad, check=True, capture_output=True)

        with open(bad_tier_main, "w", encoding="utf-8") as fh:
            fh.write("not valid jsonl and deleted original line\n")
        with self.assertRaises(RuntimeError) as bad_ctx:
            run_merge_ticket(
                ticket_key="ATT-10296-BAD",
                sprint=bad_sprint,
                summary="ATT-10296-BAD: Refuse non-append-only",
                cwd=bad_repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=False,
                compile_smoke_check=False,
            )
        self.assertIn("non-append-only", str(bad_ctx.exception))
        with open(bad_tier_main, "r", encoding="utf-8") as fh:
            self.assertEqual(fh.read(), "not valid jsonl and deleted original line\n")


class TestAtt10279MergeAndSmokeHardening(unittest.TestCase):
    """ATT-10279 / TST-PRO-181.2: PTY/timeout-safe smoke check, --sync-indexes fail-closed, role symlinks, audited bypasses & exact key."""

    @tst("TST-PRO-181.2")
    def test_warm_config_symlinks_exact_clean_key_and_audited_skip_merge_bypasses(self):
        import io
        from unittest.mock import patch
        import parallel_sprint_lock as psl

        # 1. WARM_CONFIG_SYMLINKS includes .env.jira.<role> files
        for role_file in (".env.jira.agent1", ".env.jira.agent2", ".env.jira.coordinator", ".env.jira.qa"):
            self.assertIn(role_file, psl.WARM_CONFIG_SYMLINKS)

        # 2. Exact clean_key check rejects unrelated ATT-9999 when merging ATT-10279
        ok_wrong, msg_wrong = psl._validate_merge_commit_hygiene(
            ["tools/jira_util.py"], "ATT-9999: Wrong ticket summary", "ATT-10279"
        )
        self.assertFalse(ok_wrong)
        self.assertIn("ATT-10279", msg_wrong)
        ok_right, _ = psl._validate_merge_commit_hygiene(
            ["tools/jira_util.py"], "ATT-10279: Correct ticket summary", "ATT-10279"
        )
        self.assertTrue(ok_right)

        # 3. ATT_SKIP_MERGE_VERDICT_CHECK & ATT_SKIP_MERGE_COMPILE_CHECK fail closed without ATT_SKIP_MERGE_REASON
        with patch.dict(os.environ, {"ATT_SKIP_MERGE_VERDICT_CHECK": "1"}, clear=False):
            os.environ.pop("ATT_SKIP_MERGE_REASON", None)
            with self.assertRaises(RuntimeError) as ctx_v:
                psl._verify_stage6_verdict_or_raise("ATT-10279", "/tmp")
            self.assertIn("ATT_SKIP_MERGE_REASON", str(ctx_v.exception))

        with patch.dict(os.environ, {"ATT_SKIP_MERGE_COMPILE_CHECK": "1"}, clear=False):
            os.environ.pop("ATT_SKIP_MERGE_REASON", None)
            with self.assertRaises(RuntimeError) as ctx_c:
                psl._run_post_squash_compile_smoke_check("/tmp", "/tmp")
            self.assertIn("ATT_SKIP_MERGE_REASON", str(ctx_c.exception))

        # With explicit ATT_SKIP_MERGE_REASON, bypass logs audited stderr warning and returns marker
        stderr_buf = io.StringIO()
        with patch.dict(
            os.environ,
            {"ATT_SKIP_MERGE_COMPILE_CHECK": "1", "ATT_SKIP_MERGE_REASON": "emergency-hotfix-test"},
            clear=False,
        ), patch("sys.stderr", stderr_buf):
            ok_b, msg_b = psl._run_post_squash_compile_smoke_check("/tmp", "/tmp")
        self.assertTrue(ok_b)
        self.assertIn("emergency-hotfix-test", msg_b)
        self.assertIn("[AUDIT-BYPASS]", stderr_buf.getvalue())

    @tst("TST-PRO-181.2")
    def test_post_squash_compile_smoke_pty_safe_timeout_and_sync_indexes_fail_closed(self):
        from unittest.mock import patch
        import parallel_sprint_lock as psl

        with tempfile.TemporaryDirectory() as tmpdir:
            gradlew = os.path.join(tmpdir, "gradlew")
            with open(gradlew, "w", encoding="utf-8") as fh:
                fh.write("#!/bin/sh\nsleep 30\n")
            os.chmod(gradlew, 0o755)

            real_popen = subprocess.Popen
            captured_kwargs = {}

            def spying_popen(*args, **kwargs):
                captured_kwargs.update(kwargs)
                return real_popen(*args, **kwargs)

            with patch.object(psl, "_get_staged_files", return_value=["app/src/main/java/Foo.kt"]), \
                 patch("parallel_sprint_lock.subprocess.Popen", side_effect=spying_popen):
                ok_t, msg_t = psl._run_post_squash_compile_smoke_check(
                    tmpdir, tmpdir, compile_smoke_check=True, compile_timeout_sec=0.25
                )
            self.assertFalse(ok_t)
            self.assertIn("timed out", msg_t.lower())
            self.assertEqual(captured_kwargs.get("stdin"), subprocess.DEVNULL)
            self.assertTrue(captured_kwargs.get("start_new_session"))

            # Verify non-zero --sync-indexes raises RuntimeError during merge instead of silently continuing
            repo = os.path.join(tmpdir, "repo")
            os.makedirs(os.path.join(repo, "tools"), exist_ok=True)
            subprocess.run(["git", "init", "-b", "sprint/2026-12-25_02_Spät"], cwd=repo, check=True, capture_output=True)
            subprocess.run(["git", "config", "user.email", "t@e.com"], cwd=repo, check=True)
            subprocess.run(["git", "config", "user.name", "T"], cwd=repo, check=True)
            gov = os.path.join(repo, "tools", "verify_requirement_governance.py")
            with open(gov, "w", encoding="utf-8") as fh:
                fh.write("import sys; sys.stderr.write('index boom'); sys.exit(2)\n")
            subprocess.run(["git", "add", "."], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-m", "init"], cwd=repo, check=True, capture_output=True)
            subprocess.run(["git", "checkout", "-b", "feature/ATT-10279"], cwd=repo, check=True, capture_output=True)
            with open(os.path.join(repo, "note.md"), "w", encoding="utf-8") as fh:
                fh.write("hi\n")
            subprocess.run(["git", "add", "note.md"], cwd=repo, check=True)
            subprocess.run(["git", "commit", "-m", "ATT-10279: doc"], cwd=repo, check=True, capture_output=True)
            lock_f = os.path.join(tmpdir, "merge.lock")
            with self.assertRaises(RuntimeError) as ctx_sync:
                psl.run_merge_ticket(
                    ticket_key="ATT-10279",
                    sprint="sprint/2026-12-25_02_Spät",
                    summary="ATT-10279: doc",
                    cwd=repo,
                    lock_path=lock_f,
                    verify_stage6_verdict=False,
                    compile_smoke_check=False,
                )
            self.assertIn("--sync-indexes failed", str(ctx_sync.exception))


class TestAtt11029PostSquashCompileOptimization(unittest.TestCase):
    """ATT-11029 / TST-PRO-125.1: Unchanged sprint HEAD fast-skip, playDebug single-worker task, 900s/CLI/env timeout & rollback."""

    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.lock_file = os.path.join(self.temp_dir.name, "test_att11029.lock")

    def tearDown(self):
        self.temp_dir.cleanup()

    def _init_repo(self, gradlew_body=None, sprint_branch="sprint/2026-12-30_02_Spät"):
        repo = os.path.join(self.temp_dir.name, "repo")
        os.makedirs(repo, exist_ok=True)
        subprocess.run(["git", "init", "-b", sprint_branch], cwd=repo, check=True, capture_output=True)
        subprocess.run(["git", "config", "user.name", "Test Agent"], cwd=repo, check=True)
        subprocess.run(["git", "config", "user.email", "test@atrainingtracker.local"], cwd=repo, check=True)
        with open(os.path.join(repo, ".gitignore"), "w", encoding="utf-8") as fh:
            fh.write("gradlew_args.log\n")
        gradlew = os.path.join(repo, "gradlew")
        body = gradlew_body or (
            "#!/usr/bin/env bash\n"
            "echo \"$*\" >> \"$(dirname \"$0\")/gradlew_args.log\"\n"
            "exit 0\n"
        )
        with open(gradlew, "w", encoding="utf-8") as fh:
            fh.write(body)
        os.chmod(gradlew, 0o755)
        subprocess.run(["git", "add", ".gitignore", "gradlew"], cwd=repo, check=True)
        subprocess.run(["git", "commit", "-m", "Base sprint"], cwd=repo, check=True, capture_output=True)
        return repo, sprint_branch

    @tst("TST-PRO-125.1")
    def test_fast_path_skips_gradle_when_sprint_head_unchanged_and_stage6_verified_and_runs_when_advanced_or_skipped(self):
        """
        ATT-11029 AC 1 & AC 2:
        1) merge-base(sprint, feature) == sprint HEAD + Stage 6 verified -> skip Gradle with explicit log.
        2) sprint advanced past merge-base -> execute :app:compilePlayDebugUnitTestKotlin --max-workers=1.
        3) unchanged sprint HEAD + --skip-verdict-check / ATT_SKIP_MERGE_VERDICT_CHECK=1 -> execute compile check.
        """
        import io
        from unittest.mock import patch

        # 1. Unchanged sprint HEAD + Stage 6 PASS -> Gradle skipped
        repo, sprint_branch = self._init_repo()
        wt1 = os.path.join(self.temp_dir.name, "wt_fast")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-11029", wt1, sprint_branch],
            cwd=repo,
            check=True,
            capture_output=True,
        )
        kt1 = os.path.join("app", "src", "main", "java", "FastSkip.kt")
        os.makedirs(os.path.join(wt1, os.path.dirname(kt1)), exist_ok=True)
        with open(os.path.join(wt1, kt1), "w", encoding="utf-8") as fh:
            fh.write("class FastSkip\n")
        subprocess.run(["git", "add", kt1], cwd=wt1, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-11029: kt"], cwd=wt1, check=True, capture_output=True)

        stderr_buf = io.StringIO()
        with patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
             patch("jira_util.get_stage6_provenance", return_value={}), \
             patch("sys.stderr", stderr_buf):
            rc = run_merge_ticket(
                ticket_key="ATT-11029",
                sprint=sprint_branch,
                summary="ATT-11029: fast skip",
                cwd=repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=True,
            )
        self.assertEqual(rc, 0)
        self.assertFalse(os.path.exists(os.path.join(repo, "gradlew_args.log")))
        self.assertIn(
            "Post-squash compile smoke check skipped (sprint HEAD unchanged since verified feature merge-base)",
            stderr_buf.getvalue(),
        )
        self.assertTrue(os.path.isfile(os.path.join(repo, kt1)))

        # 2. Sprint HEAD advanced (sibling commit landed) -> executes :app:compilePlayDebugUnitTestKotlin --max-workers=1
        wt2 = os.path.join(self.temp_dir.name, "wt_adv")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-11030", wt2, sprint_branch],
            cwd=repo,
            check=True,
            capture_output=True,
        )
        kt2 = os.path.join("app", "src", "main", "java", "MovedSprint.kt")
        os.makedirs(os.path.join(wt2, os.path.dirname(kt2)), exist_ok=True)
        with open(os.path.join(wt2, kt2), "w", encoding="utf-8") as fh:
            fh.write("class MovedSprint\n")
        subprocess.run(["git", "add", kt2], cwd=wt2, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-11030: kt"], cwd=wt2, check=True, capture_output=True)

        # Advance sprint branch with sibling commit
        with open(os.path.join(repo, "sibling.md"), "w", encoding="utf-8") as fh:
            fh.write("sibling landed\n")
        subprocess.run(["git", "add", "sibling.md"], cwd=repo, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-99999: sibling"], cwd=repo, check=True, capture_output=True)

        with patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
             patch("jira_util.get_stage6_provenance", return_value={}):
            rc2 = run_merge_ticket(
                ticket_key="ATT-11030",
                sprint=sprint_branch,
                summary="ATT-11030: sprint moved",
                cwd=repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=True,
            )
        self.assertEqual(rc2, 0)
        with open(os.path.join(repo, "gradlew_args.log"), "r", encoding="utf-8") as fh:
            args_recorded = fh.read().strip()
        self.assertEqual(args_recorded, ":app:compilePlayDebugUnitTestKotlin --max-workers=1")
        self.assertNotIn("--rerun-tasks", args_recorded)
        self.assertNotIn("-PstampGitHash=true", args_recorded)
        os.unlink(os.path.join(repo, "gradlew_args.log"))

        # 3. Unchanged sprint HEAD + ATT_SKIP_MERGE_VERDICT_CHECK=1 -> still runs compile smoke check
        wt3 = os.path.join(self.temp_dir.name, "wt_skipv")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-11031", wt3, sprint_branch],
            cwd=repo,
            check=True,
            capture_output=True,
        )
        kt3 = os.path.join("app", "src", "main", "java", "VerdictBypass.kt")
        os.makedirs(os.path.join(wt3, os.path.dirname(kt3)), exist_ok=True)
        with open(os.path.join(wt3, kt3), "w", encoding="utf-8") as fh:
            fh.write("class VerdictBypass\n")
        subprocess.run(["git", "add", kt3], cwd=wt3, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-11031: kt"], cwd=wt3, check=True, capture_output=True)

        with patch.dict(
            os.environ,
            {"ATT_SKIP_MERGE_VERDICT_CHECK": "1", "ATT_SKIP_MERGE_REASON": "unit-test-bypass"},
            clear=False,
        ):
            rc3 = run_merge_ticket(
                ticket_key="ATT-11031",
                sprint=sprint_branch,
                summary="ATT-11031: bypass verdict runs compile",
                cwd=repo,
                lock_path=self.lock_file,
                verify_stage6_verdict=None,
            )
        self.assertEqual(rc3, 0)
        with open(os.path.join(repo, "gradlew_args.log"), "r", encoding="utf-8") as fh:
            self.assertEqual(fh.read().strip(), ":app:compilePlayDebugUnitTestKotlin --max-workers=1")
        os.unlink(os.path.join(repo, "gradlew_args.log"))

        # 4. Uncommitted .kt edit in feature worktree (wip_committed=True) still runs compile smoke check
        wt4 = os.path.join(self.temp_dir.name, "wt_wip")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-11032", wt4, sprint_branch],
            cwd=repo,
            check=True,
            capture_output=True,
        )
        kt4 = os.path.join("app", "src", "main", "java", "UncommittedWip.kt")
        os.makedirs(os.path.join(wt4, os.path.dirname(kt4)), exist_ok=True)
        with open(os.path.join(wt4, kt4), "w", encoding="utf-8") as fh:
            fh.write("class UncommittedWip\n")

        with patch("jira_util.verify_stage6_pass_verdict", return_value=(True, "Verified PASS")), \
             patch("jira_util.get_actor_provenance", return_value={}), \
             patch("jira_util.get_stage6_provenance", return_value={}):
            rc4 = run_merge_ticket(
                ticket_key="ATT-11032",
                sprint=sprint_branch,
                summary="ATT-11032: uncommitted kt runs compile",
                cwd=wt4,
                lock_path=self.lock_file,
                verify_stage6_verdict=True,
            )
        self.assertEqual(rc4, 0)
        with open(os.path.join(wt4, "gradlew_args.log"), "r", encoding="utf-8") as fh:
            self.assertEqual(fh.read().strip(), ":app:compilePlayDebugUnitTestKotlin --max-workers=1")

    @tst("TST-PRO-125.1")
    def test_timeout_900s_default_precedence_validation_and_cli_env_rollback(self):
        """
        ATT-11029 AC 3:
        - POST_SQUASH_COMPILE_TIMEOUT_SEC == 900.0
        - Precedence: --cmd-timeout > ATT_POST_SQUASH_COMPILE_TIMEOUT > 900.0
        - Safe numeric validation rejects non-numeric / <= 0 / non-finite overrides
        - CLI --cmd-timeout and ATT_POST_SQUASH_COMPILE_TIMEOUT trigger clean rollback on timeout
        """
        from unittest.mock import patch

        self.assertEqual(_psl_mod.POST_SQUASH_COMPILE_TIMEOUT_SEC, 900.0)

        with patch.dict(os.environ, {}, clear=False):
            os.environ.pop("ATT_POST_SQUASH_COMPILE_TIMEOUT", None)
            self.assertEqual(_psl_mod._resolve_post_squash_compile_timeout(), 900.0)
            self.assertEqual(_psl_mod._resolve_post_squash_compile_timeout(450), 450.0)

        with patch.dict(os.environ, {"ATT_POST_SQUASH_COMPILE_TIMEOUT": "600"}, clear=False):
            self.assertEqual(_psl_mod._resolve_post_squash_compile_timeout(), 600.0)
            self.assertEqual(_psl_mod._resolve_post_squash_compile_timeout(120), 120.0)

        for bad_val in ("abc", "0", "-5", "nan", "inf", "-inf"):
            with patch.dict(os.environ, {"ATT_POST_SQUASH_COMPILE_TIMEOUT": bad_val}, clear=False):
                with self.assertRaises(ValueError):
                    _psl_mod._resolve_post_squash_compile_timeout()
            with self.assertRaises(ValueError):
                _psl_mod._resolve_post_squash_compile_timeout(bad_val)

        # CLI --cmd-timeout forwarding overrides env and rolls back cleanly on timeout
        repo, sprint_branch = self._init_repo(gradlew_body="#!/usr/bin/env bash\nsleep 30\n")
        sprint_before = subprocess.check_output(
            ["git", "rev-parse", f"refs/heads/{sprint_branch}"], cwd=repo, text=True
        ).strip()
        wt = os.path.join(self.temp_dir.name, "wt_to")
        subprocess.run(
            ["git", "worktree", "add", "-b", "feature/ATT-11029-TO", wt, sprint_branch],
            cwd=repo,
            check=True,
            capture_output=True,
        )
        kt_rel = os.path.join("app", "src", "test", "java", "SlowCompileTest.kt")
        os.makedirs(os.path.join(wt, os.path.dirname(kt_rel)), exist_ok=True)
        with open(os.path.join(wt, kt_rel), "w", encoding="utf-8") as fh:
            fh.write("class SlowCompileTest\n")
        subprocess.run(["git", "add", kt_rel], cwd=wt, check=True)
        subprocess.run(["git", "commit", "-m", "ATT-11029-TO: slow"], cwd=wt, check=True, capture_output=True)
        feat_before = subprocess.check_output(
            ["git", "rev-parse", "refs/heads/feature/ATT-11029-TO"], cwd=repo, text=True
        ).strip()

        cli_path = os.path.join(_TOOLS_DIR, "parallel_sprint_lock.py")
        env_with_large = os.environ.copy()
        env_with_large["ATT_POST_SQUASH_COMPILE_TIMEOUT"] = "120"
        res = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--skip-verdict-check",
                "--cmd-timeout",
                "0.25",
                "--merge-ticket",
                "ATT-11029-TO",
                "--sprint",
                sprint_branch,
                "--summary",
                "ATT-11029-TO: cli timeout",
            ],
            cwd=repo,
            env=env_with_large,
            capture_output=True,
            text=True,
            timeout=15,
        )
        self.assertEqual(res.returncode, 1)
        self.assertIn(":app:compilePlayDebugUnitTestKotlin timed out", res.stderr)
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", f"refs/heads/{sprint_branch}"], cwd=repo, text=True).strip(),
            sprint_before,
        )
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", "refs/heads/feature/ATT-11029-TO"], cwd=repo, text=True).strip(),
            feat_before,
        )
        self.assertEqual(subprocess.check_output(["git", "status", "--porcelain"], cwd=repo, text=True).strip(), "")

        # ATT_POST_SQUASH_COMPILE_TIMEOUT env override without --cmd-timeout also times out & rolls back
        env_with_small = os.environ.copy()
        env_with_small["ATT_POST_SQUASH_COMPILE_TIMEOUT"] = "0.25"
        res_env = subprocess.run(
            [
                sys.executable,
                cli_path,
                "--lock-file",
                self.lock_file,
                "--skip-verdict-check",
                "--merge-ticket",
                "ATT-11029-TO",
                "--sprint",
                sprint_branch,
                "--summary",
                "ATT-11029-TO: env timeout",
            ],
            cwd=repo,
            env=env_with_small,
            capture_output=True,
            text=True,
            timeout=15,
        )
        self.assertEqual(res_env.returncode, 1)
        self.assertIn(":app:compilePlayDebugUnitTestKotlin timed out", res_env.stderr)
        self.assertEqual(
            subprocess.check_output(["git", "rev-parse", f"refs/heads/{sprint_branch}"], cwd=repo, text=True).strip(),
            sprint_before,
        )


if __name__ == "__main__":
    unittest.main()
