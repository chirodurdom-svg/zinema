@echo off
title Zinema: publish an update
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\publish.ps1" %*
echo.
if "%~1"=="" pause
