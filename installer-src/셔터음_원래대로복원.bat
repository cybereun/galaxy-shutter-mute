@echo off
chcp 65001 >nul
title Galaxy Shutter Mute Restore
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup.ps1" -Mode restore %*
if "%~1"=="" (
    echo.
    pause
)
