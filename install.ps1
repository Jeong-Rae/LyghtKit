#Requires -Version 7.0
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$installation = Join-Path $env:LOCALAPPDATA 'LyghtKit'
$commandDirectory = Join-Path $installation 'bin'
$guidebookDirectory = Join-Path $installation 'guidebook'
$workflowDirectory = Join-Path $installation 'workflow'

if (!$env:JAVA_HOME) {
    $env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
}
if (!$env:JDK17) {
    $env:JDK17 = [Environment]::GetEnvironmentVariable('JDK17', 'User')
}

Push-Location (Join-Path $PSScriptRoot 'tools/workflow')
try {
    & .\gradlew.bat installDist
    if ($LASTEXITCODE -ne 0) { throw 'Workflow 빌드에 실패했습니다.' }
} finally {
    Pop-Location
}

Push-Location (Join-Path $PSScriptRoot 'tools/agent-guidebook')
try {
    & .\gradlew.bat '-Porg.gradle.java.installations.fromEnv=JDK17' installDist
    if ($LASTEXITCODE -ne 0) { throw 'Guidebook 빌드에 실패했습니다.' }
} finally {
    Pop-Location
}

foreach ($directory in @($commandDirectory, $guidebookDirectory, $workflowDirectory)) {
    $null = [IO.Directory]::CreateDirectory($directory)
}
$guidebookSource = Join-Path $PSScriptRoot 'tools/agent-guidebook'
Copy-Item -Path (Join-Path $guidebookSource 'build/install/agent-guidebook/*') -Destination $guidebookDirectory -Recurse -Force
Copy-Item -LiteralPath (Join-Path $guidebookSource 'bin/guidebook.ps1') -Destination $guidebookDirectory -Force
Copy-Item -LiteralPath (Join-Path $guidebookSource 'bin/post-tool-use.ps1') -Destination (Join-Path $guidebookDirectory 'hooks') -Force
Copy-Item -LiteralPath (Join-Path $guidebookSource 'bin/socket-directory.ps1') -Destination (Join-Path $guidebookDirectory 'hooks') -Force
foreach ($script in 'score.py', 'snapshot_worker.py', 'snapshot_mail.py') {
    Copy-Item -LiteralPath (Join-Path $guidebookSource "bin/$script") -Destination (Join-Path $guidebookDirectory 'bin') -Force
}
Copy-Item -Path (Join-Path $PSScriptRoot 'tools/workflow/build/install/workflow/*') -Destination $workflowDirectory -Recurse -Force
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'tools/agent-env/cdx.ps1') -Destination $commandDirectory -Force

$userPath = [Environment]::GetEnvironmentVariable('Path', 'User')
$javaBin = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' }
$paths = @($commandDirectory, $guidebookDirectory, (Join-Path $workflowDirectory 'bin'), $javaBin) |
    Where-Object { $_ -and $_ -notin ($userPath -split ';') }
if ($paths) {
    $newPath = (@($paths) + @($userPath -split ';' | Where-Object { $_ })) -join ';'
    [Environment]::SetEnvironmentVariable('Path', $newPath, 'User')
    $env:Path = (@($paths) + $env:Path) -join ';'
}
'PowerShell에서 cdx, guidebook, workflow 명령을 사용할 수 있습니다.'
