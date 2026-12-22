#Requires -Version 7.0
$ErrorActionPreference = 'Stop'

if ($args.Count -eq 1 -and $args[0] -in '-h', '--help') {
    @'
guidebook [--socket PATH]
guidebook --http [--port PORT] [--project PATH]
guidebook hook install|uninstall
guidebook research investigate|score [DIR]
guidebook snapshot plan FILE...
guidebook snapshot evaluate --model MODEL [OPTIONS]
guidebook notify
guidebook --version
'@
    exit 0
}

$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java.exe' }
$classPath = Join-Path $PSScriptRoot 'lib/*'
$main = 'com.lyghtkit.agentguidebook.provision.codex.MainKt'
if ($args.Count -eq 0 -or ($args.Count -eq 2 -and $args[0] -eq '--socket')) {
    $socketPath = Join-Path $HOME '.cache/agent-guidebook/server.sock'
    if ($args.Count) {
        $socketPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($args[1])
    }
    $directory = Split-Path -Parent $socketPath
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    if (![IO.Directory]::Exists($directory)) {
        $acl = [Security.AccessControl.DirectorySecurity]::new()
        $acl.SetOwner($sid)
        $acl.SetAccessRuleProtection($true, $false)
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
            $sid, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow'))
        [IO.FileSystemAclExtensions]::Create([IO.DirectoryInfo]::new($directory), $acl)
    }
    . (Join-Path $PSScriptRoot 'hooks/socket-directory.ps1')
    Assert-GuidebookDirectory $directory
    $lock = [IO.File]::Open("$socketPath.lock", 'OpenOrCreate', 'ReadWrite', 'None')
    try {
        if ([IO.File]::Exists($socketPath)) {
            # IO_REPARSE_TAG_AF_UNIX identifies a Windows socket, including after a crash.
            $tag = fsutil.exe reparsepoint query $socketPath 2>$null
            if ($LASTEXITCODE -ne 0 -or $tag[0] -notmatch '0x80000023\s*$') {
                throw "소켓 경로에 다른 파일이 있습니다. $socketPath"
            }
            $probe = [Net.Sockets.Socket]::new('Unix', 'Stream', 'Unspecified')
            try {
                $probe.Connect([Net.Sockets.UnixDomainSocketEndPoint]::new($socketPath))
                throw "서버가 이미 실행 중입니다. $socketPath"
            } catch [Net.Sockets.SocketException] {
                if ($_.Exception.SocketErrorCode -ne 'ConnectionRefused') { throw }
                [IO.File]::Delete($socketPath)
            } finally {
                $probe.Dispose()
            }
        }
        & $java -cp $classPath $main socket $socketPath
        exit $LASTEXITCODE
    } finally {
        $lock.Dispose()
    }
}
function Get-RepositoryRoot {
    $root = git rev-parse --show-toplevel
    if ($LASTEXITCODE -ne 0) { throw 'Git 저장소에서 실행하세요.' }
    return $root
}

switch ($args[0]) {
    { $_ -cin '-V', '--version' } {
        if ($args.Count -ne 1) { break }
        & $java -cp $classPath $main version
        exit $LASTEXITCODE
    }
    'hook' {
        if ($args.Count -ne 2 -or $args[1] -cnotin 'install', 'uninstall') { break }
        $directory = Join-Path (Get-RepositoryRoot) '.codex'
        $config = Join-Path $directory 'config.toml'
        if ($args[1] -eq 'uninstall' -and !(Test-Path -LiteralPath $config)) { exit 0 }
        $null = [IO.Directory]::CreateDirectory($directory)
        if ((Get-Item -LiteralPath $directory).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
            throw '심볼릭 링크로 연결된 Codex 설정 디렉터리는 변경할 수 없습니다.'
        }
        & $java -cp $classPath $main hook $args[1] $config (Join-Path $PSScriptRoot 'hooks/post-tool-use.ps1')
        exit $LASTEXITCODE
    }
    'research' {
        if ($args.Count -eq 2 -and $args[1] -ceq 'investigate') {
            & $java -cp $classPath $main investigate (Get-RepositoryRoot)
            exit $LASTEXITCODE
        }
        if ($args.Count -eq 3 -and $args[1] -ceq 'score') {
            python (Join-Path $PSScriptRoot 'bin/score.py') $args[2]
            exit $LASTEXITCODE
        }
        break
    }
    'snapshot' {
        if ($args.Count -gt 2 -and $args[1] -ceq 'plan') {
            $files = $args[2..($args.Count - 1)]
            & $java -cp $classPath $main plan (Get-RepositoryRoot) @files
            exit $LASTEXITCODE
        }
        if ($args.Count -gt 2 -and $args[1] -ceq 'evaluate') {
            $options = $args[2..($args.Count - 1)]
            python (Join-Path $PSScriptRoot 'bin/snapshot_worker.py') @options
            exit $LASTEXITCODE
        }
        break
    }
    'notify' {
        if ($args.Count -ne 1) { break }
        python (Join-Path $PSScriptRoot 'bin/snapshot_mail.py')
        exit $LASTEXITCODE
    }
    '--http' {
        $port = 8787
        $project = $null
        $seen = @{}
        for ($index = 1; $index -lt $args.Count; $index += 2) {
            $option = $args[$index]
            if ($index + 1 -ge $args.Count -or $option -cnotin '--port', '--project' -or $seen[$option]) {
                throw 'Guidebook의 HTTP 옵션을 확인하세요.'
            }
            $seen[$option] = $true
            if ($option -eq '--project') {
                $project = (Resolve-Path -LiteralPath $args[$index + 1]).ProviderPath
            } elseif (![int]::TryParse($args[$index + 1], [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
                throw '포트는 1부터 65535까지 지정하세요.'
            }
        }
        if (!$project) { $project = Get-RepositoryRoot }
        & $java -cp $classPath $main http $project $port
        exit $LASTEXITCODE
    }
}

[Console]::Error.WriteLine('Guidebook ERROR guidebook --help로 사용법을 확인하세요.')
exit 2
