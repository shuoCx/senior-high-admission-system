@echo off
rem ---------------------------------------------------------------------------
rem 12 场景自动对照流水线的 Windows 入口：转调 run-compare.ps1
rem   用法：scripts\run-compare.bat [-Engine auto|reference] [-OutDir 目录] [-DataDir 目录]
rem ---------------------------------------------------------------------------
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0run-compare.ps1" %*
exit /b %errorlevel%
