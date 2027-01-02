param([string]$Assets, [string]$Tool)
$ErrorActionPreference = 'Stop'
if ($env:RUNNER_ENVIRONMENT -ne 'github-hosted') { throw 'Use a disposable GitHub runner' }
$env:CLI_ASSETS = (Resolve-Path $Assets).Path
$mocks = @'
function Invoke-RestMethod($url) { Get-Content (Join-Path $env:CLI_ASSETS (Split-Path $url -Leaf)) -Raw }
function Invoke-WebRequest($url, $OutFile) { Copy-Item (Join-Path $env:CLI_ASSETS (Split-Path $url -Leaf)) $OutFile }
'@
& { $mocks; node scripts/render-installer.mjs $Tool pwsh } | pwsh -NoProfile
if ($LASTEXITCODE) { throw 'Installation failed' }
$exe = Join-Path $HOME ".local/bin/$Tool.exe"
if ($Tool -eq 'cam') {
    $exe = Join-Path $HOME '.local/bin/cam.cmd'
    $script = Join-Path $HOME '.local/bin/cam.py'
    if ((Get-FileHash $script).Hash -ne (Get-FileHash "$Assets/cam.py").Hash) { throw 'Script mismatch' }
    $env:CODEX_HOME = Join-Path $env:RUNNER_TEMP 'cam test'
    if ((& $exe list) -ne 'No accounts registered.') { throw 'cam list failed' }
} else {
    if ((Get-FileHash $exe).Hash -ne (Get-FileHash "$Assets/$Tool-windows-x64.exe").Hash) { throw 'Binary mismatch' }
}
$env:TOOL = $Tool
$expected = node --input-type=module -e 'import {versions} from "./scripts/installers.mjs"; console.log(versions[process.env.TOOL])'
if ((& $exe --version) -ne "$Tool $expected") { throw 'Incorrect version' }
$usage = & $exe --help | Out-String
if ($Tool -eq 'cam') { return }
if ($Tool -eq 'cdx') {
    if ($usage -notmatch 'cdx switch') { throw $usage }
    return
}
if ($Tool -eq 'workflow') {
    $repo = Join-Path $env:RUNNER_TEMP 'workflow test'
    git init --quiet -b main $repo
    Push-Location $repo
    try {
        if ((& $exe change id) -ne 'C-1') { throw 'Change ID failed' }
        & $exe space open CON --goal test
        if (!$LASTEXITCODE) { throw 'Reserved name accepted' }
        $global:LASTEXITCODE = 0
    } finally { Pop-Location }
    return
}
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

git -C $repo remote add origin https://github.com/example/guidebook-test.git
Set-Content -Path (Join-Path $repo 'Probe.kt') -Value 'val probe = 1'

& $exe session-start
if ($LASTEXITCODE) { Get-Content $HOME/.cache/agent-guidebook/server.log -ErrorAction SilentlyContinue; throw 'Background server failed' }
'{"hook_event_name":"PostToolUse","tool_name":"Read"}' | & $exe post-tool-use
if ($LASTEXITCODE) { throw 'Hook request failed' }
@{
    session_id = 'native-hook-probe'
    cwd = $repo
    hook_event_name = 'PostToolUse'
    tool_name = 'Bash'
} | ConvertTo-Json -Compress | & $exe post-tool-use
if ($LASTEXITCODE) { Get-Content $HOME/.cache/agent-guidebook/server.log -ErrorAction SilentlyContinue; throw 'Hook request failed' }
