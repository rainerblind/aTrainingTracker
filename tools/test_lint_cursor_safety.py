#!/usr/bin/env python3
"""Offline unit tests for tools/lint_cursor_safety.py (REQ-PRO-187.1 / TST-PRO-187.1)."""

import os
import sys
import tempfile
import unittest
from datetime import date
from pathlib import Path

TOOLS_DIR = os.path.abspath(os.path.dirname(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import lint_cursor_safety as lcs
from verify_requirement_governance import tst


class TestLintCursorSafety(unittest.TestCase):
    """Covers Java/Kotlin cursor safety auditing, brace/string hygiene, try-header checks, and live repo."""

    @tst("TST-PRO-187.1")
    def test_java_and_kotlin_compliant_patterns_pass(self):
        java_ok = """
        package com.example;
        public class GoodJavaDao {
            @CursorProvider
            public Cursor provide(SQLiteDatabase db) {
                return db.query("items", null, null, null, null, null, null);
            }

            @SuppressCursorAudit(ticketId = "ATT-3550", reason = "Bridge", expiryDate = "2030-01-01")
            public void suppressed(SQLiteDatabase db) {
                Cursor c = db.query("items", null, null, null, null, null, null);
                c.close();
            }

            public void safeWithBracesInStrings(SQLiteDatabase db) {
                String braces = "{{{ }}}}";
                char openBrace = '{';
                try (Cursor c = db.query("items", new String[]{"a"}, null, null, null, null, null)) {
                    c.moveToFirst();
                }
            }
        }
        """
        self.assertEqual(lcs.audit_file_content(java_ok, "GoodJavaDao.java", check_date=date(2026, 12, 26)), [])

        kotlin_ok = """
        package com.example
        class GoodKotlinRepo {
            fun queryUse(db: SQLiteDatabase): Int {
                return db.query("t", null, null, null, null, null, null).use { it.count }
            }

            fun queryMapRows(db: SQLiteDatabase): List<Long> =
                db.rawQuery("SELECT _id FROM t", null).mapRows { it.getLong(0) }

            fun queryAssignedVarUse(db: SQLiteDatabase): Boolean {
                val cursor = db.rawQuery("SELECT 1", null)
                return cursor?.use { it.moveToFirst() } ?: false
            }

            fun queryTryFinally(db: SQLiteDatabase) {
                val c = db.query("t", null, null, null, null, null, null)
                try {
                    c.moveToFirst()
                } finally {
                    c.close()
                }
            }

            @CursorProvider
            fun provideCursor(db: SQLiteDatabase): Cursor =
                db.query("t", null, null, null, null, null, null)
        }
        """
        self.assertEqual(lcs.audit_file_content(kotlin_ok, "GoodKotlinRepo.kt", check_date=date(2026, 12, 26)), [])

    @tst("TST-PRO-187.1")
    def test_detects_unshielded_java_kotlin_chained_expired_and_closed_try_false_negatives(self):
        # 1. Closed unrelated try (...) block within 4 lines before unshielded query (was false negative)
        closed_try_java = """
        package com.example;
        public class ClosedTryBug {
            public void bad(SQLiteDatabase db) {
                try (InputStream is = open()) { doWork(); }
                Cursor c = db.query(
                    "users",
                    new String[]{"id"},
                    null, null, null, null, null
                );
                c.close();
            }
        }
        """
        violations = lcs.audit_file_content(closed_try_java, "ClosedTryBug.java")
        self.assertTrue(any("Unshielded SQLite query" in v for v in violations), violations)

        # 2. Unbalanced braces inside string literal should not hide subsequent unshielded query
        string_braces_java = """
        package com.example;
        public class StringBraceBug {
            public void helper() {
                String x = "{{{{";
            }
            public void bad(SQLiteDatabase db) {
                Cursor c = db.query("users", null, null, null, null, null, null);
                c.close();
            }
        }
        """
        violations_brace = lcs.audit_file_content(string_braces_java, "StringBraceBug.java")
        self.assertTrue(any("Unshielded SQLite query" in v for v in violations_brace), violations_brace)

        # 3. Unshielded Kotlin query without .use / .mapRows / try-finally
        kotlin_bad = """
        package com.example
        class BadKotlinRepo {
            fun leak(db: SQLiteDatabase): Boolean {
                val c = db.query("routes", null, null, null, null, null, null)
                return c.moveToFirst()
            }
        }
        """
        violations_kt = lcs.audit_file_content(kotlin_bad, "BadKotlinRepo.kt")
        self.assertTrue(any("Unshielded SQLite query" in v for v in violations_kt), violations_kt)

        # 4. Chained non-closing call (.moveToFirst()) fails in both Java and Kotlin
        chained_kt = """
        package com.example
        class ChainedKotlinRepo {
            fun leak(db: SQLiteDatabase): Boolean = db.rawQuery("SELECT 1", null).moveToFirst()
        }
        """
        violations_chain = lcs.audit_file_content(chained_kt, "ChainedKotlinRepo.kt")
        self.assertTrue(any("Prohibited chained cursor query call" in v for v in violations_chain), violations_chain)

        # 5. Expired suppression fails
        expired = """
        package com.example;
        public class Expired {
            @SuppressCursorAudit(ticketId = "ATT-123", reason = "Old", expiryDate = "2020-01-01")
            public void m(SQLiteDatabase db) {
                Cursor c = db.query("t", null, null, null, null, null, null);
                c.close();
            }
        }
        """
        violations_exp = lcs.audit_file_content(expired, "Expired.java", check_date=date(2026, 12, 26))
        self.assertTrue(any("Expired @SuppressCursorAudit" in v for v in violations_exp), violations_exp)

        # 6. @CursorProvider, @SuppressCursorAudit, and "@CursorProvider" string literal never bleed onto next method
        no_bleed = """
        package com.example;
        public class NoBleed {
            @CursorProvider
            public Cursor provide(SQLiteDatabase db) {
                return db.query("t", null, null, null, null, null, null);
            }
            public void leakyAfterProvider(SQLiteDatabase db) {
                Cursor c = db.query("t", null, null, null, null, null, null);
            }
            @SuppressCursorAudit(ticketId = "ATT-1", reason = "Valid", expiryDate = "2099-01-01")
            public void suppressed(SQLiteDatabase db) {
                Cursor c = db.query("t", null, null, null, null, null, null);
                String doc = "@CursorProvider";
            }
            public void leakyAfterSuppressed(SQLiteDatabase db) {
                Cursor c = db.query("t", null, null, null, null, null, null);
            }
        }
        """
        violations_bleed = lcs.audit_file_content(no_bleed, "NoBleed.java", check_date=date(2026, 12, 26))
        self.assertEqual(len(violations_bleed), 2, violations_bleed)

        # 7. Kotlin try/finally shielding: intervening throwable, early return, shadowing fail; nested-brace finally passes
        kotlin_try_finally_cases = """
        package com.example
        class KotlinTryFinally {
            fun interveningThrows(db: SQLiteDatabase) {
                val c = db.query("t", null, null, null, null, null, null)
                riskyCall()
                try {
                    c.moveToFirst()
                } finally {
                    c.close()
                }
            }
            fun earlyReturnLeak(db: SQLiteDatabase, flag: Boolean) {
                val c = db.query("t", null, null, null, null, null, null)
                if (flag) {
                    return
                }
                try {
                    c.moveToFirst()
                } finally {
                    c.close()
                }
            }
            fun shadowedReassign(db: SQLiteDatabase) {
                var c = db.query("t", null, null, null, null, null, null)
                c = db.query("t2", null, null, null, null, null, null)
                try {
                    c.moveToFirst()
                } finally {
                    c.close()
                }
            }
            fun nestedFinallyBracesValid(db: SQLiteDatabase, x: Boolean) {
                val c = db.query("t", null, null, null, null, null, null)
                try {
                    c.moveToFirst()
                } finally {
                    if (x) {
                        log("done")
                    }
                    c.close()
                }
            }
        }
        """
        violations_tf = lcs.audit_file_content(kotlin_try_finally_cases, "KotlinTryFinally.kt")
        self.assertEqual(len(violations_tf), 3, violations_tf)
        self.assertFalse(any("nestedFinallyBracesValid" in v for v in violations_tf), violations_tf)

    @tst("TST-PRO-187.1")
    def test_multiline_suppress_inline_java_provider_and_case_b_try_reassignment(self):
        # Defect 1 (positive): 5-line @SuppressCursorAudit parses cleanly without wiping annotations
        multiline_suppress_ok = """
        package com.example;
        public class MultiLineSuppressOk {
            @SuppressCursorAudit(
                ticketId = "ATT-10281",
                reason = "Legacy cursor bridge",
                expiryDate = "2030-01-01"
            )
            public void suppressed(SQLiteDatabase db) {
                Cursor c = db.query("items", null, null, null, null, null, null);
                c.close();
            }
        }
        """
        self.assertEqual(
            lcs.audit_file_content(multiline_suppress_ok, "MultiLineSuppressOk.java", check_date=date(2026, 12, 26)),
            [],
        )

        # Defect 1 (negative): multiline @SuppressCursorAudit with expired date fails, and valid one does not bleed
        multiline_suppress_bad = """
        package com.example;
        public class MultiLineSuppressBad {
            @SuppressCursorAudit(
                ticketId = "ATT-10281",
                reason = "Expired bridge",
                expiryDate = "2020-01-01"
            )
            public void expiredMethod(SQLiteDatabase db) {
                Cursor cExp = db.query("t_exp", null, null, null, null, null, null);
            }
            @SuppressCursorAudit(
                ticketId = "ATT-10281",
                reason = "Valid bridge",
                expiryDate = "2030-01-01"
            )
            public void validMethod(SQLiteDatabase db) {
                Cursor cOk = db.query("t_ok", null, null, null, null, null, null);
            }
            public void leakyAfterMultiLine(SQLiteDatabase db) {
                Cursor cLeak = db.query("t_leak", null, null, null, null, null, null);
            }
        }
        """
        violations_ml = lcs.audit_file_content(
            multiline_suppress_bad, "MultiLineSuppressBad.java", check_date=date(2026, 12, 26)
        )
        self.assertTrue(any("Expired @SuppressCursorAudit" in v for v in violations_ml), violations_ml)
        self.assertTrue(any("cExp" in v for v in violations_ml), violations_ml)
        self.assertFalse(any("cOk" in v for v in violations_ml), violations_ml)
        self.assertTrue(any("cLeak" in v for v in violations_ml), violations_ml)

        # Defect 2 (positive + negative): Inline single-line Java @CursorProvider passes without flagging provide
        # AND does NOT bleed @CursorProvider onto the next method
        inline_java_provider = """
        package com.example;
        public class InlineProvider {
            @CursorProvider public Cursor provide(SQLiteDatabase db) { return db.query("t_prov", null, null, null, null, null, null); }
            public void leakyNext(SQLiteDatabase db) {
                Cursor cNextLeak = db.query("t_next_leak", null, null, null, null, null, null);
            }
        }
        """
        violations_inline = lcs.audit_file_content(inline_java_provider, "InlineProvider.java")
        self.assertEqual(len(violations_inline), 1, violations_inline)
        self.assertIn("cNextLeak", violations_inline[0])

        # Defect 2 (positive): Inline Java @CursorProvider with multi-line body also passes cleanly
        inline_java_multiline_body = """
        package com.example;
        public class InlineProviderMultiBody {
            @CursorProvider public Cursor provide(SQLiteDatabase db) {
                return db.query("t_prov_multi", null, null, null, null, null, null);
            }
        }
        """
        self.assertEqual(lcs.audit_file_content(inline_java_multiline_body, "InlineProviderMultiBody.java"), [])

        # Defect 3 (negative): Case B try/finally MUST reject shielding if cursor var is reassigned inside try { ... }
        case_b_reassign_inside_try = """
        package com.example
        class CaseBReassignLeak {
            fun leak(db: SQLiteDatabase) {
                var c = db.query("t1", null, null, null, null, null, null)
                try {
                    doSomething()
                    c = db.query("t2", null, null, null, null, null, null)
                    c.moveToFirst()
                } finally {
                    c.close()
                }
            }
        }
        """
        violations_cb = lcs.audit_file_content(case_b_reassign_inside_try, "CaseBReassignLeak.kt")
        self.assertEqual(len(violations_cb), 1, violations_cb)
        self.assertIn("CaseBReassignLeak.kt:5:", violations_cb[0])

        # Defect 3 (positive): Case B try/finally still allows reassigning cursor var AFTER try/finally closes it
        case_b_reassign_after_try = """
        package com.example
        class CaseBReassignAfter {
            fun ok(db: SQLiteDatabase) {
                var c = db.query("t1", null, null, null, null, null, null)
                try {
                    c.moveToFirst()
                } finally {
                    c.close()
                }
                c = db.query("t2", null, null, null, null, null, null)
                try {
                    c.moveToFirst()
                } finally {
                    c.close()
                }
            }
        }
        """
        self.assertEqual(lcs.audit_file_content(case_b_reassign_after_try, "CaseBReassignAfter.kt"), [])

    @tst("TST-PRO-187.1")
    def test_kotlin_expr_body_does_not_swallow_following_block_functions(self):
        # (a1) Multiline @CursorProvider expr-body function followed by block functions (fun / private fun / protected fun)
        expr_then_leaky_multiline_annot = """
        package com.example
        open class KotlinExprBoundary {
            @CursorProvider
            fun provide(db: SQLiteDatabase): Cursor = db.query("t_prov", null, null, null, null, null, null)
            fun leaky(db: SQLiteDatabase) {
                val cLeak = db.query("t_leak1", null, null, null, null, null, null)
            }
            private fun leakyPriv(db: SQLiteDatabase) {
                val cLeakPriv = db.query("t_leak2", null, null, null, null, null, null)
            }
            protected fun leakyProt(db: SQLiteDatabase) {
                val cLeakProt = db.query("t_leak3", null, null, null, null, null, null)
            }
        }
        """
        violations_a1 = lcs.audit_file_content(expr_then_leaky_multiline_annot, "KotlinExprBoundary.kt")
        self.assertEqual(len(violations_a1), 3, violations_a1)
        self.assertTrue(any("cLeak " in v or "cLeak=" in v for v in violations_a1), violations_a1)
        self.assertTrue(any("cLeakPriv" in v for v in violations_a1), violations_a1)
        self.assertTrue(any("cLeakProt" in v for v in violations_a1), violations_a1)

        # (a2) Inline @CursorProvider expr-body function followed by block function must flag leaky
        expr_then_leaky_inline_annot = """
        package com.example
        class KotlinInlineExprBoundary {
            @CursorProvider fun provide(db: SQLiteDatabase): Cursor = db.query("t_prov", null, null, null, null, null, null)
            fun leaky(db: SQLiteDatabase) {
                val cLeak = db.query("t_leak", null, null, null, null, null, null)
            }
        }
        """
        violations_a2 = lcs.audit_file_content(expr_then_leaky_inline_annot, "KotlinInlineExprBoundary.kt")
        self.assertEqual(len(violations_a2), 1, violations_a2)
        self.assertIn("cLeak", violations_a2[0])

        # (b) Plain expr-body helper followed by inline @CursorProvider block function must return [] (0 violations)
        helper_then_inline_provider = """
        package com.example
        class KotlinHelperThenProvider {
            fun helper(): Int = 42
            @CursorProvider fun provide(db: SQLiteDatabase): Cursor {
                return db.query("t_prov", null, null, null, null, null, null)
            }
        }
        """
        self.assertEqual(lcs.audit_file_content(helper_then_inline_provider, "KotlinHelperThenProvider.kt"), [])

        # (b2) Single-line inline @CursorProvider block function after expr-body helper also returns []
        helper_then_single_line_provider = """
        package com.example
        class KotlinHelperThenSingleLineProvider {
            fun helper(): Int = 42
            @CursorProvider fun provide(db: SQLiteDatabase): Cursor { return db.query("t_prov", null, null, null, null, null, null) }
        }
        """
        self.assertEqual(
            lcs.audit_file_content(helper_then_single_line_provider, "KotlinHelperThenSingleLineProvider.kt"),
            [],
        )

    @tst("TST-PRO-187.1")
    def test_run_audit_scans_kotlin_outside_legacy_directories_and_passes_live_repo(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            repo_dir = Path(tmpdir) / "app" / "src" / "main" / "java" / "com" / "atrainingtracker" / "repositories"
            repo_dir.mkdir(parents=True)
            (repo_dir / "LeakyRepo.kt").write_text(
                "class LeakyRepo {\n  fun run(db: SQLiteDatabase) { val c = db.rawQuery(\"SELECT 1\", null); c.moveToFirst() }\n}\n",
                encoding="utf-8",
            )
            violations = lcs.run_audit(tmpdir)
            self.assertGreaterEqual(len(violations), 1)
            self.assertIn("LeakyRepo.kt", violations[0])

        # Live repository check must pass with 0 violations
        self.assertEqual(lcs.run_audit(REPO_ROOT), [])


if __name__ == "__main__":
    unittest.main()
