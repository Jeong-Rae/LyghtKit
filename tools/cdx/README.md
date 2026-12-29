# cdx

cdx는 저장한 인증 파일로 Codex 계정을 전환하고 Codex 데몬을 다시 시작합니다.

## 설치

실행하려면 Codex CLI(Command line interface)가 필요합니다.

```sh
# Linux x64에서 sh와 curl, GNU coreutils를 준비합니다.
curl -fsSL https://tool.jeongrae.me/cdx/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

```powershell
# Windows x64에서 PowerShell 7과 curl.exe로 설치한 뒤 새 터미널을 엽니다.
curl.exe -fsSL https://tool.jeongrae.me/cdx/pwsh | pwsh
```

## 계정 전환

`CODEX_HOME`(기본값 `~/.codex`)에 계정별 인증 파일을 `key.*.json` 형식으로 준비합니다.
계정을 선택하면 cdx가 해당 파일로 같은 디렉터리의 `auth.json`을 교체합니다.

```sh
# 계정 번호를 입력합니다. Enter만 누르면 취소합니다.
cdx switch
```
