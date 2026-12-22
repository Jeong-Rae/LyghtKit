"""Install the three LyghtKit commands using only Python and the Gradle wrappers."""
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

TOOLS = Path(__file__).resolve().parent / "tools"
PREFIX = Path.home() / ".local"
BIN = PREFIX / "bin"
APP = PREFIX / "share" / "lyghtkit"


def build(tool):
    directory = TOOLS / tool
    wrapper = shutil.which(str(directory / "gradlew"))
    if not wrapper:
        raise FileNotFoundError(directory / "gradlew")
    subprocess.run([wrapper, "-Porg.gradle.java.installations.fromEnv=JDK17", "installDist"],
                   cwd=directory, check=True)
    return directory / "build" / "install" / tool


def write_command(name, executable, script):
    # Both shells dispatch to the same installed Python entry point.
    launcher = BIN / name
    if launcher.is_symlink():
        launcher.unlink()
    launcher.write_text(
        f'#!/usr/bin/env python3\nimport runpy\n'
        f'runpy.run_path({str(script)!r}, run_name="__main__")\n',
        encoding="utf-8", newline="\n",
    )
    launcher.chmod(0o755)
    (BIN / f"{name}.cmd").write_text(
        f'@"{executable}" -X utf8 "{script}" %*\n', encoding="utf-8", newline="\r\n",
    )


def install():
    if sys.version_info < (3, 13):
        sys.exit("Python 3.13 이상이 필요합니다.")
    workflow = build("workflow")
    guidebook = build("agent-guidebook")
    BIN.mkdir(parents=True, exist_ok=True)
    APP.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=APP) as temporary:
        stage = Path(temporary)
        shutil.copytree(guidebook / "lib", stage / "lib")
        shutil.copytree(workflow / "lib", stage / "workflow")
        shutil.copy2(TOOLS / "workflow" / "workflow.py", stage)
        for source in (TOOLS / "agent-guidebook" / "bin").glob("*.py"):
            shutil.copy2(source, stage)
        shutil.copy2(TOOLS / "agent-env" / "cdx.py", stage)
        for command in ("cdx", "guidebook", "workflow"):
            subprocess.run([sys.executable, stage / f"{command}.py", "--help"],
                           stdout=subprocess.DEVNULL, check=True)
        destination = APP / "current"
        backup = APP / "previous"
        if backup.exists():
            if not (backup / "guidebook.py").is_file() or backup.is_symlink() or backup.is_junction():
                raise ValueError(f"Unexpected backup directory: {backup}")
            shutil.rmtree(backup)
        if destination.exists():
            destination.rename(backup)
        try:
            stage.rename(destination)
        except OSError:
            if backup.exists():
                backup.rename(destination)
            raise
    for command in ("cdx", "guidebook", "workflow"):
        write_command(command, sys.executable, destination / f"{command}.py")
    print(f"Installed cdx, guidebook, workflow in {BIN}")


if __name__ == "__main__":
    install()
