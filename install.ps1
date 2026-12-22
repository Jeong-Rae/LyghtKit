& {
    $ErrorActionPreference = 'Stop'
    if (!$IsWindows -or [Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64') {
        throw 'Windows x64 and PowerShell 7 required'
    }
    $bin = Join-Path $HOME '.local/bin'
    [IO.Directory]::CreateDirectory($bin) | Out-Null
    $asset = '@TOOL@-windows-x64.exe'
    $url = "https://github.com/Jeong-Rae/LyghtKit/releases/download/@TOOL@-v@VERSION@/$asset"
    $temp = Join-Path $bin ('.@TOOL@-' + [guid]::NewGuid() + '.exe')
    try {
        $checksum = (Invoke-RestMethod "$url.sha256").Trim()
        Invoke-WebRequest $url -OutFile $temp
        $hash = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash
        if ($checksum -notin @("$hash  $asset", "$hash *$asset")) { throw 'SHA-256 mismatch' }
        if (([byte[]](Get-Content -LiteralPath $temp -AsByteStream -TotalCount 2) -join ',') -ne '77,90') {
            throw 'Invalid Windows executable'
        }
        $version = & $temp --version
        if ($LASTEXITCODE -or $version -ne "@TOOL@ @VERSION@") { throw 'Guidebook version check failed' }
        if ('@TOOL@' -eq 'guidebook') {
            $cache = Join-Path $HOME '.cache/agent-guidebook'
            [IO.Directory]::CreateDirectory($cache) | Out-Null
            if ((Get-Item -LiteralPath $cache -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
                throw "Unexpected link at $cache"
            }
            $user = [Security.Principal.WindowsIdentity]::GetCurrent().User
            $acl = [Security.AccessControl.DirectorySecurity]::new()
            $acl.SetAccessRuleProtection($true, $false)
            $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($user, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow'))
            Set-Acl -LiteralPath $cache -AclObject $acl
        }
        $target = Join-Path $bin '@TOOL@.exe'
        [IO.File]::Move($temp, $target, $true)
        foreach ($name in '@TOOL@.cmd', '@TOOL@') {
            $old = Join-Path $bin $name
            if ((Test-Path -LiteralPath $old -PathType Leaf) -and (Select-String -LiteralPath $old -SimpleMatch '@TOOL@.py' -Quiet)) {
                Remove-Item -LiteralPath $old
            }
        }
        $path = [Environment]::GetEnvironmentVariable('Path', 'User')
        if ($bin -notin ($path -split ';')) {
            [Environment]::SetEnvironmentVariable('Path', "$bin;$path", 'User')
        }
        "Installed $target. Open a new terminal to refresh PATH."
    } finally {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
    }
}

