#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="$HOME/.local/bin:$PATH"
export CODEX_HOME="${CODEX_HOME:-$HOME/.codex}"
mkdir -p "$HOME/.local/bin" "$CODEX_HOME"
command -v node >/dev/null || { echo "Node.js 24 이상이 필요합니다." >&2; exit 1; }
node -e 'if (+process.versions.node.split(".")[0] < 24) process.exit(1)' || { echo "Node.js 24 이상이 필요합니다." >&2; exit 1; }
python3 -c 'import tomllib' || { echo "Python 3.11 이상이 필요합니다." >&2; exit 1; }

if ! command -v rtk >/dev/null; then
    [[ $(uname -sm) == "Linux x86_64" ]] || { echo "RTK를 먼저 설치하세요." >&2; exit 1; }
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    curl -fsSL --retry 3 https://github.com/rtk-ai/rtk/releases/download/v0.46.0/rtk-x86_64-unknown-linux-musl.tar.gz -o "$tmp/rtk.tar.gz"
    echo "79aa5b89c69566bbfeceb66c8a27cfbe52237fc7ee3e683115f43745a3262d21  $tmp/rtk.tar.gz" | sha256sum -c -
    tar -xzf "$tmp/rtk.tar.gz" -C "$tmp" rtk
    install -m 755 "$tmp/rtk" "$HOME/.local/bin/rtk"
fi
if ! command -v zg >/dev/null; then
    npm install --global --prefix "$HOME/.local" @zvec/zvec-grep@0.2.1
fi
rtk --version
zg --version
rtk init --global --codex
if [[ ! -e "$CODEX_HOME/ZG.md" ]]; then
    install -m 644 ZG.md "$CODEX_HOME/ZG.md"
fi
agents="$CODEX_HOME/AGENTS.md"
if ! grep -Fxq "@$CODEX_HOME/ZG.md" "$agents"; then
    printf '\n@%s/ZG.md\n' "$CODEX_HOME" >> "$agents"
fi
python3 lyghtkit-quota-config.py register "$CODEX_HOME/config.toml"
install -m 644 lyghtkit-quota-config.py "$HOME/.local/bin/lyghtkit-quota-config.py"
install -m 755 quota-guard.mjs "$HOME/.local/bin/codex-guard"
node register-quota-guard.mjs
echo 'Codex에서 /hooks를 열고 Quota Guard 훅을 검토하고 신뢰하세요.'
echo '실행 중인 작업도 중단하려면 codex 대신 codex-guard를 실행하세요.'
echo '새 터미널에서도 ~/.local/bin을 PATH에 포함하세요. 새 Codex 세션부터 적용됩니다.'
