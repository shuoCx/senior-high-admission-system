@echo off
REM Clear the demo "run result snapshot" tables (double click to run).
REM Usage: scripts\clear-demo-snapshots.bat
REM        scripts\clear-demo-snapshots.bat -Force -ResetIds
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0clear-demo-snapshots.ps1" %*
if errorlevel 1 (
    echo.
    echo Clearing snapshots failed. See the error above.
    pause
    exit /b 1
)
echo.
pause
