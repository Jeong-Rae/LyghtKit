## 설치

**Linux x64**

```sh
curl -fsSL https://tool.jeongrae.me/workflow/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

**Windows x64**

```powershell
curl.exe -fsSL https://tool.jeongrae.me/workflow/pwsh | pwsh
```

Windows에서는 새 터미널을 엽니다.

## 의존성

| 환경 | 설치 | 실행 |
| --- | --- | --- |
| Linux x64 | sh, curl, GNU coreutils | Git, GitHub CLI (`gh`) |
| Windows x64 | PowerShell 7, curl.exe | Git, GitHub CLI (`gh`) |
