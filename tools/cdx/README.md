# cdx

## 설치

**Linux x64**

```sh
curl -fsSL https://tool.jeongrae.me/cdx/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

**Windows x64**

```powershell
curl.exe -fsSL https://tool.jeongrae.me/cdx/pwsh | pwsh
```

Windows에서는 새 터미널을 엽니다.

## 의존성

| 환경 | 설치 | 실행 |
| --- | --- | --- |
| Linux x64 | sh, curl, GNU coreutils | Codex CLI |
| Windows x64 | PowerShell 7, curl.exe | Codex CLI |

## 계정 전환

터미널에서 `cdx switch`를 실행하고 계정 번호를 선택합니다. Enter를 누르면 취소합니다.
cdx는 `CODEX_HOME`(기본값 `~/.codex`)에서 `key.*.json`을 읽고 선택한 파일로 `auth.json`을 교체한 뒤 Codex 데몬을 다시 시작합니다.
