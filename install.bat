@echo off
setlocal enabledelayedexpansion

echo ===================================================
echo   Installation de l'application en priv-app (RELEASE)
echo ===================================================
echo.

:: Chemin vers l'APK Release genere par Android Studio
set APK_PATH=app\release\app-release.apk
set APP_NAME=CarLauncher
set PRIVAPP_XML=privapp-permissions-carlauncher.xml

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
echo Desactivation de la popup clim de l'autoradio QF ^(la barre clim de CarLauncher la remplace^)...
adb shell settings put system KeyAcPopupWindow 1

echo.
echo Desactivation de la popup portes de l'autoradio QF ^(la popup ouvrants de CarLauncher la remplace^)...
adb shell settings put system KeyDoorNotShow 1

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