# Agent Guidebook

Codex가 `apply_patch`나 Bash로 파일을 변경하면 Guidebook이 관련 지침을 세션당 한 번씩 제공합니다.

## 설치

```sh
# Linux x64에서 설치합니다. 업데이트할 때는 서버를 먼저 종료합니다.
curl -fsSL https://tool.jeongrae.me/guidebook/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

```powershell
# Windows x64에서 PowerShell 7로 설치한 뒤 새 터미널을 엽니다.
curl.exe -fsSL https://tool.jeongrae.me/guidebook/pwsh | pwsh
```

## Codex 연결

```sh
# Git origin이 설정된 각 저장소의 루트에서 실행합니다.
guidebook --version
guidebook hook install
codex
```

```text
# Codex에서 SessionStart와 PostToolUse를 확인하고 신뢰합니다.
/hooks
```

세션을 시작하거나 재개하면 서버가 자동으로 실행됩니다.

```sh
# 연결을 해제할 때 해당 저장소에서 실행합니다.
guidebook hook uninstall
```

## 지침 작성

| 적용 범위 | 지침 디렉터리 |
| --- | --- |
| 모든 저장소 | `$HOME/.codex/guides` |
| 별도 Codex 홈 | `CODEX_HOME`에 절대 경로를 지정하면 `$CODEX_HOME/guides` |
| 현재 저장소 | `.agent`가 있으면 `.agent`, 없으면 `.agents/guides` |

같은 ID가 두 곳에 있으면 프로젝트 지침만 사용합니다. 프로젝트 조건이 맞지 않아도 같은 ID의 공용 지침은 적용하지 않습니다.

지침마다 디렉터리를 만들고 두 파일을 UTF-8로 저장합니다.

```yaml
# .agents/guides/example-java/guideline.yaml
id: example-java
scope:
  repositories: ["*"] # 특정 저장소만 지정하려면 ["owner/repo"]
  languages: [java]
when: [file_changed]
match:
  any:
    - regex:
        pattern: '\binterface\b'
content: content.md
```

```markdown
<!-- .agents/guides/example-java/content.md -->
인터페이스를 변경할 때는 구현체와 호출부도 확인합니다.
```

공용 지침에 중복 ID나 심볼릭 링크, 읽기 오류가 있으면 해당 요청에서 공용 지침 전체를 제외합니다. 프로젝트 지침 오류는 검색을 중단합니다.

## 검색할 파일 선택

기본 확장자는 `java`, `kt`, `kts`입니다. Kotlin 지침의 `languages`에는 `kotlin`을, 다른 언어에는 소문자 확장자를 씁니다.

```toml
# 저장소 루트의 .guidebook.toml에서 기본 목록을 교체합니다.
# Python을 추가하려면 기존 확장자도 함께 적습니다.
allowed_extensions = ["java", "kt", "kts", "py"]
```

## 서버 실행

```sh
# 서버를 직접 실행할 때만 사용합니다.
guidebook
```

```sh
# Linux에서 전용 소켓을 사용하려면 첫 번째 터미널에서 실행합니다.
export GUIDEBOOK_SOCKET="$HOME/.cache/agent-guidebook/server.sock"
export GUIDEBOOK_TRACE="$HOME/guidebook.tsv" # 시간 측정 시에만 설정합니다.
guidebook --socket "$GUIDEBOOK_SOCKET"
```

```sh
# 두 번째 터미널에서 같은 경로를 지정합니다.
export GUIDEBOOK_SOCKET="$HOME/.cache/agent-guidebook/server.sock"
export GUIDEBOOK_TRACE="$HOME/guidebook.tsv"
codex
```

## HTTP 검색

```bash
# .git 디렉터리가 있는 신뢰할 수 있는 저장소에서 실행합니다.
# 서버는 로컬 전용입니다. 포트를 외부에 공개하지 마세요.
export GUIDEBOOK_HTTP_TOKEN="$(openssl rand -hex 32)"
guidebook --http --project "$PWD" --port 8787 &
server=$!

# 저장소 기준 상대 경로를 지정합니다. 검색은 제공 이력을 남기지 않습니다.
curl --retry 5 --retry-connrefused --fail-with-body http://127.0.0.1:8787/guidelines/search \
  -H "Authorization: Bearer $GUIDEBOOK_HTTP_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"files":["src/Example.java"]}'

# 제공 이력을 남기려면 /guidelines/provide에 실제 sessionId를 함께 보냅니다.
kill "$server"
unset GUIDEBOOK_HTTP_TOKEN
```

## 제공 이력 조회

```bash
# LyghtKit 루트에서 실행합니다. sqlite3가 필요합니다.
tools/agent-guidebook/bin/inspect-db.sh recent      # 최근 30건
tools/agent-guidebook/bin/inspect-db.sh sessions    # 세션별 횟수
tools/agent-guidebook/bin/inspect-db.sh guidelines  # 지침별 횟수
tools/agent-guidebook/bin/inspect-db.sh schema      # 테이블 구조
```

## 지침 검색 결과 평가

```bash
# LyghtKit 루트에서 도구 경로를 저장한 뒤 조사할 저장소로 이동합니다.
export LYGHTKIT="$PWD"
cd /path/to/project
guidebook dev --help

# 변경 파일과 공용·프로젝트 지침의 전문이 로컬에 저장됩니다.
run=$(guidebook dev investigate)
cat "$run/snapshot.json"

# labels.json에 관련 여부(true, false, 보류는 null)와 근거(reason)를 입력합니다.
vi "$run/labels.json"
python3 "$LYGHTKIT/tools/agent-guidebook/bin/score.py" "$run"
```

### 편집 후 일치 사례 수집

```bash
# 소스와 지침 전문을 평문으로 보관해도 되는 경우에만 실행합니다.
umask 077
state="$HOME/.adaptive-guidebook"
mkdir -p "$state"
chmod 700 "$state"
guidebook dev snapshot-plan src/Example.java > "$state/proposal.json"

# 비밀 정보가 없는 사례만 cases에 남기고 transmit은 비워 둡니다.
vi "$state/proposal.json"

# 기존 승인 목록을 교체합니다. 파일 내용이 바뀌면 다시 승인합니다.
install -m 600 "$state/proposal.json" "$state/snapshot-approval.json"
```

### Codex로 평가

```bash
# Linux에서 Python 3.11 이상과 로그인한 Codex CLI가 필요합니다.
# 소스와 지침 전문, 상대 경로, 저장소 이름을 전송해도 되는 사례만
# snapshot-approval.json의 transmit 배열에 ID를 추가합니다.
vi "$HOME/.adaptive-guidebook/snapshot-approval.json"
read -r -p '모델 버전 입력 ' MODEL_VERSION
python3 "$LYGHTKIT/tools/agent-guidebook/bin/snapshot_worker.py" --model "$MODEL_VERSION" --limit 10

# 한 건을 다시 평가할 때만 실행합니다.
read -r -p '사례 ID 입력 ' SNAPSHOT_ID
python3 "$LYGHTKIT/tools/agent-guidebook/bin/snapshot_worker.py" --model "$MODEL_VERSION" --only "$SNAPSHOT_ID" --run-key review-2
```

### 평가 요약 발송

```bash
# 발송 환경에만 SMTP 서버(TLS 465), 발신 계정, 앱 비밀번호와 수신자 주소를 설정합니다.
# 모든 저장소의 평가 건수를 받을 권한이 있는 수신자 한 명을 지정합니다.
: "${GUIDEBOOK_SMTP_HOST:?}" "${GUIDEBOOK_SMTP_FROM:?}"
: "${GUIDEBOOK_SMTP_PASSWORD:?}" "${GUIDEBOOK_SMTP_TO:?}"
python3 "$LYGHTKIT/tools/agent-guidebook/bin/snapshot_mail.py"
```

## 개발용 빌드

```bash
# LyghtKit 루트에서 실행합니다. GraalVM 25, JDK 17, C 컴파일러가 필요합니다.
cd tools/agent-guidebook
PYTHONPATH=bin python3 -B -m unittest discover -s tests
./gradlew spotlessApply
./gradlew test
./gradlew build
./gradlew nativeGuidebook # build/guidebook 또는 build/guidebook.exe
```
