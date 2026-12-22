param([string]$Assets)
$ErrorActionPreference = 'Stop'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted') { throw 'Use a disposable GitHub runner' }
$env:GUIDEBOOK_ASSETS = (Resolve-Path $Assets).Path
function Invoke-RestMethod($url) { Get-Content (Join-Path $env:GUIDEBOOK_ASSETS (Split-Path $url -Leaf)) -Raw }
function Invoke-WebRequest($url, $OutFile) { Copy-Item (Join-Path $env:GUIDEBOOK_ASSETS (Split-Path $url -Leaf)) $OutFile }
& ./install.ps1
$exe = Join-Path $HOME '.local/bin/guidebook.exe'
if ((Get-FileHash $exe).Hash -ne (Get-FileHash "$Assets/guidebook-windows-x64.exe").Hash) { throw 'Binary mismatch' }
$expected = (Get-Content tools/agent-guidebook/src/main/resources/guidebook.version -Raw).Trim()
if ((& $exe --version) -ne "guidebook $expected") { throw 'Incorrect version' }
$usage = & $exe --help | Out-String
if ($usage -notmatch 'hook install' -or $usage -notmatch 'dev --help' -or $usage -match 'research|snapshot|notify|session-start') { throw $usage }
$repo = Join-Path $env:RUNNER_TEMP 'guidebook-test'
git init --quiet $repo
Push-Location $repo
try {
    & $exe hook install
    if ($LASTEXITCODE) { throw 'Hook registration failed' }
    & $exe hook uninstall
    if ($LASTEXITCODE) { throw 'Hook removal failed' }
} finally {
    Pop-Location
}

& $exe session-start
if ($LASTEXITCODE) { Get-Content $HOME/.cache/agent-guidebook/server.log -ErrorAction SilentlyContinue; throw 'Background server failed' }
'{"hook_event_name":"PostToolUse","tool_name":"Read"}' | & $exe post-tool-use
if ($LASTEXITCODE) { throw 'Hook request failed' }
