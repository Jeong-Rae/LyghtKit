& {
    $ErrorActionPreference = 'Stop'
    if (!$IsWindows) { throw 'Windows and PowerShell 7 required' }
    & python -c 'import sys; sys.exit(sys.version_info < (3, 11))'
    if ($LASTEXITCODE) { throw 'Python 3.11+ required' }
    $bin = Join-Path $HOME '.local/bin'
    [IO.Directory]::CreateDirectory($bin) | Out-Null
    $temp = Join-Path $bin ('.cam-' + [guid]::NewGuid())
    $url = 'https://github.com/Jeong-Rae/LyghtKit/releases/download/cam-v@VERSION@/cam.py'
    try {
        $checksum = (Invoke-RestMethod "$url.sha256").Trim()
        Invoke-WebRequest $url -OutFile "$temp.py"
        $hash = (Get-FileHash -LiteralPath "$temp.py" -Algorithm SHA256).Hash
        if ($checksum -ne "$hash  cam.py") { throw 'SHA-256 mismatch' }
        $version = & python "$temp.py" --version
        if ($LASTEXITCODE -or $version -ne 'cam @VERSION@') { throw 'cam version check failed' }
        Set-Content -LiteralPath "$temp.cmd" -Encoding ascii -Value '@python "%~dp0cam.py" %*'
        [IO.File]::Move("$temp.py", (Join-Path $bin 'cam.py'), $true)
        [IO.File]::Move("$temp.cmd", (Join-Path $bin 'cam.cmd'), $true)
        $path = [Environment]::GetEnvironmentVariable('Path', 'User')
        if ($bin -notin ($path -split ';')) {
            [Environment]::SetEnvironmentVariable('Path', "$bin;$path", 'User')
        }
        "Installed $bin\cam.cmd. Open a new terminal to refresh PATH."
    } finally {
        foreach ($file in "$temp.py", "$temp.cmd") {
            if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }
        }
    }
}
