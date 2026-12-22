#!/usr/bin/env bash
set -euo pipefail
export ASSETS="$(realpath "$1")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/bin"
cat > "$work/bin/curl" <<'MOCK'
#!/bin/sh
set -eu
while [ "$1" != -o ]; do shift; done
test "$3" = "https://github.com/Jeong-Rae/LyghtKit/releases/latest/download/$2"
cp "$ASSETS/$2" "$2"
if [ "${CORRUPT:-}" = yes ]; then printf x >> "$2"; fi
MOCK
chmod +x "$work/bin/curl"
install_guidebook() {
    HOME="$work/home" PATH="$work/bin:$PATH" sh < install.sh
}
install_guidebook
cli="$work/home/.local/bin/guidebook"
cmp "$cli" "$ASSETS/guidebook-linux-x64"
test "$("$cli" --version)" = "guidebook $(cat tools/agent-guidebook/src/main/resources/guidebook.version)"
"$cli" --help > "$work/help"
grep -F 'hook install' "$work/help"
grep -F 'dev --help' "$work/help"
if grep -E 'research|snapshot|notify|session-start' "$work/help"; then exit 1; fi
git init --quiet "$work/repo"
(cd "$work/repo"; "$cli" hook install; "$cli" hook install; "$cli" hook uninstall)
test ! -s "$work/repo/.codex/config.toml"
if CORRUPT=yes install_guidebook; then exit 1; fi
cmp "$cli" "$ASSETS/guidebook-linux-x64"
