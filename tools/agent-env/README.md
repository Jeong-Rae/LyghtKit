# Codex 글로벌 환경

새 클라우드 작업 공간에서 Bash, curl, Node.js 24, npm과 Python 3.11 이상을 준비하고 저장소 루트에서 실행합니다.

```bash
export PATH="$HOME/.local/bin:$PATH"
tools/agent-env/install.sh
```

PATH에 있는 RTK와 ZG를 재사용합니다. 없는 경우 Linux x86-64용 RTK 0.46.0과
`@zvec/zvec-grep@0.2.1`을 사용자 계정에 설치합니다. 다른 플랫폼에서는 RTK를 먼저 설치하세요.

`rtk init --global --codex`로 RTK를 설정하고 ZG 검색 지침을 등록합니다.
기본 위치는 `~/.codex/AGENTS.md`이며 `CODEX_HOME`으로 바꿀 수 있습니다.
기존 ZG.md는 유지합니다. 새 세션에서 지침을 적용합니다.
MCP 권한, 원격 임베딩, 저장소 인덱스는 변경하지 않습니다.

`tools/agent-env/test.sh`는 임시 홈에서 기존 지침 보존과 재실행 결과를 검사합니다.

## Codex 할당량 보호

설치 후 평소와 같은 명령으로 실행합니다.

```bash
codex
```

설치 스크립트는 내부 훅 실행기 `codex-guard`를 `~/.local/bin`에 설치하고
`$CODEX_HOME/hooks.json`에 네 가지 훅을 등록합니다. 기존 훅은 유지하며 중복 등록하지 않습니다.
Codex를 새로 실행한 뒤 `/hooks`에서 추가된 훅을 검토하고 신뢰해야 합니다.

### 임계값 설정

기본 설정 파일은 `~/.codex/config.toml`입니다. `CODEX_HOME`을 지정한 경우
`$CODEX_HOME/config.toml`을 사용합니다. 설치 시 기존 내용은 유지하고 `[quota]`가 없는 경우에만 추가합니다.

```toml
[quota]
min_remaining_percent = 5
```

잔량 기준을 10%로 높이려면 값을 10으로 변경합니다. 0부터 100까지의 숫자를 지원하며
다음 훅 이벤트부터 적용됩니다. 파일 또는 키가 없으면 기본값 5를 사용합니다.
기존 `quota-guard.json`이 있으면 최초 등록 시 값을 이전합니다. 이전 파일은 삭제하지 않습니다.

`[quota]`는 LyghtKit의 사용자 정의 설정입니다. Codex는 일반 실행에서 알 수 없는 키를 무시하지만
`--strict-config`를 사용하면 오류가 발생하므로 함께 사용할 수 없습니다.

### 이벤트 기반 보호

| 훅 | 조회 시점 | 5시간 잔량이 임계값 이하일 때 |
| --- | --- | --- |
| `UserPromptSubmit` | 새 프롬프트 제출 | 프롬프트 차단 |
| `PreToolUse` | 지원되는 도구 실행 전 | 도구 차단 및 현재 Turn 중단 요청 |
| `PostToolUse` | 지원되는 도구 실행 후 | 차단 사유 반환 및 현재 Turn 중단 요청 |
| `PostModelRequest` | 모델 요청 완료 또는 실패 후 | 현재 Turn 중단 요청 |

기존 로컬 Codex Daemon의 Unix 소켓
`$CODEX_HOME/app-server-control/app-server-control.sock`을 통해
`account/rateLimits/read`로 300분 한도를 조회합니다. 주간 한도는 판단에 사용하지 않습니다.
별도 App Server, CLI 래퍼, 주기 폴링, 상주 감시 프로세스는 실행하지 않습니다.
모델 요청 취소 이벤트에서는 중복 중단 요청을 보내지 않습니다.

잔량이 임계값을 초과하면 계속 진행합니다. 이하이거나 조회/설정 확인에 실패하면
지원을 받는 프롬프트와 도구 호출은 차단하고, 실행 중인 Turn은 정확한 Thread/Turn ID로
`turn/interrupt`를 요청합니다. 중단 요청이 훅의 종료를 기다리는 교착을 방지하기 위해
차단 시에만 일회성 Python 프로세스를 실행합니다. 다른 세션을 일괄 중단하지 않습니다.
실패하거나 확인되지 않은 중단 요청은 `$CODEX_HOME/quota-guard.log`에 기록됩니다.
이미 실행된 도구의 부작용을 되돌리거나 작업을 자동 재개하지 않습니다.

`codex-guard --status`는 실행 중인 Daemon 계정의 5시간 잔량, 리셋 시각(Unix 초),
설정된 임계값을 JSON으로 출력합니다. 임계값 이하이면 종료 코드 2를 반환합니다.

### 요구 사항 및 제한

- Python 3.11 이상 표준 라이브러리만 사용합니다. pip 설치는 필요하지 않습니다. RTK와 ZG의 기존 설치 요구 사항은 유지합니다.
- 네 훅과 로컬 Daemon을 지원하는 Codex CLI가 필요합니다. 일반 `codex` 실행이 Daemon에 연결되는 환경을 대상으로 합니다.
- Daemon이 없거나 해당 세션이 로드되지 않은 경우 프롬프트 및 도구를 차단합니다. `--no-daemon`, 독립 실행되는 `codex exec`, 원격 서버는 지원하지 않습니다.
- `PostToolUse`의 차단 응답은 이미 실행된 도구를 취소하지 않으며, `PostModelRequest`는 진단 전용입니다. 따라서 실행 중인 Turn 중단에는 Daemon 연결과 유효한 ID가 필요합니다. 훅이 제공되지 않는 도구 경로나 서브에이전트, 할당량 갱신 지연 및 동시에 진행되는 요청으로 인해 잔량이 임계값 미만으로 떨어질 수 있습니다.

일시적으로 훅을 사용하지 않으려면 `LYGHTKIT_QUOTA_GUARD=0 codex`를 실행합니다.
API 키 로그인 등 5시간 한도가 제공되지 않는 환경에서도 이 설정을 사용할 수 있습니다.

참고: [Codex Hooks](https://learn.chatgpt.com/docs/hooks),
[Codex App Server](https://learn.chatgpt.com/docs/app-server).
