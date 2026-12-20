#!/usr/bin/env python3
"""Read and register LyghtKit's quota setting without rewriting Codex TOML."""
import json
import os
import sys
import tomllib
from pathlib import Path


DEFAULT_MIN_REMAINING = 5
KEY = "min_remaining_percent"


def validate(value):
    if type(value) not in (int, float) or not 0 <= value <= 100:
        raise ValueError("quota.min_remaining_percent must be a number between 0 and 100")
    return value


def threshold(config):
    quota = config.get("quota", {})
    if not isinstance(quota, dict):
        raise ValueError("quota must be a TOML table")
    return validate(quota.get(KEY, DEFAULT_MIN_REMAINING))


def read(path):
    try:
        with path.open("rb") as stream:
            return threshold(tomllib.load(stream))
    except FileNotFoundError:
        return DEFAULT_MIN_REMAINING


def migration_value(path):
    legacy = path.with_name("quota-guard.json")
    try:
        with legacy.open(encoding="utf-8") as stream:
            return validate(json.load(stream)[KEY])
    except FileNotFoundError:
        return DEFAULT_MIN_REMAINING


def register(path):
    # Appending preserves the original bytes, permissions, comments and formatting.
    import fcntl

    fd = os.open(path, os.O_RDWR | os.O_CREAT | os.O_APPEND, 0o600)
    with os.fdopen(fd, "a+", encoding="utf-8", newline="") as stream:
        fcntl.flock(stream, fcntl.LOCK_EX)
        stream.seek(0)
        raw = stream.read()
        config = tomllib.loads(raw)
        threshold(config)
        if "quota" in config:
            return
        value = migration_value(path)
        prefix = ("\n" if raw.endswith("\n") else "\n\n") if raw else ""
        addition = f"{prefix}[quota]\n{KEY} = {value}\n"
        tomllib.loads(raw + addition)
        stream.write(addition)


def main():
    operation, filename = sys.argv[1:]
    path = Path(filename)
    if operation == "read":
        print(json.dumps(read(path)))
    elif operation == "register":
        register(path)
    else:
        raise ValueError("unknown operation")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError):
        # Do not expose arbitrary contents of the user's configuration.
        print("Cannot read or register [quota] in config.toml", file=sys.stderr)
        sys.exit(1)
