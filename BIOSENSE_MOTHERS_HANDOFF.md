# BioSense for Mothers — Handoff / résumé complet

Projet réalisé pour VitaSense Technologies (AFYAFEST 2026, Dakar). Tout a été
créé dans des dossiers **neufs**, séparés du projet original `BioSenseApp/` /
`biosense_firmware/` (jamais lus ni modifiés), sous :

```
C:\Users\GAMESHOP\Desktop\Bioscience_project\
├── biosense_mothers_firmware\   ← firmware ESP32 (PlatformIO)
├── BioSenseMothersApp\          ← app Android (Kotlin)
└── train_model\                ← script d'entraînement IA (Python)
```

Ce document explique **ce qui a été fait, pourquoi, et ce qui a été
réellement vérifié** (pas seulement écrit), pour permettre une comparaison
avec une autre implémentation.

---

## 1. Firmware ESP32 — `biosense_mothers_firmware/`

### Arborescence
```
platformio.ini
include/
  config_mothers.h        seuils obstétricaux + UUID BLE + broches
  HeartRateProcessor.h    BPM, SpO2, FR, HRV à partir du signal PPG brut
  MeowsCalculator.h       score MEOWS embarqué
  BLEManagerMothers.h     service GATT NimBLE + JSON de statut
src/
  main.cpp                boucle principale, 2 tasks FreeRTOS (core 0 / core 1)
```

### Détail des fichiers

**`config_mothers.h`** — broches (SDA=21, SCL=22, INT_MAX30102=4), UUID BLE
(service 0x180D, caractéristiques HR 0x2A37 / Temp 0x2A1C / Status custom),
et tous les seuils cliniques OMS/NICE/ACOG (HR, SpO2, température, FR, HRV,
seuils MEOWS vert/orange/rouge).

**`HeartRateProcessor.h`** — classe qui consomme le buffer PPG (150
échantillons à 100 Hz) :
- **BPM** : filtre passe-bas (moyenne mobile exponentielle, équivalent léger
  à un Butterworth 1er ordre), détection de pic par changement de signe de la
  dérivée au-dessus d'une ligne de base adaptative, anti-rebond à 300 ms.
- **SpO2** : ratio R = (AC_rouge/DC_rouge)/(AC_IR/DC_IR), SpO2 = 110 − 25·R
  (formule empirique standard MAX30102).
- **Fréquence respiratoire** : accumulation d'une enveloppe basse fréquence
  (1 échantillon/s sur ~64 s), lissage puis comptage de pics — approxime la
  modulation respiratoire du signal IR (0,2–0,5 Hz) sans FFT complète.
- **HRV (RMSSD)** : intervalles RR successifs à partir des pics détectés,
  racine de la moyenne des carrés des différences consécutives.
- **Présence du doigt** : IR brut < 50000 → pas de doigt.

**`MeowsCalculator.h`** — implémente le score MEOWS avec les scores partiels
exacts du tableau du brief (BPM, SpO2, Temp, FR), somme totale, mapping
vers `green`/`orange`/`red` (seuils 3 et 5).

**`BLEManagerMothers.h`** — service GATT NimBLE avec 3 caractéristiques
(HR uint8, Temp float, Status JSON via ArduinoJson), notify toutes les
secondes, JSON exactement au format du brief
(`{bpm, spo2, temp, fr, hrv, meows, risk, battery, finger}`).

**`main.cpp`** — 2 tasks FreeRTOS : acquisition PPG en continu sur le core 0,
calcul + affichage OLED + publication BLE toutes les secondes sur le core 1
(mutex partagé). Buzzer/LED 3 s si risque rouge. Deep sleep après 10 s sans
doigt. J'ai ajouté une lecture de batterie par pont diviseur sur GPIO34 (non
spécifié dans le câblage d'origine — **à calibrer selon le pont réel**).

### Vérification réelle
✅ **`pio run` compile avec succès** : RAM 11,7% (38 220/327 680 o), Flash
49,6% (649 745/1 310 720 o). Toutes les libs (NimBLE-Arduino, MAX3010x,
SSD1306, MLX90614, ArduinoJson) se résolvent et lient sans erreur.

---

## 2. Application Android — `BioSenseMothersApp/`

Kotlin, MVVM, Room, Coroutines/Flow, MPAndroidChart, TensorFlow Lite, iText7.
`minSdk 26`, `compileSdk/targetSdk 34`, AGP 8.2.2, Kotlin 1.9.22.

### Arborescence (package `com.vitasense.biosensemothers`)
```
ble/
  BioSenseReading.kt        miroir Gson du JSON BLE firmware
  BleConnectionState.kt     sealed class (Disconnected/Scanning/Connecting/Connected/Error)
  BleService.kt             Service Android : scan, GATT, notify, parsing JSON
data/
  Patient.kt / Measurement.kt   entités Room (conformes au brief)
  PatientDao.kt / MeasurementDao.kt   (ajout nécessaire — non listés dans le brief mais requis par Room)
  AppDatabase.kt
  PatientRepository.kt      (ajout — façade suspend/Flow au-dessus des DAO)
model/
  MeowsCalculator.kt        MEOWS complet (BPM+SpO2+Temp+FR+TA optionnelle)
  RiskPredictor.kt          inférence TFLite (7 features normalisées)
ui/
  MainActivity.kt           dashboard multi-patientes
  PatientListViewModel.kt   (ajout — ViewModel MVVM, combine Room Flow par patiente)
  PatientAdapter.kt, PatientCardUiState.kt, Trend.kt   (ajouts — RecyclerView + tendances ↑/→/↓)
  AddPatientActivity.kt
  PatientDetailActivity.kt  (tabs Temps réel / Historique / Saisies manuelles + LineChart 3 axes)
  ManualInputActivity.kt    (formulaire + validations + recalcul MEOWS avec TA)
  AlertActivity.kt          (écran plein écran rouge, show-when-locked)
  MeasurementHistoryAdapter.kt, ManualMeasurementAdapter.kt   (ajouts)
demo/
  DemoScenario.kt, DemoScenarioDialog.kt, DemoScenarioRunner.kt   (3 scénarios AFYAFEST)
export/
  ReportExporter.kt         PDF iText7 (tableau 24h, graphique, saisies manuelles, synthèse MEOWS)
res/layout, values, drawable, mipmap-anydpi-v26, xml/   layouts + thème + icône adaptive + FileProvider
```

### Points clés de logique

- **BLE** : UUID dupliqués côté Kotlin (même valeurs que `config_mothers.h`,
  pas de code partagé entre les 2 codebases — c'est volontaire, chacune est
  un projet indépendant). Scan par nom `"BioSense_Mothers"`, timeout 10 s,
  notify sur la caractéristique Status, parsing JSON via Gson.
- **MEOWS côté app** : reproduit fidèlement `MeowsCalculator.h`, + score TA
  systolique (<90 ou ≥160 → +2 ; 90-100 ou 140-159 → +1) appliqué uniquement
  quand une TA est disponible (saisie manuelle ou brassard BT).
- **Dashboard** (`MainActivity` + `PatientListViewModel`) : `combine()` sur un
  flow par patiente (dernières mesures Room) pour recalculer tendances BPM/
  température sur les 3 dernières mesures (seuils 3 bpm / 0,2 °C). Carte
  clignote (AlphaAnimation) si risque rouge.
- **RiskPredictor** : charge `risk_model_mothers.tflite` depuis les assets,
  normalise 7 features (bpm, bpm_moy5, spo2, temp, fr, hrv, meows) avec les
  **mêmes bornes** que le script Python d'entraînement, retourne la classe +
  confiance + disclaimer.
- **Export PDF** : en-tête VitaSense, tableau des mesures 24h, image du
  graphique MPAndroidChart, saisies manuelles horodatées, MEOWS moyen +
  risque dominant + recommandation textuelle automatique, disclaimer.
- **FileProvider** ajouté (non mentionné dans le brief mais nécessaire pour
  partager/ouvrir le PDF exporté sur Android moderne).

### Vérification réelle
✅ **`gradle assembleDebug` compile avec succès** (Gradle 8.9, JDK 17 du JBR
Android Studio, Android SDK 34 déjà installé sur la machine). APK généré :
`BioSenseMothersApp/app/build/outputs/apk/debug/app-debug.apk`. Aucune erreur
Kotlin ; seuls des warnings mineurs corrigés (API BLE dépréciées côté
Android, opt-in `flatMapLatest`, variable ombrée).

❌ **Non testé** : connexion BLE réelle avec le firmware, run sur téléphone
physique (émulateur non pertinent pour BLE), test bout-en-bout ESP32 → app.
Le code compile mais n'a pas été exercé avec du matériel.

---

## 3. IA — `train_model/train_risk_model.py`

Génère 5000 profils synthétiques (bpm, bpm_moy5, spo2, temp, fr, hrv, meows)
à partir de distributions normales tronquées centrées sur des valeurs
cliniquement plausibles, avec labels dérivés **exactement** des règles du
brief :
- `normal` si MEOWS ≤ 2 et tous les paramètres normaux
- `à_surveiller` si MEOWS = 3-4 ou un paramètre borderline
- `alerte` si MEOWS ≥ 5 ou SpO2 < 92 ou BPM > 120 ou T° > 39 ou T° < 36,5

**Écart technique assumé** : `tf.lite.TFLiteConverter` ne sait convertir que
des modèles TensorFlow/Keras, pas un estimateur scikit-learn. J'ai donc :
1. entraîné un `DecisionTreeClassifier` (comme demandé littéralement) —
   accuracy 92,5%, feature importances imprimées, utile comme modèle de
   référence interprétable pour la soutenance ;
2. entraîné en complément un petit réseau dense Keras (16→8→3, softmax) sur
   le **même dataset/labels**, converti en `.tflite` — c'est cet artefact qui
   est réellement embarqué dans l'app (accuracy validation ≈ 0,79).

### Vérification réelle
✅ Le script a été **exécuté** (pas seulement écrit) avec le Python/venv
disponible sur la machine (scikit-learn 1.8.0, TensorFlow 2.21.0). Fichier
généré : `BioSenseMothersApp/app/src/main/assets/risk_model_mothers.tflite`
(3 356 octets), déjà présent et chargé par `RiskPredictor.kt`.

---

## 4. Scénarios de démo AFYAFEST

Implémentés dans `demo/DemoScenario.kt` (constantes cliniques d'entrée
uniquement) + `demo/DemoScenarioRunner.kt` (calcul du score) :

| Scénario | BPM | SpO2 | T° | FR | HRV | TA | MEOWS **calculé** | Risque |
|---|---|---|---|---|---|---|---|---|
| 1 — Normale | 82 | 97% | 36,8 | 18 | 35 | — | 0 | Vert |
| 2 — Pré-éclampsie | 105 | 94% | 37,8 | 22 | 18 | 145/95 | 4 | Orange |
| 3 — Urgence | 128 | 90% | 39,2 | 28 | 12 | — | 8 | Rouge |

**Correction appliquée** (suite à revue) : `DemoScenario` ne stocke plus de
`meowsScore`/`risk` codés en dur (les valeurs 1/4/7 du brief divergeaient du
recalcul strict 0/4/8, risque qu'un juré clinicien recompte et voie l'écart).
`DemoScenarioRunner.applyToFirstPatient()` appelle désormais
`MeowsCalculator.compute(bpm, spo2, temp, fr, systolicBp)` avant d'insérer la
`Measurement` : le score et la couleur affichés à l'écran **sont** le
résultat de la formule, plus jamais un nombre à part qui pourrait diverger.
Rebuild vérifié après coup (`gradle assembleDebug` → BUILD SUCCESSFUL).

Bouton "Mode Démo" sur `MainActivity` → dialogue de choix → injecte la
mesure sur la première patiente (ou crée une "Patiente Démo") → déclenche
l'écran d'alerte plein écran + son si le risque calculé est rouge.

---

## 5. Ce qui n'a PAS pu être testé dans cet environnement

- Connexion BLE réelle ESP32 ↔ téléphone Android (pas de matériel physique
  disponible ici).
- Exécution de l'app sur téléphone réel (BLE ne fonctionne pas en émulateur).
- Test d'intégration bout-en-bout (étapes 18-19 du brief original).
- Calibration réelle du pont diviseur batterie (pin/valeurs à ajuster selon
  le montage physique du TP4056 + LiPo).

## 6. Ce qui a été vérifié par exécution réelle (pas juste écrit)

- `pio run` → firmware compile (succès, tailles RAM/Flash listées ci-dessus).
- `python train_risk_model.py` → dataset généré, arbre entraîné, `.tflite`
  produit et sauvegardé dans les assets de l'app.
- `gradle assembleDebug` → APK Android généré sans erreur.

---

## 7. Fichiers ajoutés au-delà de la liste du brief (et pourquoi)

Le brief listait une structure de fichiers ; certains fichiers supplémentaires
étaient nécessaires pour que le tout fonctionne réellement (pas juste des
squelettes) :
- `PatientDao.kt`, `MeasurementDao.kt` — Room exige des interfaces DAO.
- `PatientRepository.kt` — façade suspend/Flow utilisée par toutes les UI.
- `PatientListViewModel.kt`, `PatientCardUiState.kt`, `Trend.kt`,
  `PatientAdapter.kt` — couche MVVM du dashboard (le brief demandait "MVVM"
  et des flèches de tendance sans préciser les fichiers).
- `MeasurementHistoryAdapter.kt`, `ManualMeasurementAdapter.kt` — adapters
  RecyclerView pour les onglets Historique/Saisies manuelles.
- `BioSenseReading.kt`, `BleConnectionState.kt` — modèles de données BLE.
- `res/xml/file_paths.xml` + déclaration `FileProvider` dans le manifeste —
  nécessaire pour ouvrir/partager le PDF exporté.
- Icône adaptive (`ic_launcher_foreground.xml` + `mipmap-anydpi-v26/*`) —
  requise par Android pour qu'un APK s'installe (sinon build échoue).
- `local.properties` (SDK path, non versionné) et entrées `.gitignore`
  ajoutées pour `biosense_mothers_firmware/` et `BioSenseMothersApp/`.

---

## 8. Revue de code + correctifs appliqués après coup

Une relecture ciblée a identifié 3 bugs critiques qui auraient cassé une
démo avec du vrai matériel (le "Mode Démo" les masquait puisqu'il contourne
entièrement le BLE) :

1. **MTU BLE non négocié** — le JSON de statut (~150 octets) dépasse le MTU
   ATT par défaut (23 octets, ~20 utiles) ; sans négociation, les
   notifications étaient tronquées côté Android. Fix : `NimBLEDevice::setMTU(247)`
   côté firmware + `gatt.requestMtu(247)` côté Android, `discoverServices()`
   déplacé dans `onMtuChanged`.
2. **HRV et FR lus hors ordre chronologique** — `_rrIntervals` et `_envBuffer`
   sont des buffers circulaires ; les fonctions de calcul les relisaient de
   façon linéaire, ce qui mélangeait les instants après rebouclage (HRV faux
   après ~30 s d'usage continu, FR après ~64 s). Fix : helper `orderedIndex()`
   dans `HeartRateProcessor.h`.
3. **Alerte rouge en boucle** — une lecture BLE rouge toutes les secondes
   relançait `AlertActivity` + le son à chaque fois (pas de debounce, pas de
   `singleTop`). Fix : `launchMode="singleTop"` + `onNewIntent()`, et
   déclenchement uniquement sur la transition non-rouge → rouge
   (`patientsCurrentlyAlerting` dans `MainActivity`).

Les trois correctifs sont vérifiés par recompilation réelle (`pio run` et
`gradle assembleDebug`, tous deux `SUCCESS`).

## 9. Validation réelle des algorithmes PPG (BIDMC/PhysioNet)

Le dataset d'entraînement IA (`train_model/train_risk_model.py`) est
synthétique par nécessité (voir section 3), mais les **algorithmes
d'extraction du signal** (BPM, FR, HRV dans `HeartRateProcessor.h`) ont pu
être validés contre un vrai dataset physiologique : le
[BIDMC PPG and Respiration Dataset](https://physionet.org/content/bidmc/1.0.0/)
(PhysioNet, 20 patients ICU réels sur 53 disponibles, téléchargés dans
`train_model/bidmc_validation/`).

Méthode (`train_model/validate_extraction_bidmc.py`) : portage fidèle en
Python de la même logique que le firmware C++ (filtre EMA, détection de
pic, réfractaire 300 ms, enveloppe respiratoire 1 Hz), signal PLETH
ré-échantillonné 125→100 Hz pour coller au `SAMPLE_RATE` du firmware.

**Résultats (détail complet : `train_model/VALIDATION_RESULTS.md`) :**

| Paramètre | MAE moyenne | Corrélation moyenne |
|---|---|---|
| BPM | 1,40 bpm | 0,23 |
| FR | 2,99 /min | 0,05 |
| SpO2 | non testable — BIDMC n'a qu'un seul canal PPG, pas les 2 longueurs d'onde rouge/IR requises par la formule | — |

**BPM : résultat défendable** (erreur moyenne ~1,4 bpm sur du signal ICU
réel, pas forcément propre).

**FR : pas fiable en l'état** — corrélation quasi nulle avec la vérité
terrain, 3 patients sur 20 avec erreur > 5 respirations/min. Conforme à la
littérature (l'extraction de FR depuis un PPG est un problème de recherche
difficile). **Conséquence produit appliquée** : ajout d'un champ de saisie
manuelle de la FR dans `ManualInputActivity` (comptage par l'agent de
santé), désormais **prioritaire** sur la valeur automatique dans le calcul
MEOWS, + disclaimer explicite affiché dans `PatientDetailActivity` partout
où la FR automatique est montrée.

**Recommandation pour le pitch AFYAFEST** : présenter le score MEOWS (règle
validée cliniquement) comme le moteur de décision principal, et le
classifieur `.tflite` comme un prototype exploratoire (roadmap phase 2 :
collecte de données réelles pendant un pilote avec consentement) plutôt que
comme un modèle déjà validé — la circularité dataset synthétique →
labels dérivés des mêmes seuils MEOWS limite intrinsèquement sa valeur
ajoutée actuelle.

## 10. Parité MEOWS firmware ↔ app, prouvée par tests partagés

MEOWS est calculé à deux endroits indépendants (`MeowsCalculator.h` en C++
embarqué, `MeowsCalculator.kt` côté app) : rien ne garantissait qu'ils
restent identiques — un seuil recopié légèrement différemment (`>` vs `>=`)
et le boîtier peut afficher "orange" pendant que l'app affiche "rouge",
devant le jury. Correctif appliqué :

1. **`/meows_test_vectors.csv`** (racine du repo) — 32 vecteurs de test
   partagés (`bpm,spo2,temp,fr,expected_score,expected_risk`), couvrant
   tous les seuils limites des 4 paramètres + les 3 scénarios de démo +
   des cas extrêmes.
2. **`MeowsCalculator.h` refactorisé** pour retirer sa dépendance à
   `Arduino::String` (remplacée par un `enum class MeowsRisk` +
   `meowsRiskToString()`), afin d'être testable nativement sans matériel
   ni framework Arduino.
3. **Test C++ natif** (`biosense_mothers_firmware/test/test_meows/test_meows.cpp`,
   nouvel environnement `[env:native]` dans `platformio.ini`) : lit le CSV
   via un chemin relatif à `__FILE__` (indépendant du répertoire courant),
   exécute `MeowsCalculator::compute()` sur les 32 vecteurs.
   `default_envs = esp32dev` a été ajouté pour que `pio run` sans `-e`
   continue à ne construire que le firmware (sinon il essaie aussi de
   compiler `src/main.cpp` pour la plateforme native, qui n'a pas
   l'écosystème Arduino/ESP32).
4. **Test JUnit Kotlin** (`MeowsCalculatorParityTest.kt`) : lit le **même**
   fichier CSV (chemin injecté via `systemProperty` dans `app/build.gradle`,
   pas de copie dupliquée — une seule source de vérité).

**Vérifié réellement, y compris la fiabilité du test lui-même** :
`pio test -e native` → 32/32 vecteurs passent côté firmware ;
`gradle testDebugUnitTest` → passe côté app ; `pio run` (esp32dev) et
`gradle assembleDebug` compilent toujours après le refactor. Un sabotage
contrôlé (seuil BPM modifié temporairement côté Kotlin, `>100` → `>105`)
a bien fait échouer le test JUnit immédiatement, confirmant qu'il détecte
réellement une divergence et n'est pas un test qui passe toujours par
construction.

**Toolchain ajoutée à la machine** (nécessaire pour compiler du C++ natif,
absente au départ) : LLVM/Clang et MinGW-w64 GCC via `winget`, utilisés
uniquement pour `pio test -e native` — sans impact sur le firmware ESP32
lui-même (qui continue à utiliser la toolchain Xtensa habituelle).

---

## 11. Cinq recommandations supplémentaires, toutes implémentées

Suite à une seconde revue, 5 points restants ont été traités (ordre de la
revue, du plus sûr au plus risqué).

**1. Flag `isDemo` + patiente démo dédiée.** `DemoScenarioRunner` ciblait
`patients.firstOrNull()` — une vraie patiente si le dashboard en contenait
déjà une — au lieu de systématiquement une patiente de démonstration.
Corrigé : le Mode Démo cible désormais toujours une patiente nommée
"Patiente Démo" (créée si absente, retrouvée sinon via
`PatientDao.getByName`), et chaque `Measurement` injectée porte
`isDemo = true`. Badge visuel "DÉMO" ajouté sur la carte patiente
(`item_patient_card.xml`), tag `[DÉMO]` dans l'historique, colonne "Démo"
dans le PDF exporté. `AppDatabase` a aussi reçu un
`fallbackToDestructiveMigration()` (pas d'utilisateurs réels à ce stade).

**2. SpO2 non calibrée.** Ajout de `SPO2_CALIBRATION_OFFSET` (0 par défaut)
dans `config_mothers.h`, appliqué dans `HeartRateProcessor::computeSpo2()`.
Tant qu'il vaut 0, la formule n'a pas été calibrée contre un oxymètre de
référence (BIDMC ne le permettait pas, cf. section 9) — disclaimer ajouté
dans `PatientDetailActivity` en conséquence.

**3. Indice de qualité de signal (SQI).** `HeartRateProcessor::isSignalReliable()`
combine l'indice de perfusion (AC/DC de l'IR, seuil `SQI_MIN_PERFUSION_INDEX`)
et la régularité des intervalles RR (coefficient de variation, seuil
`SQI_MAX_RR_CV`) — un rythme trop erratique trahit un artefact de mouvement
plutôt qu'une vraie arythmie. Le JSON BLE gagne un champ `"sqi"` ; l'OLED
affiche "Signal instable / Ne pas bouger" au lieu de chiffres non fiables ;
côté app, `BioSenseReading.isUsable()` (= `finger && signalReliable`) fait
qu'une lecture à signal instable n'est **jamais** enregistrée comme mesure
en base, plutôt que d'être affichée comme si elle était valide.

**4. Test de pipeline "sans radio".** Extraction de la transformation JSON
→ `Measurement` dans `BioSenseReadingMapper.kt` (`toMeasurement()`,
`isUsable()`), auparavant inline dans `MainActivity`. Nouveau test JVM pur
`BleReplayPipelineTest.kt` (6 cas) qui rejoue des trames JSON telles que le
firmware les publie réellement (lecture normale, urgence, signal non
fiable, pas de doigt, JSON tronqué, champs manquants) et vérifie tout le
trajet parsing → `Measurement`, sans `BluetoothGatt` réel. `BleService`
gagne aussi `injectReadingForReplay(json)` pour rejouer une trame
manuellement sur un téléphone réel sans ESP32 disponible (utile pour une
répétition avant la présentation).

**5. Sécurité BLE (bonding).** Code de chiffrement/bonding NimBLE ajouté
(`NimBLEDevice::setSecurityAuth` + caractéristiques `READ_ENC`), **derrière
un flag `BLE_REQUIRE_ENCRYPTION` désactivé par défaut** dans
`config_mothers.h`. Compilé et vérifié dans les deux états (0 et 1), mais
**jamais testé avec du vrai matériel** — le comportement du pairing BLE
("Just Works", sans MITM puisque le capteur n'a ni écran ni clavier) varie
selon le téléphone/l'OS, et une régression y serait invisible sans
matériel. Recommandation : ne l'activer qu'après un test complet
(scan + pairing + lecture) sur le téléphone qui servira à la démo, avec une
marge de plusieurs jours pour revenir en arrière si besoin — pas la veille
d'AFYAFEST.

**Vérifié réellement après ces 5 changements** : `pio run` (esp32dev,
flag à 0 et à 1), `pio test -e native` (32/32), `gradle assembleDebug`,
`gradle testDebugUnitTest` (7/7 tests : 6 replay + 1 parité MEOWS).

---

## 12. Reprise de la section 11 après un brief technique plus détaillé

Un second brief, plus précis que les demandes de la section 11, a permis de
comparer le code réel à des critères de validation concrets. Trois vrais
écarts ont été identifiés et corrigés ; deux ont été laissés en roadmap
assumée (le brief lui-même les classait "priorité moyenne, peuvent passer
en roadmap si le temps manque").

**Écart 1 corrigé — le "replay" ne prouvait que le parsing, pas tout le
pipeline.** `BleReplayPipelineTest.kt` (section 11) testait uniquement
`BioSenseReading` → `Measurement`, pas la décision "stocker / alerter".
Corrigé :
- `BleReadingIngestor.kt` (nouveau) encapsule la logique auparavant inline
  dans `MainActivity.observeBleReadings()` : filtrage (`isUsable()`),
  callback de stockage, debounce d'alerte (une seule alerte par épisode
  rouge). `MainActivity` ne fait plus que construire cet objet avec de
  vrais callbacks (`repository.addMeasurement`, `startActivity(AlertActivity)`).
- `BlePipelineEndToEndTest.kt` (nouveau, 5 tests) injecte des callbacks
  **fakes** (de simples listes en mémoire) à la place de Room/AlertActivity
  et vérifie : une lecture rouge est stockée + déclenche une alerte ;
  5 lectures rouges consécutives ne déclenchent qu'une alerte (debounce) ;
  un retour au vert réarme l'alerte pour le prochain épisode rouge ; un
  signal non fiable n'est ni stocké ni alerté ; deux patientes ont un état
  de debounce indépendant. Aucun Room réel, aucun émulateur — mais c'est
  la même logique métier que produirait un vrai Room, testée par inversion
  de dépendance plutôt que par une base de données réelle (qui aurait
  nécessité Robolectric ou un appareil, indisponibles ici).
- `BleService.handleStatusJson()` (nouveau) : point d'entrée unique
  partagé entre `onCharacteristicChanged` (vrai GATT) et le replay — avant,
  le parsing JSON était dupliqué entre les deux chemins.
- `assets/replay_sample.jsonl` (nouveau) + `BleService.startReplayFromAssets()` :
  rejoue une séquence complète (vert → orange → rouge) à ~1 Hz, pour
  répéter la démo sur un téléphone réel sans ESP32 disponible.

**Écart 2 corrigé — migration Room absente.** `fallbackToDestructiveMigration()`
efface toute la base au moindre changement de schéma non prévu. Corrigé :
`AppDatabase` passe en version 2 avec une vraie `MIGRATION_1_2`
(`ALTER TABLE measurements ADD COLUMN spo2Calibrated ...`), et ne garde
qu'un `fallbackToDestructiveMigrationOnDowngrade()` comme filet de
sécurité pour le seul cas d'une rétrogradation. `isDemo` (section 11)
faisait déjà partie du schéma dès la version 1 (ajouté avant tout
déploiement, donc sans besoin réel de migration) — seul `spo2Calibrated`
(ajouté maintenant) suit le vrai chemin de migration, comme modèle pour
les futures évolutions de schéma.

**Écart 3 corrigé — calibration SpO2 statique plutôt que dynamique.** La
section 11 n'avait qu'un offset additif (`SPO2_CALIBRATION_OFFSET`) et un
texte toujours affiché. Corrigé de bout en bout :
- Firmware : `SPO2_CAL_A`/`SPO2_CAL_B` (pente **et** ordonnée séparées,
  `SpO2 = A - B·R`) + `SPO2_CALIBRATED` (false par défaut), republiés dans
  le JSON BLE (`"spo2_cal"`).
- App : `BioSenseReading.spo2Calibrated`, propagé jusqu'à
  `Measurement.spo2Calibrated` (via la migration ci-dessus) et jusqu'à
  l'écran : le disclaimer SpO2 dans `PatientDetailActivity` ne s'affiche
  désormais que si `latest.spo2Calibrated == false`, au lieu d'un texte
  systématique.

**Écarts 4 et 5, laissés en roadmap assumée** (le brief les classait lui-même
"priorité moyenne, roadmap acceptable si le temps manque") :
- **SQI par paramètre.** `isSignalReliable()` (section 11) reste un
  booléen global qui gate toute la mesure. Une version plus fine
  (`reliab: {bpm, spo2, fr, hrv}` individuels, pour ne rejeter que le
  paramètre douteux et laisser `MeowsCalculator` recalculer sur les
  paramètres restants) est documentée comme amélioration future — le
  choix actuel (tout-ou-rien) est plus prudent par défaut pour une V1 :
  mieux vaut ne pas afficher de chiffre du tout qu'afficher un chiffre
  fiable mélangé à un chiffre douteux sans distinction visuelle claire.
- **Notify chiffré côté BLE.** Vérifié dans le SDK NimBLE-Arduino installé :
  `NOTIFY_ENC` n'existe pas (seul `READ_ENC` existe côté propriétés GATT) —
  ce n'était donc pas un vrai écart, juste une inexactitude du brief.
  Le point "aucune PII sur l'air" était déjà respecté nativement (le JSON
  n'a jamais transporté de nom/ID patient, uniquement des valeurs
  physiologiques) ; c'est désormais documenté explicitement plutôt
  qu'implicite.

**Vérifié réellement après ces 3 corrections** : `pio run` (esp32dev),
`pio test -e native` (32/32), `gradle assembleDebug`, `gradle testDebugUnitTest`
(12/12 tests : 5 pipeline bout-en-bout + 6 replay + 1 parité MEOWS).
