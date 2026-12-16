# Séance POC : Google Maps embarqué sur l'accueil

Branche `feature/embeded-maps` (ex-`test/embeded-maps`). Le code jetable du POC (`poc/EmbedLab`) a été remplacé
par la version propre : voir « Version propre » en fin de document. Les commandes `cmd ...` ci-dessous n'existent plus. Objectif : afficher la **vraie** app Google Maps (navigation comprise)
dans une zone de l'accueil, et pouvoir passer **la même instance** en plein écran et revenir.

Ce qu'on sait déjà (tiré de `hardware_dump`) :

- Android 10 (API 29), `ro.debuggable=1` et `ro.secure=0` : `adb shell` tourne déjà en root.
- `persist.sys.qf.use_freeform=true` et `persist.sys.multi_window=true` : le firmware QF utilise déjà les fenêtres libres.
- `ro.control_privapp_permissions=enforce` : une permission privilégiée demandée sans être déclarée dans
  `privapp-permissions-carlauncher.xml` fait planter le démarrage. Les deux fichiers doivent toujours changer ensemble.
- En priv-app, on n'obtient que `ACTIVITY_EMBEDDING`, `REAL_GET_TASKS` et `START_ACTIVITIES_FROM_BACKGROUND`.
  `INTERNAL_SYSTEM_WINDOW`, `MANAGE_ACTIVITY_STACKS`, `INJECT_EVENTS` et `CAPTURE_VIDEO_OUTPUT` sont réservées
  aux apps signées avec la clé de la plateforme. Tout le reste passe donc par le root (adb ou le démon).

Rôles : tu lances `install.bat` (priv-app + reboot). Je lance moi-même adb (logcat, am, settings, dumpsys,
`adb install -r` des APK de test).

## 0. Installation (toi)

1. Connecter le PC : `adb connect <ip>:9876` (partage de connexion du téléphone).
2. Lancer `install.bat`. `app\release\app-release.apk` contient déjà le build du POC, avec `ACTIVITY_EMBEDDING`
   et le démon. L'autoradio redémarre.

Ensuite, je pousse les itérations avec `adb install -r app-debug.apk` : même clé, même versionCode, sans reboot,
tant qu'on n'ajoute pas de permission.

## 1. Diagnostic (moi, environ 5 min)

```sh
adb shell getenforce                                    # SELinux enforcing / permissive
adb shell "ps -A | grep app_process"                    # le démon du .rc a-t-il démarré ? (seclabel su sur un build user)
adb logcat -d -s CarLauncherRoot | tail                 # « RootDaemon listening on port 9999 »
adb shell "dumpsys package com.google.android.apps.maps | grep -iE 'versionName|flags|resizeMode'"
adb shell settings get global enable_freeform_support
adb shell am stack list                                 # format réel, à comparer au parseur du démon
```

Si le démon ne tourne pas, je le lance à la main (root via adbd, sans reboot) :

```sh
adb shell 'CLASSPATH=$(pm path com.rguilbeau.carlauncher | cut -d: -f2) nohup app_process /system/bin com.rguilbeau.carlauncher.utils.root.RootDaemon >/dev/null 2>&1 &'
```

Je garde ce journal ouvert pendant toute la séance :

```sh
adb logcat -s EmbedLab CarLauncherRoot RootTcpClient ActivityTaskManager AndroidRuntime
```

## 2. Pilotage

Une zone de test noire se superpose à l'accueil, avec un bouton ⛶ (plein écran) et une ligne d'état
(piste, id d'écran, zone, dpi).

```sh
B="adb shell am broadcast -a com.rguilbeau.carlauncher.poc.EMBED"
$B --es cmd vd                  # piste 1 : écran virtuel + démon
$B --es cmd av                  # piste 2 : ActivityView
$B --es cmd ff                  # piste 3 : fenêtre libre
$B --es cmd full                # même instance en plein écran
$B --es cmd embed               # retour dans la zone
$B --es cmd off                 # retire la zone (Maps retombe sur l'écran principal)
# options : --es area card|column   --ei dpi 120   --ei flags 9   --ez auto false   --ez single true
```

Au retour sur l'accueil (onResume), si Maps est en plein écran, il est remis automatiquement dans la zone
(désactivable avec `--ez auto false`).

## 3. Piste 1 : écran virtuel + démon root (`cmd vd`)

C'est celle qui marchait en août, avec des écrans noirs. Différence majeure : l'écran virtuel n'est plus
détruit quand la surface disparaît (`setSurface(null)` puis `setSurface(nouvelle)`). Le POC ne peut donc
plus perdre Maps en route, ce qui était le suspect n°1 des écrans noirs.

À tester :

- [ ] Maps s'affiche ? (sinon : `--ei flags 1` pour PUBLIC seul, ou `--ei flags 0`)
- [ ] Tactile : tap, glisser, pincer pour zoomer (multi-touch), latence
- [ ] Lancer une navigation, guidage vocal, retour à l'accueil
- [ ] ⛶ puis touche Home : même instance, guidage conservé ?
- [ ] Écran éteint/rallumé, autre app ouverte puis retour : écran noir ?
- [ ] Ouvrir Maps depuis le tiroir d'apps pendant qu'il est embarqué : où apparaît-il ?
- [ ] Recherche au clavier : sur quel écran s'ouvre le clavier ?
- [ ] Lisibilité : `--ei dpi 120` (plus de carte, texte plus petit)
- [ ] `--es area card` (petite tuile) vs `column`

## 4. Piste 2 : ActivityView (`cmd av`)

C'est l'API cachée qu'utilise le CarLauncher d'AOSP sous Android 10. Si elle fonctionne, le tactile
passe directement, sans démon.

```sh
adb shell settings put global hidden_api_policy 1      # autorise les API cachées
adb shell am force-stop com.rguilbeau.carlauncher      # puis touche Home pour relancer l'accueil
```

- [ ] La classe existe sur ce firmware ? (`ActivityView unavailable` dans le journal sinon)
- [ ] Plantage à la création ? (SecurityException sur `reparentDisplayContent` / `setDisplayToSingleTaskInstance` → stack dans `AndroidRuntime`)
- [ ] `startActivity` refusé ? (probable si Maps n'a pas `allowEmbedded`) → le démon prend le relais (`EMBED`)
- [ ] Le tactile natif fonctionne ?

## 5. Piste 3 : fenêtre libre (`cmd ff`)

Maps est lancé en fenêtre libre (mode 5) aux bornes de la zone (rose transparente). Le démon impose
ensuite les bornes (`am task resize`).

- [ ] La fenêtre se pose bien sur la zone ? Barre de titre visible ?
- [ ] Toucher l'accueil à côté : Maps passe-t-il derrière l'accueil ?
- [ ] ⛶ (agrandit la fenêtre à 1280×720) puis Home : retour dans la zone ?

## 6. Fin de séance

```sh
$B --es cmd off
adb shell settings delete global hidden_api_policy
```

Pour revenir à la version normale : `install.bat` avec un build release de main.

## Résultats (séance du 2026-12-12)

**Piste 1 (écran virtuel + démon root) : validée.** Affichage, tactile (fluide, sans retard, multi-doigts),
navigation et guidage vocal, plein écran puis retour avec la même instance, démarrage à froid, autre app puis
retour, écran éteint/rallumé, ouverture depuis le tiroir d'apps, clavier de recherche : tout fonctionne.
Pistes 2 (ActivityView) et 3 (fenêtre libre) non testées, la piste 1 suffisant.

Ce que la séance a appris :

- Environnement : SELinux **permissive** ; le démon du `.rc` démarre bien au boot (root, `u:r:su:s0`).
- Le firmware QF **renvoie sur l'écran 0 tout `am start --display N`**, même en root et quelle que soit l'app
  (journal : `execute -start not from launcher`).
- Maps n'a pas `allowEmbedded` : un lancement par notre app avec `setLaunchDisplayId` est refusé
  (`SecurityException`, malgré `ACTIVITY_EMBEDDING`).
- **`am display move-stack <pile> <écran>` fonctionne**, à une condition : l'écran virtuel doit être allumé,
  c'est-à-dire l'accueil visible. Déplacé vers un écran virtuel éteint, Maps reste noir : WM le croit dessiné,
  mais SurfaceFlinger n'a aucun calque. C'est la cause des écrans noirs d'août.
- D'où la séquence à froid : `am start --windowingMode 5` (Maps en petite fenêtre, l'accueil reste visible),
  puis `move-stack`, puis `am task resize` (l'écran virtuel est en mode bureau à cause de
  `force_desktop_mode_on_external_displays=1`, et la tâche garde ses anciennes bornes). Environ 3 s.
- L'écran virtuel ne doit jamais être détruit quand la surface disparaît : `setSurface(null)` puis
  `setSurface(nouvelle)`.
- Le fond de la zone masquait le `SurfaceView` : il doit être transparent.
- En guidage, Home fait passer Maps en **PiP** (pile `pinned`, impossible à redimensionner) :
  `appops set com.google.android.apps.maps PICTURE_IN_PICTURE ignore`, fait par le démon à chaque `EMBED`.
- `MainActivity` n'interceptait pas Retour : Android fermait puis recréait l'accueil, ce qui détruisait l'écran
  virtuel. Retour est maintenant neutralisé (correctif utile aussi sur main).

### Essais pour la maquette (même séance)

- **Savoir si on est en navigation** : oui, par la notification Maps (`category=navigation`, déjà lue par
  `NotificationService`), aussi en mode embarqué. Contenu disponible : `title` = distance avant la manœuvre
  (parfois vide), `text` = instruction (« vers Av. du Général Niessel »), `subText` = « 13 min · 6,8 km ·
  Arrivée : 10:56 », `largeIcon` = flèche de manœuvre en bitmap **36×36** (petite, à agrandir ou à redessiner).
  Pas de « Puis… » ni de voies.
- **Mode épuré sur l'accueil / complet en plein écran** : oui, deux leviers combinables, à chaud, sans écran noir.
  - Densité de l'écran virtuel (`--es cmd dpi --ei dpi N`) : 120 = beaucoup de carte et bandeaux compacts
    (le meilleur pour l'accueil) ; 160 = défaut ; 200-240 = bandeaux énormes.
  - Rognage (`--es cmd crop --es crop g,h,d,b`) : l'écran virtuel déborde de la zone, qui le découpe.
    À 120 dpi, `0,130,75,85` cache le bandeau vert, la barre de temps de trajet et les boutons de droite :
    il reste la carte, la flèche et la bulle de vitesse. L'accueil peut alors afficher sa propre carte de
    guidage à partir de la notification.
  - En plein écran, Maps retrouve automatiquement son interface complète, et le rognage revient au retour.
  - À régler : Maps place le véhicule vers le bas de sa fenêtre. Rogner plus en haut qu'en bas, sinon
    la flèche sort de la zone.
- **Coins arrondis** : le `SurfaceView` ne se découpe pas sous Android 10, mais un masque dessiné par-dessus
  (couleur du fond `#07090B`, rayon 28 dp comme les cartes) suffit (`--ei corner 28`). On peut aussi dessiner
  nos propres éléments par-dessus la carte (le bouton ⛶ le prouve).
- **Lancer un trajet depuis l'accueil** (raccourcis Maison, Travail…) : `google.navigation:q=…` fonctionne, mais
  le firmware ouvre alors Maps en plein écran sur l'écran 0. Il faut le remettre dans la zone (`EMBED`) si on
  veut rester sur l'accueil.
- **Charge** (guidage embarqué) : Maps environ 25 % CPU et 580 Mo, SurfaceFlinger 27 %, CarLauncher 9 % ;
  il reste environ 830 Mo de RAM disponibles sur 3,8 Go.
- **Fragilités découvertes** :
  - Détruire l'écran virtuel quand Maps y est (ou y était quelques secondes avant) le renvoie de force sur
    l'écran 0, et peut casser sa fenêtre : écran noir ou blanc jusqu'à un `force-stop`. Il faut un seul écran
    virtuel, créé une fois et jamais détruit avec Maps dessus (le ramener explicitement d'abord).
  - **Toute recréation de `MainActivity` détruit l'écran virtuel** : changement de configuration (mode nuit,
    langue…), mise à jour de l'app. Il faut héberger l'écran virtuel hors de l'Activity (service ou
    Application), ou déclarer les `configChanges`.
  - Démarrage à froid : la petite fenêtre Maps est visible environ 2,5 s sur l'accueil avant d'être déplacée.
    À améliorer en la posant d'emblée aux coordonnées de la zone (`am task resize` juste après le lancement).
  - `input -d <écran>` ne fonctionne pas sur ce firmware : passer par le démon pour injecter du tactile.

### Corrections validées (même séance)

- **Écran virtuel hors de l'Activity** : il est global au processus (champs statiques d'`EmbedLab`, l'équivalent
  d'un service). À la destruction de `MainActivity`, on fait seulement `setSurface(null)`. La nouvelle activité
  récupère le même écran virtuel et lui redonne sa surface. Testé avec deux recréations d'affilée : Maps reste
  sur son écran virtuel sans jamais repasser par l'écran 0, et la zone est de nouveau affichée en environ 0,6 s.
  Limite : la mort du **processus** (mise à jour de l'app, crash) détruit quand même l'écran virtuel. Avant une
  mise à jour, il faut ramener Maps sur l'écran 0 (`FULL`). Dans la version propre, un vrai `Service` gardera le
  processus en vie quand l'activité n'existe plus.
- **Démarrage à froid sans flash** : le démon cherche la tâche Maps toutes les 100 ms après le lancement et la
  pose aux coordonnées écran de la zone (`EMBED|id|l|h|g|h|d|b`). Placement en environ 200 ms : l'écran de
  chargement de Maps apparaît directement dans la zone, puis la carte se charge sur place et passe sur l'écran
  virtuel sans saut visible (une seule image vide pendant le déplacement). Carte visible en environ 2,5 s.
  À prévoir dans la maquette : l'écran de chargement Maps (logo sur fond noir), ou notre propre écran d'attente
  par-dessus.

- **Cold and dark** (redémarrage complet de la tablette, `install.bat`) : validé. Au démarrage de l'accueil, la
  zone se réactive seule (réglages gardés dans `SharedPreferences` `poc_embed`, par défaut `vd`, 120 dpi, coins
  de 28 dp). Le client TCP réessaie la connexion au démon (20 × 1 s) au cas où l'accueil démarre avant lui.
  La réinstallation de l'app en cours de séance relance aussi la zone toute seule au retour sur l'accueil.

### Masquage avec glissement (test maquette)

- Bouton « › » au milieu du bord droit de la zone : la carte glisse vers la droite et sort de l'écran
  (350 ms, courbe `0.2, 0, 0, 1`). Une languette « ‹ » apparaît alors sur le bord droit de l'écran pour la rappeler.
  Par adb : `--es cmd hide|show|toggle`, avec `--ei anim <ms>` et `--ez park true|false`.
- Le glissement est fluide, Maps continue de dessiner pendant l'animation, et l'accueil (Musique, tuiles)
  apparaît dessous.
- Charge mesurée (Maps sans guidage) :

  | État | Maps | surfaceflinger |
  |---|---|---|
  | Visible | ~100 % (pic au réaffichage) | ~51 % |
  | Caché, écran virtuel branché | ~5 % | ~5 % |
  | Caché, écran virtuel débranché (`park`) | ~1 % | ~3 % |

  Cachée hors de l'écran, la carte ne coûte presque plus rien, même sans `park`. Avec `park`, Maps ne dessine
  plus du tout. Le réaffichage est instantané dans les deux cas, sans écran noir.

Points ouverts pour la version propre :

- **Touche Retour** : elle va au dernier écran touché. Après un geste sur la carte, Retour agit sur Maps
  (sortie du guidage puis fermeture). Décision : rendre le focus à l'écran 0 (voir « Version propre »).
- Le démon n'est pas sécurisé (port 9999 ouvert, shell root libre).
- Le démon de `/system` doit venir d'un build release à jour (`install.bat`) : c'est le cas depuis le test
  « cold and dark ».

## Version propre (carte sur l'accueil)

Design : docs/maquette (AccueilGuidage, AccueilTransition, CarteEtats, QuitterGuidage, CarteParametres) et
section « Carte sur l'accueil » du README de la maquette.

| Classe | Rôle |
|---|---|
| `service/notification/MapsGuidance` | État du guidage tiré de la notification de navigation de Maps (`NotificationService`) ; fin du guidage = disparition de *cette* notification |
| `manager/maps/MapsEmbed` | Écran virtuel global au processus, états `OFF / LOADING / READY / UNAVAILABLE`, `EMBED` au retour sur l'accueil, `FULL`, `RELAUNCH`, `RELEASE`, tactile, rognage proportionnel à la densité, surface débranchée hors guidage |
| `manager/maps/MapsSettings` | Interrupteur (vrai par défaut) et densité (120 dpi par défaut, choix 90 / 105 / 120 / 140 / 160) |
| `component/CardMapsZone` | Zone carte : surface, coins arrondis, bandeau de guidage / « Arrivé », pastille d'arrivée, ⛶, ✕ (confirmation, arrêt non branché), états chargement et indisponible (Relancer) |
| `component/HomeRightColumn` | Bascule animée musique + tuiles ↔ carte + musique compacte + panneau Tél. / Applis / Réglages ; retour à l'accueil 5 s après l'arrivée |
| `component/dialog/MapsSettingsDialog` | Paramètres › Carte sur l'accueil |

Démon root : commandes `EMBED`, `EMBED_IF`, `RELAUNCH` (force-stop puis `EMBED`), `FULL`, `RELEASE` (Maps rendu à
l'écran 0 puis accueil) ; il répond `EMBED_OK` ou `EMBED_NOMAPS`. Sans réponse en 15 s, ou démon injoignable, la
carte passe en « indisponible ». L'appli envoie `RELEASE` avant une auto-mise à jour (le processus est tué) et quand
la carte est désactivée.

Touche Retour : après chaque geste sur la carte, l'appli injecte un appui annulé sur l'écran 0 (640, 714) pour lui
rendre le focus ; Retour n'agit donc plus sur Maps. **À vérifier en voiture**, comme la détection « indisponible »,
le rognage aux densités autres que 120 dpi et l'arrêt du guidage par ✕ (à brancher).

Rappel : le démon ne se met à jour que par `install.bat` (APK de `/system`), jamais par l'auto-mise à jour.
