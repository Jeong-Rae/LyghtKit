"""Use the OS-backed SQLite writer lock without holding the application database."""
from contextlib import contextmanager, closing
import sqlite3
import os
from pathlib import Path
import subprocess


@contextmanager
def worker_lock(path):
    with closing(sqlite3.connect(path, timeout=0)) as connection:
        connection.execute("BEGIN IMMEDIATE")
        yield

def require_private(path, mode):
    info = path.lstat()
    if path.resolve() != path or path.is_junction():
        raise PermissionError(path)
    if hasattr(os, "getuid"):
        if info.st_uid != os.getuid() or info.st_mode & 0o777 != mode:
            raise PermissionError(path)
    else:
        app = Path(__file__).resolve().parent
        libraries = app / "lib"
        if not libraries.exists():
            libraries = app.parent / "build/install/agent-guidebook/lib"
        check = subprocess.run([
            "java", "-cp", str(libraries / "*"),
            "com.lyghtkit.agentguidebook.provision.codex.MainKt", "private-file", path,
        ])
        if check.returncode:
            raise PermissionError(path)
