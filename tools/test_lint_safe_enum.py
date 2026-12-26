#!/usr/bin/env python3
"""Offline unit tests for tools/lint_safe_enum.py (REQ-PRO-187.3 / TST-PRO-187.3)."""

import os
import sys
import unittest

TOOLS_DIR = os.path.abspath(os.path.dirname(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import lint_safe_enum as lse
from verify_requirement_governance import tst


class TestLintSafeEnum(unittest.TestCase):
    """Covers inline, 2-line variable, optString, alternate receiver names, comments/strings, and live repo."""

    @tst("TST-PRO-187.3")
    def test_allows_safe_wrappers_comments_strings_and_guarded_two_line_reads(self):
        compliant = """
        package com.example
        /**
         * Example in KDoc: [SportType.valueOf(cursor.getString(0))]
         */
        class SafeEnums {
            // MyEnum.valueOf(intent.getStringExtra("x"))
            fun parse(c: Cursor, obj: JSONObject, sp: SharedPreferences) {
                val msg = "SportType.valueOf(cursor.getString(0))"
                val num = Integer.valueOf("42")
                val safe1 = EnumUtils.safeValueOf(SportType::class.java, c.getString(0), SportType.UNKNOWN)
                val safe2 = runCatching { SportType.valueOf(c.getColumnName(0)) }.getOrNull()
                val stageStr = obj.optString("stage", "DEFAULT")
                val stage = try {
                    SportType.valueOf(stageStr)
                } catch (_: IllegalArgumentException) {
                    SportType.UNKNOWN
                }
                val prefRaw = sp.getString("tier", null)
                val tier = try {
                    if (prefRaw != null) SportType.valueOf(prefRaw) else SportType.UNKNOWN
                } catch (_: Exception) {
                    SportType.UNKNOWN
                }
            }
        }
        """
        self.assertEqual(lse.scan_content(compliant, "SafeEnums.kt"), [])
        self.assertEqual(lse.scan_content("MyEnum.valueOf(cursor.getString(0))", "EnumUtils.kt"), [])

    @tst("TST-PRO-187.3")
    def test_detects_inline_and_two_line_unguarded_external_enum_value_of(self):
        inline_bad = """
        package com.example
        class InlineBad {
            fun parse(c: Cursor, intent: Intent, bundle: Bundle, sp: SharedPreferences, jsonObj: JSONObject) {
                val a = SportType.valueOf(c.getString(0))
                val b = SportType.valueOf(intent.getStringExtra("sport"))
                val d = SportType.valueOf(bundle.getString("arg"))
                val e = SportType.valueOf(sp.getString("pref", ""))
                val f = SportType.valueOf(jsonObj.optString("kind"))
            }
        }
        """
        violations_inline = lse.scan_content(inline_bad, "InlineBad.kt")
        self.assertEqual(len(violations_inline), 5, violations_inline)

        two_line_bad = """
        package com.example
        class TwoLineBad {
            fun parse(cur: Cursor, obj: JSONObject, prefs: SharedPreferences) {
                val s = cur.getString(0)
                val e1 = SportType.valueOf(s)

                val kind = obj.optString("kind")
                val e2 = SportType.valueOf(kind.trim())

                val stored = prefs.getString("mode", "AUTO")
                val e3 = SportType.valueOf(stored)
            }
        }
        """
        violations_two_line = lse.scan_content(two_line_bad, "TwoLineBad.kt")
        self.assertEqual(len(violations_two_line), 3, violations_two_line)

        # String transform chains (.uppercase(), .uppercase(Locale.ROOT), .toUpperCase(), .trim().uppercase(), s!!)
        # plus arbitrary receiver names (myCursor, appPrefs, jsonData)
        transforms_and_receivers = """
        package com.example
        class TransformsAndReceivers {
            fun m(myCursor: Cursor, appPrefs: SharedPreferences, jsonData: JSONObject, context: Context) {
                val a = myCursor.getString(0)
                SportType.valueOf(a.uppercase())

                val b = appPrefs.getString("k", "")
                SportType.valueOf(b.uppercase(Locale.ROOT))

                val c = jsonData.getString("k")
                SportType.valueOf(c.toUpperCase())

                val d = jsonData.optString("k")
                SportType.valueOf(d.trim().uppercase())

                val e = myCursor.getString(1)
                SportType.valueOf(e!!)

                // Android Context.getString(R.string.*) must NOT be flagged
                val res = context.getString(R.string.app_name)
                SportType.valueOf(res)
            }
        }
        """
        violations_tr = lse.scan_content(transforms_and_receivers, "TransformsAndReceivers.kt")
        self.assertEqual(len(violations_tr), 5, violations_tr)

        # Multi-catch try/catch on both inline and 2-line valueOf must pass
        multi_catch_guarded = """
        package com.example
        class MultiCatchGuarded {
            fun m(cursor: Cursor) {
                try {
                    SportType.valueOf(cursor.getString(0))
                } catch (e: IOException) {
                    log(e)
                } catch (e: IllegalArgumentException) {
                    SportType.OTHER
                }
            }
        }
        """
        self.assertEqual(lse.scan_content(multi_catch_guarded, "MultiCatchGuarded.kt"), [])

    @tst("TST-PRO-187.3")
    def test_method_chain_android_resource_get_string_and_multi_match_external_expr(self):
        # Defect 4 (negative / safe): requireActivity().getString(R.string.foo) must NOT be falsely flagged
        safe_res_calls = """
        package com.example
        class SafeResourceGetString {
            fun parse() {
                val inlineOk = SportType.valueOf(requireActivity().getString(R.string.foo))
                val resVal = requireActivity().getString(R.string.bar)
                val twoLineOk = SportType.valueOf(resVal)
            }
        }
        """
        self.assertEqual(lse.scan_content(safe_res_calls, "SafeResourceGetString.kt"), [])

        # Defect 4 (positive / defect detected): context.getString(R.string.foo) ?: cursor.getString(0)
        # MUST be detected despite the safe first getString match (both inline and 2-line)
        mixed_external = """
        package com.example
        class MixedExternalGetString {
            fun parse(context: Context, cursor: Cursor) {
                val inlineBad = SportType.valueOf(context.getString(R.string.foo) ?: cursor.getString(0))
                val combined = context.getString(R.string.foo) ?: cursor.getString(0)
                val twoLineBad = SportType.valueOf(combined)
                val chainMixed = SportType.valueOf(requireActivity().getString(R.string.foo) ?: cursor.getString(1))
            }
        }
        """
        violations = lse.scan_content(mixed_external, "MixedExternalGetString.kt")
        self.assertEqual(len(violations), 3, violations)

    @tst("TST-PRO-187.3")
    def test_live_repository_passes(self):
        main_dir = os.path.join(REPO_ROOT, "app", "src", "main")
        all_violations = []
        for dirpath, _, filenames in os.walk(main_dir):
            for fname in sorted(filenames):
                if fname.endswith((".java", ".kt")):
                    all_violations.extend(lse.scan_file(os.path.join(dirpath, fname)))
        self.assertEqual(all_violations, [], f"Unexpected safe enum violations: {all_violations}")


if __name__ == "__main__":
    unittest.main()
