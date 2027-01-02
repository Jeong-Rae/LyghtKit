# Agent Guidebook

Agent Guidebook은 Codex가 Git 저장소에서 파일을 변경하면 관련 지침을 찾아 세션마다 한 번씩 전달합니다.

## 설치와 업데이트

Git이 필요합니다. 최신 정식 버전은 사용자 홈의 `.local/bin`에 설치됩니다. 업데이트할 때는 실행 중인 Guidebook 서버를 종료한 뒤 다시 설치합니다.

```sh
# Linux x64
curl -fsSL https://tool.jeongrae.me/guidebook/ | sh
# 새 터미널에도 적용하려면 셸 시작 설정에 이 줄을 추가합니다.
export PATH="$HOME/.local/bin:$PATH"
```

```powershell
# Windows x64의 PowerShell 7에서 설치한 뒤 새 터미널을 엽니다.
curl.exe -fsSL https://tool.jeongrae.me/guidebook/pwsh | pwsh
```

## Codex 연결과 해제

```sh
# 설치와 업데이트 후 사용할 Git 저장소마다 루트에서 등록합니다.
guidebook --version
guidebook hook install
```

프로젝트 루트에서 Codex를 시작합니다.

```text
/hooks
```

`SessionStart`와 `PostToolUse` 훅(Hook)을 확인한 뒤 신뢰합니다. 세션을 시작하거나 재개하면 서버가 자동으로 시작합니다.

```sh
# 연결을 해제할 저장소 루트에서 실행합니다.
guidebook hook uninstall
```

## 검색할 파일 지정

Guidebook은 `apply_patch`와 `Bash` 실행 후 변경된 파일을 검색합니다. `Bash`에서는 명령의 성공 여부와 관계없이 Git에 추가, 수정 또는 충돌 상태로 남은 일반 파일을 모두 확인합니다. 삭제하거나 Git이 무시하는 파일은 제외합니다.

기본 검색과 조사 대상은 Java와 Kotlin 파일입니다. Python도 포함하려면 프로젝트 루트의 `.guidebook.toml`에 아래 목록을 작성합니다.

```toml
allowed_extensions = ["java", "kt", "kts", "py"]
```

목록은 다음 요청부터 기본값을 대체합니다. 확장자는 점 없이 적으며 대소문자를 구분하지 않습니다. 목록에 없거나 확장자가 없는 파일은 공통 지침도 검색하지 않습니다. 빈 배열은 검색을 중단합니다.

같은 세션에서 경로와 내용이 같은 파일은 다시 검색하지 않습니다. 검색에 실패하면 다음 호출에서 재시도합니다. 소스 읽기 오류가 발생하면 설정과 파일의 UTF-8 인코딩을 확인합니다.

## 공용 지침과 프로젝트 지침 추가

여러 저장소에서 쓸 지침은 `~/.codex/guides`에 둡니다. 서버나 조사 명령을 실행할 때 `CODEX_HOME`에 절대 경로를 지정하면 `$CODEX_HOME/guides`를 사용합니다.

같은 ID는 프로젝트 지침만 평가합니다. 공용 지침에 중복 ID나 심볼릭 링크, 읽기 오류가 있으면 해당 요청에서 공용 지침 전체를 제외합니다. 프로젝트 지침 오류는 검색을 중단합니다.

프로젝트 루트의 `.agent` 아래에 지침별 디렉터리를 만듭니다. `.agent`가 없으면 `.agents/guides`를 사용합니다. Java 지침을 추가하는 예시에서는 `.agents/guides/java/example-java/`에 `guideline.yaml`과 `content.md`를 만듭니다.

`guideline.yaml`에서 Git의 `origin`에 맞는 저장소와 적용 언어, 검색 조건을 지정합니다. 아래 예시는 모든 저장소의 Java 파일에서 `interface`를 찾습니다.

```yaml
id: example-java
scope:
  repositories: ["*"]
  languages: [java]
when: [file_changed]
match:
  any:
    - regex:
        pattern: '\binterface\b'
content: content.md
```

같은 디렉터리의 `content.md`에 지침 본문을 UTF-8로 작성합니다. 빈 파일과 절대 경로, 상위 디렉터리 참조, 심볼릭 링크, YAML에 직접 쓴 본문은 허용하지 않습니다.

`scope.languages`에는 `.kt`와 `.kts`의 경우 `kotlin`을, 나머지는 소문자 확장자를 씁니다. Kotlin 지침은 기존 ID를 유지하고 Java 지침은 ID에 `-java`를 붙입니다.

JPA와 트랜잭션, Spring 지침 13개는 모든 저장소의 Java 파일에 적용됩니다. Javadoc 반환 및 예외 조건 지침은 `Jeong-Rae/MasterServer`에만 적용됩니다. 정규식을 변경하면 [Recall 인수 테스트](src/test/resources/recall/README.md)로 검색 결과를 확인합니다.

## 로컬 서버와 제공 이력

여러 저장소가 서버 하나를 공유합니다. 시작에 실패하면 `~/.cache/agent-guidebook/server.log`를 확인합니다. 같은 디렉터리의 `endpoint`에는 임시 포트와 인증 정보가 있습니다.

```sh
# 서버를 직접 시작합니다.
guidebook
```

Linux에서 전용 Unix 소켓을 쓰려면 두 터미널에 같은 절대 경로를 지정합니다.

```sh
# 서버 터미널에서 소켓을 둘 디렉터리를 준비합니다.
mkdir -p "$HOME/.cache/agent-guidebook"
guidebook --socket "$HOME/.cache/agent-guidebook/server.sock"
```

```sh
# Codex를 시작할 터미널
export GUIDEBOOK_SOCKET="$HOME/.cache/agent-guidebook/server.sock"
```

호출 시간을 측정하려면 서버와 Codex를 시작하기 전에 두 터미널에서 `GUIDEBOOK_TRACE`에 같은 기록 파일의 절대 경로를 지정합니다. `process`는 클라이언트 실행 시간이고 `application`은 서버 처리 시간입니다. 단위는 나노초입니다.

```bash
# LyghtKit 루트에서 실행합니다. 읽기 전용 모드를 지원하는 sqlite3가 필요합니다.
# Java 사용자 홈을 변경했다면 HOME 대신 해당 경로를 씁니다.
db="$HOME/.adaptive-guidebook/adaptive-guidebook.db"
# 최근 30건과 세션별, 지침별 제공 횟수를 조회합니다.
tools/agent-guidebook/bin/inspect-db.sh recent "$db"
tools/agent-guidebook/bin/inspect-db.sh sessions "$db"
tools/agent-guidebook/bin/inspect-db.sh guidelines "$db"
# 제공 이력을 저장하는 데이터베이스 구조를 확인합니다.
tools/agent-guidebook/bin/inspect-db.sh schema "$db"
```

## 대시보드에서 사용 이력 확인

Python 3.11 이상이 필요합니다. LyghtKit 루트에서 실행한 뒤 브라우저에서 출력된 주소를 엽니다. 새로고침하면 최신 이력을 읽습니다.

```sh
python3 tools/agent-guidebook/bin/dashboard.py
```

[자주 제공한 지침]에서 ID를 선택하면 해당 요청만 표시합니다. [훅 전체]로 필터링하면 PostToolUse 훅에서 처리한 Bash와 apply_patch 요청을 볼 수 있습니다. 새 지침이 없었던 요청도 포함합니다. 검색 전에 건너뛴 훅과 실패한 요청은 제외합니다. 서버 업데이트 전에 저장한 기록은 [미분류]로 표시합니다.

모바일에서는 아래 명령으로 새 파일을 만든 뒤 기기로 옮겨 브라우저에서 엽니다. 파일에는 생성 시점까지 모든 저장소의 제공 시각과 지침 ID, 세션 별칭, 호출 경로가 들어 있습니다. 이력을 볼 권한이 있는 사람에게만 공유합니다.

```sh
python3 tools/agent-guidebook/bin/dashboard.py --export guidebook.html
```

## HTTP로 지침 검색

신뢰하는 Git 저장소 한 곳에서만 사용합니다. 루트의 `.git`이 파일이면 시작할 수 없습니다. 신뢰할 수 없는 사용자가 경로를 바꿀 수 있는 저장소에서는 실행하지 않습니다. 서버는 `127.0.0.1`에서만 요청을 받습니다. 포트를 외부로 전달하지 않습니다. Codex 훅은 별도 Unix 소켓 서버가 필요합니다.

```bash
# LyghtKit 루트에서 공백 없는 32자 이상의 임의 토큰을 만듭니다.
export GUIDEBOOK_HTTP_TOKEN="$(openssl rand -hex 32)"
# 기본값은 현재 Git 루트와 포트 8787입니다. 다른 저장소는 --project로 지정합니다.
guidebook --http --port 8787 &
server=$!
# 서버가 연결을 거부하면 최대 5회 재시도합니다.
curl --fail-with-body --retry 5 --retry-connrefused http://127.0.0.1:8787/guidelines/search \
  -H "Authorization: Bearer $GUIDEBOOK_HTTP_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"files":["tools/agent-guidebook/build.gradle.kts"]}'
```

```bash
# 같은 터미널에서 서버를 종료합니다.
kill "$server"
unset GUIDEBOOK_HTTP_TOKEN
```

`files`에는 저장소 기준 상대 경로만 씁니다. 상위 디렉터리와 Git 메타데이터, 심볼릭 링크는 사용할 수 없습니다. 지침 디렉터리에도 링크를 두지 않습니다.

길이를 명시한 1~65,536바이트 JSON 본문을 POST로 보내면 `id`와 `content`가 있는 객체 배열을 받습니다. `/guidelines/search`는 이력을 바꾸지 않습니다. 제공 이력을 남기려면 본문에 실제 Codex 세션 ID를 `sessionId`로 추가해 `/guidelines/provide`로 보냅니다.

## 검색 결과 평가

```sh
# 변경 파일 조사와 사례 수집에 사용할 명령을 확인합니다.
guidebook dev --help
```

Python 예시에서는 `LYGHTKIT`에 LyghtKit 저장소의 절대 경로를 지정합니다.

### 변경 파일 조사와 채점

조사할 때마다 `~/.adaptive-guidebook/research/run-*`에 변경 전후의 파일 전문과 공용·프로젝트 지침 본문, 검색 결과를 저장합니다. 세션의 제공 이력은 바뀌지 않습니다.

```bash
# 조사할 저장소에서 변경 내용과 지침을 비교합니다.
run=$(guidebook dev investigate)
cat "$run/snapshot.json"
# $run/labels.json에 관련 여부(relevant)와 근거(reason)를 입력한 뒤 채점합니다.
python3 "$LYGHTKIT/tools/agent-guidebook/bin/score.py" "$run"
```

지침이 코드와 관련되면 위반 여부와 관계없이 `true`, 무관하면 `false`를 입력합니다. 판단을 보류한 `null`은 채점에서 제외합니다. `cases`에서 누락을 먼저 확인하고 누락이 늘지 않는 후보 중 오탐이 적은 정규식을 선택합니다.

### 일치 사례를 로컬에 저장하기

기본적으로 수집하지 않습니다. 개인이 관리하는 신뢰할 수 있는 저장소에서만 사용합니다. **원본 파일과 지침 전문은 암호화되지 않습니다.** 자동 감지에서 빠진 비밀 정보가 없는지 두 파일을 직접 확인합니다.

```bash
# 저장소 루트에서 src/Example.java를 검토한 파일 경로로 바꿉니다.
umask 077
state="$HOME/.adaptive-guidebook"
mkdir -p "$state"
chmod 700 "$state"
guidebook dev snapshot-plan src/Example.java > "$state/proposal.json"
```

`proposal.json`의 `cases`에는 보존을 승인한 사례만 남기고 `transmit`은 비워 둡니다. 기존 승인 목록을 교체하므로 유지할 항목도 확인합니다.

```bash
# 검토 후 같은 터미널에서 승인 목록을 적용합니다.
install -m 600 "$state/proposal.json" "$state/snapshot-approval.json"
```

승인 파일은 서버 사용자 소유의 일반 파일이어야 하며 권한은 `600`입니다. 소스나 경로, 저장소, 지침이 바뀌면 다시 승인합니다. 승인 파일을 제거하면 새 수집만 중단되고 기존 이력은 유지됩니다.

### Codex에 전송해 평가하기

전송 권한이 있는 사례의 ID만 `snapshot-approval.json`의 `transmit` 배열에 추가합니다. 원본 파일 전체와 지침 본문, 상대 경로, 저장소 이름, 정규식, 최초 일치 위치를 전송합니다. 세션 ID와 절대 경로는 보내지 않습니다.

Linux에서 로그인한 Codex CLI(Command line interface)와 Python 3.11 이상이 필요합니다.

```bash
# MODEL_VERSION에 고정 모델 버전을 지정합니다. 미완료 사례를 최대 10개 평가합니다.
python3 "$LYGHTKIT/tools/agent-guidebook/bin/snapshot_worker.py" --model "$MODEL_VERSION" --limit 10
```

```bash
# SNAPSHOT_ID에 사례 ID를 지정하고 새 실행 키로 판정을 추가합니다.
python3 "$LYGHTKIT/tools/agent-guidebook/bin/snapshot_worker.py" --model "$MODEL_VERSION" --only "$SNAPSHOT_ID" --run-key review-2
```

같은 모델과 정책, 실행 키로 재시도하면 미완료 건만 평가합니다. 전송 후 결과를 저장하기 전에 중단되면 같은 사례가 다시 전송될 수 있습니다. 평가는 정규식을 바꾸거나 메일을 보내지 않습니다.

### 평가 요약을 메일로 보내기

기본적으로 발송하지 않습니다. 한 번에 모든 저장소의 대기 판정을 최대 100건까지 집계해 관련성과 위반 여부별 건수만 보냅니다. 재평가는 별도로 셉니다. 모든 저장소의 통계를 받을 권한이 있는 수신자 1명을 지정합니다.

발송 작업에만 아래 환경 변수를 설정합니다.

| 변수 | 값 |
| --- | --- |
| `GUIDEBOOK_SMTP_HOST` | TLS를 사용하는 SMTP 서버 주소(포트 465) |
| `GUIDEBOOK_SMTP_FROM` | 로그인 계정으로 사용할 발신 이메일 주소 |
| `GUIDEBOOK_SMTP_PASSWORD` | 비밀 저장소에서 읽은 앱 비밀번호 |
| `GUIDEBOOK_SMTP_TO` | 승인된 수신 이메일 주소 |

```bash
# 발송에 실패하면 같은 명령으로 기존 묶음부터 재시도합니다.
python3 "$LYGHTKIT/tools/agent-guidebook/bin/snapshot_mail.py"
```

메일 서버가 수신한 뒤 발송 완료를 기록하기 전에 중단되면 중복 발송될 수 있습니다. 자동화할 때는 평가와 발송을 별도 작업으로 예약합니다.

## 개발용 빌드

GraalVM 25와 JDK(Java Development Kit) 17, 운영체제에 맞는 C 컴파일러가 필요합니다.

```sh
# LyghtKit 루트에서 시작합니다.
cd tools/agent-guidebook
# Linux에서는 build/guidebook, Windows에서는 build/guidebook.exe가 생성됩니다.
./gradlew nativeGuidebook
```
