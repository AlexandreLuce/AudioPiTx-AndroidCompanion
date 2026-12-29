# AudioPiTx Android Companion

Appli Android de pilotage des émetteurs [AudioPiTx](https://github.com/AlexandreLuce/AudioPiTx)
(entrée ligne réseau Raspberry Pi : VBAN, Sendspin, DLNA, Snapcast). Elle utilise l'API HTTP de leur page web :
rien à installer sur les Pi. L'appli porte le numéro de la version d'AudioPiTx avec laquelle elle sort.

**Statut : version 0.9 (préversion)**, comme AudioPiTx : essayée sur deux Pi, un téléphone et l'émulateur, pas encore
sur assez de configurations pour être déclarée prête pour la production. Retours bienvenus
([issues](https://github.com/AlexandreLuce/AudioPiTx-AndroidCompanion/issues)).

- **Accueil** : tous les émetteurs, leur état en direct, et le flux VBAN en marche ou à l'arrêt sans ouvrir le serveur.
  Recherche automatique sur le Wi-Fi du téléphone (/24, port 80), ou ajout par adresse.
- **Direct** : vumètres entrée et sortie (20 relevés/s) et voyant **BitPerfect** (sortie identique au bit près à la
  carte ADC), écoute du flux sur le téléphone, marche et arrêt de l'émetteur. **Santé des flux**
  (incidents de la dernière minute, flux par flux) et connexion du Pi (signal Wi-Fi, temps de réponse de la box).
  **Enregistreur** (plugin « Enregistreur » en marche sur le Pi) : sa carte, en haut de l'écran par défaut,
  statut En cours / En attente / En pause / Arrêt, durée, taille et fichier pendant l'enregistrement, seuil et place
  libre sinon, boutons Enregistrer / Arrêter et Nouveau fichier, interrupteur Automatique, lien vers ses fichiers.
- **Égaliseur** : carte **Gains** : gain d'entrée de −24 à +12 dB, gain général, appliqué en sortie, avec ou sans
  égaliseur, et **limiteur** de sortie avec la réduction en cours (page 2.44 ou plus sur le Pi). **Égaliseur paramétrique** (plugin « Égaliseur paramétrique » activé
  sur le Pi) : courbe de réponse (mêmes biquads que l'émetteur),
  bandes réglables au doigt sur la courbe, boutons KILL par bande avec l'indicateur de niveau de la bande,
  bypass, 3 préréglages et « Rec ». **Filtre résonant double** (plugin « Filtre résonant » activé) :
  courbe commune où l'on glisse le point de chaque filtre ; type, pente, fréquence, résonance, gain, bypass et KILL de
  chaque filtre, 3 préréglages et « Rec ». **Délai analogique** (plugin activé) : bande ou BBD, tempo au doigt,
  répétitions, couleur du son. **Sirène dub** (plugin activé) : pad à tenir, Maintenir, courbe à glisser
  (hauteur et vitesse), niveau, et huit **sons 8 bits** à jouer, régler et enregistrer (plugin 1.1 ou plus) ; les
  réglages s'ouvrent par l'icône à côté de Maintenir. **Mixage** (plugin activé) : faders, coupures, départs et retours d'effets.
  **Écho et réverbération** (plugin « Écho et réverbération » activé) : courbe des répétitions et de la queue de
  réverbération, écho stéréo ou ping-pong, tempo au doigt (Tap), niveaux, temps, répétitions, tonalité, taille, durée,
  amortissement et pré-délai, 5 préréglages et « Rec » pour enregistrer le réglage du moment.
  **Égaliseur 10 bandes** (plugin « Égaliseur 10 bandes » activé sur le Pi) : les 10 bandes
  et leurs indicateurs de niveau ; toucher une bande la choisit et le curseur en dessous règle son gain (toucher deux fois :
  0 dB), avec bypass, « À plat », 3 préréglages et « Rec ». Seul le réglage touché est envoyé, et l'écran suit en une seconde les changements faits
  ailleurs (page web, autre téléphone, contrôleur MIDI).
- **Flux** : VBAN (destination, format), Sendspin (appairage Music Assistant), DLNA (lecture, arrêt et volume des lecteurs),
  **Snapcast** (marche / arrêt, mode, codec, retard ; volume, coupure et retard propre de chaque lecteur).
- **Système** : température, mémoire, carte SD, plugins (marche, état, actions avec confirmation, lien vers la page
  d'un plugin : enregistrements, analyse audio…), journal, redémarrage et extinction.
- **Mises à jour** (page 2.29.0 ou plus sur le Pi) : un bandeau en haut des onglets annonce une nouvelle version publiée
  sur GitHub, ou une installation en cours. La carte « Mises à jour » de l'onglet Système montre ce qui change, les
  notes de version, et installe d'un appui, avec confirmation ; elle suit l'installation, y compris pendant que la page
  du Pi redémarre. Elle peut aussi réinstaller la version précédente gardée sur le Pi, lancer une vérification ou
  couper la vérification quotidienne.
- **Disposition des cartes** (Direct et Égaliseur) : un appui long sur le titre d'une carte puis un glisser la déplace
  (le temps du tri, les cartes se réduisent à leur titre). Toucher le titre d'une carte de traitement (paramétrique,
  10 bandes, filtre, délai, sirène, écho, mixage) la replie ou la déplie ; les indicateurs de bande d'une carte repliée ne sont plus demandés
  au Pi. Préréglages (page 2.27 et plugins 1.1.0 ou plus sur le Pi) : une ligne en haut de la carte, numéros, « Rec »
  et nom du préréglage en cours ; un appui rappelle, « Rec » puis un numéro enregistre (8 s pour choisir). Ordre et cartes repliées sont gardés sur le téléphone, pour tous les Pi ; avec TalkBack, les actions
  « Monter la carte » et « Descendre la carte » remplacent le glisser.

Wi-Fi, sauvegarde et installation de plugins restent dans la page web (bouton « ouvrir dans le navigateur »).

<p align="center">
  <img src="docs/img/direct.png" width="200" alt="Onglet Direct : enregistreur en cours (durée, taille, fichier, Arrêter, Nouveau fichier, Automatique), vumètres d'entrée et de sortie sur de la musique, écoute sur le téléphone">
  <img src="docs/img/egaliseur.png" width="200" alt="Onglet Égaliseur : gain d'entrée de −24 à +12 dB, courbe de l'égaliseur paramétrique, boutons KILL avec le niveau de chaque bande, gain général">
  <img src="docs/img/egaliseur-10-bandes.png" width="200" alt="Onglet Égaliseur, plus bas : égaliseur 10 bandes, niveau de chaque bande sur de la musique, bande 1 kHz choisie et son curseur de gain">
  <img src="docs/img/systeme.png" width="200" alt="Onglet Système : plugins Analyse audio et Enregistreur, leurs mesures, le lien vers leur page et leurs actions">
</p>

L'écoute joue le flux à sa fréquence d'origine (96 kHz compris), en 24 bits. Son retard part de 0,15 s,
s'allonge jusqu'à 0,8 s si le réseau est irrégulier (Wi-Fi en économie d'énergie) et redescend quand il se calme.
Un rééchantillonnage très fin (± 0,5 %) compense l'écart d'horloge entre le Pi et le téléphone sans jeter de son,
et les rares coupures passent par un fondu : pas de clic. Elle continue
appli réduite ou téléphone verrouillé : un lecteur apparaît alors sur l'écran verrouillé, sa touche pause l'arrête.

## Installation

Android 8.0 ou plus récent. Télécharger l'APK de la dernière
[version](https://github.com/AlexandreLuce/AudioPiTx-AndroidCompanion/releases/latest) sur le téléphone et l'ouvrir
(autoriser l'installation d'applications inconnues pour le navigateur ou le gestionnaire de fichiers).
Installation hors Play Store. Les versions publiées sont toutes signées avec la même clé (empreinte SHA-256 du
certificat : `7adaf1e3871c99dec57ef70d20f66147abc84ecf35e53b548ba6cb303fc6c148`), chacune s'installe donc par-dessus la précédente.

Si la page web est protégée par un mot de passe (choisi dans son onglet Système), le saisir dans la fiche du serveur.
La liste des serveurs (mots de passe compris) ne part pas dans la sauvegarde en ligne d'Android ; elle suit
seulement le transfert direct vers un nouveau téléphone. Ajouter les Pi par leur adresse IP ou leur nom
(`audiopitx`, `audiopitx.local`) : la page web refuse les autres noms (erreur 421).

## Compilation

JDK 17 (`JAVA_HOME`) et SDK Android, plateforme 35 (`local.properties` : `sdk.dir=...`, ou `ANDROID_HOME`).

```
gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
gradlew installDebug             # sur le téléphone ou l'émulateur branché (adb)
gradlew assembleRelease          # APK réduit par R8 (≈ 1,5 Mo)
```

`assembleRelease` signe avec la clé décrite par `keystore.properties` à la racine (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`), fichier hors dépôt réservé aux versions publiées ; sans lui, avec la clé de débogage
locale. Un APK signé autrement ne s'installe pas par-dessus une version publiée : désinstaller d'abord.

Dans VS Code, les mêmes commandes sont dans les tâches (`Ctrl+Maj+B` : compilation). Android Studio ouvre le
dossier tel quel ; régler alors le JDK de Gradle sur 17 (le JDK livré avec Android Studio peut être trop récent
pour Gradle 8.11).

Kotlin, Jetpack Compose (Material 3), OkHttp, AndroidX Media (lecteur de l'écran verrouillé) ; aucune autre dépendance.

## Licence

MIT, comme AudioPiTx.
