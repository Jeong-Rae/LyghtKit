import base64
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

    def login(self, name, token, *, subject=None):
        tokens = {"account_id": name, "access_token": token}
        if subject is not None:
            claims = json.dumps({"sub": subject, "fixture": token}).encode()
            payload = base64.urlsafe_b64encode(claims).decode().rstrip("=")
            tokens["id_token"] = f"header.{payload}.signature"
        auth = json.dumps({"tokens": tokens})
        snapshot = Snapshot(auth.encode(), f'# 설정\r\n[projects."a.b"]\r\nmodel = "{token}"\r\n'.encode())
        snapshot.write(self.home)
        return snapshot

    def test_registration(self):
        for name in ("../other", "CON", "alpha", "duplicate"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                self.cam.accounts.add(name, self.cam.codex.snapshot())
        self.assertEqual(self.cam.accounts.matching(self.cam.codex.snapshot()), self.beta)

    def test_add_detaches_login_and_allows_another_account(self):
        first = self.login("shared", "first", subject="user-1")
        with patch("builtins.input", return_value="first"):
            self.cam.add()
        self.assertEqual(self.cam.accounts.named("first").snapshot(), first)
        self.assertFalse((self.home / "auth.json").exists())
        self.assertEqual((self.home / "config.toml").read_bytes(), first.config)

        second = self.login("shared", "second", subject="user-2")
        with patch("builtins.input", return_value="second"):
            self.cam.add()
        self.assertEqual(self.cam.accounts.named("second").snapshot(), second)
        self.assertFalse((self.home / "auth.json").exists())
        with patch.object(self.cam.codex, "run", return_value=0) as run:
            self.cam.run("first")
        run.assert_called_once_with(self.cam.accounts.named("first").directory)
        self.assertEqual(self.cam.accounts.named("first").snapshot(), first)

    def test_add_updates_existing_account_after_signing_in_again(self):
        fresh = self.login("beta", "fresh")
        with patch("builtins.input", return_value="beta"):
            self.cam.add()
        self.assertEqual(self.beta.snapshot(), fresh)
        self.assertFalse((self.home / "auth.json").exists())

    def test_add_keeps_login_when_registration_fails(self):
        current = self.login("new", "fresh")
        with patch("builtins.input", return_value="beta"):
            with self.assertRaisesRegex(ValueError, "Account already exists"):
                self.cam.add()
        self.assertEqual(self.cam.codex.snapshot(), current)

    def test_add_retries_after_auth_removal_fails(self):
        current = self.login("new", "fresh")
        with patch("builtins.input", return_value="new"):
            with patch.object(self.cam.codex, "detach", side_effect=PermissionError):
                with self.assertRaises(PermissionError):
                    self.cam.add()
            self.assertEqual(self.cam.codex.snapshot(), current)
            self.assertEqual(self.cam.accounts.named("new").snapshot(), current)
            self.cam.add()
        self.assertFalse((self.home / "auth.json").exists())

    def test_users_sharing_a_workspace(self):
        first = self.cam.accounts.add("first", self.login("shared", "original", subject="user-1"))
        second = self.cam.accounts.add("second", self.login("shared", "original", subject="user-2"))
        refreshed = self.login("shared", "fresh", subject="user-2")
        self.assertEqual(self.cam.accounts.matching(refreshed), second)
        with self.assertRaisesRegex(ValueError, "Account already registered: second"):
            self.cam.accounts.add("duplicate", refreshed)
        with self.assertRaisesRegex(ValueError, "Account identity mismatch"):
            first.save(refreshed)

        with patch.object(self.cam.codex, "run", return_value=0) as run:
            self.cam.run("first")
            run.assert_called_once_with(first.directory)
            run.reset_mock()
            self.cam.run("second")
            run.assert_called_once_with(self.home)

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

    def test_switch_without_an_active_login(self):
        with patch("builtins.input", return_value="beta"):
            self.cam.add()
        with patch("builtins.input", return_value="1"), patch.object(
            self.platform, "codex_executable", return_value="codex"
        ), patch.object(self.platform, "restart_codex") as restart:
            self.cam.switch()
        restart.assert_called_once_with("codex", self.home)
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

    def test_unknown_account(self):
        with self.assertRaisesRegex(ValueError, "Unknown account"):
            self.cam.run("../alpha")

    @unittest.skipUnless(os.name == "posix", "Uses a POSIX executable fixture")
    def test_concurrent_sessions(self):
        from time import monotonic, sleep

        refreshed = self.login("beta", "fresh")
        executable = self.home / "codex"
        executable.write_text(
            f"#!{sys.executable}\n" + """
import json, os, sys, time
from pathlib import Path
home = Path(os.environ["CODEX_HOME"])
assert sys.argv[1:] == ["--no-daemon", "-c", "cli_auth_credentials_store=file"]
assert "OPENAI_API_KEY" not in os.environ and "CODEX_API_KEY" not in os.environ
auth = json.loads((home / "auth.json").read_bytes())
(home / "started").write_text(auth["tokens"]["account_id"])
for _ in range(500):
    if (home / "stop").exists():
        sys.exit(7)
    time.sleep(0.02)
sys.exit(8)
"""
        )
        executable.chmod(0o700)
        env = dict(os.environ, PATH=str(self.home), CODEX_HOME=str(self.home),
                   OPENAI_API_KEY="unused", CODEX_API_KEY="unused")
        command = [sys.executable, str(Path(__file__).with_name("cam.py"))]
        homes = [self.alpha.directory, self.home]
        with subprocess.Popen(command + ["run", "alpha"], env=env) as first, \
             subprocess.Popen(command + ["run", "beta"], env=env) as second:
            try:
                deadline = monotonic() + 5
                while not all((path / "started").exists() for path in homes):
                    self.assertLess(monotonic(), deadline)
                    sleep(0.02)
                self.assertEqual([(path / "started").read_text() for path in homes], ["alpha", "beta"])
                for args in (["switch"], ["run", "alpha"]):
                    result = subprocess.run(command + args, env=env, text=True, input="1\n",
                                            capture_output=True, timeout=3)
                    self.assertEqual(result.returncode, 1)
                    self.assertIn("Account in use", result.stderr)
                self.assertEqual(self.cam.codex.snapshot(), refreshed)
            finally:
                for path in homes:
                    (path / "stop").touch()
            for child in (first, second):
                self.assertEqual(child.wait(timeout=3), 7)
        with self.alpha.in_use(self.platform), self.beta.in_use(self.platform):
            pass
