@echo off
chcp 65001 >nul
title Galaxy Shutter Mute Installer
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup.ps1" -Mode install %*
if "%~1"=="" (
    echo.
    pause
)
