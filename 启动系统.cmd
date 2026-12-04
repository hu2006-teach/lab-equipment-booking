@echo off
setlocal
set "PSModulePath="
set "LAB_PS=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" set "LAB_PS=%ProgramFiles%\PowerShell\7\pwsh.exe"
where pwsh.exe >nul 2>nul && set "LAB_PS=pwsh.exe"
"%LAB_PS%" -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-demo.ps1" -OpenBrowser
if errorlevel 1 pause
