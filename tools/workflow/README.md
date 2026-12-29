# Workflow CLI

## 설치

**Linux x64**

```sh
curl -fsSL https://tool.jeongrae.me/workflow/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

**Windows x64**

```powershell
curl.exe -fsSL https://tool.jeongrae.me/workflow/pwsh | pwsh
```

Windows에서는 새 터미널을 엽니다.

## 의존성

| 환경 | 설치 | 실행 |
| --- | --- | --- |
| Linux x64 | sh, curl, GNU coreutils | Git, GitHub CLI (`gh`) |
| Windows x64 | PowerShell 7, curl.exe | Git, GitHub CLI (`gh`) |

GitHub 계정과 저장소를 `gh auth status`와 `git remote -v`로 확인합니다.
기본 Worktree는 병합 대상 브랜치에 둡니다. `change finish`에는 프로젝트에서 지정한 검증 도구가 필요합니다.

## 네이티브 빌드

GraalVM 25와 C 컴파일러를 준비합니다. `tools/workflow`에서 `./gradlew nativeCompile`을 실행하면
`build/native`에 실행 파일이 생성됩니다. Linux에서는 `./gradlew nativeTest`로 실행 파일을 검증합니다.

## 첫 Change

```sh
cd "$(workflow space open C-101 --goal G-10)"
workflow space list
```

코드를 작성하고 검증한 뒤 커밋합니다. PR 설명을 파일에 작성하고 다음 명령을 실행합니다.

```sh
workflow review open --title '검색 결과 캐싱 추가' --body-file /tmp/pr.md
workflow review show
```

기본 작업 트리와 `.worktree`에서도 `workflow review show C-101`처럼 리뷰 명령에 Change ID를 지정할 수 있습니다.
ID를 생략하면 현재 작업 공간을 사용합니다. `workflow space list`는 진행 로그 없이 목록만 출력합니다.

[명령과 옵션](https://github.com/Jeong-Rae/LyghtKit/blob/develop/.agents/skills/workflow/references/cli.md),
[작업 절차](https://github.com/Jeong-Rae/LyghtKit/blob/develop/.agents/skills/workflow/SKILL.md)를 참고하세요.

## 구현 구조

picocli가 인자 검증과 명령별 도움말을 담당합니다. `Main`은 검증한 명령을 해당 Usecase에 전달합니다. `space`, `review`, `change`는
각 명령의 실행 순서를 관리합니다. `domain/Change`가 브랜치 관계와 상태를 관리하고
`infra`가 Git, GitHub 및 로컬 기록에 접근합니다.

GitHub PR 응답은 Gson으로 `PullRequest` 레코드에 매핑합니다. JSON으로 읽는
레코드를 변경할 때는 GraalVM의 `reachability-metadata.json`도 확인합니다.

## 인수 테스트

`test`는 Gradle이 설치한 JVM 실행 파일을, `nativeTest`는 GraalVM으로 빌드한
바이너리를 별도 프로세스로 실행합니다. 두 작업 모두 같은 시나리오를 사용합니다.

개발자는 작업 공간을 열고 PR을 게시합니다. 리뷰어는 댓글을 작성하고 관리자는
승인과 CI 상태를 확인한 뒤 Change를 종료합니다. 각 Actor는 작업 디렉터리에서
CLI를 실행하고 종료 코드, 출력, 파일과 Git 이력으로 결과를 확인합니다.

Git 저장소와 원격 저장소는 임시 디렉터리에 만듭니다. GitHub의 응답과 병합은
테스트용 `gh`가 모사합니다. 실제 GitHub 계정 권한과 네트워크는 검증하지 않습니다.

## 프로젝트 설정

기본 Worktree 루트의 `.workflow.toml`에 병합 대상 브랜치와 Change ID 접두사, 종료 검증 명령을 지정합니다.

```toml
target = "develop"

[change]
prefix = "lk-"

[finish]
command = ["make", "verify"]
```

기본 Worktree에 파일이 없으면 현재 Worktree의 파일을 읽습니다. 두 곳 모두 파일이 없으면 Git 로컬 설정 `workflow.target`을 사용하고, 이 값도 없으면 `main`을 사용합니다. 파일에 문자열 `target`이 없거나 TOML 문법이 잘못되면 실행을 중단합니다.

`change finish`는 기본 Worktree의 `finish.command`를 병합 전에 확인합니다. 배열의 첫 문자열에는 실행 파일을 지정하고 이후 문자열에는 인자를 하나씩 지정합니다. 저장소에서 여러 도구를 사용하면 Make 대상이나 스크립트에 실행 순서를 정의합니다.

Workflow는 병합 대상 브랜치를 동기화한 뒤 기본 Worktree 루트에서 이 명령을 실행합니다. 명령이 실패하면 작업 공간을 보존합니다. 실패 원인을 해결한 뒤 같은 Change에 `finish`를 다시 실행하면 검증과 정리를 이어갑니다.

Git이 작업 트리 등록만 해제하고 폴더를 남겼다면 기본 작업 트리에서 `workflow change finish C-101`을 다시 실행합니다.
Workflow는 남은 파일을 게시한 로컬 커밋과 비교합니다. 수정한 파일이나 Git이 무시하지 않는 새 파일이 있으면 정리를 중단합니다.
Git이 무시하는 빌드 결과와 의존성 폴더는 함께 삭제합니다.

기존 `.workflow.properties`는 읽지 않습니다. 전환 시 CLI도 함께 업데이트하세요. 이전 CLI를 함께 사용하는 동안에는 `git config --local workflow.target develop`으로 같은 대상을 지정할 수 있습니다.

## Change ID 발급

사용자가 ID를 지정하지 않았다면 각 에이전트가 다음 명령으로 번호를 한 번 발급받아 사용합니다.

```sh
id=$(workflow change id) && workflow space open "$id" --goal workflow
```

`change id`는 새 ID 한 줄만 출력합니다. 작업 공간은 `space open`으로 만듭니다.
`change.prefix`의 기본값은 `C-`입니다. 접두사는 영문자나 숫자로 시작하며 영문자, 숫자, 밑줄, 하이픈을 쓸 수 있습니다. 구분자도 접두사에 포함합니다.

같은 저장소의 Worktree는 Git 공통 디렉터리의 `workflow/<접두사>.sequence`를 공유합니다.
번호는 1부터 시작합니다. 마지막 발급 번호와 같은 접두사로 관리 중인 Change의 최대 번호 중 큰 값에 1을 더합니다.
사용하지 않은 번호는 건너뜁니다. 별도 클론이나 로컬 기록을 지운 환경에서는 번호가 중복될 수 있습니다.

## 진행 로그

명령 결과는 표준 출력에, 진행 상황과 오류는 표준 오류에 기록합니다.
`space list`는 목록만 출력합니다. `change finish`에서는 PR 병합 조건과 병합 결과를
확인한 뒤 브랜치를 동기화합니다. 종료 검증을 시작할 때는 `finish.command`에 지정한
실행 파일과 인자를 함께 표시합니다.

터미널에서는 현재 단계의 `[진행]` 태그를 단계가 끝나면 `[완료]`로 바꿉니다.
작업이 중단되면 해당 단계와 전체 명령에 `[실패]`를 표시합니다. 외부 명령의
출력은 그대로 남기고 그 아래에서 진행 상황을 갱신합니다. 긴 진행 문구는
터미널 너비에 맞춰 한 줄만 보여 주고 단계가 끝나면 전체 문구를 표시합니다.

```text
[14:02:02] [완료] PR #114 CI 결과 확인
[14:02:06] [완료] PR #114 스쿼시 병합
[14:02:07] [완료] PR #114 병합 결과 확인
[14:02:08] [완료] develop 브랜치 동기화
[14:02:08] [시작] 종료 검증 bash scripts/verify-workflow.sh
```

외부 명령이 실패해 작업이 중단되면 실행한 명령과 종료 코드를 표시합니다.
프로세스를 시작하지 못하면 운영체제가 반환한 오류를 표시합니다.
명령을 표시할 때 GitHub PR 제목과 본문, 댓글 내용은 가립니다.
검증 명령의 인자는 로그에 남으므로 비밀값은 환경 변수로 전달하세요.

터미널에서는 시작과 진행을 청록색, 완료를 초록색, 실패를 빨간색으로 표시합니다.
`NO_COLOR=1`이나 `TERM=dumb`을 설정하거나 표준 오류를 파일이나 파이프로 보내면
색상과 애니메이션을 끕니다. 이때는 기존 줄을 갱신하지 않고 시간순으로 기록합니다.
