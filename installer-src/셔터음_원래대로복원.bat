@echo off
chcp 65001 >nul
title 갤럭시 셔터음 무음 - 원래대로 복원
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup.ps1" -Mode restore
pause
