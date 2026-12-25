@echo off
title Kino PC Media Server
cd /d "%~dp0"
where python >nul 2>nul
if %errorlevel% neq 0 (
    echo Python 3 is required to run Kino PC Media Server.
    echo Install Python from https://www.python.org/downloads/ and try again.
    pause
    exit /b 1
)
if "%~1"=="" (
    python kino_server.py --pick
) else (
    python kino_server.py "%~1"
)
pause
