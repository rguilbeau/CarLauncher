# Séance veille / réveil (« bug de l'écran noir »)

Fiche pour une séance dans la voiture. But : comprendre ce qui se passe quand l'autoradio QF part en veille profonde (contact coupé) et se réveille (contact mis), et pourquoi, parfois, l'écran reste noir et les infos CAN ne reviennent pas.

Lecture seule, sauf deux essais proposés (et à accepter) pendant la séance : rallumer le rétroéclairage par `QFApi.openBacklight()` quand l'écran est noir, et retarder la veille de 60 s par un verrou de réveil.

## Ce qu'on sait déjà (lu dans `hardware_dump/QF_Framework.apk`)
- Le MCU voit le fil de contact (ACC) et prévient Android par liaison série : `McuManagerService.onAccStatusChanged` → `DefaultMcuStateListener.onAccOnOffChange`.
- Contact coupé : diffusion `com.qf.action.ACC_OFF`, `QFSleepWakeup.start(false)` (endort Android), `QFApi.closeBacklight()`.
- Contact mis : diffusion `com.qf.action.ACC_ON`, `QFSleepWakeup.start(true)`, puis `openBacklight()` **seulement si** `QFApi.getCurrentBacklight() == 0` (sinon journal « backlight is opened, not open again »).
- Appui long sur Retour = touche 315 → `QFKeyPolicy` bascule le rétroéclairage QF.
- `QFSleepWakeup` et `QFApi` sont dans le `framework.jar` du système, absent du dump : la séance le récupère.

## Avant d'aller dans la voiture
- Installer avec `install.bat` une version qui contient les commandes de diagnostic du démon root (`SH|`, `CLASSINFO|`, `QF|`), c'est-à-dire la branche `feature/embeded-maps` à partir du commit qui ajoute cette fiche.
- PC portable et tablette sur le même Wi-Fi qui se reconnecte tout seul (partage de connexion du téléphone).

## Lancement
`sleep-session.bat [ip]` à la racine (script `tools/sleep-session.ps1`). Déroulé :
1. connexion adb Wi-Fi (port 9876) et `adb root` ;
2. état statique : propriétés, réglages, services, fichiers init, et **méthodes des classes QF** (`QFApi`, `QFSleepWakeup`, `McuManager`, `VolumeManager`) listées par le démon ;
3. au choix, copie de `/system/framework` (dont `framework.jar`), quelques minutes en Wi-Fi ;
4. démarrage d'un **enregistrement autonome sur la tablette**, lancé par le démon root pour qu'il continue pendant la veille, quand le Wi-Fi est coupé (`tools/sleep-session/record.sh`) :
   - logcat complet (tous les tampons, journaux QF compris : tags `ACC`, `mcu_services`…) ;
   - journal du noyau (`/proc/kmsg` : mise en veille et réveil, USB) ;
   - relevé toutes les 2 s (`heartbeat.txt`) : heure, rétroéclairage, contact et rétroéclairage vus par QF, état de l'écran, périphériques USB. **Un trou dans les heures = la tablette dormait** ; on voit aussi quand le CANable (`ad50:60c4`) disparaît et revient ;
5. cycles guidés, à répéter 2 ou 3 fois (le bug est intermittent) :
   - contact mis, infos CAN affichées → instantané « avant » ;
   - couper le contact, attendre (au moins 2 min, 10 min ou plus si possible), remettre le contact ;
   - instantané « réveil » ;
   - au choix, **veille retardée** : un verrou de réveil noyau tenu 60 s (retiré tout seul) empêche Android de s'endormir ; on voit si le MCU attend Android (USB conservée) ou coupe de lui-même ;
   - écran noir ? → instantané, puis **essai de correction** : le démon appelle `QFApi.openBacklight()` (puis `openBacklightBacklightKeyOff()`), ce que QF aurait dû faire au réveil ; sinon appui long sur Retour, avec instantanés avant / après ;
   - infos CAN revenues ? Sinon, instantané « can_muet » et nouvelle attente ;
6. arrêt de l'enregistrement et rapatriement dans `sleep_captures/<date>/`.

Chaque instantané (`tools/sleep-session/snapshot.sh`) relève les propriétés QF, la luminosité Android, le rétroéclairage (sysfs), l'état power / display, l'alimentation (`/sys/class/power_supply`, au cas où une tension batterie y serait exposée), les verrous de réveil, l'USB et CarLauncher, plus `QFApi.getCurrentBacklight()`, `getPowerOffStatus()` et `isCodecOpen()` lus par le démon.

## Résultats (`sleep_captures/<date>/`)
- `deroule.txt` : le déroulé avec les heures et les réponses ;
- `resume.txt` : lignes clés du logcat (QF, CarLauncher, power, USB, veille noyau), dans l'ordre ;
- `cl_sleep/` : logcat complet, `kmsg.txt`, `heartbeat.txt`, instantanés ;
- `statique/` : état statique et `classe_*.txt` ;
- `system_framework/` : copie de `/system/framework` (à décompiler : `QFSleepWakeup`, `QFApi`) ;
- `carlauncher_logs/` : journaux CarLauncher (lignes `PowerDiag`, `TelemetryService`, `CanBus`, `CanableReader`).

## Questions auxquelles la séance doit répondre
- Au réveil, `onAccOnOffChange(true)` / `doWhenAccOnOff` arrive-t-il, et quelle branche (rallumage ou « not open again ») ?
- Que vaut `getCurrentBacklight()` quand l'écran est noir ?
- Le MCU coupe-t-il l'USB dès le contact coupé, ou après l'annonce de veille d'Android (`send arm status: MPU_GOTO_SLEEP`) ?
- Le CANable revient-il sur l'USB au réveil, et CarLauncher s'y reconnecte-t-il (garde-fou, redémarrage du lecteur) ?
- `openBacklight()` rallume-t-il l'écran noir ? (si oui : correction automatique possible au réveil)
- La protection batterie : la séance ne peut pas la trancher (l'arrêt complet arrive après des jours). Ce sont les journaux de démarrage de CarLauncher (`PowerDiag` : raison du démarrage, « dernier contact coupé il y a … ») qui la montreront sur la durée.
