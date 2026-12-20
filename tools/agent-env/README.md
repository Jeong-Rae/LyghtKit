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

설치 스크립트는 `codex-guard`를 `~/.local/bin`에 설치하고
`$CODEX_HOME/hooks.json`에 `UserPromptSubmit`과 `PreToolUse` 훅을 등록합니다.
기존 훅은 유지하며 이미 등록된 훅을 중복으로 추가하지 않습니다.
Codex를 새로 실행한 뒤 `/hooks`에서 추가된 훅을 검토하고 신뢰해야 합니다.

### 임계값 설정

기본 설정 파일은 `~/.codex/config.toml`입니다. `CODEX_HOME`을 지정한 경우
`$CODEX_HOME/config.toml`을 사용합니다. 설치 시 기존 내용은 유지하고 `[quota]`가 없는 경우에만 추가합니다.

```toml
[quota]
min_remaining_percent = 5
```

잔량 기준을 10%로 높이려면 값을 10으로 변경합니다. 0부터 100까지의 숫자를 지원합니다.
훅이 실행될 때마다 설정을 읽고, 감시 명령은 다음 조회 주기부터 변경된 값을 적용합니다.
파일 또는 키가 없으면 기본값 5를 사용합니다. 설정이 잘못되었거나 읽을 수 없으면 요청을 차단합니다.
기존 `quota-guard.json`이 있으면 최초 등록 시 값을 이전합니다. 이전 파일은 삭제하지 않으며 이후에는 읽지 않습니다.

`[quota]`는 LyghtKit의 사용자 정의 설정입니다. Codex는 일반 실행에서 알 수 없는 키를 무시하지만
`--strict-config`를 사용하면 오류가 발생합니다. 이 옵션과 함께 사용할 수 없습니다.

`codex-guard --status`는 현재 로그인한 계정의 5시간 할당량 잔량과
리셋 시각(Unix 초), 설정된 임계값을 JSON으로 출력합니다. 잔량이 임계값 이하이면 종료 코드 2를 반환합니다.

| 조건 | 동작 |
| --- | --- |
| 잔량이 임계값 초과 | 새 프롬프트와 도구 호출 허용 |
| 잔량이 임계값 이하 | 새 프롬프트와 도구 호출 차단 |
| 잘못된 설정, 조회 실패 또는 5시간 한도 없음 | 차단 |

실행 중인 모델 요청까지 중단하려면 일반 대화형 `codex` 대신 다음 명령을 실행합니다.

```bash
codex-guard
codex-guard resume
```

보호 실행 명령은 로컬의 인증된 App Server에 터미널 UI를 연결하고 10초마다
할당량을 확인합니다. 잔량이 임계값 이하이면 같은 서버의 활성 Turn에
`turn/interrupt`를 요청합니다. 이미 생성된 세션과 파일 변경을 되돌리지 않습니다.
설정 읽기, 감시 연결, 할당량 조회 또는 활성 Turn 식별에 실패하면 이 명령이 시작한 서버와 UI만 종료합니다.
자동으로 작업을 재개하지 않습니다. 다른 Codex 프로세스는 종료하지 않습니다.

Quota Guard는 Python 3.11 이상의 표준 라이브러리만 사용합니다. pip 패키지나 Node.js는 필요하지 않습니다.
보호 실행 명령은 Unix 소켓과 원격 터미널 UI를 지원하는 최신 Codex CLI가 필요합니다.
서버는 접근 권한이 제한된 임시 디렉터리의 Unix 소켓만 열며 외부 네트워크에 노출하지 않습니다.
RTK와 ZG 설치에는 기존 환경 요구 사항이 적용됩니다.
일반 `codex`와 `codex exec`의 훅은 현재 로그인 정보를 사용해 할당량을 조회합니다.
실행 중 계정을 변경하면 기존 세션과 조회 계정이 다를 수 있습니다.
일반 CLI에는 훅만 적용되므로 이미 진행 중인 모델 요청을
강제로 중단하지 못합니다. 보호 실행 명령은 대화형 CLI 전용입니다.
할당량 갱신 지연 및 진행 중인 요청 때문에 잔량이 설정된 임계값 미만으로 떨어질 수 있습니다.

일시적으로 훅을 사용하지 않으려면 `LYGHTKIT_QUOTA_GUARD=0 codex`를 실행합니다.
API 키 등으로 로그인해 5시간 한도가 제공되지 않는 환경에서도 이 설정을 사용할 수 있습니다.

참고: [Codex Hooks](https://learn.chatgpt.com/docs/hooks),
[Codex App Server](https://learn.chatgpt.com/docs/app-server).
