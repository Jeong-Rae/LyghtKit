#!/bin/sh
set -eu

main() {
    [ "$(uname -s)-$(uname -m)" = Linux-x86_64 ] || { echo 'Linux x64 required' >&2; exit 1; }
    bin="${HOME:?}/.local/bin"
    mkdir -p "$bin"
    tmp=$(mktemp -d "$bin/.@TOOL@.XXXXXXXX")
    trap 'rm -rf -- "$tmp"' EXIT
    trap 'exit 1' HUP INT TERM
    (
        cd "$tmp"
        asset=@TOOL@-linux-x64
        url=https://github.com/Jeong-Rae/LyghtKit/releases/download/@TOOL@-v@VERSION@
        for file in "$asset.sha256" "$asset"; do
            curl --proto '=https' --proto-redir '=https' -fsSL --retry 3 -o "$file" "$url/$file"
        done
        [ "$(sha256sum "$asset")" = "$(cat "$asset.sha256")" ] || { echo 'SHA-256 mismatch' >&2; exit 1; }
        [ "$(od -An -tx1 -N4 "$asset" | tr -d ' ')" = 7f454c46 ] || exit 1
        chmod 755 "$asset"
        [ "$("./$asset" --version)" = "@TOOL@ @VERSION@" ] || exit 1
        mv -fT "$asset" "$bin/@TOOL@"
    )
    echo "Installed $bin/@TOOL@"
    case ":$PATH:" in
        *":$bin:"*) ;;
        *) echo 'Add $HOME/.local/bin to PATH.' ;;
    esac
}

main
