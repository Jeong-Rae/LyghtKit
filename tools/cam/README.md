# cam

cam은 Codex 계정별 인증 파일과 설정을 저장합니다. 등록한 계정으로 전환하거나 여러 계정을 동시에 실행할 수 있습니다.

Python 3.11 이상과 Codex CLI(Command line interface)가 필요합니다.

## 릴리스 설치

첫 [릴리스](RELEASE.md)와 설치기 배포가 끝나면 설치할 수 있습니다.

```sh
# Linux
curl -fsSL https://tool.jeongrae.me/cam/ | sh
export PATH="$HOME/.local/bin:$PATH"
cam --version
```

```powershell
# Windows PowerShell 7
curl.exe -fsSL https://tool.jeongrae.me/cam/pwsh | pwsh
```

```powershell
# Windows에서 새 터미널을 열고 설치를 확인합니다.
cam --version
```

## 계정 등록과 전환

`CODEX_HOME`의 기본값은 `~/.codex`입니다. 등록하면 `auth.json`과 `config.toml`을
`$CODEX_HOME/cam/accounts/<이름>`에 저장하고 기본 홈에서 `auth.json`을 제거합니다.
등록을 마치면 바로 다른 계정으로 로그인할 수 있습니다. 다시 로그인한 계정을 기존 이름으로 등록하면 저장된 인증 정보가 갱신됩니다.

```sh
# 로그인하고 계정 이름을 입력합니다. 계정마다 두 명령을 반복합니다.
codex login
cam add

# 활성 계정에는 별표(*)가 표시됩니다.
cam list

# 전환할 계정 번호를 입력합니다. Enter만 누르면 취소합니다.
cam switch
```

전환하면 선택한 계정의 두 파일을 기본 홈에 복원합니다. 활성 계정이 있으면 먼저 그 계정의 파일을 저장합니다.
Codex 데몬 재시작에 실패해도 전환한 파일은 유지됩니다. 강제 종료 후에는 두 파일이 같은 계정의 것인지 확인합니다.

## 두 계정으로 동시에 실행하기

`--no-daemon`을 지원하는 Codex CLI가 필요합니다.
`alpha`와 `beta`를 등록한 계정 이름으로 바꿉니다.

```sh
# 첫 번째 터미널
cam run alpha
```

```sh
# 두 번째 터미널
cam run beta
```

활성 계정은 기본 홈을 사용합니다. 다른 계정은 `cam/accounts/<이름>`에 인증 파일과 기록을 저장하며 기본 홈의 스킬과 기록을 복사하지 않습니다.
각 세션은 파일로 인증하며 `OPENAI_API_KEY`와 `CODEX_API_KEY`를 전달받지 않습니다.

실행 중인 계정은 다른 cam에서 다시 실행하거나 전환 대상으로 선택할 수 없습니다. 외부 로그인이나 인증 파일 덮어쓰기를 피합니다.
공유 데몬이 필요한 [agent-env 할당량 보호 훅](../agent-env/README.md)은 이 모드에서 프롬프트나 도구 호출을 차단할 수 있습니다.

## 소스에서 직접 실행하기

별도 빌드나 패키지 설치 없이 저장소 루트에서 실행합니다.

```sh
# Codex에 로그인한 뒤 계정마다 등록합니다.
python3 tools/cam/cam.py add
python3 tools/cam/cam.py list
python3 tools/cam/cam.py switch
```

```sh
# 공유 데몬 없이 실행하려면 alpha를 등록한 계정 이름으로 바꿉니다.
python3 tools/cam/cam.py run alpha
```
