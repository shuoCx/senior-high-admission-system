@echo off
rem ---------------------------------------------------------------------------
rem Fallback launcher: delegates everything to start.ps1
rem ---------------------------------------------------------------------------
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start.ps1" %*
if errorlevel 1 (
    echo.
    echo Startup failed. See the messages above.
    exit /b 1
)
endlocal
