#!/usr/bin/env python3

import shutil
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

CODEX_HOME = Path(os.environ.get("CODEX_HOME", "~/.codex")).expanduser()
TARGET = CODEX_HOME / "auth.json"


def get_accounts():
    accounts = []

    for path in sorted(CODEX_HOME.glob("key.*.json")):
        try:
            data = json.loads(path.read_bytes())

            if isinstance(data, dict):
                accounts.append((path.name.removeprefix("key.").removesuffix(".json"), path))

        except (OSError, ValueError):
            continue

    return accounts


def replace_auth(source):
    data = source.read_bytes()

    if not isinstance(json.loads(data), dict):
        raise ValueError("Invalid auth.json")

    with tempfile.NamedTemporaryFile(
        dir=CODEX_HOME,
        prefix=".auth.",
        delete=False,
    ) as f:
        temp = Path(f.name)

        try:
            f.write(data)
            f.flush()
            os.fsync(f.fileno())
            f.close()

            temp.replace(TARGET)
        finally:
            temp.unlink(missing_ok=True)


def select_account(accounts):
    for index, (name, _) in enumerate(accounts, 1):
        print(f"[{index}] {name}")
    while True:
        choice = input("Select an account (Enter to cancel): ").strip()
        if choice in ("", "q"):
            return None
        if choice.isdecimal() and 1 <= int(choice) <= len(accounts):
            return accounts[int(choice) - 1]


def switch():
    accounts = get_accounts()

    if not accounts:
        print("No accounts found.", file=sys.stderr)
        return 1

    if not (sys.stdin.isatty() and sys.stdout.isatty()):
        print("Interactive terminal required.", file=sys.stderr)
        return 1

    try:
        selected = select_account(accounts)

        if selected is None:
            return 0

        name, source = selected
        codex = shutil.which("codex")
        if not codex:
            raise FileNotFoundError("codex")
        replace_auth(source)

        try:
            subprocess.run([codex, "app-server", "daemon", "restart"], check=True)
        except (OSError, subprocess.CalledProcessError) as e:
            print(f"Updated auth.json, but daemon restart failed: {e}", file=sys.stderr)
            return 1

        print(f"Switched to {name}")
        return 0

    except (KeyboardInterrupt, EOFError):
        return 130

    except (OSError, ValueError) as e:
        print(f"Error: {e}", file=sys.stderr)
        return 1


def main():
    args = sys.argv[1:]

    if args in ([], ["-h"], ["--help"]):
        print("Usage: cdx switch")
        return 0

    if args == ["switch"]:
        return switch()

    print("Usage: cdx switch", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
