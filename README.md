# LyghtKit

Jeong-Rae(lyght-dev)가 클라우드 작업 공간에서 쓰는 개발 도구와 에이전트 설정을 한 저장소에서 관리합니다.
저장소를 받은 뒤 `./lyghtkit list`로 현재 사용할 수 있는 도구를 확인합니다.

| 작업 | 명령 |
| --- | --- |
| [Spring 프로젝트 생성](tools/spring-initialize/README.md) | `./lyghtkit initialize single hello-app io.example` |
| [REST Docs](libraries/rest-docs/README.md) 검증 | `(cd libraries/rest-docs && ./gradlew spotlessApply && ./gradlew test && ./gradlew build)` |
| Codex에 RTK와 ZG 등록 | `./lyghtkit install agent-env` (agent-env가 있는 경우) |
| [Guidebook](tools/agent-guidebook/README.md) 개발용 앱 준비 | `(cd tools/agent-guidebook && ./gradlew installDist)` |
| [Workflow](tools/workflow/README.md) CLI 준비 | `(cd tools/workflow && ./gradlew installDist)` |
| 전체 도구 테스트와 JVM 포맷 적용 및 빌드 | `./lyghtkit verify` |

Bash, Git, JDK 25, 24, 17, Python 3을 사용합니다. PR은 GitHub CLI 인증이 필요합니다.

## Guidebook 설치

Linux x64와 Windows x64에서 최신 정식 릴리스의 GraalVM 실행 파일 하나를 설치합니다. 서버와 Hook에 별도 Java나 Python 설치가 필요하지 않습니다. 저장소 작업에는 Git을 사용합니다.

Linux에서 실행합니다.

```sh
curl -fsSL https://tool.jeongrae.me/guidebook/ | sh
```

Windows PowerShell 7에서 실행합니다.

```powershell
curl.exe -fsSL https://tool.jeongrae.me/guidebook/pwsh | pwsh
```

설치기는 SHA-256을 대조하고 사용자 홈의 `.local/bin`에 실행 파일을 저장합니다. 업데이트할 때는 실행 중인 Guidebook 서버를 종료하고 같은 명령을 실행합니다. Linux에서는 이 디렉터리를 PATH에 추가합니다. Windows에서는 새 터미널을 엽니다.

사용할 Git 저장소에서 다음 명령을 실행합니다.

```sh
guidebook --version
guidebook --help
guidebook hook install
```

Codex의 `/hooks`에서 SessionStart와 PostToolUse Hook을 확인하고 신뢰합니다. 기존 사용자는 저장소마다 등록 명령을 다시 실행합니다. 세션을 시작하거나 재개할 때 Guidebook 서버가 자동으로 시작합니다. 등록을 해제하려면 `guidebook hook uninstall`을 실행합니다.

## Workflow와 cdx 설치

Linux x64에서 실행합니다.

```sh
curl -fsSL https://tool.jeongrae.me/workflow/ | sh
curl -fsSL https://tool.jeongrae.me/cdx/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

Windows x64에서는 PowerShell 7에서 실행하고 새 터미널을 엽니다.

```powershell
curl.exe -fsSL https://tool.jeongrae.me/workflow/pwsh | pwsh
curl.exe -fsSL https://tool.jeongrae.me/cdx/pwsh | pwsh
```

[Workflow](tools/workflow/README.md)는 Git과 GitHub CLI를 사용합니다.
[cdx](tools/cdx/README.md)로 계정을 전환하려면 Codex CLI가 필요합니다.

## cam 설치

첫 릴리스와 설치기 배포가 끝나면 다음 명령으로 [cam](tools/cam/README.md)을 설치할 수 있습니다.
Python 3.11 이상과 Codex CLI가 필요합니다.

Linux에서 실행합니다.

```sh
curl -fsSL https://tool.jeongrae.me/cam/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

Windows에서는 PowerShell 7에서 실행하고 새 터미널을 엽니다.

```powershell
curl.exe -fsSL https://tool.jeongrae.me/cam/pwsh | pwsh
```

`cam --version`으로 설치를 확인합니다. `cam add`로 현재 계정을 등록한 뒤
`cam run <이름>`으로 공유 데몬 없이 실행합니다.

## 변경 게시

작업 브랜치에서 변경을 먼저 커밋합니다. 아래 명령 중 하나를 실행합니다.

```bash
./lyghtkit publish
./lyghtkit publish open --title '변경 제목' --body-file /tmp/pr.md
./lyghtkit publish update
```

첫 명령은 현재 브랜치를 origin에 푸시합니다. 나머지는 Workflow로 초안 PR을 만들거나 갱신합니다.
직접 `git push`를 실행하면 로컬 검증을 건너뜁니다.

게시할 때 origin/develop과 HEAD의 공통 조상을 구합니다. 그 뒤 바뀐 도구의 `test.sh`를 실행합니다. 변경된 JVM 도구에는
`spotlessApply`와 테스트를 실행합니다. 테스트가 통과하고 포맷 변경이 있으면
`[Lint] 코드 포멧팅 적용` 커밋을 추가합니다. 실패하면 푸시를 중단합니다.
포맷 변경은 인덱스에 남으므로 확인하고 커밋한 뒤 다시 실행합니다.

## 도구 추가

`tools/<이름>/`에 소스, 테스트, 실행 파일과 사용법을 함께 둡니다.
`lyghtkit`은 하위 디렉터리를 자동으로 찾습니다. 셸 테스트는 실행 가능한 `test.sh`에 둡니다. 설치 기능은 실행 가능한
`install.sh`로 제공하고 JVM 도구는 자체 Gradle Wrapper로 검증합니다.
독립 라이브러리는 `libraries/`에 둡니다. `shared/gradle/`에는 두 Spring 템플릿에 공통으로 들어가는 Wrapper와 설정을 둡니다.
각 Gradle 프로젝트는 자체 Wrapper와 설정을 사용합니다.

## 네이티브 릴리스

도구 버전과 `scripts/installers.mjs`의 버전을 맞춥니다. `guidebook-v*`, `workflow-v*`, `cdx-v*` 태그를 푸시하면
GitHub Actions가 해당 도구의 Linux와 Windows 실행 파일을 검증하고 SHA-256 체크섬과 함께 초안 릴리스에 첨부합니다.
본문은 도구 디렉터리의 `RELEASE.md`를 사용합니다.

## cam 릴리스

`tools/cam/cam.py`와 `scripts/installers.mjs`의 버전을 맞춥니다.
병합된 커밋에 `cam-v<버전>` 태그를 붙여 푸시합니다. 첫 태그는 `cam-v0.1.0`입니다.
[cam 워크플로](.github/workflows/cam.yml)는 태그와 버전이 일치하면 Linux와 Windows에서
같은 스크립트의 설치를 검증합니다. 두 환경에서 모두 통과하면 `cam.py`와
`cam.py.sha256`을 초안 릴리스에 첨부합니다. 본문은 [릴리스 문서](tools/cam/RELEASE.md)를 사용합니다.

## 설치기 배포

릴리스를 공개한 뒤 루트에서 `npx wrangler deploy`로 설치기를 배포합니다.
`tool.jeongrae.me/<도구>/`와 `/sh`는 셸 설치기를, `/pwsh`는 PowerShell 설치기를 제공합니다.
