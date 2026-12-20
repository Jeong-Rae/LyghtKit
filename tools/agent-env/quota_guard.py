#!/usr/bin/env python3
"""Preserve a configurable portion of the Codex five-hour quota."""
import asyncio
import base64
import fcntl
import hashlib
import json
import math
import os
import signal
import struct
import sys
import tempfile
import tomllib
from contextlib import asynccontextmanager, suppress
from datetime import datetime, timezone
from pathlib import Path

DEFAULT_PERCENT = 5
POLL_SECONDS = 10
RPC_TIMEOUT = 8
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
    for event in ("UserPromptSubmit", "PreToolUse"):
        groups = hooks.setdefault(event, [])
        if any(hook.get("command") == HOOK_COMMAND
               for group in groups for hook in group.get("hooks", [])):
            continue
        group = {"hooks": [{"type": "command", "command": HOOK_COMMAND,
                           "timeout": 30, "statusMessage": "Checking Codex quota"}]}
        if event == "PreToolUse":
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


async def stop_process(process, group=False):
    if process is None or process.returncode is not None:
        return
    def send(sig):
        with suppress(ProcessLookupError):
            if group:
                os.killpg(process.pid, sig)
            else:
                process.send_signal(sig)
    send(signal.SIGTERM)
    try:
        await asyncio.wait_for(process.wait(), 2)
    except TimeoutError:
        send(signal.SIGKILL)
        await process.wait()


async def query_quota():
    process = await asyncio.create_subprocess_exec(
        "codex", "app-server", "--listen", "stdio://", start_new_session=True,
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.DEVNULL, limit=MAX_MESSAGE,
    )
    async def send(message):
        process.stdin.write(json.dumps(message).encode() + b"\n")
        await process.stdin.drain()

    async def receive():
        line = await process.stdout.readline()
        if not line:
            raise RuntimeError("App Server disconnected")
        return json.loads(line)

    try:
        rpc = Rpc(send, receive)
        await rpc.initialize()
        return five_hour_window(await rpc.request("account/rateLimits/read"))
    finally:
        process.stdin.close()
        await stop_process(process, group=True)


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
async def connect_server(server, path):
    for _ in range(50):
        if server.returncode is not None:
            raise RuntimeError("Guarded App Server failed to start")
        try:
            reader, writer = await asyncio.open_unix_connection(path, limit=MAX_MESSAGE)
            break
        except (FileNotFoundError, ConnectionRefusedError):
            await asyncio.sleep(0.2)
    else:
        raise RuntimeError("Could not connect to guarded App Server")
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


async def interrupt_active(rpc):
    cursor = None
    while True:
        loaded = await rpc.request("thread/loaded/list", {"cursor": cursor} if cursor else {})
        for thread_id in loaded["data"]:
            params = {"threadId": thread_id}
            thread = (await rpc.request("thread/read", params))["thread"]
            if (thread.get("status") or {}).get("type") != "active":
                continue
            turns = (await rpc.request("thread/turns/list", {
                **params, "limit": 1, "sortDirection": "desc", "itemsView": "notLoaded",
            }))["data"]
            turn = next((item for item in turns if item.get("status") == "inProgress"), None)
            if turn is None:
                thread = (await rpc.request("thread/read", {**params, "includeTurns": True}))["thread"]
                if (thread.get("status") or {}).get("type") != "active":
                    continue
                turn = next((item for item in thread.get("turns", [])
                             if item.get("status") == "inProgress"), None)
            if not turn or not turn.get("id"):
                raise RuntimeError("Cannot identify an active turn; stopping guarded session")
            try:
                await rpc.request("turn/interrupt", {**params, "turnId": turn["id"]})
            except RuntimeError:
                thread = (await rpc.request("thread/read", params))["thread"]
                if (thread.get("status") or {}).get("type") == "active":
                    raise
        cursor = loaded.get("nextCursor")
        if not cursor:
            return


async def check_quota(rpc, home):
    minimum = read_threshold(home)
    window = five_hour_window(await rpc.request("account/rateLimits/read"))
    return blocking_reason(window, minimum)


async def monitor(rpc, home):
    reported = None
    while True:
        reason = await check_quota(rpc, home)
        if reason:
            if reason != reported:
                print("\n" + reason + " Interrupting active turns.", file=sys.stderr)
            await interrupt_active(rpc)
        reported = reason
        await asyncio.sleep(POLL_SECONDS)


async def launch(args, home):
    if args and args[0] in ("exec", "e"):
        raise ValueError("codex-guard supports interactive sessions only")
    if any(arg.split("=", 1)[0] in ("--remote", "--remote-auth-token-env") for arg in args):
        raise ValueError("codex-guard owns the remote connection")

    # The temporary directory is mode 0700; no socket is exposed over TCP.
    with tempfile.TemporaryDirectory(prefix="cg-") as directory:
        path = str(Path(directory) / "s")
        if len(os.fsencode(path)) >= 104:
            raise ValueError("Temporary directory path too long for Unix socket; set TMPDIR to a shorter path")
        url = f"unix://{path}"
        server = await asyncio.create_subprocess_exec(
            "codex", "app-server", "--listen", url, start_new_session=True,
            stdin=asyncio.subprocess.DEVNULL, stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.DEVNULL,
        )
        tui = None
        tasks = []
        try:
            async with connect_server(server, path) as rpc:
                reason = await check_quota(rpc, home)
                if reason:
                    raise RuntimeError(reason)
                tui = await asyncio.create_subprocess_exec("codex", "--remote", url, *args)
                tasks = [asyncio.create_task(tui.wait()), asyncio.create_task(monitor(rpc, home))]
                done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
                if tasks[1] in done:
                    tasks[1].result()
                return tasks[0].result()
        finally:
            for task in tasks:
                task.cancel()
            if tasks:
                await asyncio.gather(*tasks, return_exceptions=True)
            await stop_process(tui)
            await stop_process(server, group=True)


async def hook_result(home):
    try:
        minimum = read_threshold(home)
        reason = blocking_reason(await query_quota(), minimum)
        return {"decision": "block", "reason": reason} if reason else {}
    except Exception:
        return {"decision": "block", "reason": "[Quota Guard] Cannot verify configuration or 5h quota. Request blocked."}


async def main(args):
    home = codex_home()
    if args == ["--register"]:
        register(home)
        return 0
    if args == ["--hook"]:
        sys.stdin.read()
        result = {} if os.environ.get("LYGHTKIT_QUOTA_GUARD") == "0" else await hook_result(home)
        print(json.dumps(result))
        return 0
    if args == ["--status"]:
        minimum = read_threshold(home)
        window = await query_quota()
        print(json.dumps({**window, "min_remaining_percent": minimum}))
        return 2 if blocking_reason(window, minimum) else 0
    if os.environ.get("LYGHTKIT_QUOTA_GUARD") == "0":
        raise RuntimeError("Quota Guard disabled; use codex directly")
    loop = asyncio.get_running_loop()
    task = asyncio.current_task()
    for sig in (signal.SIGTERM, signal.SIGHUP):
        loop.add_signal_handler(sig, task.cancel)
    return await launch(args, home)


if __name__ == "__main__":
    try:
        sys.exit(asyncio.run(main(sys.argv[1:])))
    except (KeyboardInterrupt, asyncio.CancelledError):
        sys.exit(130)
    except Exception as error:
        # No raw configuration or server response contents in diagnostics.
        print("[Quota Guard] " + (str(error) if isinstance(error, RuntimeError) else
                                  "Cannot read configuration or communicate with Codex."), file=sys.stderr)
        sys.exit(1)
