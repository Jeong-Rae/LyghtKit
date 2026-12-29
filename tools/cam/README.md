# cam

Node.js 24에서 저장소 루트를 기준으로 실행합니다. 별도 빌드나 패키지 설치는 필요 없습니다.

```sh
node tools/cam/cam.ts add
node tools/cam/cam.ts list
node tools/cam/cam.ts switch
```

1. Codex에 로그인한 후 `add`로 현재 계정에 이름을 붙입니다. 사용할 계정마다 반복합니다.
2. `list`에서 활성 계정에 붙은 `*`를 확인합니다.
3. `switch`에서 전환할 번호를 입력합니다. Enter만 누르면 취소합니다.

`CODEX_HOME`의 기본값은 `~/.codex`입니다. cam은 `auth.json`의
`tokens.account_id`로 계정을 구분합니다. 같은 ID는 중복 등록할 수 없습니다.
`cam/accounts/<이름>`에 인증 파일과 `config.toml` 원본이 저장되므로
이 디렉터리에 다른 사용자가 접근하지 못하도록 관리합니다.

전환 직전에 활성 계정의 두 파일을 다시 저장합니다. 대상 파일을 복원한 뒤
PATH에 있는 `codex app-server daemon restart`를 실행합니다.
재시작에 실패해도 전환한 파일은 유지됩니다.

cam은 실행 중인 다른 cam의 파일 변경을 막습니다. Codex 자체의 파일 갱신은
막지 못합니다. 두 파일을 각각 교체하므로 강제 종료 후에는 두 파일이 같은
계정의 것인지 확인합니다. `cam/.lock`이 남았다면 실행 중인 cam이 없는지
확인한 뒤 빈 잠금 디렉터리를 삭제합니다.

테스트는 `tools/cam/test.sh`로 실행합니다. 임시 디렉터리와 모의 Codex를 사용합니다.
[TOML 파서 갱신 방법](vendor/smol-toml/README.md)을 참고하세요.
