#!/usr/bin/env python3
"""Portable Guidebook launcher and PostToolUse client."""
import os
from pathlib import Path
import sys

APP = Path(__file__).resolve().parent
ENDPOINT = Path.home() / ".cache" / "agent-guidebook" / "endpoint"


def read_exact(stream, size):
    data = stream.read(size)
    if len(data) != size:
        raise ConnectionError("서버가 응답을 완료하기 전에 연결을 종료했습니다.")
    return data


def post_tool_use():
    if os.getenv("GUIDEBOOK_EVALUATOR") == "1":
        return 0
    import hmac
    import socket
    import struct
    import time

    event = sys.stdin.buffer.read()
    port, key = ENDPOINT.read_text(encoding="ascii").split()
    secret = bytes.fromhex(key)
    nonce = os.urandom(32)
    with socket.create_connection(("127.0.0.1", int(port)), timeout=8) as conn:
        with conn.makefile("rb") as stream:
            conn.sendall(nonce)
            challenge = nonce + read_exact(stream, 32)
            expected = hmac.digest(secret, b"\x01" + challenge, "sha256")
            if not hmac.compare_digest(read_exact(stream, 32), expected):
                raise ConnectionError("Guidebook 서버 인증에 실패했습니다.")
            conn.sendall(hmac.digest(secret, b"\x02" + challenge, "sha256"))
            conn.sendall(f"{os.getpid()}-{time.time_ns()}\n".encode())
            conn.sendall(event)
            conn.shutdown(socket.SHUT_WR)
            code, size = struct.unpack(">BI", read_exact(stream, 5))
            output = sys.stderr if code else sys.stdout
            output.buffer.write(read_exact(stream, size))
            return code


def main(args):
    if args == ["post-tool-use"]:
        return post_tool_use()

    import argparse
    import subprocess

    def root():
        return Path(subprocess.check_output(
            ["git", "rev-parse", "--show-toplevel"], encoding="utf-8"
        ).strip())

    def launch(*arguments):
        return subprocess.call([
            "java", "-cp", str(APP / "lib" / "*"),
            "com.lyghtkit.agentguidebook.provision.codex.MainKt", *arguments
        ])

    if args[:1] == ["dev"]:
        result = subprocess.run([
            "java", "-cp", str(APP / "lib" / "*"),
            "com.lyghtkit.agentguidebook.provision.codex.MainKt", *args
        ], stdout=subprocess.PIPE)
        if result.returncode:
            return result.returncode
        action, *values = result.stdout.decode("utf-8").removesuffix("\0").split("\0")
        if action == "help":
            sys.stdout.write(values[0])
            return 0
        args = {"investigate": ["research", "investigate"], "score": ["research", "score"],
                "snapshot-plan": ["snapshot", "plan"], "evaluate": ["snapshot", "evaluate"],
                "notify": ["notify"]}[action] + values

    parser = argparse.ArgumentParser(prog="guidebook", description="Guidebook App Server")
    options = parser.add_mutually_exclusive_group()
    options.add_argument("-V", "--version", action="store_true")
    options.add_argument("--http", action="store_true")
    options.add_argument("--socket", type=Path, help="기존 Unix 소켓 서버 실행")
    parser.add_argument("--project", type=Path)
    parser.add_argument("--port", type=int)
    commands = parser.add_subparsers(dest="command", metavar="{hook,dev}")
    commands.add_parser("dev", help="개발 명령은 guidebook dev --help로 확인합니다.")
    hook = commands.add_parser("hook", help="hook install 또는 hook uninstall")
    hook.add_argument("action", choices=["install", "uninstall"])
    research = commands.add_parser("research").add_subparsers(dest="action", required=True)
    research.add_parser("investigate")
    research.add_parser("score").add_argument("directory")
    snapshot = commands.add_parser("snapshot").add_subparsers(dest="action", required=True)
    snapshot.add_parser("plan").add_argument("files", nargs="+")
    snapshot.add_parser("evaluate", add_help=False)
    commands.add_parser("notify")
    if args[:2] == ["snapshot", "evaluate"]:
        return subprocess.call([sys.executable, APP / "snapshot_worker.py", *args[2:]])
    parsed = parser.parse_args(args)
    if parsed.command and (parsed.http or parsed.socket or parsed.version):
        parser.error("서버 옵션과 하위 명령은 함께 사용할 수 없습니다.")
    if not parsed.http and (parsed.project or parsed.port is not None):
        parser.error("--http가 필요합니다.")
    if parsed.version:
        return launch("version")
    if parsed.http:
        port = 8787 if parsed.port is None else parsed.port
        if not 1 <= port <= 65535:
            parser.error("포트는 1부터 65535까지 지정하세요.")
        return launch("http", (parsed.project or root()).resolve(), str(port))
    if parsed.command == "hook":
        config = root() / ".codex" / "config.toml"
        if config.parent.is_symlink() or config.parent.is_junction() or config.is_symlink():
            parser.error("링크로 연결된 Codex 설정을 변경할 수 없습니다.")
        if parsed.action == "uninstall" and not config.exists():
            return 0
        config.parent.mkdir(exist_ok=True)
        return launch("hook", parsed.action, config, "python")
    if parsed.command == "research":
        if parsed.action == "investigate":
            return launch("investigate", root())
        return subprocess.call([sys.executable, APP / "score.py", parsed.directory])
    if parsed.command == "snapshot":
        return launch("plan", root(), *parsed.files)
    if parsed.command == "notify":
        return subprocess.call([sys.executable, APP / "snapshot_mail.py"])
    if parsed.socket:
        parsed.socket.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        return launch("socket", parsed.socket.absolute())
    ENDPOINT.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    if ENDPOINT.parent.is_symlink() or ENDPOINT.parent.is_junction():
        raise ValueError("Guidebook 서버 디렉터리에 링크를 사용할 수 없습니다.")
    return launch("loopback", ENDPOINT)


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except (OSError, ValueError) as error:
        sys.exit(f"Guidebook ERROR {error}")
