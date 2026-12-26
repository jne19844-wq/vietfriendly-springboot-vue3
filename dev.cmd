@echo off
setlocal
if not exist "%~dp0.local\application.properties" (
  echo Local runtime missing. See README.md for setup.
  exit /b 1
)
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0scripts\dev.ps1" %*
exit /b %errorlevel%
