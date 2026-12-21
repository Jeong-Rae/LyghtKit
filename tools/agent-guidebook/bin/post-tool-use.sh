#!/usr/bin/env bash
set -u
[[ "${GUIDEBOOK_EVALUATOR:-}" == 1 ]] && exit 0

socket="${GUIDEBOOK_SOCKET:-$HOME/.cache/agent-guidebook/server.sock}"
client="$(dirname -- "$0")/../bin/guidebook-client"
directory=${socket%/*}
if [[ ! -S $socket ]]; then
  echo "Guidebook ERROR 서버 소켓을 찾을 수 없습니다. $socket" >&2
  exit 1
fi
if [[ $socket != /* || -L $directory || ! -O $directory || $(stat -c %a -- "$directory") != 700 ]]; then
  echo 'Guidebook ERROR 현재 사용자 소유의 권한 700 소켓 디렉터리가 필요합니다.' >&2
  exit 1
fi

GUIDEBOOK_CALL="$BASHPID-${EPOCHREALTIME:-$SECONDS}"
log_process() {
  [[ -n "${GUIDEBOOK_TRACE:-}" ]] || return 0
  { printf '%s\tprocess\t%s\t%s\n' "$GUIDEBOOK_CALL" "$1" "$2" >> "$GUIDEBOOK_TRACE"; } 2>/dev/null || :
}

log_process start 0
start=$EPOCHREALTIME
{ printf '%s\n' "$GUIDEBOOK_CALL"; cat; } | timeout -k 1 8 "$client" "$socket"
status=$?
if [[ $status == 124 || $status == 137 ]]; then
  echo 'Guidebook ERROR 서버 응답 시간이 초과되었습니다.' >&2
fi
end=${EPOCHREALTIME:-0}
log_process "$status" "$(( (${end/./} - ${start/./}) * 1000 ))"
exit "$status"
