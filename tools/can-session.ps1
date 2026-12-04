# Séance de rétro-ingénierie du bus CAN (clim), en autonomie dans la voiture.
#
# Le script se connecte à la tablette en adb Wi-Fi, démarre le sniffer, puis donne les consignes
# une par une (voir docs/can-session.md). Pour chaque consigne, il pose un repère (MARK) dans la
# capture, attend que l'action soit faite, puis affiche les changements de trames vus.
# À la fin (ou sur q / Ctrl+C), il arrête le sniffer et rapatrie la capture dans can_captures/.
#
# Le sniffer ne fait qu'écouter : rien n'est émis sur le bus.
#
# Lancement : can-session.bat [ip_de_la_tablette]

param([string]$Ip)

$ErrorActionPreference = 'Continue'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

$P = 'com.rguilbeau.carlauncher'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
if (-not (Test-Path $adb)) { $adb = 'adb' }

$projectRoot = Split-Path -Parent $PSScriptRoot
$outDir = Join-Path $projectRoot ('can_captures\' + (Get-Date -Format 'yyyyMMdd_HHmmss'))
New-Item -ItemType Directory -Force $outDir | Out-Null

$script:serial = $null
$script:logProc = $null
$script:logFile = $null
$script:logPart = 0
$script:seen = 0
$script:started = $false
$script:quit = $false

# ---------------------------------------------------------------- adb et sniffer

function Send-Sniffer([string]$action, [string[]]$extra = @()) {
    & $adb -s $script:serial shell am broadcast -p $P -a "$P.debug.sniffer.$action" @extra | Out-Null
}

function ConvertTo-Label([string]$text) {
    return ($text.Trim() -replace '[^A-Za-z0-9_.+-]', '_')
}

function Send-Mark([string]$label) {
    Send-Sniffer 'MARK' @('--es', 'label', (ConvertTo-Label $label))
}

function Start-LogCapture {
    $script:logPart++
    $script:logFile = Join-Path $outDir ("logcat_{0}.txt" -f $script:logPart)
    $errFile = Join-Path $outDir ("logcat_{0}_err.txt" -f $script:logPart)
    $script:seen = 0
    $script:logProc = Start-Process -FilePath $adb -NoNewWindow -PassThru `
        -ArgumentList @('-s', $script:serial, 'logcat', '-v', 'time', '-T', '1', '-s', 'CanSniffer') `
        -RedirectStandardOutput $script:logFile -RedirectStandardError $errFile
    Start-Sleep -Milliseconds 800
}

function Test-LogCapture {
    if ($script:logProc -and $script:logProc.HasExited) {
        Write-Host "  (flux logcat coupé, reconnexion...)" -ForegroundColor Yellow
        & $adb connect $script:serial | Out-Null
        Start-LogCapture
    }
}

# Lignes du sniffer arrivées depuis le dernier appel (préfixe logcat retiré).
function Read-NewLines {
    if (-not (Test-Path $script:logFile)) { return @() }
    $fs = [IO.File]::Open($script:logFile, 'Open', 'Read', 'ReadWrite')
    try {
        $sr = New-Object IO.StreamReader($fs, [Text.Encoding]::UTF8)
        $all = $sr.ReadToEnd() -split "`r?`n"
    } finally { $fs.Close() }
    # La dernière ligne peut être incomplète : on la relira au prochain appel
    $complete = [Math]::Max(0, $all.Count - 1)
    $new = @()
    for ($i = $script:seen; $i -lt $complete; $i++) {
        if ($all[$i] -match 'CanSniffer\s*\(\s*\d+\):\s?(.*)$') { $new += $Matches[1] }
    }
    $script:seen = [Math]::Max($script:seen, $complete)
    return $new
}

# Affiche les changements vus ; renvoie leur nombre.
function Show-Changes {
    Start-Sleep -Milliseconds 1500
    $lines = @(Read-NewLines | Where-Object { $_ -match '^(CHG|NEW|SNAP)' })
    if ($lines.Count -eq 0) {
        Write-Host "  Aucun changement vu." -ForegroundColor Yellow
        return 0
    }
    $max = 15
    $lines | Select-Object -First $max | ForEach-Object { Write-Host "  $_" -ForegroundColor DarkGray }
    if ($lines.Count -gt $max) { Write-Host ("  ... et {0} autres" -f ($lines.Count - $max)) -ForegroundColor DarkGray }
    return $lines.Count
}

# ---------------------------------------------------------------- étapes

# Renvoie 'ok', 'skip', 'end' (fin de série) ou 'quit'.
function Invoke-Step([string]$label, [string]$consigne, [switch]$series) {
    if ($script:quit) { return 'quit' }
    Test-LogCapture
    $attempt = 0
    while ($true) {
        $attempt++
        $markLabel = if ($attempt -gt 1) { "${label}_essai$attempt" } else { $label }
        Write-Host ""
        Write-Host "[$markLabel] $consigne" -ForegroundColor Cyan
        $null = Read-NewLines   # oublie ce qui est arrivé avant le repère
        Send-Mark $markLabel
        $help = "Fais l'action, puis Entree. (texte = note, ex. la valeur affichee ; s = passer"
        if ($series) { $help += " ; f = fin de la serie" }
        $help += " ; q = arreter)"
        $answer = Read-Host $help
        switch -Regex ($answer.Trim()) {
            '^q$' { Send-Mark "${markLabel}_arret"; $script:quit = $true; return 'quit' }
            '^s$' { Send-Mark "${markLabel}_passe"; return 'skip' }
            '^f$' { Send-Mark "${markLabel}_fin_serie"; return 'end' }
            '^$' { }
            default { Send-Mark "${markLabel}_note_$answer" }
        }
        $count = Show-Changes
        if ($count -gt 0) { return 'ok' }
        $again = Read-Host "  r = refaire l'action, Entree = continuer quand meme"
        if ($again.Trim() -ne 'r') { return 'ok' }
    }
}

function Invoke-Series([string]$prefix, [string]$consigne, [int]$max) {
    for ($i = 1; $i -le $max; $i++) {
        $res = Invoke-Step ('{0}_{1:D2}' -f $prefix, $i) "$consigne (n. $i)" -series
        if ($res -eq 'end' -or $res -eq 'quit') { return }
    }
}

function Invoke-Wait([string]$label, [string]$consigne, [int]$seconds, [string]$snapIds) {
    if ($script:quit) { return }
    Write-Host ""
    Write-Host "[$label] $consigne" -ForegroundColor Cyan
    $null = Read-NewLines
    Send-Mark $label
    for ($s = $seconds; $s -gt 0; $s--) {
        Write-Host -NoNewline "`r  Ne touche a rien : $s s   "
        Start-Sleep -Seconds 1
    }
    Write-Host ""
    if ($snapIds) { Send-Sniffer 'SNAPSHOT' @('--es', 'ids', $snapIds) }
    $null = Show-Changes
}

function Write-Section([string]$title) {
    if ($script:quit) { return }
    Write-Host ""
    Write-Host "==================== $title ====================" -ForegroundColor Green
}

# ---------------------------------------------------------------- fin de séance

function Stop-Session {
    if (-not $script:started) { return }
    $script:started = $false
    Write-Host ""
    Write-Host "Arret du sniffer..." -ForegroundColor Green
    Send-Sniffer 'SNAPSHOT'
    Send-Sniffer 'STOP'
    Start-Sleep -Seconds 2
    Read-NewLines | Where-Object { $_ -match '^STOP' } | ForEach-Object { Write-Host "  $_" }
    if ($script:logProc -and -not $script:logProc.HasExited) { Stop-Process -Id $script:logProc.Id -Force }

    Write-Host "Recuperation de la capture (adb root)..." -ForegroundColor Green
    & $adb -s $script:serial root | Out-Null
    $ok = $false
    for ($i = 0; $i -lt 10 -and -not $ok; $i++) {
        Start-Sleep -Seconds 2
        & $adb connect $script:serial | Out-Null
        $ok = ((& $adb -s $script:serial get-state 2>$null) -eq 'device')
    }
    if ($ok) {
        & $adb -s $script:serial pull "/data/user/0/$P/files/can_capture" $outDir
    }
    if ($ok -and (Get-ChildItem -Recurse $outDir -Filter 'capture_*.log')) {
        Write-Host ""
        Write-Host "Capture enregistree dans : $outDir" -ForegroundColor Green
    } else {
        Write-Host ""
        Write-Host "La capture n'a pas pu etre rapatriee. Elle est toujours sur la tablette ; a faire plus tard :" -ForegroundColor Yellow
        Write-Host "  adb connect $($script:serial)"
        Write-Host "  adb root"
        Write-Host "  adb connect $($script:serial)"
        Write-Host "  adb pull /data/user/0/$P/files/can_capture `"$outDir`""
    }
    Write-Host "Le flux du sniffer (logcat) est aussi dans : $outDir"
}

# ---------------------------------------------------------------- déroulé

try {
    Write-Host "Seance CAN clim : le sniffer ne fait qu'ecouter, rien n'est emis sur le bus." -ForegroundColor Green
    Write-Host "Prerequis : moteur tournant, a l'arret, CANable branche, PC et tablette sur le meme Wi-Fi."
    if (-not $Ip) { $Ip = Read-Host "IP de la tablette" }
    $Ip = $Ip.Trim()
    $script:serial = if ($Ip -match ':\d+$') { $Ip } else { "${Ip}:9876" }

    & $adb connect $script:serial
    if ((& $adb -s $script:serial get-state 2>$null) -ne 'device') {
        Write-Host "Tablette injoignable sur $($script:serial). Verifie le Wi-Fi et l'IP." -ForegroundColor Red
        exit 1
    }
    if (-not (& $adb -s $script:serial shell pidof $P)) {
        Write-Host "L'application CarLauncher ne tourne pas sur la tablette. Ouvre-la puis relance." -ForegroundColor Red
        exit 1
    }

    Start-LogCapture
    $null = Read-NewLines   # ignore la derniere ligne d'une seance precedente (logcat -T 1)
    Write-Host ""
    Write-Host "Demarrage du sniffer : apprentissage de 15 s, NE TOUCHE A RIEN." -ForegroundColor Cyan
    Send-Sniffer 'START' @('--el', 'learn_ms', '15000')
    $script:started = $true
    $ready = $false
    for ($i = 0; $i -lt 60 -and -not $ready; $i++) {
        Start-Sleep -Seconds 1
        foreach ($l in Read-NewLines) {
            if ($l -match '^(START|READY)') { Write-Host "  $l" }
            if ($l -match '^READY') { $ready = $true }
        }
    }
    if (-not $ready) {
        Write-Host "Pas de READY apres 60 s : le CANable est-il branche et lu par l'app ?" -ForegroundColor Red
        exit 1
    }
    Send-Sniffer 'SNAPSHOT'

    Write-Section "Temperature conducteur"
    Invoke-Step 'temp_G_moins1' "Temperature CONDUCTEUR : un cran en DESSOUS. Tape la valeur affichee." | Out-Null
    Invoke-Step 'temp_G_plus1' "Temperature conducteur : un cran au DESSUS. Tape la valeur affichee." | Out-Null
    Invoke-Step 'temp_G_MIN' "Temperature conducteur au MINIMUM (jusqu'en butee). Tape la valeur affichee." | Out-Null
    Invoke-Series 'temp_G_cran' "Temperature conducteur : UN cran au-dessus, tape la valeur affichee ; f quand le MAX est atteint" 30

    Write-Section "Temperature passager"
    Invoke-Step 'temp_D_moins1' "Temperature PASSAGER : un cran en DESSOUS. Tape la valeur affichee." | Out-Null
    Invoke-Step 'temp_D_plus1' "Temperature passager : un cran au DESSUS. Tape la valeur affichee." | Out-Null
    Invoke-Step 'temp_D_MIN' "Temperature passager au MINIMUM. Tape la valeur affichee." | Out-Null
    Invoke-Series 'temp_D_cran' "Temperature passager : UN cran au-dessus, tape la valeur affichee ; f quand le MAX est atteint" 30
    Invoke-Step 'temp_confort' "Remets une temperature confortable des deux cotes (ex. 21). Tape les valeurs." | Out-Null

    Write-Section "Repartition"
    Invoke-Series 'repart_G' "Repartition CONDUCTEUR : position suivante, decris-la (ex. pieds, visage, parebrise+pieds) ; f quand tu es revenu a la premiere" 12
    Invoke-Series 'repart_D' "Repartition PASSAGER : position suivante, decris-la ; f quand tu es revenu a la premiere" 12

    Write-Section "Soufflerie"
    Invoke-Step 'souffl_min' "Soufflerie au MINIMUM. Tape le niveau affiche." | Out-Null
    Invoke-Series 'souffl_cran' "Soufflerie : UN cran de plus, tape le niveau affiche ; f quand le MAX est atteint" 10
    Invoke-Step 'clim_off' "ARRETE completement la clim (bouton OFF)." | Out-Null
    Invoke-Step 'clim_on' "RALLUME la clim." | Out-Null

    Write-Section "AUTO"
    Invoke-Step 'auto_on' "Appuie sur AUTO." | Out-Null
    Invoke-Step 'auto_sortie_souffl' "Change la SOUFFLERIE d'un cran (sortie d'AUTO par la soufflerie). Note ce qui s'affiche." | Out-Null
    Invoke-Step 'auto_on2' "Appuie de nouveau sur AUTO." | Out-Null
    Invoke-Step 'auto_sortie_repart' "Change la REPARTITION (sortie d'AUTO par la repartition). Note ce qui s'affiche." | Out-Null
    Invoke-Step 'auto_on3' "Appuie de nouveau sur AUTO." | Out-Null

    Write-Section "Recyclage et visibilite"
    Invoke-Step 'recyclage_on' "Active le RECYCLAGE." | Out-Null
    Invoke-Step 'recyclage_off' "Desactive le recyclage." | Out-Null
    Invoke-Step 'visibilite_on' "Active VISIBILITE / desembuage avant." | Out-Null
    Invoke-Step 'visibilite_off' "Desactive visibilite." | Out-Null

    Write-Section "A/C (facade)"
    Invoke-Step 'ac_off' "Si la facade a un bouton A/C : coupe l'A/C (sinon s)." | Out-Null
    Invoke-Step 'ac_on' "Rallume l'A/C (sinon s)." | Out-Null

    Write-Section "App clim QF de l'autoradio"
    Invoke-Step 'qf_ouvrir' "Ouvre l'app clim QF sur l'autoradio (sans rien changer)." | Out-Null
    Invoke-Wait 'qf_repos' "App QF ouverte, on observe 1ED sans rien toucher." 20 '1ED,1D0,1E3'
    Invoke-Step 'qf_AC_off' "Dans l'app QF : coupe l'A/C." | Out-Null
    Invoke-Step 'qf_AC_on' "Dans l'app QF : rallume l'A/C." | Out-Null
    Invoke-Step 'qf_liaison_on' "Dans l'app QF : active la liaison G/D (mode mono), sinon s." | Out-Null
    Invoke-Step 'qf_liaison_off' "Dans l'app QF : desactive la liaison G/D, sinon s." | Out-Null
    Invoke-Step 'qf_temp_plus' "Dans l'app QF : temperature conducteur +1 cran. Tape la valeur." | Out-Null
    Invoke-Step 'qf_temp_moins' "Dans l'app QF : temperature conducteur -1 cran. Tape la valeur." | Out-Null
    Invoke-Step 'qf_souffl_plus' "Dans l'app QF : soufflerie +1. Tape le niveau." | Out-Null
    Invoke-Step 'qf_souffl_moins' "Dans l'app QF : soufflerie -1. Tape le niveau." | Out-Null
    Invoke-Series 'qf_autre' "Dans l'app QF : une AUTRE commande, decris-la ; f quand il n'y en a plus" 10
    Invoke-Wait 'qf_repos_fin' "Derniere observation au repos." 10 '1ED'

    Write-Section "Termine"
} finally {
    Stop-Session
}
