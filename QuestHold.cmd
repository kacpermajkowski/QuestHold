@echo off
setlocal
title QuestHold - Android Emulator
set "PSModulePath=%SystemRoot%\System32\WindowsPowerShell\v1.0\Modules;%PSModulePath%"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0scripts\Emulators.ps1" -Latest -Single %*
if errorlevel 1 (
    echo QuestHold could not start.
    pause
    exit /b 1
)
