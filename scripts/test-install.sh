#!/usr/bin/env bash
set -euo pipefail
export TOOL="$2"
export VERSION=$(node --input-type=module -e 'import {versions} from "./scripts/installers.mjs"; console.log(versions[process.env.TOOL])')
export ASSETS="$(realpath "$1")"
work=$(mktemp -d)
server_pid=
cleanup() {
    if [[ -n $server_pid ]]; then
        kill "$server_pid" 2>/dev/null || true
        wait "$server_pid" 2>/dev/null || true
    fi
    rm -rf "$work"
}
trap cleanup EXIT
mkdir "$work/bin"
cat > "$work/bin/curl" <<'MOCK'
#!/bin/sh
set -eu
while [ "$1" != -o ]; do shift; done
test "$3" = "https://github.com/Jeong-Rae/LyghtKit/releases/download/$TOOL-v$VERSION/$2"
cp "$ASSETS/$2" "$2"
if [ "${CORRUPT:-}" = yes ]; then printf x >> "$2"; fi
MOCK
chmod +x "$work/bin/curl"
install_cli() {
    node scripts/render-installer.mjs "$TOOL" sh | HOME="$work/home" PATH="$work/bin:$PATH" sh
}
install_cli
cli="$work/home/.local/bin/$TOOL"
asset=$TOOL-linux-x64
if [[ $TOOL == cam ]]; then asset=cam.py; fi
cmp "$cli" "$ASSETS/$asset"
test "$("$cli" --version)" = "$TOOL $VERSION"
"$cli" --help > "$work/help"
if CORRUPT=yes install_cli; then exit 1; fi
cmp "$cli" "$ASSETS/$asset"
if [[ $TOOL == cam ]]; then
    test "$(CODEX_HOME="$work/accounts" "$cli" list)" = "No accounts registered."
    exit 0
fi
if [[ $TOOL == cdx ]]; then
    grep -F 'cdx switch' "$work/help"
    mkdir "$work/accounts"
    echo '{}' > "$work/accounts/key.test.json"
    if CODEX_HOME="$work/accounts" "$cli" switch </dev/null; then exit 1; fi
    test ! -f "$work/accounts/auth.json"
    exit 0
fi
git init --quiet "$work/repo"
if [[ $TOOL == workflow ]]; then
    (cd "$work/repo"; test "$("$cli" change id)" = C-1)
    exit 0
fi
grep -F 'hook install' "$work/help"
grep -F 'dev --help' "$work/help"
if grep -E 'research|snapshot|notify|session-start' "$work/help"; then exit 1; fi
(cd "$work/repo"; "$cli" hook install; "$cli" hook install; "$cli" hook uninstall)
test ! -s "$work/repo/.codex/config.toml"

git -C "$work/repo" remote add origin https://github.com/example/guidebook-test.git
printf 'val probe = 0\n' > "$work/repo/Probe.kt"
touch -t 202001010000 "$work/repo/Probe.kt"
git -C "$work/repo" add Probe.kt
git -C "$work/repo" -c user.name=Guidebook -c user.email=guidebook@example.invalid commit -qm 'Track probe'
printf 'val probe = 1\n' > "$work/repo/Probe.kt"
guide="$work/repo/.agents/guides/probe"
mkdir -p "$guide"
cat > "$guide/guideline.yaml" <<'YAML'
id: native-hook-probe
scope:
  repositories: ["example/guidebook-test"]
  languages: [kotlin]
when: [file_changed]
match:
  any:
    - regex:
        pattern: 'val probe'
content: content.md
YAML
printf 'Native Guidebook found the changed file.\n' > "$guide/content.md"

guidebook=("$cli" "-Duser.home=$work/home")
"${guidebook[@]}" > "$work/server.log" 2>&1 &
server_pid=$!
endpoint="$work/home/.cache/agent-guidebook/endpoint"
for attempt in {1..100}; do
    if [[ -s $endpoint ]] || ! kill -0 "$server_pid" 2>/dev/null; then break; fi
    sleep 0.05
done
if [[ ! -s $endpoint ]]; then
    cat "$work/server.log" >&2
    exit 1
fi
if ! node -e '
    console.log(JSON.stringify({
        session_id: "native-hook-probe",
        cwd: process.argv[1],
        hook_event_name: "PostToolUse",
        tool_name: "Bash"
    }))
' "$work/repo" | "${guidebook[@]}" post-tool-use > "$work/response"; then
    cat "$work/server.log" >&2
    exit 1
fi
grep -F 'Native Guidebook found the changed file.' "$work/response"
kill -0 "$server_pid"
