param(
    [string]$HostAddr = "",
    [int]$Port = 0,
    [string]$Profile = "",
    [switch]$NoAutoServer,
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $ProjectRoot

try {
    if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
        Write-Error "Khong tim thay JDK (java) trong PATH."
    }

    if (-not $SkipBuild -or -not (Test-Path "target/classes") -or -not (Test-Path "target/cp.txt")) {
        Write-Host "[ZChat Desktop] Dang bien dich du an va tao classpath..." -ForegroundColor Cyan
        if (Get-Command mvn -ErrorAction SilentlyContinue) {
            mvn -q compile dependency:build-classpath "-Dmdep.outputFile=target/cp.txt"
            if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        } else {
            Write-Error "Khong tim thay Maven (mvn) de bien dich."
        }
    }

    $cpDeps = (Get-Content "target/cp.txt" -Raw).Trim()
    $classpath = "target/classes;$cpDeps"

    $appArgs = @()
    if ($HostAddr -ne "") { $appArgs += "--host=$HostAddr" }
    if ($Port -gt 0) { $appArgs += "--port=$Port" }
    if ($Profile -ne "") { $appArgs += "--profile=$Profile" }
    if ($NoAutoServer) { $appArgs += "--no-auto-server" }

    Write-Host "[ZChat Desktop] Khoi chay ZaloChat JavaFX Client..." -ForegroundColor Green
    & java --enable-native-access=ALL-UNNAMED -cp $classpath desktop.ZChatDesktopLauncher @appArgs
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
