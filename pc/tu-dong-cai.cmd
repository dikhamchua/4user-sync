@echo off
chcp 65001 >nul
title 4user Sync - tu dong cai
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tu-dong-cai.ps1"
pause
