# cam

[릴리스 설치 방법](RELEASE.md)에 따라 설치하면 아래 명령에서 `python3 tools/cam/cam.py`를
`cam`으로 줄여 실행할 수 있습니다.

소스에서 직접 실행하려면 Python 3.11 이상에서 저장소 루트를 기준으로 실행합니다. 별도 빌드나 패키지 설치는 필요 없습니다.

```sh
python3 tools/cam/cam.py add
python3 tools/cam/cam.py list
python3 tools/cam/cam.py switch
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
계정의 것인지 확인합니다. 운영체제는 cam 프로세스가 끝나면 파일 잠금을 해제합니다.

TOML 검증에는 Python 표준 라이브러리의 `tomllib`을 사용합니다.
테스트는 저장소 루트에서 `tools/cam/test.sh`로 실행합니다.

## 두 계정으로 동시에 실행하기

`add`로 등록한 계정 이름이 `alpha`와 `beta`라면 각각 다른 터미널에서 실행합니다.

```sh
python3 tools/cam/cam.py run alpha
```

```sh
python3 tools/cam/cam.py run beta
```

`run`은 `--no-daemon`을 지원하는 Codex CLI가 필요합니다. 공유 데몬을
재시작하지 않고 파일 인증을 사용합니다. 자식 프로세스에만 `CODEX_HOME`을
지정하고 `OPENAI_API_KEY`와 `CODEX_API_KEY`는 전달하지 않습니다.

- 활성 계정은 기본 홈에서 최신 인증 파일을 사용합니다.
- 다른 계정은 `cam/accounts/<이름>`을 홈으로 사용합니다. 갱신된 인증 파일과
  세션 기록은 그곳에 남습니다. 기본 홈의 스킬과 기록은 복사하지 않습니다.
- 실행 중인 계정은 다른 cam에서 다시 실행하거나 `switch`로 전환할 수 없습니다.
  cam 외부에서 로그인하거나 인증 파일을 덮어쓰지 마세요.

[agent-env의 할당량 보호 훅](../agent-env/README.md)은 공유 데몬이 필요합니다.
이 훅이 활성화된 환경에서는 프롬프트나 도구 호출이 차단될 수 있습니다.
