# Recall 인수 테스트

Recall 인수 테스트는 실제 코드에서 Guidebook이 필요한 지침을 찾고 무관한 지침을 제외하는지 확인합니다.

## 사례 추가

정규식이 있는 운영 지침마다 검색해야 하는 사례와 검색하지 않아야 하는 사례를 각각 1건 이상 등록합니다. `match.any: []`인 지침에는 정규식을 추가할 때 사례도 등록합니다.

1. 이 문서 옆의 `sources/`에 검증할 구문별로 UTF-8 파일을 추가합니다. 확장자로 검색 언어를 구분합니다.
2. [출처 목록](SOURCES.md)에 원본 커밋과 파일, 행 범위, 필요한 저작권 고지를 기록합니다.
3. `expectations/`의 JSON 파일에 지침 ID와 `sources/` 기준 상대 경로를 적습니다.

```json
{
  "guidelineId": "split-flag-selected-behavior-into-functions-java",
  "mustMatch": ["MasterServer/BusinessException.java"],
  "mustNotMatch": ["MasterServer/InstanceIdAccessor.java"]
}
```

`mustMatch`에는 지침을 찾아야 하는 파일을, `mustNotMatch`에는 찾지 않아야 하는 파일을 적습니다. 개별 JSON 파일에서 한쪽 배열은 비워도 됩니다. 같은 경로를 양쪽에 넣을 수 없습니다.

기본 검색 대상은 `Jeong-Rae/MasterServer`입니다. 다른 저장소에서 검사하려면 JSON에 `"repository": "소유자/저장소"`를 추가합니다.

## 검증

```sh
# LyghtKit 루트에서 시작합니다.
cd tools/agent-guidebook
# 정규식만 검사한 결과와 저장소 및 언어 범위까지 적용한 검색 결과를 검증합니다.
./gradlew test --tests 'com.lyghtkit.agentguidebook.search.Recall*'
```

설정 오류가 발생하면 JSON 문법을 확인하고 등록한 지침과 파일이 실제로 있는지 확인합니다.
