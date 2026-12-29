#!/bin/sh
set -eu

main() {
    python3 -c 'import sys; sys.exit(sys.version_info < (3, 11))' || {
        echo 'Python 3.11+ required' >&2
        exit 1
    }
    bin="${HOME:?}/.local/bin"
    mkdir -p "$bin"
    tmp=$(mktemp -d "$bin/.cam.XXXXXXXX")
    trap 'rm -rf -- "$tmp"' EXIT
    trap 'exit 1' HUP INT TERM
    (
        cd "$tmp"
        url=https://github.com/Jeong-Rae/LyghtKit/releases/download/cam-v@VERSION@
        for file in cam.py.sha256 cam.py; do
            curl --proto '=https' --proto-redir '=https' -fsSL --retry 3 -o "$file" "$url/$file"
        done
        [ "$(sha256sum cam.py)" = "$(cat cam.py.sha256)" ] || { echo 'SHA-256 mismatch' >&2; exit 1; }
        chmod 755 cam.py
        [ "$(./cam.py --version)" = "cam @VERSION@" ] || { echo 'cam version check failed' >&2; exit 1; }
        mv -fT cam.py "$bin/cam"
    )
    echo "Installed $bin/cam"
    case ":$PATH:" in
        *":$bin:"*) ;;
        *) echo 'Add $HOME/.local/bin to PATH.' ;;
    esac
}

main
