import asyncio
import base64
import hashlib
import json
import tempfile
import unittest
from contextlib import asynccontextmanager
from pathlib import Path
from unittest.mock import AsyncMock, patch

import quota_guard as guard


class QuotaGuardTest(unittest.TestCase):
    def test_five_hour_limit(self):
        for used in (94, 95, 100):
            window = guard.five_hour_window({"rateLimits": {
                "primary": {"windowDurationMins": 10080, "usedPercent": 100},
                "secondary": {"windowDurationMins": 300, "usedPercent": used},
            }})
            self.assertEqual(bool(guard.blocking_reason(window, 5)), used >= 95)
        with self.assertRaises(ValueError):
            guard.five_hour_window({"rateLimits": {}})

    def test_config_and_hooks_are_preserved(self):
        with tempfile.TemporaryDirectory() as directory:
            home = Path(directory)
            config = home / "config.toml"
            hooks = home / "hooks.json"
            original = '# keep comment\nmodel = "existing"\n'
            config.write_text(original)
            old_hook = {"matcher": "Bash", "hooks": [{"type": "command", "command": "existing"}]}
            hooks.write_text(json.dumps({"hooks": {"PreToolUse": [old_hook]}}))
            guard.register(home)
            self.assertTrue(config.read_text().startswith(original))
            self.assertEqual(guard.read_threshold(home), 5)
            config.write_text(config.read_text().replace("= 5", "= 10"))
            saved = config.read_bytes(), hooks.read_bytes()
            guard.register(home)
            self.assertEqual((config.read_bytes(), hooks.read_bytes()), saved)
            self.assertEqual(guard.read_threshold(home), 10)
            registered = json.loads(saved[1])["hooks"]
            self.assertEqual(registered["PreToolUse"][0], old_hook)
            for event in guard.HOOK_EVENTS:
                group = registered[event][-1]
                self.assertEqual(group["hooks"][0]["command"], guard.HOOK_COMMAND)
                self.assertEqual(group.get("matcher"), ".*" if event in ("PreToolUse", "PostToolUse") else None)
            config.write_text("[quota]\nmin_remaining_percent = -1\n")
            with self.assertRaises(ValueError):
                guard.read_threshold(home)

    def test_event_policy(self):
        async def run(home):
            payload = {"session_id": "thread", "turn_id": "turn"}
            for event in guard.HOOK_EVENTS:
                event_payload = dict(payload, hook_event_name=event)
                for remaining in (6, 5, 4, None):
                    query = AsyncMock(return_value={"remaining": remaining})
                    if remaining is None:
                        query.side_effect = OSError("daemon unavailable")
                    with patch.object(guard, "query_quota", query), \
                            patch.object(guard.subprocess, "Popen") as launch:
                        result = await guard.hook_result(home, event_payload)
                        query.assert_awaited_once_with(home, "thread")
                        blocked = remaining is None or remaining <= 5
                        self.assertEqual(result.get("decision") == "block",
                                         blocked and event != "PostModelRequest")
                        self.assertEqual(launch.called, blocked and event != "UserPromptSubmit")
                        if launch.called:
                            self.assertEqual(launch.call_args.args[0][-3:], ["--interrupt", "thread", "turn"])
                            self.assertTrue(launch.call_args.kwargs["start_new_session"])
            with patch.object(guard, "query_quota", AsyncMock()) as query:
                self.assertEqual(await guard.hook_result(home, dict(
                    payload, hook_event_name="PostModelRequest", status="cancelled")), {})
                query.assert_not_awaited()
            with patch.object(guard.subprocess, "Popen") as launch:
                self.assertFalse(guard.schedule_interrupt({"session_id": "thread"}))
                launch.assert_not_called()
        with tempfile.TemporaryDirectory() as directory:
            asyncio.run(run(Path(directory)))

    def test_daemon_quota_and_exact_interrupt(self):
        async def run():
            rpc = type("RpcStub", (), {})()
            rpc.request = AsyncMock(side_effect=[
                {"thread": {"id": "thread", "status": {"type": "active"}}},
                {"rateLimits": {"primary": {"windowDurationMins": 300, "usedPercent": 95}}},
                {},
                {"thread": {"id": "thread", "status": {"type": "notLoaded"}}},
            ])
            @asynccontextmanager
            async def connect(home):
                yield rpc
            with patch.object(guard, "connect_daemon", connect):
                home = Path("/unused")
                self.assertEqual(await guard.query_quota(home, "thread"),
                                 {"remaining": 5, "resetsAt": None})
                await guard.interrupt_turn(home, "thread", "turn")
                rpc.request.assert_awaited_with("turn/interrupt", {"threadId": "thread", "turnId": "turn"})
                with self.assertRaises(RuntimeError):
                    await guard.query_quota(home, "thread")
                with self.assertRaises(ValueError):
                    await guard.interrupt_turn(home, "thread", "")
        asyncio.run(run())

    def test_websocket_json_frames(self):
        async def run():
            reader = asyncio.StreamReader()
            class Writer:
                def write(self, data):
                    self.data = data
                    if data.startswith(b"GET "):
                        key = data.split(b"Sec-WebSocket-Key: ")[1].split(b"\r\n")[0]
                        accept = base64.b64encode(hashlib.sha1(key + b"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest())
                        reader.feed_data(b"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nSec-WebSocket-Accept: " + accept + b"\r\n\r\n")
                async def drain(self):
                    pass
            writer = Writer()
            socket = guard.UnixWebSocket(reader, writer)
            await socket.upgrade()
            reader.feed_data(b'\x81\x09{"id": 1}')
            self.assertEqual(await socket.receive(), {"id": 1})
            await socket.send({"id": 2})
            self.assertEqual(writer.data[0], 0x81)
            self.assertTrue(writer.data[1] & 0x80)
            mask = writer.data[2:6]
            decoded = bytes(value ^ mask[index % 4] for index, value in enumerate(writer.data[6:]))
            self.assertEqual(json.loads(decoded), {"id": 2})
        asyncio.run(run())


if __name__ == "__main__":
    unittest.main()
