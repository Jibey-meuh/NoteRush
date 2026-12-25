# NoteRush

Application Android gratuite et open source (licence GNU GPL v3) pour **apprendre à chanter et à jouer
d'un instrument comme dans un jeu vidéo** : la partition défile en couleurs, le micro écoute,
chaque note juste et en rythme rapporte des points, des combos et des succès.

NoteRush réunit deux applications existantes du même auteur :

- **BansuriFlow** : flûte personnalisée (tonalité, doigtés, étalonnage trou par trou), partition qui défile,
  points et combos, progression, éditeur visuel de partition, imports (MIDI, MusicXML, ABC, photo lue par IA).
  C'est la base du code et de la direction artistique.
- **Chantons** (dépôt Voicehero) : la voix (tessiture, échauffements, accordeur avec courbe de la voix,
  séances guidées, jeu des gammes) et les partitions avec paroles. Ces modules seront intégrés étape par étape.

## Version 0.8.9

- À la fin d'une partition, bouton « ✏️ Modifier la partition » : ouvre directement l'éditeur.
- Lecture : l'écran ne tourne plus tout seul. Quand on bascule le téléphone, un bouton gris rond apparaît en bas à droite pour passer en paysage ou en portrait.

## Version 0.8.8
- Bouton « 🔀 Transposer » : choix « ⬇ Octave en dessous », « ⬆ Octave au-dessus », ou automatique (dans ma tessiture à la voix, adapter à la flûte sinon). Une copie est créée.

## Version 0.8.7
- Transposer pour ma voix : la partition est d'abord déplacée par octaves entières vers le milieu de ta tessiture (une voix basse descend d'une octave), puis ajustée de quelques demi-tons seulement si des notes dépassent.

## Version 0.8.6
- Accordeur : choix « Clé auto / Clé de sol / Clé de fa », et la clé choisie est dessinée sur la portée.

## Version 0.8.5
- Onglet Voix : l'accordeur est de retour (🎯 en haut de la liste). On choisit une note (dans sa tessiture ou avec − / +), on l'écoute au piano, et la portée affiche la note visée et la note chantée en direct, avec l'aiguille juste / trop haut / trop bas.

## Version 0.8.4
- Option « Démarrer à la 1re note » retirée : la partition démarre avec le bouton Jouer, après le décompte.

## Version 0.8.3
- « Démarrer à la 1re note » activé par défaut : l'écran de jeu écoute tout de suite, et la partition et la mélodie démarrent dès que la première note est jouée ou chantée juste (tenue un quart de seconde ; à la voix, une octave d'écart est acceptée). Plus besoin d'appuyer sur Jouer.

## Version 0.8.2
- Note tenue et justesse : choix de la gamme et de la note de départ. Le piano joue chaque note, et on ne passe à la suivante qu'après l'avoir tenue juste 3 secondes. La gamme complète monte puis redescend. Boutons Réentendre et Passer.

## Version 0.8.1
- Exercices de voix : « 🎧 Exemple puis à moi » (le piano joue chaque motif, puis tu le répètes seul, noté), « 🎤 En même temps » et « Écouter seulement ».
- L'accordeur reste affiché en permanence (par rapport à la note à chanter, sinon à la note la plus proche).

## Version 0.8.0
- Bibliothèque : en haut, choix de l'instrument (ma voix + chaque flûte ajoutée). Un seul bouton « 🔀 Transposer » crée une copie pour l'instrument choisi.
- Bouton 🗑 remis sur chaque partition, et « ☑ Sélectionner pour supprimer » pour en supprimer plusieurs d'un coup.
- Cartes de partitions : tempo, nombre de notes et difficulté (🟢 Facile, 🟡 Moyen, 🔴 Difficile), sans la liste des notes.
- Éditeur : niveau de difficulté (auto ou choisi), bouton « Supprimer la partition », ajout de n'importe quelle note (pas seulement celles des trous), et doigtés de l'instrument choisi en haut de la bibliothèque.

## Version 0.7.0
- Photos de partitions : lues par Google Gemini Flash (modèle gemini-3.8-flash, avec repli sur 3.6). Dans Réglages › IA, tu peux mettre ta clé gratuite Gemini, avec un bouton « 🔑 Obtenir ma clé gratuite ». Sans clé, l'IA intégrée sert de secours.
- Inventer un air : gpt-oss de Groq, au choix facile, moyen ou difficile, avec les notes de ta flûte.
- Airs faciles : la recherche standard (thesession.org) passe en premier, l'IA seulement en secours. Les airs trouvés sont gardés tels quels, sans remplacer les notes, et peuvent être ajoutés au répertoire même s'ils ne sont pas jouables tels quels.
- « Idées pour ma flûte » et « Recherche » ne forment plus qu'un seul bouton : « ✨ Idées et recherche ».
- Le répertoire affiche les favoris en premier.

## Version 0.6.1
- « 🎵 Démarrer à la 1re note » (lecture de partition) : la partition attend que tu chantes ou joues la première note, puis démarre sans décompte.

## Version 0.6.0
- Records et succès par instrument : chaque flûte et la voix ont leurs propres records (médailles) et leurs succès. Les anciens records de flûte sont rattachés à la flûte principale.
- Succès globaux (toutes voix et flûtes confondues) : Voix et bambou, Polyvalent, Orchestre, Dix morceaux finis, Trois morceaux maîtrisés, Trois heures de musique.
- « 🎤 Pour ma voix » : crée une copie de la partition transposée dans ta tessiture de voix.
- « 🎙 Analyser » : on chante du grave à l'aigu pendant 12 secondes, et l'app règle ta tessiture sur ta voix réelle.

## Version 0.5.1
- Exercices de voix : visuel d'accordeur (aiguille de -50 à +50 cents, zone verte au centre) et indication « trop haut : baisse un peu » / « trop bas : monte un peu ».

## Version 0.5.0
- Plusieurs instruments pour un même profil : dans « Ma flûte », la barre « Mes instruments » permet d'ajouter une flûte, une tin whistle, une traversière ou une flûte à bec, d'en choisir un (il sert au jeu et à l'accordeur), ou d'en retirer un. Les partitions sont communes à tous les instruments.

## Version 0.4.3
- Justesse de la voix : les pics et les erreurs d'octave de la détection sont ignorés (un saut n'est accepté que s'il se confirme à la mesure suivante), et la courbe est lissée. Valable pour la voix comme pour la flûte.

## Version 0.4.2
- Lecture d'une photo de partition : l'IA compte d'abord les lignes de musique, puis lit chaque ligne séparément (avec la clé et l'armure), et on recolle le tout. Les longues partitions ne sont plus coupées. Si une ligne reste illisible, l'app le dit.

## Version 0.4.1
- Bibliothèque : boutons « 🪈 Adapter » et 🗑 (supprimer).
- « Adapter » crée une copie « … (adapté pour <nom de la flûte>) » : la partition est transposée pour que sa gamme tombe sur celle de la flûte, et chaque note absente est remplacée par la note de la flûte la plus proche.
- Airs faciles : « 🎲 Inventer un air facile pour ma flûte » (air original créé par l'IA avec les notes faciles de la flûte ; tirage au sort si l'IA ne répond pas).
- Créer ma gamme : la gamme est créée même si des notes manquent sur la flûte (simple remarque).

## Version 0.4.0
- L'onglet Accordeur est remplacé par l'onglet « Voix » : 9 exercices d'échauffement (posture, respiration, lèvres qui vibrent, mmm, sirène, gamme de 5 notes, arpège, note tenue, rythme).
- Pour les exercices chantés : modèle au piano qui monte puis redescend d'un demi-ton, choix de la note de départ (selon ta tessiture), et mode « Chanter avec le modèle » avec ta note en direct (vert = juste) et un score de justesse.

## Version 0.3.1
- Bouton « 🗑 Supprimer » sur chaque partition de la bibliothèque, avec confirmation.

## Version 0.3.0
- Gammes adaptées à ta flûte (Idées pour ma flûte → Gammes) : créateur « Créer ma gamme » (note de départ, 10 types de gammes, 6 exercices : aller-retour, par deux, par trois, tierces, arpèges, notes longues ; 1 ou 2 octaves ; tempo).
- Vérifie que chaque note existe sur ta flûte (✓ sur les notes de départ possibles, notes manquantes signalées, demi-trous indiqués).
- Liste automatique de toutes les gammes complètes jouables sur ta flûte, les plus faciles d'abord.

## Version 0.2.9

- Export : « 👁 Afficher le code simple » montre le code à l'écran (texte sélectionnable), avec un bouton « 📋 Copier ».

## Version 0.2.8

- Photo de partition : l'IA lit aussi les paroles (1er couplet) et attache chaque syllabe à sa note, pour le karaoké.
- Import MusicXML : les paroles du 1er couplet sont lues aussi.
- Les paroles importées apparaissent dans l'éditeur (après « / ») pour être vérifiées, puis sont enregistrées avec la partition.

## Version 0.2.7

- Écran de jeu en paysage : bandeau de boutons en bas, avec un bouton « ⏮ Début ».
- La clé de sol et le chiffrage sont au début de la partition et défilent avec elle (portrait et paysage).
- Mode attente retiré.

## Version 0.2.6

- Les partitions restent telles qu'elles sont écrites : plus d'adaptation automatique à la flûte (ni à l'import).
  Nouveaux boutons sur chaque partition : « ⧉ Dupliquer » et « 🪈 Adapter à ma flûte » (crée une copie transposée).
- Éditeur de partition : portrait ou paysage, suit la rotation du téléphone, avec un bouton pour forcer l'un ou l'autre.
- Icône de l'application : une croche aubergine sur un disque ocre, avec une traînée arc-en-ciel.

## Version 0.2.5

- Correctif : supprimer la dernière note de « Ma flûte » faisait quitter l'application.
- Retour du choix de notation : solfège français (Do Ré Mi) ou internationale (C D E), avec une seconde notation
  entre parenthèses au choix. Le sargam reste retiré.

## Version 0.2.4

- Son de piano (synthétisé) pour les notes d'exemple, à la place du son de flûte.
- Jeu à la voix : la note chantée s'affiche sous l'accordeur (« Tu chantes : E4 », en couleur de justesse),
  et un bouton 🎹 fait entendre la première note de la partition au piano.

## Version 0.2.3

- Couleurs fixes par note, en arc-en-ciel : C rouge, D orange, E jaune, F vert, G bleu, A indigo, B violet
  (dièses entre deux, plus clair dans l'aigu, plus foncé dans le grave), quelle que soit la tonalité de la flûte.
- Réglages : pastilles de couleur lisibles (C à B sur une ligne) ; onglet « Partitions » sur une seule ligne.

## Version 0.2.2

- Jeu à la voix : courbe de la voix dessinée sur la portée qui défile, colorée du rouge (faux) au vert (juste),
  avec un point sur le repère qui montre la note chantée en direct. Aiguille de justesse en dégradé rouge → vert → rouge.

## Version 0.2.1

- IA réparée : Groq a retiré « llama-3.3-70b-versatile » (août 2026). Texte : « openai/gpt-oss-120b », photos : « qwen/qwen3.8-27b ».
  Si un modèle est retiré à l'avenir, l'app en choisit seule un autre parmi ceux que Groq propose.
- Plus de notation sargam : noms des notes en Do Ré Mi ou C D E (les anciens réglages passent en Do Ré Mi).
  L'éditeur texte des partitions utilise le code simple (C4 D4:0.5 E4/syllabe r), paroles comprises.

## Version 0.2.0 (étape 2)

- **Bibliothèque commune** : les mêmes partitions se jouent **à la voix** ou **à la flûte** (choix en haut de l'onglet Bibliothèque).
- **Voix** : tessiture réglable (types de voix ou notes extrêmes), partitions transposées automatiquement,
  écoute du micro élargie vers le grave (65 Hz), aiguille de justesse en direct.
- **Paroles** : syllabe sous chaque note de la partition qui défile, et ligne de karaoké avec la syllabe à chanter en couleur.
  Trois chansons du domaine public fournies avec paroles (Au clair de la lune, Frère Jacques, Ah ! vous dirai-je maman).
- **Favoris** (☆ / ★) et filtre « Favorites ».
- **Records et médailles par partition et par instrument** (🥉 50 %, 🥈 70 %, 🥇 85 % en justesse et en rythme).
- **Coller un code simple** avec paroles ; l'export en code simple garde les paroles.

## Version 0.1.0 (étape 1)

- Toute l'application BansuriFlow 0.12.1, renommée NoteRush, avec sa direction artistique
  (palette ocre et aubergine, polices Baloo 2 et Mukta, notes colorées en arc-en-ciel).
- **Nouveau modèle de partition commun** à la voix et aux instruments (`core/Sheet.kt`) : chaque note garde
  sa hauteur réelle et sa syllabe de paroles. Chaque instrument l'adapte à sa plage au moment de jouer.
- **Instruments** (`core/Instrument.kt`) : la voix et la flûte personnalisée, chacun avec sa plage de notes
  et sa plage d'écoute du micro. D'autres instruments (une note à la fois) pourront être ajoutés.
- **Code simple** (`SimpleCode`) : import et export des partitions en texte, avec les noms de notes
  internationaux et les paroles.

## Le code simple

```
# Au clair de la lune
# 90 BPM
C4/Au C4/clair C4/de D4/la | E4:2/lu- D4:2/ne |
```

| Écrire | Signifie |
|---|---|
| `C4`, `F#4`, `Bb3` | note (C4 = Do du milieu du piano) ; `Do4`, `Ré4`… sont aussi acceptés |
| `C4:2`, `C4:0.5` | durée en temps (sans durée : 1 temps) |
| `C4/Au` | syllabe chantée sur la note ; `lu-` = le mot continue sur la note suivante |
| `/c'est_à` | `_` = espace dans une syllabe |
| `r`, `r:2` | silence |
| `-` | prolonge la note précédente d'un temps |
| `\|` | barre de mesure (juste visuelle) |
| `# ...` | commentaire ; le premier donne le titre, `# 90 BPM` le tempo |

## Installer l'application sur votre téléphone (sans ordinateur)

L'application est construite automatiquement par GitHub à chaque modification du code.

1. Sur le téléphone, ouvrez ce lien dans Chrome :
   **https://github.com/Jibey-meuh/NoteRush/releases/download/derniere-version/NoteRush.apk**
   (ou : page du dépôt › *Releases* › « NoteRush – dernière version » › `NoteRush.apk`).
2. Si Chrome prévient que ce type de fichier peut être dangereux : **Télécharger quand même**.
3. Touchez **Ouvrir**, autorisez l'installation depuis cette source si Android le demande, puis **Installer**.
   Si Play Protect affiche « Application inconnue » : **Plus de détails › Installer quand même**.
4. Ouvrez **NoteRush** et acceptez l'accès au micro (le son n'est ni enregistré ni envoyé).

NoteRush s'installe à côté de BansuriFlow et de Chantons, sans les remplacer.

## IA (lecture de photos de partitions)

La clé Groq n'est jamais écrite dans le code. Elle est lue à la compilation dans le secret GitHub
`GROQ_API_KEY` du dépôt (*Settings › Secrets and variables › Actions*). Sans ce secret, l'application
fonctionne, mais l'IA demande une clé dans les réglages.

## Organisation du code

```
app/src/main/java/com/noterush/
  core/    logique pure, testée : partitions communes (Sheet, SimpleCode), instruments (Instrument),
           flûte et doigtés (FluteConfig), détection de hauteur (Yin), points (Scoring),
           progression (Progress), moteur de jeu (PlayEngine), imports (MIDI, MusicXML, ABC)
  audio/   micro, décodage de fichiers audio, sons
  ai/      client IA (Groq)
  data/    sauvegarde locale (Storage) et réglages (AppSettings)
  ui/      écrans Jetpack Compose
app/src/test/  tests automatiques de la logique
```

Tests : `./gradlew test`

## Licence

GNU GPL v3 (voir `LICENSE`). Les deux applications d'origine sont sous la même licence.
