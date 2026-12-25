#!/usr/bin/env python3
"""Manage Codex accounts in a shared CODEX_HOME."""

import argparse
import json
import os
import re
import subprocess
import sys
import tempfile
import tomllib
from contextlib import contextmanager
from dataclasses import dataclass, field
from pathlib import Path


def codex_home():
    return Path(os.environ.get("CODEX_HOME") or Path.home() / ".codex").expanduser().resolve()


def atomic_write(path, content):
    fd, temporary = tempfile.mkstemp(prefix=f".{path.name}-", dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(content)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(temporary, path)
    finally:
        Path(temporary).unlink(missing_ok=True)


@contextmanager
def locked(path):
    with path.open("a+b") as stream:
        if os.name == "nt":
            import msvcrt
            stream.seek(0)
            if not stream.read(1):
                stream.write(b"\0")
                stream.flush()
            stream.seek(0)
            msvcrt.locking(stream.fileno(), msvcrt.LK_LOCK, 1)
        else:
            import fcntl
            fcntl.flock(stream, fcntl.LOCK_EX)
        try:
            yield
        finally:
            if os.name == "nt":
                stream.seek(0)
                msvcrt.locking(stream.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                fcntl.flock(stream, fcntl.LOCK_UN)


@dataclass(frozen=True)
class Snapshot:
    auth: bytes = field(repr=False)
    config: bytes = field(repr=False)

    @classmethod
    def read(cls, directory):
        snapshot = cls(
            auth=(directory / "auth.json").read_bytes(),
            config=(directory / "config.toml").read_bytes(),
        )
        snapshot.validate()
        return snapshot

    @property
    def account_id(self):
        try:
            account_id = json.loads(self.auth)["tokens"]["account_id"]
        except (KeyError, TypeError, ValueError):
            raise ValueError("Invalid Codex account credentials.") from None
        if not isinstance(account_id, str) or not account_id.strip():
            raise ValueError("Missing Codex account ID.")
        return account_id

    def validate(self):
        self.account_id
        try:
            tomllib.loads(self.config.decode("utf-8"))
        except ValueError:
            raise ValueError("Invalid config.toml.") from None

    def write(self, directory):
        atomic_write(directory / "config.toml", self.config)
        atomic_write(directory / "auth.json", self.auth)


@dataclass(frozen=True)
class Account:
    directory: Path

    @property
    def name(self):
        return self.directory.name

    def snapshot(self):
        return Snapshot.read(self.directory)

    def matches(self, snapshot):
        return self.snapshot().account_id == snapshot.account_id

    def save(self, snapshot):
        if not self.matches(snapshot):
            raise ValueError("Account identity mismatch.")
        snapshot.write(self.directory)

    def restore(self, home):
        self.snapshot().write(home)


class Accounts:
    def __init__(self, directory):
        self.directory = directory
        self.directory.mkdir(mode=0o700, parents=True, exist_ok=True)

    def all(self):
        return [
            Account(path)
            for path in sorted(self.directory.iterdir())
            if path.is_dir()
            and not path.is_symlink()
            and not path.name.startswith(".")
        ]

    def matching(self, snapshot):
        matches = [account for account in self.all() if account.matches(snapshot)]
        if len(matches) > 1:
            raise ValueError("Multiple accounts share the same identity.")
        return matches[0] if matches else None

    def add(self, name, snapshot):
        if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}", name):
            raise ValueError("Invalid account name.")
        directory = self.directory / name
        if directory.exists():
            raise ValueError(f"Account already exists: {name}")
        existing = self.matching(snapshot)
        if existing:
            raise ValueError(f"Account already registered: {existing.name}")
        with tempfile.TemporaryDirectory(prefix=".add-", dir=self.directory) as temporary:
            staging = Path(temporary) / "account"
            staging.mkdir(mode=0o700)
            snapshot.write(staging)
            staging.rename(directory)
        return Account(directory)


class Codex:
    def __init__(self, home):
        self.home = home

    def snapshot(self):
        return Snapshot.read(self.home)

    def restore(self, snapshot):
        snapshot.write(self.home)

    def restart(self):
        subprocess.run(
            ["codex", "app-server", "daemon", "restart"],
            env={**os.environ, "CODEX_HOME": str(self.home)},
            check=True,
        )


class Cam:
    def __init__(self, home):
        self.codex = Codex(home)
        self.accounts = Accounts(home / "cam" / "accounts")
        self.lock = home / "cam" / "switch.lock"

    def list(self):
        with locked(self.lock):
            accounts = self.accounts.all()
            if not accounts:
                print("No accounts registered.")
                return
            try:
                active = self.accounts.matching(self.codex.snapshot())
            except FileNotFoundError:
                active = None
            for account in accounts:
                marker = "*" if account == active else " "
                print(f"{marker} {account.name}")

    def add(self):
        name = input("Account name: ").strip()
        if not name:
            return
        with locked(self.lock):
            snapshot = self.codex.snapshot()
            account = self.accounts.add(name, snapshot)
            print(f"Added {account.name}.")

    def switch(self):
        with locked(self.lock):
            accounts = self.accounts.all()
            if not accounts:
                print("No accounts registered.")
                return
            current = self.codex.snapshot()
            active = self.accounts.matching(current)
            if active is None:
                raise ValueError("Current account is not registered. Run cam add first.")
            for index, account in enumerate(accounts, start=1):
                marker = "*" if account == active else " "
                print(f"{marker} [{index}] {account.name}")
            selected = self.select(accounts)
            if selected is None or selected == active:
                return
            target = selected.snapshot()
            # Preserve credentials refreshed by Codex before switching.
            current = self.codex.snapshot()
            active.save(current)
            try:
                self.codex.restore(target)
            except OSError:
                self.codex.restore(current)
                raise
            try:
                self.codex.restart()
            except (OSError, subprocess.CalledProcessError):
                raise RuntimeError(
                    "Account files switched, but Codex daemon restart failed."
                ) from None
            print(f"Switched to {selected.name}.")

    @staticmethod
    def select(accounts):
        while True:
            value = input("Select account (Enter to cancel): ").strip()
            if not value:
                return None
            try:
                index = int(value) - 1
            except ValueError:
                continue
            if 0 <= index < len(accounts):
                return accounts[index]


def main():
    parser = argparse.ArgumentParser(prog="cam", description="Codex Account Manager")
    parser.add_argument("command", choices=("list", "add", "switch"))
    args = parser.parse_args()
    try:
        cam = Cam(codex_home())
        match args.command:
            case "list":
                cam.list()
            case "add":
                cam.add()
            case "switch":
                cam.switch()
        return 0
    except (OSError, ValueError, RuntimeError) as error:
        print(f"cam: {error}", file=sys.stderr)
        return 1
    except (KeyboardInterrupt, EOFError):
        return 130


if __name__ == "__main__":
    sys.exit(main())
