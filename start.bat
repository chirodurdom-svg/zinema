@echo off
title Zinema
cd /d "%~dp0"
start "" /b cmd /c "ping -n 4 127.0.0.1 >nul & start http://localhost:4600"
if exist data\paths.cmd call data\paths.cmd
node server.mjs
pause
