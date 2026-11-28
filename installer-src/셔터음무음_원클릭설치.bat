@echo off
chcp 65001 >nul
title 갤럭시 셔터음 무음 - 원클릭 자동 설치기
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup.ps1" -Mode install
pause
