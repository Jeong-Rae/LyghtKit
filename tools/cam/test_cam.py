import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from cam import Cam, Platform, Snapshot


class CamTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.home = Path(temporary.name)
        self.platform = Platform.current()
        self.cam = Cam(self.home, self.platform)
        self.alpha = self.register("alpha")
        self.beta = self.register("beta")

    def register(self, name):
        snapshot = self.login(name, "original")
        return self.cam.accounts.add(name, snapshot)

    def login(self, name, token):
        auth = json.dumps({"tokens": {"account_id": name, "access_token": token}})
        snapshot = Snapshot(auth.encode(), f'# 설정\r\n[projects."a.b"]\r\nmodel = "{token}"\r\n'.encode())
        snapshot.write(self.home)
        return snapshot

    def test_registration(self):
        for name in ("../other", "CON", "alpha", "duplicate"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.cam.accounts.add(name, self.cam.codex.snapshot())
        self.assertEqual(self.cam.accounts.matching(self.cam.codex.snapshot()), self.beta)

    def test_invalid_files(self):
        for file, data in (("config.toml", b'x="secret"\nx=2'), ("config.toml", b'#\xff'),
                           ("auth.json", b'{"secret":')):
            with self.subTest(file=file):
                self.login("beta", "fresh")
                (self.home / file).write_bytes(data)
                with self.assertRaises(ValueError) as error:
                    self.cam.codex.snapshot()
                self.assertNotIn("secret", str(error.exception))

    def test_switch(self):
        refreshed = self.login("beta", "fresh")
        with patch("builtins.input", side_effect=["0", "1"]), patch.object(
            self.platform, "codex_executable", return_value="codex"
        ), patch("subprocess.run") as restart:
            self.cam.switch()
        self.assertEqual(restart.call_args.args[0], ["codex", "app-server", "daemon", "restart"])
        self.assertEqual(self.beta.snapshot(), refreshed)
        self.assertEqual(self.cam.codex.snapshot(), self.alpha.snapshot())

    def test_missing_executable(self):
        before = self.login("beta", "fresh")
        with patch("builtins.input", return_value="1"), patch("shutil.which", return_value=None):
            with self.assertRaisesRegex(RuntimeError, "not found"):
                self.cam.switch()
        self.assertEqual(self.cam.codex.snapshot(), before)

    def test_restart_failure(self):
        with patch("builtins.input", return_value="1"), patch.object(
            self.platform, "codex_executable", return_value="codex"
        ), patch("subprocess.run", side_effect=OSError):
            with self.assertRaisesRegex(RuntimeError, "files switched"):
                self.cam.switch()
        self.assertEqual(self.cam.codex.snapshot(), self.alpha.snapshot())
