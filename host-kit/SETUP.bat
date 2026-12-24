@echo off
title Zinema setup
if not exist "%~dp0porda\server.mjs" (
  echo Please extract the whole zip first: right-click it, then "Extract All".
  echo After that, open the extracted folder and double-click SETUP again.
  pause
  exit /b 1
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0porda\setup.ps1"
if errorlevel 1 pause
