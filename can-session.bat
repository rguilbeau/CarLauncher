@echo off
:: Seance de retro-ingenierie du bus CAN (clim) : voir docs/can-session.md
:: Usage : can-session.bat [ip_de_la_tablette]
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\can-session.ps1" %*
pause
