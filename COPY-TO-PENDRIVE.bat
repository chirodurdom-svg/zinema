@echo off
setlocal
title Zinema: copy to a pendrive
echo This copies the whole project, with the signing key, so that updates can be made on any PC.
echo Keep that pendrive to yourself: whoever has the key can make updates that your phones accept.
echo.
set "D=%~1"
if "%D%"=="" set /p "D=Letter of the pendrive (for example E): "
set "D=%D:~0,1%:"
if not exist "%D%\" (echo There is no drive %D% & pause & exit /b 1)
robocopy "%~dp0." "%D%\Zinema" /E /XD build .gradle .kotlin data stage /XF local.properties *.log /R:1 /W:1 /NFL /NDL /NJH /NP
if errorlevel 8 (echo Some files could not be copied. & pause & exit /b 1)
if not exist "%D%\Zinema\android\porda.jks" (echo The signing key was not copied. & pause & exit /b 1)
echo.
echo DONE. On any PC, open %D%\Zinema and double-click PUBLISH.
if "%~1"=="" pause
exit /b 0
