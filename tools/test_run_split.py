"""依存 MOD を起動せず、分割試験の集計と終了コードを確認する。"""
import contextlib
import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

import run_split


class RunSplitTest(unittest.TestCase):
    def run_parts(self, first, second):
        with tempfile.TemporaryDirectory() as directory:
            for name, script in zip(("one", "two"), (first, second)):
                target = Path(directory, name)
                (target / "tools").mkdir(parents=True)
                (target / "run-logs").mkdir()
                (target / "tools" / "run_batch.py").write_text(script, encoding="utf-8")
                # 札を再利用した場合、過去の成功を数えない。
                part = 1 if name == "one" else 2
                (target / "run-logs" / f"trial-{part}-summary.txt").write_text(
                    "total: 1 of 1 PASS, 1 checks, 1 s\n", encoding="utf-8"
                )
            stream = io.StringIO()
            with patch.object(run_split, "PARENT", directory), patch.object(run_split.time, "sleep"), \
                    patch.object(sys, "argv", ["run_split.py", "trial", "--no-sync", "one", "two"]), \
                    contextlib.redirect_stdout(stream):
                code = run_split.main()
            return code, stream.getvalue()

    def test_successful_parts(self):
        ok = 'print("total: 1 of 1 PASS, 2 checks, 1 s")'
        code, output = self.run_parts(ok, ok)
        self.assertEqual(code, 0)
        self.assertIn("2 of 2 PASS, 4 checks", output)

    def test_child_exit_and_missing_summary_each_fail(self):
        ok = 'print("total: 1 of 1 PASS, 2 checks, 1 s")'
        for failure in ("", ok + "\nraise SystemExit(3)"):
            with self.subTest(failure=failure):
                self.assertEqual(self.run_parts(failure, ok)[0], 1)


if __name__ == "__main__":
    unittest.main()
