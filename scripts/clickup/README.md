# ClickUp 동기화

ClickUp 동기화 도구는 `tasks/*.json`의 [작업 카드](task-graph/README.md)를 ClickUp에 반영합니다.
Node.js를 준비하고 저장소 루트에서 시작합니다.

## 설정과 미리 보기

```sh
# 이미 있는 파일은 복사를 건너뜁니다.
mkdir -p config
cp -n scripts/clickup/task-sync.config.example.json config/task-sync.config.json
cp -n config/.env.example config/.env.local

# config/task-sync.config.json에 ClickUp 대상을 지정합니다.
# config/.env.local에 CLICKUP_TOKEN을 입력합니다. 셸에 설정한 값이 우선합니다.
# 설정을 저장한 뒤 변경 예정 사항만 확인합니다.
node scripts/clickup/sync-task-graph.mjs sync --dry
```

## ClickUp에 반영

```sh
# 동기화에 성공하면 ClickUp에서 결과를 확인할 URL만 출력합니다.
node scripts/clickup/sync-task-graph.mjs sync
```
