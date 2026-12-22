#!/bin/sh
set -eu
binary="$(dirname "$0")/../build/guidebook"
test -x "$binary"
"$binary" --version
install -D -m 755 "$binary" "$HOME/.local/bin/guidebook"
