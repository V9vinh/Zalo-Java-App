param(
    [int]$Port = 8080
)

$ErrorActionPreference = "SilentlyContinue"
$isAdmin = ([Security.Principal.WindowsPrincipal] [Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole(
    [Security.Principal.WindowsBuiltInRole]::Administrator
)

if (-not $isAdmin) {
    Write-Host "Yeu cau quyen Administrator de mo cong Firewall cho Radmin VPN..." -ForegroundColor Yellow
    Start-Process powershell -Verb RunAs -Wait -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Port $Port"
    exit $LASTEXITCODE
}

$tcpRule = "ZChat Radmin TCP $Port"
$udpRule = "ZChat Radmin UDP 6789"
$ftpRule = "ZChat Radmin FTP 2121"

netsh advfirewall firewall delete rule name="$tcpRule" | Out-Null
netsh advfirewall firewall add rule name="$tcpRule" dir=in action=allow protocol=TCP localport=$Port profile=any | Out-Null

netsh advfirewall firewall delete rule name="$udpRule" | Out-Null
netsh advfirewall firewall add rule name="$udpRule" dir=in action=allow protocol=UDP localport=6789 profile=any | Out-Null

netsh advfirewall firewall delete rule name="$ftpRule" | Out-Null
netsh advfirewall firewall add rule name="$ftpRule" dir=in action=allow protocol=TCP localport=2121 profile=any | Out-Null

Write-Host "[OK] Da mo Windows Firewall cho ZChat (TCP $Port, TCP 2121, UDP 6789 - profile=any)." -ForegroundColor Green
