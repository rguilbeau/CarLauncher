# Séance « bug de l'écran noir » : comprendre la veille profonde / le réveil de l'autoradio QF.
#
# Déroulé (voir docs/sleep-session.md) :
#   1. connexion adb Wi-Fi + adb root ;
#   2. récupération du firmware utile (/system/framework, dont framework.jar : QFApi, QFSleepWakeup)
#      et de l'état statique (propriétés, réglages, services) ;
#   3. démarrage d'un enregistrement autonome SUR la tablette (logcat complet, noyau, relevé toutes
#      les 2 s), lancé par le démon root : il continue pendant la veille, quand le Wi-Fi est coupé ;
#   4. cycles guidés : contact coupé -> veille -> contact mis, avec instantanés avant / au réveil /
#      écran noir / après appui long Retour ;
#   5. rapatriement de tout dans sleep_captures\<date>\ et extraction des lignes clés (resume.txt).
#
# Lecture seule, sauf deux essais proposés (et à accepter) pendant la séance : rallumage du
# rétroéclairage (QFApi.openBacklight) quand l'écran est noir, et veille retardée de 60 s (verrou de
# réveil noyau, retiré tout seul).
#
# Lancement : sleep-session.bat [ip_de_la_tablette]

param([string]$Ip)

$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

$P = 'com.rguilbeau.carlauncher'
$D = '/data/local/tmp/cl_sleep'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { $adb = 'adb' }

$projectRoot = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $projectRoot ('sleep_captures\' + (Get-Date -Format 'yyyyMMdd_HHmmss'))
New-Item -ItemType Directory -Force $outDir | Out-Null
$journal = Join-Path $outDir 'deroule.txt'

$script:serial = $null
$script:tabletHost = $null
$script:recording = $false

# ---------------------------------------------------------------- outils

function Write-Journal([string]$text, [string]$color = 'Gray') {
    $line = "{0}  {1}" -f (Get-Date -Format 'HH:mm:ss'), $text
    Add-Content -Path $journal -Value $line -Encoding UTF8
    Write-Host $text -ForegroundColor $color
}

function Invoke-Adb([string[]]$a) {
    return (& $adb -s $script:serial @a 2>&1 | Out-String)
}

function Test-Connected {
    return ((& $adb -s $script:serial get-state 2>$null) -eq 'device')
}

# Reconnexion adb (le Wi-Fi tombe pendant la veille). Retourne $true si connecté.
function Wait-Connected([int]$seconds = 180) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        & $adb connect $script:serial 2>&1 | Out-Null
        if (Test-Connected) { return $true }
        Write-Host "  (tablette pas encore joignable, nouvel essai...)" -ForegroundColor DarkGray
        Start-Sleep -Seconds 3
    }
    return $false
}

function Enable-AdbRoot {
    & $adb -s $script:serial root 2>&1 | Out-Null
    Start-Sleep -Seconds 2
    return (Wait-Connected 30)
}

# Envoie une ligne au démon root (port 9999 de la tablette) et lit sa réponse jusqu'à $end.
function Invoke-Daemon([string]$line, [string]$end) {
    $client = New-Object Net.Sockets.TcpClient
    try {
        $iar = $client.BeginConnect($script:tabletHost, 9999, $null, $null)
        if (-not $iar.AsyncWaitHandle.WaitOne(4000)) { return @('(demon injoignable)') }
        $client.EndConnect($iar)
        $stream = $client.GetStream()
        $stream.ReadTimeout = 30000
        $writer = New-Object IO.StreamWriter($stream)
        $writer.NewLine = "`n"
        $writer.WriteLine($line)
        $writer.Flush()
        $reader = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)
        $out = @()
        while ($true) {
            $l = $reader.ReadLine()
            if ($null -eq $l) { break }
            $out += $l
            if ($l -like "$end*") { break }
        }
        return $out
    } catch {
        return @("(erreur demon : $($_.Exception.Message))")
    } finally {
        $client.Close()
    }
}

function Get-QfState {
    $lines = @()
    foreach ($m in 'getCurrentBacklight', 'getPowerOffStatus', 'isCodecOpen') {
        $lines += Invoke-Daemon "QF|$m" 'QF'
    }
    return $lines
}

# Instantané : script snapshot.sh sur la tablette + accesseurs QF via le démon.
function Save-Snapshot([string]$name) {
    $file = Join-Path $outDir "snap_$name.txt"
    Write-Host "  Instantane '$name'..." -ForegroundColor DarkCyan
    $qf = Get-QfState
    $txt = Invoke-Adb @('shell', "sh $D/snapshot.sh $name")
    Set-Content -Path $file -Encoding UTF8 -Value ($txt + "`n--- QFApi (demon)`n" + ($qf -join "`n"))
    Add-Content -Path $journal -Encoding UTF8 -Value ("{0}  instantane {1} : {2}" -f (Get-Date -Format 'HH:mm:ss'), $name, ($qf -join ' ; '))
    Write-Host ("    " + ($qf -join ' ; '))
}

function Send-Mark([string]$label) {
    Invoke-Adb @('shell', "log -t SleepSession 'MARK $label'") | Out-Null
    Write-Journal "-- repere : $label" 'DarkCyan'
}

function Read-YesNo([string]$question) {
    while ($true) {
        $r = (Read-Host "$question (o/n)").Trim().ToLower()
        if ($r -eq 'o' -or $r -eq 'n') {
            Add-Content -Path $journal -Encoding UTF8 -Value ("{0}  {1} -> {2}" -f (Get-Date -Format 'HH:mm:ss'), $question, $r)
            return ($r -eq 'o')
        }
    }
}

# ---------------------------------------------------------------- étapes

function Get-StaticInfo {
    Write-Journal "Etat statique (proprietes, reglages, services)..." 'Green'
    $static = Join-Path $outDir 'statique'
    New-Item -ItemType Directory -Force $static | Out-Null
    $cmds = [ordered]@{
        'getprop'          = 'getprop'
        'settings_system'  = 'settings list system'
        'settings_global'  = 'settings list global'
        'settings_secure'  = 'settings list secure'
        'dumpsys_power'    = 'dumpsys power'
        'dumpsys_usb'      = 'dumpsys usb'
        'dumpsys_display'  = 'dumpsys display'
        'dumpsys_deviceidle' = 'dumpsys deviceidle'
        'packages'         = 'pm list packages -f'
        'services'         = 'service list'
        'framework_ls'     = 'ls -la /system/framework /system/framework/*/'
        'init_rc_qf'       = 'grep -l -i -r -E ''qf|mcu|sleep|acc'' /system/etc/init /vendor/etc/init 2>/dev/null </dev/null'
        'backlight_sysfs'  = 'ls -la /sys/class/backlight/ /sys/class/backlight/*/ /sys/class/leds/ 2>&1'
        'power_sysfs'      = 'ls -la /sys/power/; cat /sys/power/state /sys/power/mem_sleep /sys/power/autosleep 2>&1'
    }
    foreach ($k in $cmds.Keys) {
        Set-Content -Path (Join-Path $static "$k.txt") -Encoding UTF8 -Value (Invoke-Adb @('shell', $cmds[$k]))
    }
    # Fichiers init QF (s'il y en a)
    $rcs = (Invoke-Adb @('shell', $cmds['init_rc_qf'])) -split "`r?`n" | Where-Object { $_ -match '\.rc$' }
    if ($rcs) {
        $rcDir = Join-Path $static 'init_rc'
        New-Item -ItemType Directory -Force $rcDir | Out-Null
        foreach ($rc in $rcs) { & $adb -s $script:serial pull $rc.Trim() $rcDir 2>&1 | Out-Null }
    }
    # Classes QF vues par le démon (méthodes et champs : comprendre QFApi / QFSleepWakeup sans décompiler)
    foreach ($c in 'android.qf.os.QFApi', 'android.qf.os.QFSleepWakeup', 'android.qf.mcu.McuManager', 'android.qf.os.VolumeManager') {
        $lines = Invoke-Daemon "CLASSINFO|$c" 'CLASS_END'
        Set-Content -Path (Join-Path $static "classe_$c.txt") -Encoding UTF8 -Value ($lines -join "`n")
    }
    Write-Journal ("  classes QF : " + ((Get-ChildItem $static -Filter 'classe_*' | ForEach-Object { "$($_.Name) $((Get-Content $_.FullName).Count) lignes" }) -join ', '))
}

function Get-Framework {
    Write-Journal "Recuperation de /system/framework (framework.jar...) : quelques minutes en Wi-Fi..." 'Green'
    $fw = Join-Path $outDir 'system_framework'
    New-Item -ItemType Directory -Force $fw | Out-Null
    & $adb -s $script:serial pull /system/framework $fw
    $jar = Get-ChildItem -Recurse $fw -Filter 'framework.jar' | Select-Object -First 1
    if ($jar) { Write-Journal "  framework.jar : $([Math]::Round($jar.Length / 1MB, 1)) Mo" }
    else { Write-Journal "  framework.jar introuvable dans la copie !" 'Yellow' }
}

function Start-Record {
    Write-Journal "Depot des scripts et demarrage de l'enregistrement autonome sur la tablette..." 'Green'
    Invoke-Adb @('shell', "mkdir -p $D") | Out-Null
    foreach ($f in 'record.sh', 'snapshot.sh') {
        & $adb -s $script:serial push (Join-Path $PSScriptRoot "sleep-session\$f") "$D/$f" 2>&1 | Out-Null
    }
    Invoke-Adb @('shell', "chmod 755 $D/*.sh") | Out-Null
    # Lancé par le démon (root, hors adb) : survit à la coupure du Wi-Fi pendant la veille
    $r = Invoke-Daemon "SH|setsid sh $D/record.sh start </dev/null >$D/record.out 2>&1 &" 'SH_END'
    Start-Sleep -Seconds 3
    $hb = Invoke-Adb @('shell', "tail -n 1 $D/heartbeat.txt")
    if ($hb -match 'up=') {
        $script:recording = $true
        Write-Journal "  enregistrement en cours : $($hb.Trim())"
    } else {
        Write-Journal "  l'enregistrement ne semble pas tourner (demon : $($r -join ' ')). La seance continue, avec moins de traces." 'Yellow'
    }
}

function Stop-Record {
    if (-not (Test-Connected)) { [void](Wait-Connected 60) }
    Invoke-Daemon "SH|sh $D/record.sh stop" 'SH_END' | Out-Null
    $script:recording = $false
}

function Get-Results {
    Write-Journal "Rapatriement des enregistrements..." 'Green'
    if (-not (Test-Connected) -and -not (Wait-Connected 60)) {
        Write-Journal "Tablette injoignable : les enregistrements restent dans $D sur la tablette." 'Yellow'
        return
    }
    [void](Enable-AdbRoot)
    & $adb -s $script:serial pull $D $outDir 2>&1 | Out-Null
    & $adb -s $script:serial pull "/data/user/0/$P/files/Logs" (Join-Path $outDir 'carlauncher_logs') 2>&1 | Out-Null
    Set-Content -Path (Join-Path $outDir 'dmesg_final.txt') -Encoding UTF8 -Value (Invoke-Adb @('shell', 'dmesg'))
    Set-Content -Path (Join-Path $outDir 'getprop_final.txt') -Encoding UTF8 -Value (Invoke-Adb @('shell', 'getprop'))

    # Lignes clés, triées par heure (logcat complet de la tablette)
    $pattern = 'SleepSession|PowerDiag|TelemetryService|CanBus|CanableReader|MainActivity: .cran|ACC|mcu_services|McuManager|doWhenAccOnOff|onAccOnOff|QFSleep|[Bb]acklight|PowerManagerService|goToSleep|wakeUp|Going to sleep|Waking up|DisplayPowerController|UsbHostManager|USB disconnect|new .*USB device|PM: suspend|PM: resume|suspend entry|suspend exit'
    $logs = Get-ChildItem -Recurse (Join-Path $outDir 'cl_sleep') -Filter 'logcat.txt*' -ErrorAction SilentlyContinue | Sort-Object Name -Descending
    $resume = Join-Path $outDir 'resume.txt'
    if ($logs) {
        $logs | ForEach-Object { Select-String -Path $_.FullName -Pattern $pattern -Encoding UTF8 | ForEach-Object { $_.Line } } |
            Set-Content -Path $resume -Encoding UTF8
        Write-Journal "  lignes cles : $resume ($((Get-Content $resume).Count) lignes)"
    }
    Write-Journal ""
    Write-Journal "Tout est dans : $outDir" 'Green'
}

function Invoke-Cycle([int]$n) {
    Write-Host ""
    Write-Journal "=== Cycle $n ===" 'Cyan'
    [void](Read-Host "Contact MIS, CarLauncher affiche les infos CAN (vitesse, clim...). Entree quand c'est le cas")
    Send-Mark "cycle${n}_avant"
    Save-Snapshot "c${n}_avant"

    # Expérience « veille retardée » : un verrou de réveil noyau tenu 60 s empêche Android de
    # s'endormir. Montre si le MCU attend Android (USB conservée 60 s) ou coupe de lui-même.
    $delayed = Read-YesNo "Ce cycle avec VEILLE RETARDEE de 60 s (experience : le MCU attend-il Android ?)"
    if ($delayed) {
        # La tablette attend elle-même la coupure du contact (10 min max), puis tient le verrou 60 s à partir de là
        $r = Invoke-Daemon 'SH|(setsid sh -c ''i=0; while [ "$(getprop sys.qf.is.acc.on)" = true ] && [ $i -lt 600 ]; do sleep 1; i=$((i+1)); done; echo cl_sleep_test > /sys/power/wake_lock; log -t SleepSession WAKELOCK_pose_60s; sleep 60; echo cl_sleep_test > /sys/power/wake_unlock; log -t SleepSession WAKELOCK_retire'' </dev/null >/dev/null 2>&1 &) ; echo cl_sleep_armed' 'SH_END'
        if (($r -join ' ') -match 'cl_sleep_armed') {
            Write-Journal "  verrou de reveil arme : pose des la coupure du contact, tenu 60 s" 'Yellow'
        } else {
            Write-Journal "  verrou de reveil impossible ($($r -join ' ')) : cycle normal" 'Yellow'
            $delayed = $false
        }
        Send-Mark "cycle${n}_veille_retardee_$delayed"
    }

    Write-Host ""
    Write-Host "COUPE LE CONTACT maintenant. Le Wi-Fi de la tablette va tomber, c'est normal." -ForegroundColor Yellow
    Write-Host "Laisse la voiture eteinte au moins 2 minutes (10 minutes ou plus si tu peux : le bug est plus probable apres une vraie veille)." -ForegroundColor Yellow
    Write-Host "Note l'heure de coupure. Puis REMETS LE CONTACT et appuie sur Entree ici des que c'est fait." -ForegroundColor Yellow
    $off = Get-Date
    Write-Journal "-- consigne contact coupe donnee"
    [void](Read-Host "Entree quand le contact est REMIS")
    Write-Journal ("-- contact remis (environ {0:N0} min de veille)" -f ((Get-Date) - $off).TotalMinutes)

    Write-Host "Reconnexion a la tablette..." -ForegroundColor DarkGray
    if (-not (Wait-Connected 180)) {
        Write-Journal "Tablette injoignable apres 3 min (Wi-Fi ?). On continue sans instantane." 'Yellow'
    } else {
        [void](Enable-AdbRoot)
        Send-Mark "cycle${n}_reveil"
        Save-Snapshot "c${n}_reveil"
    }

    if (Read-YesNo "L'ecran est-il NOIR (ne PAS appuyer sur Retour pour l'instant) ?") {
        Send-Mark "cycle${n}_ecran_noir"
        Save-Snapshot "c${n}_ecran_noir"
        # Essai de correction : rallumer le rétroéclairage comme QF aurait dû le faire au réveil
        $fixed = $false
        foreach ($action in 'openBacklight', 'openBacklightBacklightKeyOff') {
            if ($fixed) { break }
            if (-not (Read-YesNo "Essayer de rallumer l'ecran par CarLauncher (QFApi.$action) ?")) { break }
            $r = Invoke-Daemon "QFACT|$action" 'Q'
            Write-Journal "  $action : $($r -join ' ')"
            Start-Sleep -Seconds 2
            $fixed = Read-YesNo "L'ecran s'est-il RALLUME ?"
            Send-Mark ("cycle${n}_${action}_" + $(if ($fixed) { 'rallume' } else { 'toujours_noir' }))
            Save-Snapshot "c${n}_apres_$action"
        }
        if (-not $fixed) {
            [void](Read-Host "Fais maintenant l'appui LONG sur Retour pour rallumer, puis Entree")
            Send-Mark "cycle${n}_apres_retour"
            Save-Snapshot "c${n}_apres_retour"
        }
    }

    Write-Host "Attends ~20 s que CarLauncher se reconnecte au CAN..." -ForegroundColor DarkGray
    Start-Sleep -Seconds 20
    if (Read-YesNo "Les infos CAN sont-elles revenues (vitesse 0, temperatures, clim...) ?") {
        Send-Mark "cycle${n}_can_ok"
    } else {
        Send-Mark "cycle${n}_can_muet"
        Save-Snapshot "c${n}_can_muet"
        Write-Host "On attend encore 40 s (le garde-fou peut agir)..." -ForegroundColor DarkGray
        Start-Sleep -Seconds 40
        $back = Read-YesNo "Revenues maintenant ?"
        Send-Mark ("cycle${n}_can_" + $(if ($back) { 'ok_tard' } else { 'toujours_muet' }))
        if (-not $back) { Save-Snapshot "c${n}_can_toujours_muet" }
    }
}

# ---------------------------------------------------------------- déroulé

try {
    Write-Host "Seance veille / reveil (bug de l'ecran noir) : lecture seule, rien n'est modifie." -ForegroundColor Green
    Write-Host "Prerequis : PC et tablette sur le meme Wi-Fi (partage de connexion du telephone par ex.), CANable branche."
    Write-Host "Le Wi-Fi doit revenir tout seul apres la veille : evite un reseau qui demande une connexion manuelle."
    if (-not $Ip) { $Ip = Read-Host "IP de la tablette" }
    $Ip = $Ip.Trim()
    $script:serial = if ($Ip -match ':\d+$') { $Ip } else { "${Ip}:9876" }
    $script:tabletHost = $script:serial -replace ':\d+$', ''
    Write-Journal "Tablette : $($script:serial) ; resultats : $outDir"

    & $adb connect $script:serial
    if (-not (Test-Connected)) {
        Write-Host "Tablette injoignable sur $($script:serial). Verifie le Wi-Fi et l'IP." -ForegroundColor Red
        exit 1
    }
    if (-not (Enable-AdbRoot)) { Write-Journal "adb root indisponible : certaines traces manqueront." 'Yellow' }

    $ping = Invoke-Daemon 'QF|getCustomPlatform' 'QF'
    Write-Journal "Demon root : $($ping -join ' ')"
    if ($ping -match 'injoignable|erreur') {
        Write-Host "Le demon root ne repond pas : l'enregistrement pendant la veille sera impossible." -ForegroundColor Yellow
        Write-Host "(La version de CarLauncher installee contient-elle les commandes SH/QF ? Relance install.bat sinon.)" -ForegroundColor Yellow
    }

    Get-StaticInfo
    if (Read-YesNo "Recuperer /system/framework maintenant (framework.jar ; quelques minutes) ?") { Get-Framework }

    Start-Record
    $n = 1
    do {
        Invoke-Cycle $n
        $n++
    } while (Read-YesNo "Refaire un cycle (le bug est intermittent : 2-3 cycles c'est bien) ?")
}
finally {
    if ($script:serial) {
        # Ceinture et bretelles : jamais de verrou de réveil laissé derrière (il viderait la batterie)
        Invoke-Daemon "SH|echo cl_sleep_test > /sys/power/wake_unlock 2>/dev/null; true" 'SH_END' | Out-Null
        if ($script:recording) { Stop-Record }
        Get-Results
    }
}
