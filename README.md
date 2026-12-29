# LyghtKit

LyghtKit은 AI 에이전트와 함께 작업하기 좋은 환경을 만드는 개인용 개발 도구 모음입니다.

## 도구 설치

- [Guidebook](tools/agent-guidebook/README.md)은 Codex가 변경한 파일에 맞는 지침을 제공합니다.
- [Workflow](tools/workflow/README.md)는 Git 작업 공간과 GitHub PR을 관리합니다.
- [cdx](tools/cdx/README.md)는 Codex CLI 계정을 전환합니다.

### Linux x64

```sh
# 필요한 도구만 설치합니다. Guidebook을 업데이트할 때는 서버를 먼저 종료합니다.
curl -fsSL https://tool.jeongrae.me/guidebook/ | sh
curl -fsSL https://tool.jeongrae.me/workflow/ | sh
curl -fsSL https://tool.jeongrae.me/cdx/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

### Windows x64

```powershell
# PowerShell 7에서 필요한 도구를 설치한 뒤 새 터미널을 엽니다.
curl.exe -fsSL https://tool.jeongrae.me/guidebook/pwsh | pwsh
curl.exe -fsSL https://tool.jeongrae.me/workflow/pwsh | pwsh
curl.exe -fsSL https://tool.jeongrae.me/cdx/pwsh | pwsh
```

## 저장소에서 사용하기

[Spring 프로젝트 생성](tools/spring-initialize/README.md)과 [REST Docs](libraries/rest-docs/README.md)의 사용법은 각 도구 문서에서 확인할 수 있습니다.

```bash
# LyghtKit 루트에서 도구 목록을 확인합니다.
./lyghtkit list

# Spring 단일 모듈 프로젝트를 생성합니다.
./lyghtkit initialize single hello-app io.example

# Codex에 RTK와 ZG를 등록합니다.
./lyghtkit install agent-env
```

## 개발 및 검증

```bash
# Bash, Git, JDK 25·24·17, Python 3이 필요합니다.
# LyghtKit 루트에서 개발용 앱을 준비합니다.
(cd tools/agent-guidebook && ./gradlew installDist)
(cd tools/workflow && ./gradlew installDist)

# REST Docs만 검증합니다.
(
  cd libraries/rest-docs || exit 1
  ./gradlew spotlessApply
  ./gradlew test
  ./gradlew build
)

# 전체 도구를 검증합니다.
./lyghtkit verify
```

## 변경 게시

```bash
# GitHub CLI에 로그인한 뒤 작업 브랜치에서 변경을 커밋합니다.
gh auth status

# 검증 후 초안 PR을 엽니다.
./lyghtkit publish open --title '변경 제목' --body-file /tmp/pr.md

# 후속 변경을 커밋한 뒤 같은 PR을 갱신합니다.
./lyghtkit publish update
```

```bash
# PR 없이 브랜치만 게시할 때 사용합니다.
./lyghtkit publish
```

## 네이티브 릴리스

```bash
# 도구와 scripts/installers.mjs의 버전을 맞추고 RELEASE.md를 갱신한 뒤 커밋합니다.
# 도구 이름과 버전을 지정해 초안 릴리스를 만듭니다.
tool=guidebook  # workflow 또는 cdx
read -r -p '릴리스 버전 입력 ' version
git tag "$tool-v$version"
git push origin "$tool-v$version"

# GitHub에서 릴리스를 공개한 뒤 설치기를 배포합니다.
npx wrangler deploy
```
