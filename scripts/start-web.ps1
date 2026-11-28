#!/usr/bin/env pwsh
# ============================================================
# start-web.ps1 - Khởi động ZChat Pure Java Server (không dùng Spring Boot)
# Sử dụng: .\scripts\start-web.ps1
#          .\scripts\start-web.ps1 -Port 8080 -KeystorePass "yourpass"
# ============================================================

param(
    [int]$Port = 8080,
    [string]$KeystorePass = ""
)

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

Write-Host "============================================" -ForegroundColor Cyan
Write-Host "  ZChat Pure Java Server - Khởi động" -ForegroundColor Cyan
Write-Host "============================================" -ForegroundColor Cyan

$java = Get-Command java -ErrorAction SilentlyContinue
if (-not $java) {
    Write-Host "LỖI: Không tìm thấy Java. Hãy cài Java 17+." -ForegroundColor Red
    exit 1
}

$mvn = Get-Command mvn -ErrorAction SilentlyContinue
if (-not $mvn) {
    Write-Host "LỖI: Không tìm thấy Maven." -ForegroundColor Red
    exit 1
}

Write-Host "Dang bien dich & tao classpath..." -ForegroundColor Yellow
mvn -q compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt"
if ($LASTEXITCODE -ne 0) {
    Write-Host "LỖI: Build thất bại." -ForegroundColor Red
    exit 1
}

New-Item -ItemType Directory -Force -Path "$RootDir\uploads" | Out-Null

if ($KeystorePass) {
    $env:CHAT_KEYSTORE_PASSWORD = $KeystorePass
}
if ([string]::IsNullOrWhiteSpace($env:CHAT_KEYSTORE_PASSWORD)) {
    $secure = Read-Host "Nhap CHAT_KEYSTORE_PASSWORD (mat khau da tao server.p12)"
    if ([string]::IsNullOrWhiteSpace($secure)) {
        Write-Host "LOI: Can mat khau keystore de khoi dong TCP/TLS Server." -ForegroundColor Red
        exit 1
    }
    $env:CHAT_KEYSTORE_PASSWORD = $secure
}
if (-not (Test-Path "$RootDir\server\certificates\server.p12")) {
    Write-Host "LOI: Khong tim thay server/certificates/server.p12. Hay chay generate-certificate.ps1 truoc." -ForegroundColor Red
    exit 1
}

$cpDeps = (Get-Content "$RootDir\target\cp.txt" -Raw).Trim()
$classpath = "$RootDir\target\classes;$cpDeps"

Write-Host "`nKhởi động Pure Java Server (HTTPS/WSS :$Port + TCP/TLS :5000 + FTP :2121 + UDP Multicast :6789)" -ForegroundColor Cyan
Write-Host "Truy cập trình duyệt tại: https://localhost:$Port" -ForegroundColor Green
Write-Host "Nhấn Ctrl+C để dừng`n" -ForegroundColor Gray

java -cp $classpath webapp.WebProgram --server.port=$Port
