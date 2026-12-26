#!/usr/bin/env python3
"""Offline unit tests for tools/lint_lifecycle_safety.py (REQ-PRO-187.2 / TST-PRO-187.2)."""

import os
import sys
import unittest

TOOLS_DIR = os.path.abspath(os.path.dirname(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import lint_lifecycle_safety as lls
from verify_requirement_governance import tst


class TestLintLifecycleSafety(unittest.TestCase):
    """Covers startForegroundService, multiline block comments without '*', safe wrappers, and live repo."""

    @tst("TST-PRO-187.2")
    def test_allows_safe_wrappers_try_catch_and_multiline_block_comments(self):
        compliant = """
        package com.example
        class CompliantLifecycle {
            /*
            Multiline block comment without leading asterisks:
            context.startService(intent)
            ContextCompat.startForegroundService(context, intent)
            context.unregisterReceiver(receiver)
            */
            fun ok(context: Context, intent: Intent, receiver: BroadcastReceiver) {
                val literal = "ContextCompat.startForegroundService(context, intent)"
                LifecycleUtils.safeStartService(context, intent)
                LifecycleUtils.safeUnregisterReceiver(context, receiver)
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: IllegalStateException) {
                    // handled
                } catch (e: SecurityException) {
                    // handled
                }
                runCatching { context.startForegroundService(intent) }
            }

            fun startWithGuardedLambda(
                ctx: Context,
                starter: (Context, Intent) -> Unit = { c, i -> ContextCompat.startForegroundService(c, i) }
            ) {
                try {
                    starter(ctx, Intent())
                } catch (e: IllegalStateException) {
                }
            }
        }
        """
        self.assertEqual(lls.scan_content(compliant, "CompliantLifecycle.kt"), [])
        self.assertEqual(lls.scan_content("context.startService(intent)", "LifecycleUtils.kt"), [])

    @tst("TST-PRO-187.2")
    def test_flags_unguarded_start_service_start_foreground_service_and_unregister_receiver(self):
        bad_kotlin = """
        package com.example
        class BadLifecycle {
            fun launch(context: Context, intent: Intent, receiver: BroadcastReceiver) {
                context.startService(intent)
                context.startForegroundService(intent)
                ContextCompat.startForegroundService(context, intent)
                context.unregisterReceiver(receiver)
            }
        }
        """
        violations = lls.scan_content(bad_kotlin, "BadLifecycle.kt")
        self.assertEqual(len(violations), 4, violations)
        messages = [v[2] for v in violations]
        self.assertTrue(any("startService" in m for m in messages))
        self.assertTrue(any("startForegroundService" in m for m in messages))
        self.assertTrue(any("unregisterReceiver" in m for m in messages))

        # try/finally without catch is NOT a lifecycle exception guard
        try_finally_only = """
        package com.example
        class TryFinallyOnly {
            fun launch(context: Context, intent: Intent) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } finally {
                    cleanup()
                }
            }
        }
        """
        self.assertEqual(len(lls.scan_content(try_finally_only, "TryFinallyOnly.kt")), 1)

        # unsafeStartService / unsafeStartForegroundService / unsafeUnregisterReceiver ARE flagged while safe* allowed
        unsafe_prefix = """
        package com.example
        class UnsafePrefix {
            fun bad(context: Context, intent: Intent, receiver: BroadcastReceiver) {
                unsafeStartService(context, intent)
                unsafeStartForegroundService(context, intent)
                unsafeUnregisterReceiver(context, receiver)
            }
            fun good(context: Context, intent: Intent, receiver: BroadcastReceiver) {
                safeStartService(context, intent)
                safeStartForegroundService(context, intent)
                safeUnregisterReceiver(context, receiver)
            }
        }
        """
        self.assertEqual(len(lls.scan_content(unsafe_prefix, "UnsafePrefix.kt")), 3)

        # Multi-catch chain passes when a later catch clause guards the lifecycle exception
        multi_catch = """
        package com.example
        class MultiCatch {
            fun launch(context: Context, intent: Intent) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: IOException) {
                    log(e)
                } catch (e: SecurityException) {
                    log(e)
                }
            }
        }
        """
        self.assertEqual(lls.scan_content(multi_catch, "MultiCatch.kt"), [])

        # Single-expression function default lambda + alias escape must both be flagged
        single_expr_and_alias = """
        package com.example
        class DefaultLambdaEscapes {
            fun singleExpr(
                context: Context,
                intent: Intent,
                starter: (Context, Intent) -> Unit = { c, i -> ContextCompat.startForegroundService(c, i) }
            ) = starter(context, intent)

            fun guardedAfter(context: Context, intent: Intent) {
                try {
                    runCatching { }
                } catch (e: Exception) { }
            }

            fun aliasEscape(
                context: Context,
                intent: Intent,
                starter: (Context, Intent) -> Unit = { c, i -> ContextCompat.startForegroundService(c, i) }
            ) {
                val fn = starter
                try {
                    fn(context, intent)
                } catch (e: Exception) {
                }
            }
        }
        """
        self.assertEqual(len(lls.scan_content(single_expr_and_alias, "DefaultLambdaEscapes.kt")), 2)

    @tst("TST-PRO-187.2")
    def test_live_repository_passes(self):
        main_dir = os.path.join(REPO_ROOT, "app", "src", "main")
        all_violations = []
        for dirpath, _, filenames in os.walk(main_dir):
            for fname in sorted(filenames):
                if fname.endswith((".java", ".kt")):
                    all_violations.extend(lls.scan_file(os.path.join(dirpath, fname)))
        self.assertEqual(all_violations, [], f"Unexpected lifecycle violations: {all_violations}")


if __name__ == "__main__":
    unittest.main()
