@echo off
setlocal EnableDelayedExpansion

:: Auto-elevate to Administrator for regsvr32
net session >nul 2>&1
if %errorlevel% neq 0 (
    echo [INFO] Requesting Administrator privileges...
    if "%~1"=="" (
        powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
    ) else (
        powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -ArgumentList '\"%~1\"' -Verb RunAs"
    )
    exit /b
)

set "DLL_PATH=%~1"
if "%DLL_PATH%"=="" (
    if exist "%~dp0UnityCaptureFilter64.dll" (
        set "DLL_PATH=%~dp0UnityCaptureFilter64.dll"
    ) else if exist "%~dp0drivers\UnityCaptureFilter64.dll" (
        set "DLL_PATH=%~dp0drivers\UnityCaptureFilter64.dll"
    )
)

if "%DLL_PATH%"=="" (
    echo [ERROR] UnityCaptureFilter64.dll not found.
    echo Place UnityCaptureFilter64.dll next to this script or drag-and-drop it onto install-driver.bat.
    echo Download from: https://github.com/schellingb/UnityCapture/releases
    pause
    exit /b 1
)

if not exist "%DLL_PATH%" (
    echo [ERROR] File does not exist: "%DLL_PATH%"
    pause
    exit /b 1
)

echo [INFO] Registering "%DLL_PATH%"...
regsvr32 "%DLL_PATH%"
if %errorlevel% equ 0 (
    echo [OK] Unity Capture driver registered successfully.
) else (
    echo [ERROR] regsvr32 failed with exit code %errorlevel%.
)
pause
