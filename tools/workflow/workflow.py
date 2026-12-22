"""Run the installed JVM distribution with the original CLI arguments."""
from pathlib import Path
import subprocess
import sys


if __name__ == "__main__":
    libraries = Path(__file__).resolve().parent / "workflow" / "*"
    sys.exit(subprocess.call([
        "java", "-cp", str(libraries), "io.lyghtkit.workflow.Main", *sys.argv[1:]
    ]))
