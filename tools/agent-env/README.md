# Codex 글로벌 환경

agent-env는 Codex에 RTK와 ZG 검색 지침을 등록하고 5시간 할당량이 부족할 때 작업을 차단합니다.

## 설치와 훅 승인

Bash와 curl, Node.js 24, npm, Python 3.11 이상이 필요합니다.
할당량 보호에는 훅과 로컬 데몬을 지원하는 Codex CLI(Command line interface)가 필요합니다.
Linux x86-64 이외의 환경에서는 RTK를 먼저 설치합니다.

```bash
# LyghtKit 저장소 루트에서 시작합니다. CODEX_HOME의 기본값은 ~/.codex입니다.
export PATH="$HOME/.local/bin:$PATH"
# PATH에 없는 RTK와 ZG를 사용자 계정에 설치합니다.
tools/agent-env/install.sh

# 새 세션에서 지침을 적용합니다.
codex
```

Codex에서 새 훅을 검토하고 신뢰해야 합니다.

```text
/hooks
```

설치하면 `$CODEX_HOME`의 `AGENTS.md`와 `hooks.json`에 지침과 훅이 추가됩니다.
기존 훅과 `ZG.md`, 권한, 원격 임베딩, 저장소 인덱스는 유지됩니다.

## 할당량 확인과 설정

```bash
# 로컬 데몬 계정의 5시간 잔량과 초기화 시각(Unix 초), 임계값을 JSON으로 확인합니다.
# 잔량이 임계값 이하이면 종료 코드 2를 반환합니다.
codex-guard --status
```

`$CODEX_HOME/config.toml`에 임계값을 지정합니다. `--strict-config`와 함께 사용할 수 없습니다.
설치 시 기존 설정을 유지하며 최초 등록 시 `quota-guard.json`의 값을 옮기고 원본은 보존합니다.

```toml
[quota]
# 0부터 100까지 지정합니다. 기본값은 5%이며 다음 훅 실행부터 적용됩니다.
min_remaining_percent = 5
```

## 작업이 차단될 때

5시간 잔량이 임계값 이하이거나 잔량 또는 설정을 확인할 수 없으면 프롬프트와 지원 대상 도구 호출을 차단합니다.
주간 한도는 적용하지 않습니다. 동시 요청이나 갱신 지연, 훅이 없는 도구와 하위 에이전트 때문에 잔량이 임계값 아래로 떨어질 수 있습니다.

현재 세션에서 실행 중인 작업에만 중단을 요청합니다. 실패하거나 결과를 확인할 수 없으면 `$CODEX_HOME/quota-guard.log`를 확인합니다.
이미 실행한 도구의 결과는 되돌리지 않습니다. 중단한 작업은 자동으로 재개되지 않습니다.

로컬 데몬에 세션이 로드되어 있어야 합니다. `--no-daemon`과 독립 실행 모드(`exec`), 원격 서버는 지원하지 않습니다.

```bash
# API 키 로그인 등 5시간 한도가 없는 환경에서 이번 실행에만 보호 기능을 끕니다.
LYGHTKIT_QUOTA_GUARD=0 codex
```
