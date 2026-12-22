"""Exercise the Guidebook hook against the Gradle-installed server on loopback."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest


class PythonHookTest(unittest.TestCase):
    def test_repeated_events_share_one_server(self):
        project = Path(__file__).resolve().parents[1]
        libraries = project / "build/install/agent-guidebook/lib"
        launcher = [sys.executable, project / "bin/guidebook.py", "post-tool-use"]
        native_client = None
        if os.getenv("GUIDEBOOK_TEST_WINDOWS_INSTALL") == "1":
            installed = Path.home() / ".local/share/lyghtkit/current"
            native_client = installed / "guidebook-client.exe"
            self.assertTrue(native_client.is_file())
            libraries = installed / "lib"
            launcher = [sys.executable, installed / "guidebook.py", "post-tool-use"]
        with tempfile.TemporaryDirectory() as temporary:
            home = Path(temporary).resolve()
            endpoint = home / ".cache/agent-guidebook/endpoint"
            endpoint.parent.mkdir(mode=0o700, parents=True)
            environment = dict(os.environ, HOME=str(home), USERPROFILE=str(home))
            environment.pop("GUIDEBOOK_EVALUATOR", None)
            java = ["java", "-cp", str(libraries / "*")]
            clients = [
                launcher,
                [*java, "com.lyghtkit.agentguidebook.provision.codex.LoopbackClient", endpoint],
            ]
            if native_client is not None:
                clients.append([native_client, endpoint])
            with subprocess.Popen([
                "java", f"-Duser.home={home}", "-cp", str(libraries / "*"),
                "com.lyghtkit.agentguidebook.provision.codex.MainKt", "loopback", endpoint,
            ], env=environment) as server:
                try:
                    deadline = time.monotonic() + 20
                    while not endpoint.exists() and time.monotonic() < deadline:
                        self.assertIsNone(server.poll())
                        time.sleep(0.05)
                    self.assertTrue(endpoint.exists())
                    for command in clients:
                        for event, status in [(b"{", 64), (b'{"hook_event_name":"PostToolUse","tool_name":"Read"}', 0)]:
                            with self.subTest(command=command, event=event):
                                result = subprocess.run(
                                    command, input=event, capture_output=True,
                                    env=environment, timeout=10,
                                )
                                self.assertEqual(result.returncode, status, result.stderr)
                                self.assertIsNone(server.poll())
                finally:
                    server.terminate()
