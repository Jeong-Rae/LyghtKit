import asyncio
import base64
import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import AsyncMock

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
            self.assertEqual(json.loads(saved[1])["hooks"]["PreToolUse"][0], old_hook)
            config.write_text("[quota]\nmin_remaining_percent = -1\n")
            with self.assertRaises(ValueError):
                guard.read_threshold(home)

    def test_interrupt_active_turn(self):
        async def run():
            rpc = type("RpcStub", (), {})()
            rpc.request = AsyncMock(side_effect=[
                {"data": ["thread"]},
                {"thread": {"status": {"type": "active"}}},
                {"data": [{"id": "turn", "status": "inProgress"}]},
                {},
            ])
            await guard.interrupt_active(rpc)
            rpc.request.assert_awaited_with("turn/interrupt", {"threadId": "thread", "turnId": "turn"})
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
