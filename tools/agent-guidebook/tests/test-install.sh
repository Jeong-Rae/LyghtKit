#!/usr/bin/env bash
set -euo pipefail
# Test the piped installer against the packaged release without publishing it.
export ASSETS="$(realpath "$1")"
work=$(mktemp -d)
cleanup() {
  if [[ -n ${server:-} ]]; then kill "$server" 2>/dev/null || true; fi
  rm -rf "$work"
}
trap cleanup EXIT
export HOME="$work/home" TMPDIR="$work/tmp"
export JAVA_HOME="$work/stale-java"
mkdir -p "$HOME" "$TMPDIR" "$work/bin" "$JAVA_HOME/bin"
cat > "$JAVA_HOME/bin/java" <<'MOCK'
#!/bin/sh
if [ "$1" = -version ]; then
    echo 'openjdk version "11.0.30"' >&2
    exit 0
fi
exit 1
MOCK
chmod +x "$JAVA_HOME/bin/java"
cat > "$work/bin/curl" <<'MOCK'
#!/bin/sh
set -eu
while [ "$1" != -o ]; do shift; done
test "$3" = "https://github.com/Jeong-Rae/LyghtKit/releases/latest/download/$2"
cp "$ASSETS/$2" "$2"
if [ "${CORRUPT:-}" = yes ]; then printf x >> "$2"; fi
MOCK
cat > "$work/bin/python3" <<'MOCK'
#!/bin/sh
touch "$HOME/python-called"
exit 127
MOCK
chmod +x "$work/bin/curl" "$work/bin/python3"
export PATH="$work/bin:$PATH"
cat install.sh | sh
test -x "$HOME/.local/bin/guidebook"
cli="$HOME/.local/bin/guidebook"
hook="$HOME/.local/share/agent-guidebook/hooks/post-tool-use.sh"
"$cli" --help > "$work/user-help"
grep -F 'hook install' "$work/user-help"
grep -F 'dev --help' "$work/user-help"
"$cli" dev --help > "$work/dev-help"
for command in investigate score snapshot-plan evaluate notify; do
  grep -Eq "^[[:space:]]+$command([[:space:]]|$)" "$work/dev-help"
  if grep -Fq "$command" "$work/user-help"; then exit 1; fi
done
"$cli" --version | grep -E '^guidebook [0-9]'
git init --quiet "$work/repo"
config="$work/repo/.codex/config.toml"
(cd "$work/repo"; "$cli" hook install </dev/null)
grep -F '.local/share/agent-guidebook/hooks/post-tool-use.sh' "$config"
cp "$config" "$work/registered"
(cd "$work/repo"; "$cli" hook install </dev/null)
cmp "$work/registered" "$config"
(cd "$work/repo"; "$cli" hook uninstall; "$cli" hook uninstall)
test ! -s "$config"
echo '[invalid' > "$config"
if (cd "$work/repo"; "$cli" hook install </dev/null 2>/dev/null); then exit 1; fi
grep -Fxq '[invalid' "$config"

unset GUIDEBOOK_SOCKET GUIDEBOOK_EVALUATOR
socket="$HOME/.cache/agent-guidebook/server.sock"
mv "$cli" "$cli.real"
cat > "$cli" <<'MOCK'
#!/bin/sh
echo "$$" > "$HOME/server.pid"
exec "$0.real" "$@"
MOCK
chmod +x "$cli"
event='{"hook_event_name":"PostToolUse","tool_name":"Read"}'
printf '%s\n' "$event" | "$hook" &
first_hook=$!
printf '%s\n' "$event" | "$hook"
wait "$first_hook"
server=$(cat "$HOME/server.pid")
printf '%s\n' "$event" | "$hook"
test "$(cat "$HOME/server.pid")" = "$server"
kill -KILL "$server"
for _ in {1..100}; do
  if flock -n "$socket.lock" true; then break; fi
  sleep 0.05
done
test -S "$socket"
printf '%s\n' "$event" | "$hook"
server=$(cat "$HOME/server.pid")
kill "$server"
for _ in {1..100}; do
  [[ ! -S $socket ]] && break
  sleep 0.05
done
test ! -S "$socket"
server=
mv "$cli.real" "$cli"

for mode in default custom; do
  args=()
  if [[ $mode == custom ]]; then
    socket="$work/custom socket"
    export GUIDEBOOK_SOCKET="$socket"
    args=(--socket "$socket")
  fi
  "$cli" "${args[@]}" 2>"$work/log" &
  server=$!
  for _ in {1..100}; do
    [[ -S $socket ]] && break
    sleep 0.1
  done
  if [[ ! -S $socket ]]; then cat "$work/log" >&2; exit 1; fi
  if timeout 5 "$cli" "${args[@]}" 2>"$work/error"; then exit 1; fi
  grep -F '이미 실행 중' "$work/error"
  echo '{"hook_event_name":"PostToolUse","tool_name":"Read"}' | "$hook"
  status=0
  echo '{' | "$hook" 2>"$work/error" || status=$?
  test "$status" -eq 64
  grep -F '입력' "$work/error"
  kill "$server"
  wait "$server" || true
  server=
  test ! -e "$socket"
  grep -F '서버 시작' "$work/log"
  grep -F '서버 종료' "$work/log"
done
echo protected > "$work/occupied"
if "$cli" --socket "$work/occupied" 2>"$work/error"; then exit 1; fi
grep -qx protected "$work/occupied"
test ! -e "$HOME/python-called"
echo unchanged > "$HOME/.local/bin/guidebook"
if cat install.sh | CORRUPT=yes sh; then exit 1; fi
grep -qx unchanged "$HOME/.local/bin/guidebook"
test -z "$(ls -A "$TMPDIR")"
