#!/usr/bin/env python3
"""Preserve a configurable portion of the Codex five-hour quota."""
import asyncio
import base64
import fcntl
import hashlib
import json
import math
import os
import stat
import subprocess
import struct
import sys
import tempfile
import tomllib
from contextlib import asynccontextmanager, suppress
from datetime import datetime, timezone
from pathlib import Path

DEFAULT_PERCENT = 5
RPC_TIMEOUT = 8
EVENT_TIMEOUT = 24
HOOK_EVENTS = ("UserPromptSubmit", "PreToolUse", "PostToolUse", "PostModelRequest")
MAX_MESSAGE = 16 * 1024 * 1024
HOOK_COMMAND = '"$HOME/.local/bin/codex-guard" --hook'


def codex_home():
    return Path(os.environ.get("CODEX_HOME") or Path.home() / ".codex").expanduser()


def validate_percent(value):
    if type(value) not in (int, float) or not 0 <= value <= 100:
        raise ValueError("quota.min_remaining_percent must be a number between 0 and 100")
    return value


def threshold(config):
    quota = config.get("quota", {})
    if not isinstance(quota, dict):
        raise ValueError("quota must be a TOML table")
    return validate_percent(quota.get("min_remaining_percent", DEFAULT_PERCENT))


def read_threshold(home):
    try:
        with (home / "config.toml").open("rb") as stream:
            return threshold(tomllib.load(stream))
    except FileNotFoundError:
        return DEFAULT_PERCENT


def register_config(home):
    path = home / "config.toml"
    fd = os.open(path, os.O_RDWR | os.O_CREAT | os.O_APPEND, 0o600)
    with os.fdopen(fd, "a+", encoding="utf-8", newline="") as stream:
        fcntl.flock(stream, fcntl.LOCK_EX)
        stream.seek(0)
        raw = stream.read()
        config = tomllib.loads(raw)
        threshold(config)
        if "quota" in config:
            return

        value = DEFAULT_PERCENT
        try:
            with (home / "quota-guard.json").open(encoding="utf-8") as legacy:
                value = validate_percent(json.load(legacy)["min_remaining_percent"])
        except FileNotFoundError:
            pass
        prefix = ("\n" if raw.endswith("\n") else "\n\n") if raw else ""
        addition = f"{prefix}[quota]\nmin_remaining_percent = {value}\n"
        tomllib.loads(raw + addition)
        stream.write(addition)


def register_hooks(home):
    path = home / "hooks.json"
    try:
        config = json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        config = {}
    hooks = config.setdefault("hooks", {})
    changed = False
    for event in HOOK_EVENTS:
        groups = hooks.setdefault(event, [])
        if any(hook.get("command") == HOOK_COMMAND
               for group in groups for hook in group.get("hooks", [])):
            continue
        group = {"hooks": [{"type": "command", "command": HOOK_COMMAND,
                           "timeout": 30, "statusMessage": "Checking Codex quota"}]}
        if event in ("PreToolUse", "PostToolUse"):
            group["matcher"] = ".*"
        groups.append(group)
        changed = True
    if not changed:
        return
    fd, name = tempfile.mkstemp(prefix=".hooks-", dir=home)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            json.dump(config, stream, indent=2, ensure_ascii=False)
            stream.write("\n")
        os.replace(name, path)
    finally:
        with suppress(FileNotFoundError):
            os.unlink(name)


def register(home):
    home.mkdir(parents=True, exist_ok=True)
    register_config(home)
    register_hooks(home)


def five_hour_window(result):
    bucket = (result.get("rateLimitsByLimitId") or {}).get("codex")
    if bucket is None:
        bucket = result.get("rateLimits") or {}
        if bucket.get("limitId") not in (None, "codex"):
            raise ValueError("Codex quota unavailable")
    windows = [item for item in (bucket.get("primary"), bucket.get("secondary"))
               if item and item.get("windowDurationMins") == 300]
    if len(windows) != 1:
        raise ValueError("5-hour Codex quota unavailable")
    used = windows[0].get("usedPercent")
    if type(used) not in (int, float) or not math.isfinite(used) or used < 0:
        raise ValueError("Invalid quota percentage")
    return {"remaining": max(0, 100 - used), "resetsAt": windows[0].get("resetsAt")}


def blocking_reason(window, minimum):
    if window["remaining"] > minimum:
        return None
    reset = window.get("resetsAt")
    suffix = ""
    if type(reset) in (int, float) and math.isfinite(reset):
        with suppress(ValueError, OverflowError, OSError):
            suffix = f" (reset: {datetime.fromtimestamp(reset, timezone.utc).isoformat()})"
    return f"[Quota Guard] 5h remaining: {window['remaining']}%; minimum reserve: {minimum}%.{suffix}"


class Rpc:
    def __init__(self, send, receive):
        self.send = send
        self.receive = receive
        self.next_id = 0

    async def request(self, method, params=None):
        self.next_id += 1
        request_id = self.next_id
        async with asyncio.timeout(RPC_TIMEOUT):
            await self.send({"id": request_id, "method": method, "params": params or {}})
            while True:
                message = await self.receive()
                if message.get("id") != request_id or "method" in message:
                    continue
                if "error" in message:
                    raise RuntimeError(f"App Server rejected {method}")
                return message["result"]

    async def initialize(self):
        await self.request("initialize", {"clientInfo": {
            "name": "lyghtkit_quota_guard", "title": "LyghtKit Quota Guard", "version": "1.0.0",
        }})
        await self.send({"method": "initialized"})


class UnixWebSocket:
    """Small WebSocket JSON transport on a private Unix-domain socket."""

    def __init__(self, reader, writer):
        self.reader = reader
        self.writer = writer

    async def upgrade(self):
        key = base64.b64encode(os.urandom(16)).decode()
        request = (
            "GET / HTTP/1.1\r\nHost: localhost\r\nUpgrade: websocket\r\n"
            "Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\n"
            f"Sec-WebSocket-Key: {key}\r\n\r\n"
        )
        self.writer.write(request.encode("ascii"))
        await self.writer.drain()
        response = (await self.reader.readuntil(b"\r\n\r\n")).decode("ascii")
        lines = response.split("\r\n")
        headers = dict(line.lower().split(":", 1) for line in lines[1:] if ":" in line)
        expected = base64.b64encode(hashlib.sha1(
            (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()
        ).digest()).decode()
        # Header names are case-insensitive, but the accept value is not.
        accept = next((line.split(":", 1)[1].strip() for line in lines[1:]
                       if line.lower().startswith("sec-websocket-accept:")), "")
        if lines[0].split()[1:2] != ["101"] or accept != expected or headers.get("upgrade", "").strip() != "websocket":
            raise RuntimeError("App Server WebSocket upgrade failed")

    async def send_frame(self, opcode, payload):
        size = len(payload)
        length = bytes([size | 0x80]) if size < 126 else (
            b"\xfe" + struct.pack("!H", size) if size < 65536
            else b"\xff" + struct.pack("!Q", size)
        )
        mask = os.urandom(4)
        masked = bytes(value ^ mask[index % 4] for index, value in enumerate(payload))
        self.writer.write(bytes([0x80 | opcode]) + length + mask + masked)
        await self.writer.drain()

    async def send(self, message):
        await self.send_frame(1, json.dumps(message).encode())

    async def receive(self):
        data = bytearray()
        fragmented = False
        while True:
            first, second = await self.reader.readexactly(2)
            final, opcode, size = bool(first & 0x80), first & 0xF, second & 0x7F
            if first & 0x70 or second & 0x80:
                raise RuntimeError("Invalid App Server WebSocket frame")
            if size == 126:
                size = struct.unpack("!H", await self.reader.readexactly(2))[0]
            elif size == 127:
                size = struct.unpack("!Q", await self.reader.readexactly(8))[0]
            if size > MAX_MESSAGE or len(data) + size > MAX_MESSAGE:
                raise RuntimeError("App Server message too large")
            if opcode >= 8 and (not final or size > 125):
                raise RuntimeError("Invalid WebSocket control frame")
            payload = await self.reader.readexactly(size)
            if opcode == 8:
                raise RuntimeError("App Server disconnected")
            if opcode == 9:
                await self.send_frame(10, payload)
                continue
            if opcode == 10:
                continue
            if (opcode == 1 and fragmented) or (opcode == 0 and not fragmented) or opcode not in (0, 1):
                raise RuntimeError("Unexpected App Server WebSocket frame")
            data.extend(payload)
            if final:
                return json.loads(data)
            fragmented = True



@asynccontextmanager
async def connect_daemon(home):
    # Connect only to the already-running local Codex daemon. Never start one.
    path = (home / "app-server-control" / "app-server-control.sock").resolve(strict=True)
    info = path.stat()
    if not stat.S_ISSOCK(info.st_mode) or info.st_uid != os.getuid():
        raise RuntimeError("Invalid Codex daemon socket")
    reader, writer = await asyncio.wait_for(
        asyncio.open_unix_connection(str(path), limit=MAX_MESSAGE), RPC_TIMEOUT,
    )
    try:
        transport = UnixWebSocket(reader, writer)
        await asyncio.wait_for(transport.upgrade(), RPC_TIMEOUT)
        rpc = Rpc(transport.send, transport.receive)
        await rpc.initialize()
        yield rpc
    finally:
        writer.close()
        with suppress(OSError, RuntimeError, TimeoutError):
            await asyncio.wait_for(writer.wait_closed(), 1)


async def query_quota(home, session_id=None):
    async with asyncio.timeout(EVENT_TIMEOUT):
        async with connect_daemon(home) as rpc:
            if session_id is not None:
                # Do not use the account of an unrelated daemon for a standalone CLI.
                thread = (await rpc.request("thread/read", {"threadId": session_id}))["thread"]
                if (thread.get("id") != session_id or
                        (thread.get("status") or {}).get("type") not in ("idle", "active")):
                    raise RuntimeError("Session not loaded by Codex daemon")
            return five_hour_window(await rpc.request("account/rateLimits/read"))


async def interrupt_turn(home, thread_id, turn_id):
    if not thread_id or not turn_id:
        raise ValueError("Exact thread and turn IDs are required")
    async with asyncio.timeout(EVENT_TIMEOUT):
        async with connect_daemon(home) as rpc:
            await rpc.request("turn/interrupt", {"threadId": thread_id, "turnId": turn_id})


def schedule_interrupt(payload):
    # A synchronous interrupt waits for the target turn to finish; the turn
    # itself may be waiting for this hook. A detached one-shot worker avoids
    # that dependency, and exact IDs prevent cancelling a later/unrelated turn.
    thread_id = payload.get("agent_id") or payload.get("session_id")
    turn_id = payload.get("turn_id")
    if not all(isinstance(value, str) and value for value in (thread_id, turn_id)):
        return False
    try:
        subprocess.Popen(
            [sys.executable, str(Path(__file__).resolve()), "--interrupt", thread_id, turn_id],
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
            start_new_session=True,
        )
    except OSError:
        return False
    return True


def record_interrupt_failure(home):
    # No hook payload, authentication data, or raw server responses in logs.
    with suppress(OSError):
        with (home / "quota-guard.log").open("a", encoding="utf-8") as stream:
            stream.write(f"{datetime.now(timezone.utc).isoformat()} Turn interruption not confirmed.\n")


async def hook_result(home, payload):
    event = payload.get("hook_event_name")
    if event not in HOOK_EVENTS:
        return {"decision": "block", "reason": "[Quota Guard] Unknown hook event."}
    if event == "PostModelRequest" and payload.get("status") == "cancelled":
        return {}
    try:
        session_id = payload["session_id"]
        if not isinstance(session_id, str) or not session_id:
            raise ValueError("Missing session ID")
        minimum = read_threshold(home)
        reason = blocking_reason(await query_quota(home, session_id), minimum)
    except Exception:
        reason = "[Quota Guard] Cannot verify configuration or 5h quota. Request blocked."
    if not reason:
        return {}
    if event != "UserPromptSubmit":
        if not schedule_interrupt(payload):
            record_interrupt_failure(home)
            reason += " Turn interruption unavailable."
    if event == "PostModelRequest":
        # Model request hooks have diagnostic output only.
        print(reason, file=sys.stderr)
        return {}
    return {"decision": "block", "reason": reason}


async def main(args):
    home = codex_home()
    if args == ["--register"]:
        register(home)
        return 0
    if args == ["--hook"]:
        raw = sys.stdin.read()
        if os.environ.get("LYGHTKIT_QUOTA_GUARD") == "0":
            result = {}
        else:
            try:
                payload = json.loads(raw)
                if not isinstance(payload, dict):
                    raise ValueError("Invalid hook input")
            except ValueError:
                payload = {}
            result = await hook_result(home, payload)
        print(json.dumps(result))
        return 0
    if args == ["--status"]:
        minimum = read_threshold(home)
        window = await query_quota(home)
        print(json.dumps({**window, "min_remaining_percent": minimum}))
        return 2 if blocking_reason(window, minimum) else 0
    if len(args) == 3 and args[0] == "--interrupt":
        try:
            await interrupt_turn(home, args[1], args[2])
        except Exception:
            record_interrupt_failure(home)
            return 1
        return 0
    print("Usage: codex-guard --status | --register | --hook", file=sys.stderr)
    return 1


if __name__ == "__main__":
    try:
        sys.exit(asyncio.run(main(sys.argv[1:])))
    except (KeyboardInterrupt, asyncio.CancelledError):
        sys.exit(130)
    except Exception:
        print("[Quota Guard] Cannot read configuration or communicate with Codex.", file=sys.stderr)
        sys.exit(1)
