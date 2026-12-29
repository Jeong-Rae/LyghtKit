## 설치

**Linux**

```sh
curl -fsSL https://tool.jeongrae.me/cam/ | sh
export PATH="$HOME/.local/bin:$PATH"
cam --version
```

**Windows**

```powershell
curl.exe -fsSL https://tool.jeongrae.me/cam/pwsh | pwsh
```

새 터미널에서 `cam --version`으로 설치를 확인합니다.

## 의존성

| 환경 | 설치 | 실행 |
| --- | --- | --- |
| Linux | sh, curl, GNU coreutils, Python 3.11 이상(`python3`) | Python 3.11 이상, Codex CLI |
| Windows | PowerShell 7, curl.exe, Python 3.11 이상(`python`) | Python 3.11 이상, Codex CLI |

`cam run`은 `--no-daemon`을 지원하는 Codex CLI가 필요합니다.
