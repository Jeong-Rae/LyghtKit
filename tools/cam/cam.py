#!/usr/bin/env python3
"""Manage Codex accounts in a shared CODEX_HOME."""

import argparse
import base64
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import tomllib
from contextlib import ExitStack, contextmanager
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


class Platform:
    @staticmethod
    def current():
        if os.name == "nt":
            return WindowsPlatform()
        if os.name == "posix":
            return PosixPlatform()
        raise RuntimeError(f"Unsupported platform: {os.name}")

    def codex_executable(self):
        executable = shutil.which("codex")
        if executable is None:
            raise RuntimeError("Codex executable not found.")
        return executable

    def validate_account_name(self, name):
        if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}", name):
            raise ValueError("Invalid account name.")
        if re.fullmatch(r"CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]", name, re.IGNORECASE):
            raise ValueError("Reserved account name.")

    def restart_codex(self, executable, home):
        subprocess.run(
            [executable, "app-server", "daemon", "restart"],
            env={**os.environ, "CODEX_HOME": str(home)},
            check=True,
        )


class PosixPlatform(Platform):
    @contextmanager
    def locked(self, path, *, wait=True):
        import fcntl

        with path.open("a+b") as stream:
            flags = fcntl.LOCK_EX if wait else fcntl.LOCK_EX | fcntl.LOCK_NB
            fcntl.flock(stream, flags)
            try:
                yield
            finally:
                fcntl.flock(stream, fcntl.LOCK_UN)


class WindowsPlatform(Platform):
    @contextmanager
    def locked(self, path, *, wait=True):
        import msvcrt

        with path.open("a+b") as stream:
            stream.seek(0)
            mode = msvcrt.LK_LOCK if wait else msvcrt.LK_NBLCK
            msvcrt.locking(stream.fileno(), mode, 1)
            try:
                yield
            finally:
                stream.seek(0)
                msvcrt.locking(stream.fileno(), msvcrt.LK_UNLCK, 1)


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
    def identity(self):
        try:
            tokens = json.loads(self.auth)["tokens"]
            account_id = tokens["account_id"]
        except (KeyError, TypeError, ValueError):
            raise ValueError("Invalid Codex account credentials.") from None
        if not isinstance(account_id, str) or not account_id.strip():
            raise ValueError("Missing Codex account ID.")
        id_token = tokens.get("id_token")
        if id_token is None:
            return account_id, None

        # account_id identifies the workspace, which multiple users can share.
        # Read the subject from Codex's stored sign-in without using it to authenticate.
        try:
            _, payload, _ = id_token.split(".")
            claims = json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))
            subject = claims["sub"]
        except (AttributeError, KeyError, TypeError, ValueError):
            raise ValueError("Invalid Codex ID token.") from None
        if not isinstance(subject, str) or not subject.strip():
            raise ValueError("Missing Codex user ID.")
        return account_id, subject

    def validate(self):
        self.identity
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
        return self.snapshot().identity == snapshot.identity

    def save(self, snapshot):
        if not self.matches(snapshot):
            raise ValueError("Account identity mismatch.")
        snapshot.write(self.directory)

    @contextmanager
    def in_use(self, platform):
        with ExitStack() as stack:
            try:
                stack.enter_context(platform.locked(self.directory / ".run.lock", wait=False))
            except (BlockingIOError, PermissionError) as error:
                raise RuntimeError(f"Account in use: {self.name}") from error
            yield


class Accounts:
    def __init__(self, directory, platform):
        self.platform = platform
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

    def named(self, name):
        for account in self.all():
            if account.name == name:
                return account
        raise ValueError("Unknown account.")

    def matching(self, snapshot):
        matches = [account for account in self.all() if account.matches(snapshot)]
        if len(matches) > 1:
            raise ValueError("Multiple accounts share the same identity.")
        return matches[0] if matches else None

    def add(self, name, snapshot):
        self.platform.validate_account_name(name)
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
    def __init__(self, home, platform):
        self.home = home
        self.platform = platform

    def snapshot(self):
        return Snapshot.read(self.home)

    @property
    def auth_path(self):
        return self.home / "auth.json"

    def detach(self, snapshot):
        if self.auth_path.read_bytes() != snapshot.auth:
            raise RuntimeError("Codex credentials changed during registration. Run cam add again.")
        self.auth_path.unlink()

    def restore(self, snapshot):
        snapshot.write(self.home)

    def executable(self):
        return self.platform.codex_executable()

    def run(self, directory):
        env = {**os.environ, "CODEX_HOME": str(directory)}
        for key in ("CODEX_API_KEY", "OPENAI_API_KEY", "CODEX_SESSION_ID", "CODEX_THREAD_ID"):
            env.pop(key, None)
        result = subprocess.run(
            [self.executable(), "--no-daemon", "-c", "cli_auth_credentials_store=file"],
            env=env,
        )
        return result.returncode if result.returncode >= 0 else 128 - result.returncode

    def restart(self, executable):
        self.platform.restart_codex(executable, self.home)


class Cam:
    def __init__(self, home, platform):
        self.platform = platform
        self.codex = Codex(home, platform)
        self.accounts = Accounts(home / "cam" / "accounts", platform)
        self.lock = home / "cam" / "switch.lock"

    def list(self):
        with self.platform.locked(self.lock):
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
        with self.platform.locked(self.lock):
            snapshot = self.codex.snapshot()
            account = self.accounts.matching(snapshot)
            if account is not None and account.name == name:
                with account.in_use(self.platform):
                    account.save(snapshot)
                    self.codex.detach(snapshot)
                print(f"Updated {account.name}.")
                return
            account = self.accounts.add(name, snapshot)
            self.codex.detach(snapshot)
            print(f"Added {account.name}.")

    def run(self, name):
        # Reserve only this account while the interactive child owns the terminal.
        with ExitStack() as session:
            with self.platform.locked(self.lock):
                account = self.accounts.named(name)
                snapshot = account.snapshot()
                if self.accounts.matching(snapshot) != account:
                    raise ValueError("Account identity mismatch.")
                session.enter_context(account.in_use(self.platform))
                directory = account.directory
                if self.codex.auth_path.exists():
                    if snapshot.identity == self.codex.snapshot().identity:
                        directory = self.codex.home
            return self.codex.run(directory)

    def switch(self):
        with self.platform.locked(self.lock):
            accounts = self.accounts.all()
            if not accounts:
                print("No accounts registered.")
                return
            active = None
            if self.codex.auth_path.exists():
                active = self.accounts.matching(self.codex.snapshot())
                if active is None:
                    raise ValueError("Current account is not registered. Run cam add first.")
            for index, account in enumerate(accounts, start=1):
                marker = "*" if account == active else " "
                print(f"{marker} [{index}] {account.name}")
        selected = self.select(accounts)
        if selected is None or selected == active:
            return
        with self.platform.locked(self.lock), ExitStack() as accounts_in_use:
            accounts = (active, selected) if active is not None else (selected,)
            for account in accounts:
                self.accounts.named(account.name)
                accounts_in_use.enter_context(account.in_use(self.platform))
            self.activate(active, selected)

    def activate(self, active, selected):
        executable = self.codex.executable()
        target = selected.snapshot()
        has_auth = self.codex.auth_path.exists()
        if has_auth != (active is not None):
            raise RuntimeError("Codex login changed. Run cam switch again.")
        config_path = self.codex.home / "config.toml"
        current = self.codex.snapshot() if has_auth else None
        previous_config = config_path.read_bytes() if not has_auth and config_path.exists() else None
        if active is not None:
            # Preserve credentials refreshed by Codex before switching.
            active.save(current)
        try:
            self.codex.restore(target)
        except OSError:
            if current is not None:
                self.codex.restore(current)
            elif previous_config is not None:
                atomic_write(config_path, previous_config)
            else:
                config_path.unlink(missing_ok=True)
            raise
        try:
            self.codex.restart(executable)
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
    parser.add_argument("--version", action="version", version="cam 0.1.0")
    commands = parser.add_subparsers(dest="command", required=True)
    for command in ("list", "add", "switch"):
        commands.add_parser(command)
    commands.add_parser("run", help="Start Codex without the shared daemon").add_argument("name")
    args = parser.parse_args()
    try:
        cam = Cam(codex_home(), Platform.current())
        match args.command:
            case "list":
                cam.list()
            case "add":
                cam.add()
            case "run":
                return cam.run(args.name)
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
