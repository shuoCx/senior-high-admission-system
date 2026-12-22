@echo off
REM Demo database backup (double click to run).
REM Usage: scripts\backup-demo-db.bat
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0backup-demo-db.ps1" %*
if errorlevel 1 (
    echo.
    echo Backup failed. See the error above.
    pause
    exit /b 1
)
echo.
pause
