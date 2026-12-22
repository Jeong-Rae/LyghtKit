"""Verify startup and reuse of the local Guidebook server."""
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import guidebook


class SessionStartTest(unittest.TestCase):
    def test_starts_server_once(self):
        project = Path(__file__).resolve().parents[1]
        installation = project / "build/install/agent-guidebook"
        with tempfile.TemporaryDirectory() as temporary:
            home = Path(temporary).resolve()
            endpoint = home / ".cache/agent-guidebook/endpoint"
            endpoint.parent.mkdir(mode=0o700, parents=True)
            endpoint.write_text("0 stale", encoding="ascii")
            spawn = subprocess.Popen
            children = []

            def record_child(command, **options):
                child = spawn([command[0], f"-Duser.home={home}", *command[1:]], **options)
                children.append(child)
                return child

            try:
                with (
                    patch.object(guidebook, "APP", installation),
                    patch.object(guidebook, "ENDPOINT", endpoint),
                    patch.dict("os.environ", {"GUIDEBOOK_EVALUATOR": "0"}),
                    patch.object(subprocess, "Popen", side_effect=record_child),
                ):
                    self.assertEqual(guidebook.main(["session-start"]), 0)
                    self.assertTrue(guidebook.server_ready())
                    self.assertEqual(guidebook.main(["session-start"]), 0)
                    self.assertEqual(len(children), 1)
            finally:
                for child in children:
                    child.terminate()
                    child.wait(timeout=10)
