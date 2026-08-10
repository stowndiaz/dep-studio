@echo off
setlocal

set "ROOT=%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%scripts\start-dep-studio.ps1" %*

echo.
echo DEP Studio launcher finished with code %ERRORLEVEL%.
echo Press any key to close this window.
pause >nul
