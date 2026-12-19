param(
    [string]$Version = "1.0.0"
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$ReleasesDir = Join-Path $Root "releases"
$PcDir = Join-Path $Root "pc-webcam-manager"
$AndroidDir = Join-Path $Root "android-camera-app"
$IssPath = Join-Path $Root "installer\NosWebcamSetup.iss"
$PublishDir = Join-Path $PcDir "bin\Release\net8.0-windows\win-x64\publish"

New-Item -ItemType Directory -Force -Path $ReleasesDir | Out-Null

Write-Host "=== [1/3] Publishing PC App (Self-Contained win-x64) ==="
Stop-Process -Name "NosWebcamManager" -Force -ErrorAction SilentlyContinue
Start-Sleep -Milliseconds 200
dotnet publish (Join-Path $PcDir "NosWebcamManager.csproj") -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true
if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed" }

$PortableZip = Join-Path $ReleasesDir "NosWebcam-Portable-v$Version-win-x64.zip"
if (Test-Path $PortableZip) { Remove-Item -Force $PortableZip }
Compress-Archive -Path "$PublishDir\*" -DestinationPath $PortableZip -CompressionLevel Optimal
Write-Host "[OK] Portable ZIP: $PortableZip"

Write-Host "`n=== [2/3] Building Windows Installer (Inno Setup) ==="
$IsccCandidates = @(
    "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe",
    "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe",
    "$env:ProgramFiles\Inno Setup 6\ISCC.exe"
)
$Iscc = $IsccCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if ($Iscc) {
    & $Iscc "/DMyAppVersion=$Version" $IssPath
    if ($LASTEXITCODE -ne 0) { throw "ISCC.exe failed" }
    Write-Host "[OK] Installer EXE: $(Join-Path $ReleasesDir "NosWebcam-Setup-v$Version.exe")"
} else {
    Write-Host "[WARN] ISCC.exe not found. Install Inno Setup 6 to build Setup.exe."
}

Write-Host "`n=== [3/3] Building Android Release APK ==="
$env:JAVA_HOME = "$env:USERPROFILE\scoop\apps\temurin17-jdk\current"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:PATH = "$env:JAVA_HOME\bin;$env:USERPROFILE\scoop\shims;$env:PATH"

Push-Location $AndroidDir
try {
    & .\gradlew.bat assembleRelease --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "gradlew assembleRelease failed" }
} finally {
    Pop-Location
}

$ApkSrc = Join-Path $AndroidDir "app\build\outputs\apk\release\app-release.apk"
$ApkDst = Join-Path $ReleasesDir "NosWebcam-Android-v$Version.apk"
Copy-Item $ApkSrc $ApkDst -Force
Write-Host "[OK] Android APK: $ApkDst"

Write-Host "`n=== RELEASE ARTIFACTS ($ReleasesDir) ==="
Get-ChildItem $ReleasesDir | Select-Object Name, @{Name="SizeMB";Expression={[math]::Round($_.Length / 1MB, 2)}} | Format-Table -AutoSize
