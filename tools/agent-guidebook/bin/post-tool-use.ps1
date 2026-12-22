#Requires -Version 7.0
$ErrorActionPreference = 'Stop'
if ($env:GUIDEBOOK_EVALUATOR -eq '1') { exit 0 }
. (Join-Path $PSScriptRoot 'socket-directory.ps1')
$path = $env:GUIDEBOOK_SOCKET
if (!$path) { $path = Join-Path $HOME '.cache/agent-guidebook/server.sock' }
if (![IO.Path]::IsPathFullyQualified($path)) { throw '소켓 경로는 절대 경로여야 합니다.' }
Assert-GuidebookDirectory (Split-Path -Parent $path)

$socket = [Net.Sockets.Socket]::new('Unix', 'Stream', 'Unspecified')
$socket.ReceiveTimeout = 8000
$socket.SendTimeout = 8000
try {
    $socket.Connect([Net.Sockets.UnixDomainSocketEndPoint]::new($path))
    $stream = [Net.Sockets.NetworkStream]::new($socket)
    $call = "$PID-$([DateTime]::UtcNow.Ticks)" + [char]10
    $stream.Write([Text.Encoding]::ASCII.GetBytes($call))
    [Console]::OpenStandardInput().CopyTo($stream)
    $socket.Shutdown('Send')
    $header = [byte[]]::new(5)
    $stream.ReadExactly($header, 0, 5)
    $length = [Net.IPAddress]::NetworkToHostOrder([BitConverter]::ToInt32($header, 1))
    $outputStream = if ($header[0]) { [Console]::OpenStandardError() } else { [Console]::OpenStandardOutput() }
    $buffer = [byte[]]::new(8192)
    while ($length -gt 0) {
        $count = [Math]::Min($length, $buffer.Length)
        $stream.ReadExactly($buffer, 0, $count)
        $outputStream.Write($buffer, 0, $count)
        $length -= $count
    }
    exit $header[0]
} finally {
    if ($stream) { $stream.Dispose() }
    $socket.Dispose()
}
