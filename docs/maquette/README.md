# CarLauncher — maquette de référence

Maquette du launcher (tablette Android, Peugeot 407), faite sur le canevas Design de Claude.
Lien d'origine (privé) : https://claude.ai/artifact/A8m3oF9UCiAbLCNQX2nh3X

Les fichiers `.dc.html` sont du HTML avec styles en ligne. Ils ne s'ouvrent pas seuls dans un navigateur (ils dépendent du runtime du canevas, `support.js`, non inclus), mais toutes les couleurs, tailles, marges et icônes SVG y sont lisibles telles quelles : c'est la référence à reproduire dans l'app.

## Fichiers

### Écrans (1280×720)
| Fichier | Contenu |
|---|---|
| `Main.dc.html` | Écran d'accueil |
| `AppDrawer.dc.html` | Toutes les applications |
| `Logs.dc.html` | Journaux (Paramètres › Développeur) |
| `AccueilGuidage.dc.html` | Accueil pendant un guidage : colonne gauche empilée, carte Google Maps pleine hauteur à droite |
| `AccueilCarteMasquee.dc.html` | Accueil pendant un guidage, carte masquée : accueil classique, tuile Navigation enrichie |
| `AccueilTransition.dc.html` | Transition accueil ↔ guidage, masquage et retour de la carte (animée, boucle 20 s) |

### Popups par-dessus l'accueil (1280×720)
| Fichier | Contenu |
|---|---|
| `Parametres.dc.html` | Popup Paramètres (accent jour / nuit, liens, Lecture auto rapide, version) |
| `AppChooser.dc.html` | « Choisir une application » (appui long) |
| `TripReset.dc.html` | Confirmation d'effacement du trajet du jour |
| `AlerteAccueil.dc.html` | Accueil avec une popup véhicule DANGER (sans voile) |
| `ClimOverlay.dc.html` | Barre clim en overlay par-dessus une autre appli (navigation) |
| `DoorOverlay.dc.html` | Popup ouvrants par-dessus l'accueil (démo interactive) |
| `AlerteOuvrants.dc.html` | Message véhicule et popup ouvrants empilés |
| `CarteParametres.dc.html` | Paramètres › Carte sur l'accueil (interrupteur, densité) |
| `CouleurAccent.dc.html` | Paramètres › Couleur d'accent (onglets Jour / Nuit, couleurs de base, sélecteur, aperçu) |
| `Redemarrer.dc.html` | Paramètres › Redémarrer (application ou tablette, puis « Redémarrage… ») |

### Planches d'états
| Fichier | Contenu |
|---|---|
| `ClimStates.dc.html` | Tous les états de la barre clim + légende des codes DDD |
| `MusicStates.dc.html` | États de la carte musique, normale et compacte |
| `CarteEtats.dc.html` | États de la zone carte (chargement, guidage, arrivée, indisponible) |
| `WeatherStates.dc.html` | Icônes météo jour/nuit + états de la carte horloge |
| `UpdateStates.dc.html` | Dialogues de mise à jour |
| `LogsDialogs.dc.html` | Dialogues des journaux (export, erreur, vider) |
| `AlertStates.dc.html` | Popups INFO / WARNING / DANGER |
| `DoorStates.dc.html` | États de la popup ouvrants |
| `AutonomieEtats.dc.html` | Autonomie dans l'arc de régime : normale et inconnue (accueil et guidage) |

### Composants
| Fichier | Taille | Contenu |
|---|---|---|
| `ClockCard.dc.html` | 500×184 (compact 500×148) | Horloge, date, météo, sélecteur Jour/Nuit ; mode compact pour l'accueil en guidage |
| `WeatherIcon.dc.html` | 28×28 (variable) | Icône météo (6 types × jour/nuit) |
| `MusicCard.dc.html` | 724×180 | Lecteur audio (5 états) |
| `MusicCompact.dc.html` | 500×124 | Lecteur audio compact (accueil en guidage, colonne de gauche) |
| `NavTile.dc.html` | 354×134 | Tuile Navigation (l'accueil n'utilise que l'état « Lancer le GPS ») |
| `ClimBar.dc.html` | 1240×96 | Barre clim |
| `VehicleAlert.dc.html` | 640×160 | Popup message véhicule |
| `DoorPopup.dc.html` | 640×240 | Popup ouvrants |

`canvas.json` : disposition des planches sur le canevas.

## Zone réservée à l'overlay Android

Un overlay Android occupe le haut de l'écran. La barre Android mesure 72 px : **tous les écrans commencent à 88 px** (72 px + 16 px d'espacement, `@dimen/ui_overlay_top`). Les popups se centrent dans la zone située en dessous (de 88 px à 700 px) et n'empiètent jamais sur la bande. Le voile sombre derrière les popups de l'app (Paramètres, choix d'appli, confirmations) couvre tout l'écran. Écran de la tablette : 1280×720 à 160 dpi, donc 1 dp = 1 px. Dans la maquette, la bande est marquée par un cadre en pointillés (réglage « zoneOverlay ») qui n'existe pas dans l'app.

## Mise en page de l'accueil (1280×720)

- Marges : 88 px en haut, 20 px sur les côtés et en bas. Espacement entre blocs 16 px, rayon des cartes 28 px.
- Ligne principale de 500 px de haut, puis la barre clim (96 px) sur toute la largeur.
- Colonne gauche 500 px :
  - carte horloge (184 px) : date, météo, heure, sélecteur Jour/Nuit ;
  - carte Conduite (300 px) : **arc de régime** avec la vitesse au centre, plus le trajet du jour. Un bouton rond 44 px avec une icône poubelle, à droite de « Aujourd'hui », ouvre la confirmation d'effacement.
- Colonne droite 724 px :
  - carte musique (180 px), avec la pochette en 144 px ;
  - grille 2×2 de tuiles 354×134 : Navigation | Paramètres, puis Téléphone | Applications.
- Thème sombre uniquement. Jour/Nuit ne change que la luminosité de l'écran.

### Arc de régime
L'arc fait 270° (`stroke-dasharray` 311 sur 415) et le remplissage en accent est proportionnel au régime, plein à 7000 tr/min, comme le compte-tours de la 407. De 6000 à 7000 tr/min, la piste est grillagée en gris `#454D59` (mailles de 4,5, traits de 1,3 sur la boîte de 160, en diagonale) pour signaler la fin de plage (le moteur coupe vers 6500) sans couleur d'alerte ; le remplissage en accent passe par-dessus. La vitesse est au centre (48 px, taille fixe). Le régime n'est pas écrit en chiffres : l'arc suffit.

### Autonomie
Dans l'ouverture en bas de l'arc, centrée, collée au bas du bloc de 204 px : pompe 20 px, chiffre en Compteur 407 22 px `#C9CED6`, « km » 16 px ; pompe et « km » en `#9AA3AF`. En guidage (arc de 164 px) : collée au bas, pompe 17 px, chiffre 19 px, « km » 15 px. Source : trame CAN `221`, octets 3–4 (km).
- Pas de couleur de réserve : l'affichage reste toujours gris (l'alerte carburant passe déjà par les messages véhicule).
- Inconnue (`FFFF` dans la trame ou CAN muet) : `-- km`, comme `--°C`.
- Le niveau en % (trame `161`, octet 3) n'est pas affiché.

## Couleurs

| Rôle | Valeur |
|---|---|
| Fond écran | `#07090B` |
| Cartes | `#14171C` |
| Surfaces secondaires (ronds d'icônes, boutons) | `#1B1F26` |
| Surfaces dans une liste de popup | `#262B33` |
| Pistes, séparateurs | `#232830` |
| Éléments inactifs (flèches, barres) | `#2A313B` |
| Texte principal | `#F2F4F7` |
| Texte secondaire | `#9AA3AF` |
| Texte intermédiaire | `#C9CED6` |
| Soleil / lune (Jour/Nuit, météo) | `#FFB547` |
| Nuages / pluie / neige | `#C9CED6` / `#7CC4FF` / `#F2F4F7` |
| Texte posé sur l'accent | `#06231E` / `#0B0D10` |
| Action destructive (effacer, vider), badge DEV | `#FF6B6B`, fond `#2A1517` |

Couleurs d'accent : une pour le jour, une pour la nuit, choisies dans Paramètres › Couleur d'accent. Le mode suit le bouton Jour / Nuit (luminosité de l'écran).
- Jour, vives : Menthe `#5EEAD4` (défaut), Bleu `#7CC4FF`, Lavande `#B9A6FF`, Rose `#FF8FC7`, Corail `#FF8A7A`, Ambre `#FFB547`, Citron `#B7F36A`, Blanc `#E6EAF0`.
- Nuit, plus douces : Menthe `#2FB39C` (défaut), Bleu `#4C8FE0`, Lavande `#8F7FE0`, Rose `#D9659E`, Rouge `#EA5A50`, Orange `#E8833A`, Ambre `#D9A23A`, Ardoise `#8A94A3`.
- Couleur personnalisée au sélecteur (saturation-luminosité + teinte). Le texte posé sur l'accent passe en `#F2F4F7` si le contraste avec `#0B0D10` est sous 4,5:1. Avertissements : « Trop sombre » (contraste < 3:1 sur `#1B1F26`), « Très lumineuse » la nuit (luminance > 0,5), « Un peu sombre en plein soleil » le jour (luminance < 0,18).
L'accent sert à : icônes des tuiles, bouton lecture, progressions, arc de régime, flèches de répartition actives, barres de soufflerie, voyants actifs, interrupteur A/C, coche de sélection. Les tuiles elles-mêmes restent grises (pas de tuile pleine couleur, sinon elle paraît sélectionnée).

Popups véhicule : INFO `#7CC4FF`, WARNING `#FFB547`, DANGER `#FF6B6B` (fond de carte `#2A1517`).

## Typographie

- Texte : Inter. Chiffres (heure, vitesse, températures, distances, versions) : **« Compteur 407 »**, la police Michroma (OFL) retouchée pour ressembler au compteur de la 407 (« 1 » sans pied et resserré, « ° » remonté) ; les décimales s'écrivent avec un point. Elle est générée par `tools/fonts/build_compteur407.py`. Journaux : police monospace.
- Heure 76 px (la police est large : l'heure tient à côté du sélecteur Jour/Nuit), vitesse 48 px (taille fixe), km du jour 52 px, durée de conduite 32 px, distance de guidage 34 px, températures clim 34 px, température extérieure 26 px.
- Titres de popup 30 px, titres des tuiles de l'accueil 28 px (sous-titres 18 px, pastille d'icône 60 px, icône 28 px), sous-titres 16 px ailleurs, petits titres en majuscules 15 px (14 px dans la barre clim).

## Carte horloge et météo

- La température vient du bus CAN (trame `0F6`) ; elle affiche `--°C` si le CAN ne répond pas.
- L'icône vient du code Open-Meteo : 0 soleil ; 1–2 soleil + nuages ; 3 et autres codes nuages ; 51–67 pluie ; 71–77 neige ; 95 et plus orage. Version nuit (lune) entre le coucher et le lever du soleil.
- Sans météo, l'icône est remplacée par un statut : « Recherche position… », « Attente de connexion… », « Permission GPS manquante » (en ambre).
- Sélecteur Jour/Nuit : la tablette règle déjà la luminosité selon les phares (QF, « Détection des phares »). Le sélecteur sert à la corriger à la main.
- C'est un interrupteur : un appui n'importe où dessus bascule Jour ↔ Nuit, la pastille glisse sous l'icône du mode. La zone d'appui déborde de 24 px autour (cible facile en roulant).

## Carte musique

- États : lecture, pause, lancement automatique au contact (« Lancement de la musique… / Patientez… », boutons masqués), aucune lecture (pochette par défaut), aucune appli choisie (« Appui long ici pour en choisir une »).
- Tap sur la zone titre : ouvre l'appli musique choisie. Appui long : « Choisir une application ». Cette appli sert aussi au lancement automatique au contact.
- Le fond de la carte reste gris (il ne prend plus la couleur de la pochette).

## Choix d'application (appui long)

Disponible sur : la tuile Téléphone, la carte Musique et « Paramètres de la voiture » (popup Paramètres). L'appli choisie est cochée ; un tap la choisit et ferme. Icônes : celles fournies par Android, affichées telles quelles.

## App drawer

En-tête : retour (64 px), titre, nombre d'applis. Grille de 6 colonnes, tuiles grises de 156 px de haut, icône 72 px **affichée telle quelle** (ni masque, ni fond, ni teinte), nom en 18 px. La grille défile.

## Barre clim

Lecture seule, sauf l'interrupteur A/C (libellé et ON/OFF l'un sous l'autre, puis l'interrupteur), qui passe la commande à l'appli QF (voir docs/can-session.md). La popup clim de l'autoradio est désactivée (`KeyAcPopupWindow`).
- Animations de l'interrupteur A/C : le bouton glisse (200 ms, décélération) et la couleur de la piste passe en fondu (200 ms).
- Interrupteur A/C en attente : dès l'appui, le bouton glisse **au milieu de la piste**, la piste passe en accent atténué (38 %), le libellé affiche l'état demandé `ON…` / `OFF…` et le bouton clignote (opacité 100 % → 35 %, cycle de 0,9 s). L'icône reste grise. L'état réel s'affiche quand le bus CAN le confirme (1D0) ; sans confirmation au bout de 3 s, l'interrupteur revient à l'état lu, sans message. Un appui pendant l'attente est ignoré.
- Conducteur à gauche, passager à droite (bonhomme en miroir). Températures au format `21.5°` (point décimal, comme sur le compteur), `MIN`, `MAX`.
- Répartition : bonhomme bâton + 3 flèches (haut = pare-brise, avant = aérateurs, bas = pieds), sans texte. Flèche active = accent, inactive = `#2A313B`.
- Répartition en AUTO : flèches masquées, badge AUTO collé au bonhomme.
- Soufflerie : 8 barres + chiffre (8 crans sur la voiture) ; en AUTO, barres masquées et badge AUTO ; clim arrêtée : OFF.
- Flux d'air : en auto, aucun pictogramme ; en air intérieur forcé, pictogramme recyclage (voiture + flèche circulaire) en surbrillance accent ; en air extérieur forcé, pictogramme voiture + flèche qui arrive par l'avant et entre dans l'habitacle, en surbrillance.
- Désembuage avant (pare-brise) et arrière (lunette) : pictogrammes 48×48 affichés en surbrillance uniquement quand ils sont actifs. Les pictogrammes de flux d'air et de désembuage occupent une zone de largeur fixe, pour que la barre ne bouge pas.

### Barre clim en overlay

Quand l'accueil n'est pas visible (Maps, Spotify… au premier plan), la barre clim s'affiche par-dessus l'appli **quand un réglage clim change** (températures, répartition, soufflerie, AUTO, flux d'air, désembuage, A/C, arrêt), puis disparaît seule après 4 s sans nouveau changement. Les premières valeurs reçues du bus (démarrage) ne la font pas apparaître.
- Même place et même taille que sur l'accueil : en bas, marges de 20 px (x = 20, y = 604, 1240×96). Ombre `0 12px 40px rgba(0,0,0,.6)` et contour 1 px `#2A313B` pour la détacher de l'appli. Dans l'app, contour seul : la fenêtre overlay a la taille exacte de la barre (une fenêtre plus grande pour l'ombre capterait les appuis autour de la barre).
- Pas de voile : les touchers à côté passent à l'appli. L'interrupteur A/C reste utilisable ; un appui relance le délai de 4 s.
- Apparition / disparition : la même animation que les messages véhicule (fondu + glissement de `_20sdp`, 250 ms), mais depuis le bas puisque la barre est en bas. Un nouveau changement pendant l'affichage ne rejoue pas l'animation : il relance seulement le délai de 4 s. La planche `ClimOverlay` a un bouton de démo (absent de l'app) pour la voir.
- Elle se ferme aussitôt quand l'accueil revient au premier plan.

### Trames CAN (relevées en voiture le 2026-12-04, détail dans docs/can-session.md)

- `1E3` — valeurs affichées, 200 ms, sans retard : températures (octets 2 et 3, `& 0x1F` ; `00` = MIN, `16` = MAX), répartitions conducteur / passager (octets 4 et 5, quartet haut : `0` AUTO, `1` désembuage, `2` pieds, `3` aérateurs, `4` pare-brise, `5` aérateurs + pieds, `6` pare-brise + pieds, `8` les trois).
- `1D0` — valeurs appliquées, 500 ms (températures et répartitions ~1 s en retard, non utilisées) : clim arrêtée, soufflerie (`0F` = OFF, `0`–`7` = crans 1 à 8), soufflerie AUTO, flux d'air (octet 4 : `3x` intérieur, `2x` extérieur, `0x` auto), désembuage avant, A/C.
- `227` — lunette arrière (octet 1 bit 2).
- `1ED` — émis par le boîtier CAN de l'autoradio QF (`10` A/C autorisée, `18` A/C coupée). CarLauncher n'émet rien : l'interrupteur A/C passe par l'appli QF.

## Tuile Navigation

« Navigation / Lancer le GPS » : ouvre Google Maps en plein écran. Elle n'affiche plus le guidage : pendant un guidage, c'est la carte de l'accueil qui le montre (voir ci-dessous) ; carte désactivée, l'accueil n'affiche aucun guidage.

## Carte sur l'accueil (guidage)

Vraie application Google Maps, rendue dans un écran virtuel et pilotée par le démon root (voir docs/poc-embedded-maps.md).
- Hors guidage : accueil normal. Maps reste lancé dans l'écran virtuel, rendu coupé.
- La notification de guidage Maps apparaît : la carte s'affiche d'office. Colonne gauche (500 px) : horloge (500×148, même disposition que la carte horloge : date et météo en haut, heure 72 px centrée verticalement sur Jour/Nuit en bas), conduite (500×196, arc 164 px), musique (composant MusicCompact 500×124 : pochette 100 px, titre, barre de progression, précédent / lecture / suivant). À droite, zone carte 724×500 sur toute la hauteur. Plus de tuiles ni de raccourcis Tél. / Applis / Réglages dans ce mode. La barre clim ne change pas.
- Zone carte : barre verticale « Masquer » (56 px, à gauche) puis la carte (668×500). Google Maps en entier, avec son bandeau de guidage, son panneau de trajet et son ✕ (arrêt du guidage) : plus de bandeau ni de ✕ maison. Par-dessus, en haut à droite : ⛶ (Maps en plein écran, même instance). La carte se déplace et se zoome au doigt.
- « Masquer » : retour à l'accueil classique pour ce guidage seulement (masquage temporaire). La tuile Navigation affiche la manœuvre (flèche, distance, rue, arrivée), comme quand la carte sur l'accueil est désactivée dans les paramètres ; un appui dessus rouvre la carte, sans rechargement. Le guidage suivant réaffiche la carte.
- Arrivée (notification disparue) : bandeau « Arrivé », retour à l'accueil normal après 5 s.
- Un guidage lancé en plein écran reste en plein écran jusqu'à la touche Accueil ; l'accueil affiche alors la carte.
- La touche Retour sur l'accueil n'agit jamais sur Maps.
- États : chargement (≈ 2,5 s après le démarrage), indisponible (Maps ne répond pas ou démon absent, bouton Relancer). La barre « Masquer » et ⛶ restent affichés. Notre seul bandeau est « Arrivé ».
- Paramètres › Carte sur l'accueil : interrupteur, densité 90 / 105 / 120 / 140 / 160 dpi (120 par défaut ; plus bas = plus de carte).

## Popup Paramètres

Couleur d'accent : deux tuiles Jour et Nuit (pastille, nom et code), qui ouvrent la sous-page `CouleurAccent` sur ce mode. Pendant l'édition, tout l'écran prend la couleur du mode édité. Puis une liste :
- **Paramètres de la voiture** : tap = ouvre l'appli choisie ; appui long = « Choisir une application ».
- **Mise à jour** : système de self-update (voir `UpdateStates`).
- **Carte sur l'accueil** : sous-page (voir `CarteParametres`).
- **Développeur** : écran Journaux (voir `Logs`).

En bas : « CarLauncher / Version x.y.z » (versionName du paquet), suivi d'un badge **DEV** hors production (`DeviceEnvironment.isProd()`), puis les boutons « Redémarrer… » et Terminé.

« Redémarrer… » ouvre la sous-page `Redemarrer` : « Redémarrer l'application » (CarLauncher rend Google Maps à l'écran principal, puis se relance) ou « Redémarrer la tablette » (commande `reboot` par le démon root, icône rouge). Le choix s'applique aussitôt et affiche « Redémarrage… » ; si le démon root ne répond pas : « Redémarrage impossible » + Fermer.

## Mise à jour

1. « Connexion à GitHub… » (progression indéterminée, bouton Fermer).
2. « Choisir une version » : liste des releases, version installée marquée.
3. Téléchargement en % (barre accent).
4. « Installation… », puis le launcher redémarre.
5. « Mise à jour installée ! » ; en cas d'erreur, message en rouge et popup fermable.

## Journaux

Écran plein (bande overlay respectée) : retour vers Paramètres, boutons Exporter (accent) et Vider (rouge), champ de filtre, « Afficher plus… », lignes en monospace colorées par niveau (E `#FF6B6B`, W `#FFB547`, I `#7CC4FF`, D `#9AA3AF`).
Dialogues : export réussi (QR code + lien direct, valable 48 h), erreur d'export, confirmation pour vider.

## Popups messages véhicule

Même fonctionnement qu'aujourd'hui (`PopupService`) : fenêtre overlay ancrée en haut, qui glisse depuis le haut, **juste sous la bande overlay** (y = 88 px), centrée, 640 px de large. **Pas de voile**, les touchers passent au travers. **Bouton de fermeture** (×, 56 px). Elle disparaît aussi quand l'alerte n'est plus remontée. Une icône par niveau (INFO : rond « i », WARNING : triangle « ! », DANGER : octogone « ! ») et un seul message en 30 px.

## Popup ouvrants

Remplace la popup portes de l'autoradio, coupée par `adb shell settings put system KeyDoorNotShow 1` (install.bat). Service `DoorPopupService`, trame CAN `220` (`Frame220`).
- Même place que les messages véhicule : sous la bande overlay (y = 88 px), centrée, 640×240, sans voile, bouton de fermeture (×, 56 px), même animation.
- Vue de dessus de la voiture, avant en haut : une porte ouverte s'écarte de la caisse en ambre (`#FFB547`), le coffre s'allume (le capot n'est pas suivi). Titre « Porte passager ouverte », « Coffre ouvert », « 3 ouvrants ouverts » (avec la liste dessous) ou « Tout est fermé ». Contour ambre, gris quand tout est fermé.
- Uniquement contact mis (moteur démarré ou non) ; contact coupé, rien ne s'affiche.
- Apparaît à chaque nouvelle ouverture d'un ouvrant, y compris déjà ouvert à la première trame ou quand le contact est mis. Par-dessus tout, accueil compris. Le dessin suit l'état sans rejouer l'animation.
- Pas de délai tant qu'un ouvrant reste ouvert. Tout refermé : « Tout est fermé » 2 s, puis disparition (annulée si un ouvrant se rouvre). Disparition immédiate si le contact est coupé ou si la trame `220` n'arrive plus depuis 2 s.
- × : la ferme ; elle ne revient qu'à la prochaine ouverture, jamais sur une fermeture.
- Avec un message véhicule affiché, elle se place 16 px dessous et remonte quand il disparaît.
- Les messages véhicule « Ouvrant ouvert » (`1A1` codes `0B` et `DE`) restent ignorés.
- Trame `220` : octet 0, bit 7 conducteur, 6 passager, 5 arrière gauche, 4 arrière droite, 3 coffre (vérifié en voiture le 2026-12-12, tout ouvert = `220#F800`).
