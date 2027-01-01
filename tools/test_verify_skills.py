#!/usr/bin/env python3
"""Offline unit tests for tools/verify_skills.py (REQ-PRO-187.4 / TST-PRO-187.4)."""

import os
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

TOOLS_DIR = os.path.abspath(os.path.dirname(__file__))
REPO_ROOT = os.path.abspath(os.path.join(TOOLS_DIR, ".."))
if TOOLS_DIR not in sys.path:
    sys.path.insert(0, TOOLS_DIR)

import verify_skills as vs
from verify_requirement_governance import tst


class TestVerifySkills(unittest.TestCase):
    """Covers 13/13 skill verification including stage6-final-review, unregistered dirs, and template references."""

    @tst("TST-PRO-187.4", "TST-PRO-195.2")
    def test_live_repository_skills_and_templates_pass(self):
        self.assertIn("stage6-final-review", vs.EXPECTED_SKILLS)
        self.assertEqual(len(vs.EXPECTED_SKILLS), 13)
        self.assertIn("templates/tier_b_ticket_template.md", vs.EXPECTED_TEMPLATES["stage1-analysis"])
        self.assertTrue(vs.verify_skills(REPO_ROOT))

    @tst("TST-PRO-187.4")
    def test_frontmatter_validation_cases(self):
        valid = "---\nname: stage6-final-review\ndescription: Cold review skill\n---\n\n# Body\n"
        ok, err = vs.verify_frontmatter(valid, "stage6-final-review")
        self.assertTrue(ok, err)

        mismatch = "---\nname: wrong-name\ndescription: Cold review skill\n---\n\n# Body\n"
        ok2, err2 = vs.verify_frontmatter(mismatch, "stage6-final-review")
        self.assertFalse(ok2)
        self.assertIn("does not match", err2)

        missing_desc = "---\nname: stage6-final-review\n---\n\n# Body\n"
        ok3, _ = vs.verify_frontmatter(missing_desc, "stage6-final-review")
        self.assertFalse(ok3)

    @tst("TST-PRO-187.4")
    def test_detects_unregistered_skill_dir_and_missing_referenced_template(self):
        with tempfile.TemporaryDirectory() as tmpdir:
            src_skills = Path(REPO_ROOT) / ".agents" / "skills"
            dst_skills = Path(tmpdir) / ".agents" / "skills"
            shutil.copytree(src_skills, dst_skills)

            self.assertTrue(vs.verify_skills(tmpdir))

            # 1. Missing referenced template fails
            tier_b_tmpl = dst_skills / "stage1-analysis" / "templates" / "tier_b_ticket_template.md"
            tier_b_tmpl.unlink()
            self.assertFalse(vs.verify_skills(tmpdir))

            # Restore and test dynamic template reference in another skill
            shutil.copy2(src_skills / "stage1-analysis" / "templates" / "tier_b_ticket_template.md", tier_b_tmpl)
            self.assertTrue(vs.verify_skills(tmpdir))

            s6_md = dst_skills / "stage6-final-review" / "SKILL.md"
            orig_s6 = s6_md.read_text(encoding="utf-8")
            s6_md.write_text(orig_s6 + "\nUse `templates/nonexistent_checklist.md`.\n", encoding="utf-8")
            self.assertFalse(vs.verify_skills(tmpdir))

            # Prefixed paths like docs/templates/... and ../other/templates/... must NOT false-fail
            s6_md.write_text(
                orig_s6 + "\nSee `docs/templates/not_a_skill_template.md` and `../stage1-analysis/templates/other.md`.\n",
                encoding="utf-8",
            )
            self.assertTrue(vs.verify_skills(tmpdir))

            # Nested templates/<subpath>/*.md is checked when referenced
            s6_md.write_text(orig_s6 + "\nUse `templates/sub/nested.md`.\n", encoding="utf-8")
            self.assertFalse(vs.verify_skills(tmpdir))
            nested = dst_skills / "stage6-final-review" / "templates" / "sub" / "nested.md"
            nested.parent.mkdir(parents=True, exist_ok=True)
            nested.write_text("# Nested Template\n" + "x" * 60 + "\n", encoding="utf-8")
            self.assertTrue(vs.verify_skills(tmpdir))
            s6_md.write_text(orig_s6, encoding="utf-8")

            # 2. Unregistered skill directory fails
            rogue = dst_skills / "rogue-unregistered-skill"
            rogue.mkdir()
            (rogue / "SKILL.md").write_text("---\nname: rogue-unregistered-skill\ndescription: x\n---\n" + "a" * 120, encoding="utf-8")
            self.assertFalse(vs.verify_skills(tmpdir))


if __name__ == "__main__":
    unittest.main()
