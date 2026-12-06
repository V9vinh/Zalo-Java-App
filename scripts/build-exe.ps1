param(
    [switch]$IncludeData
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot
Push-Location $ProjectRoot

try {
    foreach ($tool in @("mvn", "jpackage")) {
        if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
            Write-Error "Khong tim thay cong cu '$tool' trong PATH."
        }
    }

    Write-Host "[1/4] Dang bien dich & dong goi JAR + dependencies..." -ForegroundColor Cyan
    if (Test-Path "target/jpackage-input") { Remove-Item -Recurse -Force "target/jpackage-input" }
    mvn -q clean package dependency:copy-dependencies -DoutputDirectory=target/jpackage-input
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    $mainJar = Get-ChildItem "target" -Filter "SecureTcpChat-*.jar" | Select-Object -First 1
    if (-not $mainJar) {
        Write-Error "Khong tim thay target/SecureTcpChat-*.jar sau khi mvn package."
    }
    Copy-Item $mainJar.FullName -Destination "target/jpackage-input/$($mainJar.Name)" -Force

    Write-Host "[2/4] Tao icon cho ZChat.exe..." -ForegroundColor Cyan
    $icoPath = Join-Path $ProjectRoot "target/zchat.ico"
    Add-Type -AssemblyName System.Drawing
    $bmp = New-Object System.Drawing.Bitmap(64, 64)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.Clear([System.Drawing.Color]::Transparent)
    $bgBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(0, 104, 255))
    $g.FillEllipse($bgBrush, 2, 2, 60, 60)
    $whiteBrush = [System.Drawing.Brushes]::White
    $font = New-Object System.Drawing.Font("Segoe UI", 30, [System.Drawing.FontStyle]::Bold)
    $sf = New-Object System.Drawing.StringFormat
    $sf.Alignment = [System.Drawing.StringAlignment]::Center
    $sf.LineAlignment = [System.Drawing.StringAlignment]::Center
    $g.DrawString("Z", $font, $whiteBrush, (New-Object System.Drawing.RectangleF(0, 2, 64, 62)), $sf)
    $g.Dispose()

    $msPng = New-Object System.IO.MemoryStream
    $bmp.Save($msPng, [System.Drawing.Imaging.ImageFormat]::Png)
    $pngBytes = $msPng.ToArray()
    $msPng.Dispose()
    $bmp.Dispose()

    # Dong goi PNG 64x64 thanh dinh dang .ico hop le
    $fs = [System.IO.File]::Open($icoPath, [System.IO.FileMode]::Create)
    $bw = New-Object System.IO.BinaryWriter($fs)
    $bw.Write([uint16]0) # Reserved
    $bw.Write([uint16]1) # Type = ICO
    $bw.Write([uint16]1) # Image count
    $bw.Write([byte]64)  # Width
    $bw.Write([byte]64)  # Height
    $bw.Write([byte]0)   # Color count
    $bw.Write([byte]0)   # Reserved
    $bw.Write([uint16]1) # Planes
    $bw.Write([uint16]32)# BitCount
    $bw.Write([uint32]$pngBytes.Length) # BytesInRes
    $bw.Write([uint32]22)               # ImageOffset
    $bw.Write($pngBytes)
    $bw.Close()
    $fs.Close()

    Write-Host "[3/4] Dang chay jpackage tao dist/ZChat/ZChat.exe..." -ForegroundColor Cyan
    $lockedExe = Get-CimInstance Win32_Process -Filter "Name='ZChat.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.ExecutablePath -like "*\dist\ZChat\*" }
    if ($lockedExe) {
        Write-Error "ZChat.exe trong dist\ZChat dang chay (PID: $(($lockedExe.ProcessId) -join ', ')). Hay dong cua so ZChat roi chay lai."
    }
    if (Test-Path "dist/ZChat") { Remove-Item -Recurse -Force "dist/ZChat" }
    New-Item -ItemType Directory -Force -Path "dist" | Out-Null

    & jpackage --type app-image `
        --name "ZChat" `
        --app-version "2.0.0" `
        --vendor "ZChat" `
        --icon $icoPath `
        --input "target/jpackage-input" `
        --main-jar $mainJar.Name `
        --main-class "desktop.ZChatDesktopLauncher" `
        --dest "dist" `
        --java-options "--enable-native-access=ALL-UNNAMED" `
        --java-options "-Dfile.encoding=UTF-8"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    Write-Host "[4/4] Dong bo cau hinh & chung chi vao thu muc chay dist/ZChat/..." -ForegroundColor Cyan
    $outDir = Join-Path $ProjectRoot "dist/ZChat"
    Copy-Item "application.properties" -Destination (Join-Path $outDir "application.properties") -Force
    if (Test-Path "scripts/open-firewall-radmin.ps1") {
        Copy-Item "scripts/open-firewall-radmin.ps1" -Destination (Join-Path $outDir "open-firewall-radmin.ps1") -Force
    }
    New-Item -ItemType Directory -Force -Path (Join-Path $outDir "server/certificates") | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $outDir "client/certificates") | Out-Null
    Copy-Item "server/certificates/*" -Destination (Join-Path $outDir "server/certificates/") -Force -ErrorAction SilentlyContinue
    Copy-Item "client/certificates/*" -Destination (Join-Path $outDir "client/certificates/") -Force -ErrorAction SilentlyContinue

    if ($IncludeData) {
        if (Test-Path "data") {
            Copy-Item "data" -Destination $outDir -Recurse -Force
        }
        if (Test-Path "uploads") {
            Copy-Item "uploads" -Destination $outDir -Recurse -Force
        }
    }

    Write-Host "[OK] Da tao ung dung exe tai: $outDir\ZChat.exe" -ForegroundColor Green
} finally {
    Pop-Location
}
