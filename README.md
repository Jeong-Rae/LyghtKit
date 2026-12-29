# LyghtKit

LyghtKit은 AI 에이전트와 함께 작업하기 좋은 환경을 만드는 개인용 개발 도구 모음입니다.

| 도구 | 기능 |
| --- | --- |
| [agent-env](tools/agent-env/README.md) | Codex에 RTK와 ZG 검색 지침을 설정하고 할당량이 부족할 때 작업 차단 |
| [Agent Guidebook](tools/agent-guidebook/README.md) | Codex가 수정한 파일에 맞는 지침 전달 |
| [cam](tools/cam/README.md) | Codex 계정별 설정 저장과 여러 계정 동시 실행 |
| [cdx](tools/cdx/README.md) | Codex 계정 전환과 데몬 재시작 |
| [Workflow](tools/workflow/README.md) | Git 작업 트리와 GitHub PR(Pull Request) 게시, 리뷰, 병합 후 정리 관리 |
| [Spring Initialize](tools/spring-initialize/README.md) | Kotlin 기반 Spring 프로젝트 생성 |
| [Declarative REST Docs](libraries/rest-docs/README.md) | Spring MVC 테스트에서 API 문서 생성 |
| [Task Graph](scripts/clickup/task-graph/README.md) | 작업 카드 등록과 의존 관계 검증 |
| [ClickUp 동기화](scripts/clickup/README.md) | 작업 카드 변경 사항을 ClickUp에 반영 |

## 도구 확인과 환경 설치, 전체 검증

개발에는 Bash와 Git, JDK 25/24/17, Python 3을 사용합니다. 모든 명령은 저장소 루트에서 실행합니다.

```bash
# 사용 가능한 도구를 확인합니다.
./lyghtkit list
```

```bash
# 목록에 agent-env가 있으면 Codex 작업 환경을 설치합니다.
./lyghtkit install agent-env
```

```bash
# 전체 도구를 테스트하고 JVM 도구의 코드 서식을 적용한 뒤 빌드합니다.
./lyghtkit verify
```

## 변경 게시

작업 브랜치에서 변경 사항을 커밋한 뒤 목적에 맞는 명령 하나를 선택합니다.
PR을 만들거나 갱신하려면 GitHub CLI 인증이 필요합니다.

```bash
# 현재 브랜치를 origin에 푸시합니다.
./lyghtkit publish
```

```bash
# 초안 PR의 제목과 본문 파일 경로를 바꿉니다.
./lyghtkit publish open --title '변경 제목' --body-file /tmp/pr.md
```

```bash
# 기존 PR을 갱신합니다.
./lyghtkit publish update
```

변경된 도구가 검증을 통과하면 서식 변경을 자동으로 커밋하고 푸시합니다.
검증에 실패하면 푸시를 중단합니다. Git 인덱스에 남은 서식 변경을 확인하고 커밋한 뒤 다시 게시합니다.
Git으로 직접 푸시하면 로컬 검증을 건너뜁니다.

## 설치기 배포

도구 버전을 `scripts/installers.mjs`와 맞추고 도구별 `RELEASE.md`에 릴리스 본문을 작성합니다.

### Guidebook과 Workflow, cdx

`guidebook-v*`와 `workflow-v*`, `cdx-v*` 중 해당 태그를 푸시하면 GitHub Actions가 Linux와 Windows 실행 파일을 초안 릴리스에 첨부합니다.

### cam

`tools/cam/cam.py`의 버전을 확인하고 병합된 커밋에 `cam-v<버전>` 태그를 붙여 푸시합니다.
첫 태그는 `cam-v0.1.0`입니다.

[cam 워크플로](.github/workflows/cam.yml)가 태그와 버전의 일치 여부를 확인하고 Linux와 Windows에서 설치를 검증합니다.
두 환경에서 모두 통과하면 초안 릴리스에서 [릴리스 본문](tools/cam/RELEASE.md)과 `cam.py`, `cam.py.sha256`을 확인합니다.

### 릴리스 공개 후 배포

```bash
# 릴리스를 공개한 뒤 저장소 루트에서 설치기를 배포합니다.
npx wrangler deploy
```
