@echo off
setlocal enabledelayedexpansion

echo ===================================================
echo   Installation de l'application en priv-app (RELEASE)
echo                   + Service Root (TCP)
echo ===================================================
echo.

:: Chemin vers l'APK Release genere par Android Studio
set APK_PATH=app\release\app-release.apk
set APP_NAME=CarLauncher
set PRIVAPP_XML=privapp-permissions-carlauncher.xml
set SCRIPT_RC=service_root\carlauncher_service_root.rc

if not exist "%APK_PATH%" (
    echo [ERREUR] Le fichier APK est introuvable : %APK_PATH%
    echo Veuillez generer l'APK Release.
    echo (Dans Android Studio : Build -^> Generate Signed Bundle / APK... -^> APK^)
    echo.
    pause
    exit /b
)

if not exist "%PRIVAPP_XML%" (
    echo [ERREUR] Le fichier de permissions est introuvable : %PRIVAPP_XML%
    echo Il doit se trouver a la racine du projet, a cote de install.bat.
    echo.
    pause
    exit /b
)

if not exist "%SCRIPT_RC%" (
    echo [ERREUR] Le fichier RC du service root est introuvable : %SCRIPT_RC%
    echo.
    pause
    exit /b
)

echo Verification des droits ROOT...
adb root
timeout /t 2 >nul

echo.
echo Desactivation de la securite et montage en ecriture...
adb disable-verity >nul 2>&1
adb remount
timeout /t 2 >nul

echo.
echo Suppression de la version utilisateur (si elle existe)...
adb uninstall com.rguilbeau.carlauncher >nul 2>&1

echo.
echo Creation des dossiers systeme...
adb shell mkdir -p /system/priv-app/%APP_NAME%
adb shell mkdir -p /system/etc/permissions

echo.
echo Copie de l'APK vers le systeme...
adb push "%APK_PATH%" /system/priv-app/%APP_NAME%/%APP_NAME%.apk

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo ===================================================
    echo [ERREUR CRITIQUE] L'envoi de l'APK a echoue.
    echo L'appareil NE VA PAS redemarrer.
    echo ===================================================
    pause
    exit /b
)

adb shell chmod 644 /system/priv-app/%APP_NAME%/%APP_NAME%.apk

echo.
echo Copie du fichier de permissions privileged...
adb push "%PRIVAPP_XML%" /system/etc/permissions/%PRIVAPP_XML%

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo ===================================================
    echo [ERREUR CRITIQUE] L'envoi du fichier de permissions a echoue.
    echo L'appareil NE VA PAS redemarrer.
    echo ===================================================
    pause
    exit /b
)

adb shell chmod 644 /system/etc/permissions/%PRIVAPP_XML%

echo.
echo Installation de la configuration init du service root ^(.rc^)...
adb push "%SCRIPT_RC%" /system/etc/init/carlauncher_service_root.rc

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo ===================================================
    echo [ERREUR CRITIQUE] L'envoi du fichier RC a echoue.
    echo L'appareil NE VA PAS redemarrer.
    echo ===================================================
    pause
    exit /b
)

adb shell chmod 644 /system/etc/init/carlauncher_service_root.rc
adb shell chcon u:object_r:system_file:s0 /system/etc/init/carlauncher_service_root.rc

echo.
echo Desactivation de la popup clim de l'autoradio QF ^(la barre clim de CarLauncher la remplace^)...
adb shell settings put system KeyAcPopupWindow 1

echo.
echo Desactivation de la popup portes de l'autoradio QF ^(la popup ouvrants de CarLauncher la remplace^)...
adb shell settings put system KeyDoorNotShow 1

echo.
echo Protection de CarLauncher a la mise en veille ^(liste blanche QF : sinon QF le tue a chaque coupure du contact^)...
:: Liste du firmware dans /system (lignes CRLF, derniere ligne sans fin de ligne). Pas la liste
:: /great/sleep/sleep_whitelist : l'ecran QF qui la gere n'affiche pas les applis systeme et
:: la reecrit entierement a sa fermeture, ce qui en retirait CarLauncher.
adb shell "grep -q com.rguilbeau.carlauncher /system/config/NotKillAppsBeforeSleep.ini || printf '\r\ncom.rguilbeau.carlauncher' >> /system/config/NotKillAppsBeforeSleep.ini"

echo.
echo ===================================================
echo   Est-ce que ce device est le VRAI device de PRODUCTION ?
echo ===================================================
choice /C ON /N /M "Marquer ce device comme PROD ? (O/N) : "
if errorlevel 2 (
    echo Passage en environnement DEV, suppression du marqueur PROD ^(si present^)...
    adb shell rm -f /system/etc/carlauncher_prod
) else (
    echo Marquage de ce device comme environnement de PRODUCTION...
    adb shell touch /system/etc/carlauncher_prod
    adb shell chmod 644 /system/etc/carlauncher_prod
)

echo.
echo Redemarrage de l'appareil...
adb reboot

echo.
echo ===================================================
echo   Installation terminee avec succes !
echo ===================================================