@echo off
:: Seance veille / reveil (bug de l'ecran noir) : voir docs/sleep-session.md
:: Usage : sleep-session.bat [ip_de_la_tablette]
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0tools\sleep-session.ps1" %*
pause
