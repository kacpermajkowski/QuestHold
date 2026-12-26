@echo off
setlocal
title Ganek - Android Emulator
set "PSModulePath=%SystemRoot%\System32\WindowsPowerShell\v1.0\Modules;%PSModulePath%"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0scripts\Emulators.ps1" -Single %*
if errorlevel 1 (
    echo Ganek could not start.
    pause
    exit /b 1
)
