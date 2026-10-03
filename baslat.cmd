@echo off
setlocal
cd /d "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\local.ps1" %*
set "result=%errorlevel%"
if not defined CI pause
exit /b %result%
