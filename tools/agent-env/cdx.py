#!/usr/bin/env python3

import curses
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

            fd = os.open(CODEX_HOME, os.O_RDONLY)
            try:
                os.fsync(fd)
            finally:
                os.close(fd)

        finally:
            temp.unlink(missing_ok=True)


def select_account(stdscr, accounts):
    try:
        curses.curs_set(0)
    except curses.error:
        pass

    marker_style = curses.A_BOLD

    if curses.has_colors():
        try:
            curses.start_color()
            curses.use_default_colors()
            curses.init_pair(1, curses.COLOR_CYAN, -1)
            marker_style |= curses.color_pair(1)
        except curses.error:
            pass

    selected = 0
    offset = 0

    while True:
        stdscr.erase()
        height, width = stdscr.getmaxyx()

        if height < 5 or width < 10:
            stdscr.refresh()

            if stdscr.getch() in (ord("q"), 27):
                return None

            continue

        visible = height - 4

        offset = max(
            0,
            min(offset, selected),
            selected - visible + 1,
        )

        stdscr.addnstr(
            0, 1,
            "Codex accounts",
            width - 2,
            curses.A_BOLD,
        )

        for row, i in enumerate(
            range(offset, min(len(accounts), offset + visible)),
            start=2,
        ):
            name, _ = accounts[i]
            active = i == selected

            if active:
                stdscr.addstr(row, 1, "❯", marker_style)

            stdscr.addnstr(
                row, 3,
                name,
                width - 4,
                curses.A_BOLD if active else curses.A_NORMAL,
            )

        stdscr.addnstr(
            height - 1, 1,
            "↑↓ Navigate · Enter Switch · Esc Quit",
            width - 2,
            curses.A_DIM,
        )

        stdscr.refresh()
        key = stdscr.getch()

        if key in (curses.KEY_UP, ord("k")):
            selected = (selected - 1) % len(accounts)

        elif key in (curses.KEY_DOWN, ord("j")):
            selected = (selected + 1) % len(accounts)

        elif key in (10, 13, curses.KEY_ENTER):
            return accounts[selected]

        elif key in (ord("q"), 27):
            return None


def switch():
    accounts = get_accounts()

    if not accounts:
        print("No accounts found.", file=sys.stderr)
        return 1

    if not (sys.stdin.isatty() and sys.stdout.isatty()):
        print("Interactive terminal required.", file=sys.stderr)
        return 1

    try:
        selected = curses.wrapper(select_account, accounts)

        if selected is None:
            return 0

        name, source = selected
        replace_auth(source)

        try:
            subprocess.run(["codex", "app-server", "daemon", "restart"], check=True)
        except (OSError, subprocess.CalledProcessError) as e:
            print(f"Updated auth.json, but daemon restart failed: {e}", file=sys.stderr)
            return 1

        print(f"Switched to {name}")
        return 0

    except KeyboardInterrupt:
        return 130

    except (OSError, ValueError, curses.error) as e:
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
