function Assert-GuidebookDirectory([string]$Directory) {
    $item = Get-Item -LiteralPath $Directory -Force
    $acl = Get-Acl -LiteralPath $Directory
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $rules = $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier])
    if ($item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint) -or
        $acl.GetOwner([Security.Principal.SecurityIdentifier]) -ne $sid -or
        ($rules | Where-Object { $_.AccessControlType -eq 'Allow' -and $_.IdentityReference -ne $sid })) {
        throw "현재 사용자만 접근할 수 있는 소켓 디렉터리가 필요합니다. $Directory"
    }
}
