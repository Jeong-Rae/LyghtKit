## 설치

**Linux x64**

```sh
curl -fsSL https://tool.jeongrae.me/guidebook/ | sh
export PATH="$HOME/.local/bin:$PATH"
```

**Windows x64**

```powershell
curl.exe -fsSL https://tool.jeongrae.me/guidebook/pwsh | pwsh
```

Windows에서는 새 터미널을 엽니다.

사용할 Git 저장소마다 다음 명령을 실행하고 Codex의 `/hooks`에서 `SessionStart`와 `PostToolUse`를 신뢰합니다.

```sh
guidebook hook install
```

## 의존성

| 환경 | 설치 | 실행 |
| --- | --- | --- |
| Linux x64 | sh, curl, GNU coreutils | Git, Codex |
| Windows x64 | PowerShell 7, curl.exe | Git, Codex |
