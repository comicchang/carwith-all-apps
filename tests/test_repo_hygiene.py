import re
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

_FORBIDDEN_PATTERNS = (
    re.compile(r"/Users/[A-Za-z0-9_.-]+/"),
    re.compile(r"/home/[A-Za-z0-9_.-]+/"),
    re.compile(r"/mnt/wsl/"),
    re.compile(r"Dropbox/"),
    re.compile(r"\b192\.168\.\d+\.\d+\b"),
    re.compile(r"BEGIN [A-Z ]*PRIVATE KEY"),
)

_SKIP_DIRS = frozenset({".git", ".envs", "out", "__pycache__"})
_BINARY_EXTS = frozenset({
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".pdf", ".zip", ".tar", ".gz",
    ".tgz", ".dylib", ".so", ".jar", ".ipa", ".apk", ".bin", ".jks",
    ".keystore", ".dex", ".class",
})
_BINARY_ALLOWLIST = frozenset()


def _iter_repo_files():
    for path in ROOT.rglob("*"):
        rel = path.relative_to(ROOT)
        if any(part in _SKIP_DIRS for part in rel.parts):
            continue
        if path.is_file():
            yield rel, path


class RepoHygieneTests(unittest.TestCase):
    def test_sanitized_repo_files(self):
        hits = []
        for rel, path in _iter_repo_files():
            rel_str = rel.as_posix()
            if rel_str == "tests/test_repo_hygiene.py" or path.suffix.lower() in _BINARY_EXTS:
                continue
            for idx, line in enumerate(path.read_text(errors="ignore").splitlines(), 1):
                for pat in _FORBIDDEN_PATTERNS:
                    if pat.search(line):
                        hits.append(f"{rel_str}:{idx}: {pat.pattern}")
        self.assertEqual(hits, [], "Sanitization violation:\n" + "\n".join(hits))

    def test_binary_allowlist(self):
        found = set()
        for rel, path in _iter_repo_files():
            if path.suffix.lower() in _BINARY_EXTS:
                found.add(rel.as_posix())
        unexpected = sorted(found - _BINARY_ALLOWLIST)
        self.assertEqual(unexpected, [], f"Unexpected binary files: {unexpected}")

    def test_inject_dex_idempotent(self):
        with tempfile.TemporaryDirectory() as td:
            td_path = Path(td)
            apk = td_path / "test.apk"
            dex = td_path / "classes.dex"
            dex.write_bytes(b"dex\n035\x00dummy")
            with zipfile.ZipFile(apk, "w") as zf:
                zf.writestr("AndroidManifest.xml", b"manifest")
            script = ROOT / "inject_dex.py"
            subprocess.run([sys.executable, str(script), str(apk), str(dex)], check=True)
            subprocess.run([sys.executable, str(script), str(apk), str(dex)], check=True)
            with zipfile.ZipFile(apk, "r") as zf:
                names = zf.namelist()
                self.assertEqual(names.count("classes.dex"), 1)
                self.assertEqual(zf.read("classes.dex"), b"dex\n035\x00dummy")


if __name__ == "__main__":
    unittest.main()
