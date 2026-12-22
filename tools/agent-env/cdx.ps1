#Requires -Version 7.0
$ErrorActionPreference = 'Stop'

if ($args.Count -eq 0 -or ($args.Count -eq 1 -and $args[0] -in '-h', '--help')) {
    'Usage: cdx switch'
    exit 0
}
if ($args.Count -ne 1 -or $args[0] -ne 'switch') {
    [Console]::Error.WriteLine('Usage: cdx switch')
    exit 1
}

$codexDirectory = if ($env:CODEX_HOME) { $env:CODEX_HOME } else { Join-Path $HOME '.codex' }
$codexDirectory = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($codexDirectory)
$accounts = @(Get-ChildItem -LiteralPath $codexDirectory -Filter 'key.*.json' -File -ErrorAction SilentlyContinue |
    Sort-Object Name | Where-Object {
        try {
            (Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json -AsHashtable) -is [System.Collections.IDictionary]
        } catch { $false }
    })
if ($accounts.Count -eq 0) {
    [Console]::Error.WriteLine('No accounts found.')
    exit 1
}
if ([Console]::IsInputRedirected -or [Console]::IsOutputRedirected) {
    [Console]::Error.WriteLine('Interactive terminal required.')
    exit 1
}

for ($index = 0; $index -lt $accounts.Count; $index++) {
    '[{0}] {1}' -f ($index + 1), ($accounts[$index].Name -replace '^key\.|\.json$')
}
$choice = Read-Host 'Select an account (Enter to cancel)'
if (!$choice) { exit 0 }
$number = 0
if (![int]::TryParse($choice, [ref]$number) -or $number -lt 1 -or $number -gt $accounts.Count) {
    [Console]::Error.WriteLine('Invalid account number.')
    exit 1
}

$codex = Get-Command codex -ErrorAction Stop
$account = $accounts[$number - 1]
$data = [IO.File]::ReadAllBytes($account.FullName)
if (([Text.Encoding]::UTF8.GetString($data).TrimStart([char]0xFEFF) |
    ConvertFrom-Json -AsHashtable) -isnot [System.Collections.IDictionary]) {
    throw 'Invalid auth.json'
}
$target = Join-Path $codexDirectory 'auth.json'
$temp = Join-Path $codexDirectory ('.auth.' + [Guid]::NewGuid().ToString('N'))
try {
    $stream = [IO.File]::Open($temp, 'CreateNew', 'Write', 'None')
    try {
        $stream.Write($data)
        $stream.Flush($true)
    } finally {
        $stream.Dispose()
    }
    if ([IO.File]::Exists($target)) {
        [IO.File]::Replace($temp, $target, [NullString]::Value)
    } else {
        [IO.File]::Move($temp, $target)
    }
} finally {
    [IO.File]::Delete($temp)
}

& $codex app-server daemon restart
if ($LASTEXITCODE -ne 0) {
    [Console]::Error.WriteLine('Updated auth.json, but daemon restart failed.')
    exit 1
}
'Switched to {0}' -f ($account.Name -replace '^key\.|\.json$')
