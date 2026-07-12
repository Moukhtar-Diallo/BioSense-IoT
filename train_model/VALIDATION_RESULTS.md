# Validation réelle des algorithmes PPG — BIDMC Dataset (PhysioNet)

**Script :** `validate_extraction_bidmc.py`
**Dataset :** [BIDMC PPG and Respiration Dataset](https://physionet.org/content/bidmc/1.0.0/) — 20 patients ICU réels (sur 53 disponibles), PPG (PLETH, 125 Hz) + référence HR/RESP/SpO2 issue du moniteur de chevet.
**Méthode :** portage fidèle en Python de `HeartRateProcessor.h` (même filtre EMA, même détection de pic, même fenêtre d'enveloppe respiratoire), signal ré-échantillonné à 100 Hz pour coller au `SAMPLE_RATE` du firmware.

## Résultats (20 patients réels)

| Paramètre | MAE moyenne | MAE médiane | Corrélation moyenne |
|---|---|---|---|
| **BPM** | 1,40 bpm | 1,12 bpm | 0,23 |
| **FR (fréquence respiratoire)** | 2,99 /min | 2,19 /min | 0,05 |

- **SpO2 : non testé.** BIDMC ne fournit qu'un seul canal PPG (PLETH), pas les deux longueurs d'onde rouge/IR nécessaires à la formule `SpO2 = 110 - 25·R` du firmware. Cette formule reste non validée par un dataset réel.

## Interprétation honnête

**BPM : plutôt bon.** Une erreur moyenne de ~1,1-1,4 bpm sur du signal PPG réel de patients ICU (donc pas forcément propre) est un résultat défendable pour un algorithme de détection de pic simple. La corrélation faible (0,23) s'explique surtout par le fait que le HR de référence varie très peu sur 8 minutes chez ces patients (écart-type souvent < 1,5 bpm) — la corrélation de Pearson n'est pas un indicateur fiable quand la vraie variance est quasi nulle.

**FR : pas fiable en l'état.** La corrélation moyenne est quasiment nulle (0,05), et 3 patients sur 20 ont une erreur moyenne > 5 respirations/min (jusqu'à 8,7/min pour le patient 13). L'algorithme actuel (enveloppe basse fréquence + comptage de pics) produit des valeurs dans une plage plausible mais **ne suit pas réellement le signal respiratoire réel**. C'est cohérent avec la littérature : l'extraction de la FR depuis un PPG est reconnue comme un problème de recherche difficile, même avec des méthodes plus sophistiquées (FFT adaptative, décomposition en ondelettes).

## Conséquence recommandée pour le produit

Une erreur de 3-9 respirations/min peut faire basculer le score MEOWS d'une catégorie à l'autre (seuils à 22 et 25/min) — **la FR automatique ne doit pas être utilisée seule pour une décision clinique.**

Recommandation appliquée : ajouter un champ de saisie manuelle pour la fréquence respiratoire (comptage par l'agent de santé, pratique standard) et la privilégier dans le calcul MEOWS quand elle est disponible, avec un disclaimer explicite sur la valeur automatique ("estimation expérimentale, non validée").
