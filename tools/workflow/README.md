# Workflow CLI

Workflow는 변경 작업(Change)별로 Git 작업 트리를 열고 GitHub PR(Pull Request) 게시부터 병합 후 정리까지 관리합니다.

## 설치

Git과 GitHub CLI(Command line interface)가 필요합니다.

```sh
# Linux x64에서 sh와 curl, GNU coreutils를 준비합니다.
curl -fsSL https://tool.jeongrae.me/workflow/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

```powershell
# Windows x64에서 PowerShell 7과 curl.exe로 설치한 뒤 새 터미널을 엽니다.
curl.exe -fsSL https://tool.jeongrae.me/workflow/pwsh | pwsh
```

## 명령 자동완성

Bash에서 자동완성을 켜려면 아래 줄을 `~/.bashrc`에 추가한 뒤 새 터미널을 엽니다.

```bash
source <(workflow completion bash)
```

`workflow change ` 뒤에서 Tab을 누르면 `ready`와 `keep`, `drop`, `finish`, `id`가 후보로 표시됩니다.

## 작업 공간 열기

기본 작업 트리를 [병합 대상 브랜치](#프로젝트-설정)에 두고 저장소 루트에서 시작합니다.
`C-101`과 `G-10`을 지정한 Change ID와 Goal ID로 바꿉니다.

```sh
# GitHub 계정과 원격 저장소를 확인합니다.
gh auth status
git remote -v

cd "$(workflow space open C-101 --goal G-10)"
workflow space list
```

```sh
# Change ID가 없으면 저장소 루트에서 한 번 발급받아 작업 공간을 엽니다. 출력된 경로로 이동합니다.
id=$(workflow change id) && workflow space open "$id" --goal G-10
```

같은 저장소의 작업 트리는 번호를 공유합니다. 별도 복제본이나 로컬 기록을 지운 환경에서는 번호가 중복될 수 있습니다.

## 초안 PR 게시와 리뷰 확인

```sh
# 작업 공간에서 변경 사항을 검증하고 커밋한 뒤 PR 본문을 /tmp/pr.md에 작성합니다.
# 제목과 파일 경로를 작업에 맞게 바꿉니다.
workflow review open --title '검색 결과 캐싱 추가' --body-file /tmp/pr.md
workflow review show
```

```sh
# 기본 작업 트리나 .worktree에서는 Change ID를 지정합니다.
workflow review show C-101
```

참고: [명령과 옵션](https://github.com/Jeong-Rae/LyghtKit/blob/develop/.agents/skills/workflow/references/cli.md),
[작업 절차](https://github.com/Jeong-Rae/LyghtKit/blob/develop/.agents/skills/workflow/SKILL.md)

## 프로젝트 설정

기본 작업 트리 루트의 `.workflow.toml`에 병합 대상과 ID 접두사, 종료 검증 명령을 지정합니다.

```toml
target = "develop"

[change]
# 기본값은 "C-"입니다. 구분자도 포함합니다.
prefix = "lk-"

[finish]
# 실행 파일과 인자를 하나씩 지정합니다.
command = ["make", "verify"]
```

설정 파일은 기본 작업 트리와 현재 작업 트리 순으로 찾습니다. 파일에 문자열 `target`이 없거나 문법이 잘못되면 실행을 중단합니다.
파일이 없으면 Git 로컬 설정 `workflow.target`을 사용합니다. 기본값은 `main`입니다.

```sh
# 저장소 루트에서 develop을 병합 대상 브랜치로 바꿉니다.
git config --local workflow.target develop
```

## 병합 후 정리 재시도

병합 대상 브랜치를 동기화한 뒤 기본 작업 트리 루트에서 종료 검증을 실행합니다.
검증에 실패하면 작업 공간이 남습니다. 수정한 파일이나 Git이 무시하지 않는 새 파일이 있어도 정리를 중단합니다.
Git이 무시하는 빌드 결과와 의존성 폴더는 삭제합니다.

```sh
# 검증 오류를 해결했거나 작업 트리 폴더만 남았다면 기본 작업 트리에서 재시도합니다.
# C-101을 정리할 Change ID로 바꿉니다.
workflow change finish C-101
```

## 네이티브 빌드

```sh
# GraalVM 25와 C 컴파일러를 준비하고 LyghtKit 저장소 루트에서 시작합니다.
cd tools/workflow
# build/native에 실행 파일을 생성합니다.
./gradlew nativeCompile
# Linux에서 실행 파일을 검증합니다.
./gradlew nativeTest
```

## 진행 로그

명령 결과는 표준 출력에, 진행 상황과 오류는 표준 오류에 기록합니다.
외부 명령이 실패하면 실행한 명령과 종료 코드를 확인할 수 있습니다.

`finish.command`의 실행 파일과 인자는 로그에 남습니다. 비밀값은 인자에 넣지 말고 환경 변수로 전달합니다.

`NO_COLOR=1`이나 `TERM=dumb`을 설정하거나 표준 오류를 파일이나 파이프로 보내면 색상과 애니메이션 없이 시간순으로 기록합니다.
