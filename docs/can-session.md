# Séance de rétro-ingénierie du bus CAN (clim)

Fiche pour une séance guidée dans la voiture : Claude (sur le PC, connecté à la tablette en adb Wi-Fi) donne une action à la fois, l'utilisateur la fait sur la façade clim (ou dans l'app clim QF), Claude lit les changements de trames en direct et en déduit le décodage.

## Avant d'aller dans la voiture
- Installer sur la tablette la version de la branche `feature/nouvel-accueil` avec `install.bat` (c'est l'utilisateur qui le fait, jamais Claude).
- PC portable avec Claude Code ouvert dans ce projet (adb : `%LOCALAPPDATA%/Android/Sdk/platform-tools/adb`, build : `JAVA_HOME=~/.jdks/jbr-21.0.11 ./gradlew assembleDebug`).

## Mode autonome (sans Claude dans la voiture)
`can-session.bat [ip]` à la racine (script `tools/can-session.ps1`) : connexion, sniffer, déroulé ci-dessous consigne par consigne (repère MARK posé avant chaque action, valeur affichée tapée en note, changements vus affichés), puis STOP et rapatriement de la capture et du flux logcat dans `can_captures/<date>/`. Claude analyse ensuite la capture à partir des repères.

## Mise en place (dans la voiture, moteur tournant, à l'arrêt, CANable branché)
1. PC et tablette sur le même Wi-Fi (partage de connexion du téléphone). L'utilisateur donne l'IP de la tablette.
2. `adb connect <ip>:9876` : adb Wi-Fi toujours actif sur la tablette (port 9876, patch QF), sans autorisation à accepter.
3. Suivre le flux en direct (outil Monitor) : `adb logcat -s CanSniffer`.
4. Démarrer le sniffer (15 s d'apprentissage, l'utilisateur ne touche à rien) :
   `adb shell am broadcast -p com.rguilbeau.carlauncher -a com.rguilbeau.carlauncher.debug.sniffer.START --el learn_ms 15000`
   puis attendre la ligne `READY`.

Le sniffer ne fait qu'écouter : le CANable reste en mode silencieux (`m1`), rien n'est émis sur le bus.

## Commandes du sniffer
```
P=com.rguilbeau.carlauncher
# repère avant chaque action (libellé SANS espace, adb coupe aux espaces)
adb shell am broadcast -p $P -a $P.debug.sniffer.MARK --es label temp_G_moins
# état courant d'ids (tous si absent)
adb shell am broadcast -p $P -a $P.debug.sniffer.SNAPSHOT --es ids 1D0,1E3,1ED
# fin de séance (ferme la capture)
adb shell am broadcast -p $P -a $P.debug.sniffer.STOP
```
Lignes du flux :
- `CHG 1D0 B2 03>04 [b2+ b1- b0-] | 00 00 04 …` : octet 2 passé de 03 à 04, bits concernés (+ = passé à 1, - = passé à 0) ; les bits qui bougent tout seuls sont masqués.
- `NEW <id> …` : id apparu après l'apprentissage. `SNAP` : instantané. `MARK` : repère.
- Capture complète (format candump) : `/data/user/0/com.rguilbeau.carlauncher/files/can_capture/capture_*.log`, à récupérer à la fin avec `adb root` puis `adb pull`.

## Configuration de la voiture pendant la séance
- Contrôle clim de l'autoradio QF **désactivé** : son boîtier CAN n'envoie plus de commandes concurrentes.
- **Écran d'origine Peugeot rebranché** : il affiche les vraies valeurs (référence pour vérifier le décodage) et émet la trame `1ED` (écran → clim) pour la coupure de l'A/C et SYNC.

## Protocole pour les options de menu (A/C, SYNC)
Naviguer dans les menus de l'écran d'origine peut faire bouger des trames : on sépare la navigation du changement d'option.
1. Claude : « entre dans le menu de l'option … sans rien changer ». L'utilisateur y va puis répond « prêt ».
2. Claude pose un repère (MARK), puis dit **GO**. L'utilisateur active ou désactive l'option, puis répond « fait ».
3. Claude relève ce qui a bougé, puis refait l'inverse (nouveau MARK, nouveau GO) pour confirmer.

## Déroulé (une action à la fois : MARK, consigne, « fait » de l'utilisateur, lecture du flux)
1. Référence : 15 s sans rien toucher (apprentissage). Relever ce qu'émet l'écran d'origine au repos (`1ED` en continu ? rythme, contenu).
2. Température conducteur : un cran en dessous, un cran au-dessus, puis MIN, puis cran par cran jusqu'à MAX (relever tous les codes, comparer avec l'écran d'origine). Pareil côté passager.
3. Répartition conducteur : chaque position. Puis côté passager (trouver la trame de la répartition passager, piste `1E3`).
4. Soufflerie de 0 à 7, puis clim complètement arrêtée et rallumée.
5. AUTO : appui, puis sortie d'AUTO par la soufflerie, puis par la répartition (bits AUTO répartition et soufflerie).
6. Flux d'air : auto, air intérieur forcé (recyclage, bit A supposé), **air extérieur forcé** (bit à trouver). La maquette affiche un pictogramme pour chacun des deux modes forcés, rien en auto.
7. Désembuage **avant** (bit W supposé) et **arrière** (bit à trouver, peut-être dans une autre trame : lunette chauffante gérée par le BSI).
8. A/C : coupée puis rallumée via le menu de l'écran d'origine (protocole menu ci-dessus) → trame de commande (doc : `1ED` = `18`) et bit d'état renvoyé par le module clim.
9. SYNC (liaison G/D) : activé puis désactivé via le menu de l'écran d'origine (protocole menu) → trame de commande (doc : `1ED` = `00` liaison / `10` normal) ; vérifier aussi si la température passager suit la conducteur dans `1D0`.
   But de 8 et 9 : connaître le format et le rythme exacts pour émettre plus tard nous-mêmes depuis les interrupteurs A/C et SYNC de la barre clim.
10. STOP, récupérer la capture.

## Résultats de la séance du 2026-12-04
Capture : `can_captures/20261204_seance_clim/capture_20261204_111645.log` (gitignoré, 58 repères MARK). Écran d'origine pris comme référence.

**`1D0`** (module clim → bus, état **appliqué**, 7 octets, ~500 ms), décodée par `Frame1D0` (sauf températures et répartitions, en retard de ~1,2 s : lues dans `1E3`) :
- octet 0 : bit 7 clim éteinte, bit 6 impulsion bouton lunette arrière, bit 5 soufflerie manuelle (0 = auto), bit 4 désembuage avant, bit 1 A/C coupée, bit 0 vu seulement pendant le désembuage avant (?).
- octet 2, bits 0-3 : soufflerie, `0`-`7` = crans 1 à 8, `F` = OFF.
- octet 3 : répartition, bits 4-7 conducteur, bits 0-3 passager. Codes : 0 auto, 1 désembuage, 2 pieds, 3 visage, 4 pare-brise, 5 visage + pieds, 6 pare-brise + pieds, 8 pare-brise + visage + pieds.
- octet 4, bits 4-5 : flux d'air, `0` auto, `3` intérieur forcé, `2` extérieur forcé (`1` vu pendant le désembuage avant, traité comme auto).
- octets 5 / 6 : température conducteur / passager. `00` LO, `01`-`05` = 14-18 °C par 1, `06`-`10` = 18,5-23,5 °C par 0,5, `11` = 24, `12`-`15` = 25-28 °C par 1, `16` HI.

**`1E3`** (valeurs **affichées**, ~200 ms) : octets 2-6 = mêmes valeurs que `1D0`, sans délai (températures octets 2-3, répartitions octets 4-5 bits 4-7, soufflerie octet 6). Retard de `1D0` mesuré sur la capture : températures ~1,27 s, répartitions ~1,1 s, soufflerie 0. En butée, la température porte un drapeau : `0x20` au minimum, `0x56` au maximum (masquer avec `0x1F`). Confirmé par l'ancien projet CarCAN. `Frame1E3` lit températures et répartitions. Octet 0 : bit 7 intérieur forcé, bit 6 A/C coupée, bit 5 clim éteinte, bit 4 flux d'air auto, bit 3 voyant AUTO, bit 2 soufflerie auto, bit 1 impulsion bouton entrée d'air, **bit 0 = températures indépendantes (0 = SYNC)**. Octet 1 : bit 7 désembuage avant, bit 3 impulsion lunette. Le SYNC n'est pas utilisé par l'appli (décision du 2026-12-04).

**Lunette arrière** (état BSI) : `227` octet 1 bit 2 (aussi `24C` / `28C` octet 4 bit 5). Décodée par `Frame227`.

**`1ED`** (émise par le boîtier CAN de l'autoradio QF, pas par l'écran d'origine, ~250 ms, 1 octet) : bit 3 = A/C coupée, bit 4 = températures indépendantes. Valeurs : `10` normal, `18` A/C coupée, `00` SYNC, `08` SYNC + A/C coupée. Quand `1ED` bit 4 passe à 0, le module clim recopie lui-même la température conducteur côté passager ; toucher la température passager sur la façade casse la liaison.

Comportements notés :
- LO ou AUTO rallument l'A/C ; avec `1ED` = `18`, le boîtier QF la recoupe aussitôt (aller-retour de `1D0` octet 0 bit 1). AUTO ne tient pas A/C coupée.
- Le bouton désembuage avant n'a pas d'effet au second appui : on en sort par AUTO.
- L'écran d'origine ne permet pas de changer A/C ni SYNC : passer par l'app clim de l'autoradio.
- Non expliqués : `1D0` octet 0 bit 0 et octet 4 = `1` pendant le désembuage avant.

## Ce qui est en place dans le code
- `Frame1E3` (températures, répartitions), `Frame1D0` (soufflerie, AUTO soufflerie, clim éteinte, A/C, flux d'air, désembuage avant) et `Frame227` (lunette arrière), déclarées dans `FrameResolver` ; tests sur trames réelles dans `Frame1E3Test` et `Frame1D0Test`.
- `ClimState` : soufflerie 1 à 8 (`FAN_MAX`), répartition `ALL` (pare-brise + visage + pieds). `CardClim` affiche 8 barres.
- Simulateur (émulateur) : action `com.rguilbeau.carlauncher.debug.simulator.SET_CLIM` (extras dans la javadoc de `ReaderSimulatorPeugeot407`, utilise `Frame1D0.encode`, émet `1E3` + `1D0`, et `227` avec `rear`).
- Sniffer : `service/telemetry/canbus/sniffer/CanSniffer.java` et `CanSnifferReceiver.java`.

## Après la séance
- ~~Corriger `Frame1D0`, ajouter `Frame227`, tests sur trames réelles~~ (fait).
- Compiler, puis l'utilisateur réinstalle avec `install.bat` et on vérifie que la barre clim suit la façade.
## Décisions après la séance (2026-12-04)
- On garde le boîtier Hiworld en mode `[Peugeot] - [407] - [04-10(Remove)]` (l'écran d'origine sera retiré) : c'est lui qui émet `1ED`. Il recoupe l'A/C quand le module clim la rallume seul (AUTO, LO) si l'A/C est coupée dans l'appli QF : accepté.
- SYNC abandonné (retiré de la barre clim).
- Interrupteur A/C de la barre clim : **on n'émet rien sur le bus**. `QfClimCommand` se lie au service exporté de l'appli QF (`com.qf.vehicle.service.ACTION_CAN_SERVICE`, AIDL `ICanBusServiceFeature`, trouvé en décompilant) et appelle `forwardAcState(AcState)` (transaction 23) avec `mSettingType = 2` et `mAc` = état **actuel** : c'est le chemin de l'interrupteur A/C de l'appli QF, qui envoie au boîtier, par liaison série, la commande `0x3B`, sous-commande 2, valeur `!mAc`. Vérifié en voiture (2026-12-04 après-midi) : ON (`1ED` 18→10) et OFF (`1ED` 10→18), sans recoupe.
  - Ne marchent pas : le broadcast vocal `com.qf.vehicle.action_CANBUS_COMMAND` (`canbus_ac_ac_open/close`) arrive mais envoie l'inverse, donc rien ; les transactions « trame brute » (`generateNullProtocal`, `doCheckSumAndWriteData2Uart4CanBox`) renvoient vide, leur liaison série n'étant jamais initialisée par l'appli QF.
  - La disposition du `AcState` (141 champs) est celle du constructeur `AcState(Parcel)` de l'appli QF (son `writeToParcel` écrit un champ de plus) : à revérifier si l'appli QF est mise à jour.
- Le boîtier impose l'état A/C « voulu » (dernier choix fait par l'appli QF ou CarLauncher) : avec l'A/C coupée, le désembuage avant force l'A/C, le boîtier la recoupe en ~400 ms et la clim sort du désembuage. Avec l'A/C allumée, le désembuage tient. Comportement du boîtier, pas de CarLauncher. Parade : `DemistAcKeeper` (branché dans `TelemetryService`) rallume l'A/C via `QfClimCommand` dès que `1D0` montre l'entrée en désembuage avec l'A/C coupée juste avant ; l'A/C reste allumée ensuite.
- Séance de vérification de l'après-midi : températures sans retard (1E3), MIN/MAX, répartitions, soufflerie, AUTO, flux d'air, lunette arrière, popup QF absente : tout conforme. Captures dans `can_captures/20261204_seance_clim_v2/`.
- Popup clim de l'appli QF : désactivée par `adb shell settings put system KeyAcPopupWindow 1` (lu à chaque changement de clim par `VehicleSender.showBottomAcLayer` ; `0` ou absent = popup affichée).
