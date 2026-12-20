#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
node --test quota-guard.test.mjs
export HOME=$(mktemp -d)
trap 'rm -rf "$HOME"' EXIT
export CODEX_HOME="$HOME/custom"
mkdir -p "$CODEX_HOME"
echo '기존 지시사항' > "$CODEX_HOME/AGENTS.md"
printf '# 기존 설정\nmodel = "example"\n' > "$CODEX_HOME/config.toml"
cat > "$CODEX_HOME/hooks.json" <<'JSON'
{"hooks":{"PreToolUse":[{"matcher":"Bash","hooks":[{"type":"command","command":"existing-hook"}]}]}}
JSON
./install.sh
grep -Fx '기존 지시사항' "$CODEX_HOME/AGENTS.md"
for name in RTK ZG; do
    test -s "$CODEX_HOME/$name.md"
    grep -Fx "@$CODEX_HOME/$name.md" "$CODEX_HOME/AGENTS.md"
done
test -x "$HOME/.local/bin/codex-guard"
grep -Fx '# 기존 설정' "$CODEX_HOME/config.toml"
grep -Fx 'model = "example"' "$CODEX_HOME/config.toml"
test "$(python3 "$HOME/.local/bin/lyghtkit-quota-config.py" read "$CODEX_HOME/config.toml")" = 5
python3 -c 'from pathlib import Path; import sys; p = Path(sys.argv[1]); p.write_text(p.read_text().replace("min_remaining_percent = 5", "min_remaining_percent = 10"))' "$CODEX_HOME/config.toml"
cp "$CODEX_HOME/config.toml" "$HOME/expected-config"
node -e 'const h = require(process.env.CODEX_HOME + "/hooks.json").hooks; if (!h.PreToolUse.some(g => g.hooks.some(v => v.command === "existing-hook")) || !h.UserPromptSubmit.some(g => g.hooks.some(v => v.command.includes("codex-guard")))) process.exit(1)'
cp "$CODEX_HOME/hooks.json" "$HOME/expected-hooks"
cp "$CODEX_HOME/AGENTS.md" "$HOME/expected"
echo '개인 설정' >> "$CODEX_HOME/ZG.md"
./install.sh
cmp "$HOME/expected" "$CODEX_HOME/AGENTS.md"
cmp "$HOME/expected-hooks" "$CODEX_HOME/hooks.json"
cmp "$HOME/expected-config" "$CODEX_HOME/config.toml"
grep -Fx '개인 설정' "$CODEX_HOME/ZG.md"
