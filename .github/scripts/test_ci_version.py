#!/usr/bin/env python3
# apply 在更新记录仍含仓库当前版本时必须成功，且不得改写历史条目。

from __future__ import annotations

import importlib.util
import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = Path(__file__).resolve().parent / "ci-version.py"
CHANGELOG = "docs/CHANGELOG.md"


def load_ci_version():
    spec = importlib.util.spec_from_file_location("ci_version", SCRIPT)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"无法加载 {SCRIPT}")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def next_version(name: str, code: str) -> tuple[str, str]:
    parts = name.split(".")
    for index in range(len(parts) - 1, -1, -1):
        if parts[index].isdigit():
            parts[index] = str(int(parts[index]) + 1)
            return ".".join(parts), str(int(code) + 1)
    raise AssertionError(f"无法从版本名递增：{name}")


def history_lines(text: str) -> list[str]:
    return [line for line in text.splitlines() if line.startswith("- **")]


class ChangelogOverrideTest(unittest.TestCase):
    def test_apply_keeps_changelog_history(self) -> None:
        module = load_ci_version()
        self.assertIn(CHANGELOG, module.SKIP_SCAN)
        self.assertNotIn(CHANGELOG, module.PIN_FILES)

        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp) / "repo"
            runner = Path(tmp) / "runner"
            repo.mkdir()
            copied = list(module.PIN_FILES) + [CHANGELOG]
            for rel in copied:
                dest = repo / rel
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes((ROOT / rel).read_bytes())

            source_name, source_code = module.parse_gradle((repo / module.GRADLE).read_text(encoding="utf-8"))
            new_name, new_code = next_version(source_name, source_code)
            self.assertNotEqual((new_name, new_code), (source_name, source_code))

            before = (repo / CHANGELOG).read_bytes()
            before_text = before.decode("utf-8")
            self.assertRegex(before_text, r"(?m)^- \*\*" + re.escape(source_name) + r"\*\*")
            self.assertIn(f"versionCode {source_code}", before_text)
            bullets = history_lines(before_text)
            self.assertGreaterEqual(len(bullets), 2)

            env = os.environ.copy()
            env["HV_REPO_ROOT"] = str(repo)
            env["HV_VERSION_NAME"] = new_name
            env["HV_VERSION_CODE"] = new_code
            env["RUNNER_TEMP"] = str(runner)
            env["PYTHONDONTWRITEBYTECODE"] = "1"
            env.pop("GITHUB_STEP_SUMMARY", None)
            git_env = env.copy()
            git_env.update(
                {
                    "GIT_AUTHOR_NAME": "ci-version-test",
                    "GIT_AUTHOR_EMAIL": "ci-version-test",
                    "GIT_COMMITTER_NAME": "ci-version-test",
                    "GIT_COMMITTER_EMAIL": "ci-version-test",
                }
            )
            init = subprocess.run(
                ["git", "init", "-b", "main"],
                cwd=repo,
                env=git_env,
                text=True,
                capture_output=True,
                check=False,
            )
            self.assertEqual(init.returncode, 0, init.stderr)
            for args in (
                ["git", "config", "core.autocrlf", "false"],
                ["git", "add", "--", *copied],
                ["git", "-c", "commit.gpgsign=false", "commit", "-m", "fixture"],
            ):
                proc = subprocess.run(
                    args,
                    cwd=repo,
                    env=git_env,
                    text=True,
                    capture_output=True,
                    check=False,
                )
                self.assertEqual(proc.returncode, 0, proc.stderr or proc.stdout)

            print(f"覆盖情景：{source_name}/{source_code} -> {new_name}/{new_code}")
            applied = subprocess.run(
                [sys.executable, str(SCRIPT), "apply"],
                cwd=repo,
                env=env,
                text=True,
                capture_output=True,
                check=False,
            )
            self.assertEqual(
                applied.returncode,
                0,
                f"stdout:\n{applied.stdout}\nstderr:\n{applied.stderr}",
            )
            self.assertNotIn(CHANGELOG, applied.stderr)

            after = (repo / CHANGELOG).read_bytes()
            self.assertEqual(after, before)
            self.assertEqual(history_lines(after.decode("utf-8")), bullets)

            gradle = (repo / module.GRADLE).read_text(encoding="utf-8")
            self.assertIn(f'versionName = "{new_name}"', gradle)
            self.assertIn(f"versionCode = {new_code}", gradle)
            self.assertNotIn(source_name, gradle)

            readme = (repo / module.README).read_text(encoding="utf-8")
            self.assertIn(new_name, readme)
            self.assertNotIn(source_name, readme)

            diff_proc = subprocess.run(
                ["git", "diff", "--", CHANGELOG],
                cwd=repo,
                env=git_env,
                text=True,
                capture_output=True,
                check=False,
            )
            self.assertEqual(diff_proc.returncode, 0, diff_proc.stderr)
            self.assertEqual(diff_proc.stdout, "")

            override = (runner / "ci-metadata" / "version-override.diff").read_text(encoding="utf-8")
            self.assertNotIn(CHANGELOG, override)
            self.assertIn(module.GRADLE, override)


if __name__ == "__main__":
    unittest.main()
