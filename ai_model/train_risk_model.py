"""
Entraînement du modèle de risque BioSense sur données réelles MIMIC-IV Demo.
Usage éducatif uniquement – ne produit pas un outil de diagnostic médical.

══════════════════════════════════════════════════════════════
INSTRUCTIONS (à faire UNE SEULE FOIS) :
──────────────────────────────────────────────────────────────
1. Aller sur : https://physionet.org/content/mimic-iv-demo/2.2/
2. Cliquer "Download the ZIP file"  (gratuit, sans inscription)
3. Extraire le ZIP ici :
      ai_model/mimic-iv-demo/
   Structure attendue :
      mimic-iv-demo/hosp/admissions.csv.gz
      mimic-iv-demo/hosp/diagnoses_icd.csv.gz
      mimic-iv-demo/icu/chartevents.csv.gz
      mimic-iv-demo/icu/icustays.csv.gz
4. Lancer : python train_risk_model.py
5. Copier risk_model.tflite dans BioSenseApp/app/src/main/assets/
══════════════════════════════════════════════════════════════

Features (5 entrées du modèle) :
  bpm      – fréquence cardiaque moyenne sur 1 heure
  bpm_avg  – moyenne glissante FC sur tout le séjour
  hrv      – écart-type de HR sur 1 heure (proxy HRV)
  temp     – température corporelle (°C)
  spo2     – saturation en oxygène (%)

Labels dérivés des codes diagnostiques ICD :
  0 = Normal    – séjour sans pathologie grave
  1 = Attention – hypertension, diabète, pneumonie légère
  2 = Alerte    – sepsis, insuffisance respiratoire, arrêt cardiaque
"""

import os
import sys
import io
# Force UTF-8 output on Windows
sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8", errors="replace")
import numpy as np
import pandas as pd
import tensorflow as tf
from sklearn.model_selection import train_test_split
from sklearn.preprocessing import StandardScaler
from sklearn.metrics import classification_report

# ── Chemins ───────────────────────────────────────────────────────────────────
BASE_DIR   = os.path.dirname(os.path.abspath(__file__))
MIMIC_PATH = os.path.join(BASE_DIR, "mimic-iv-demo")
OUTPUT_MODEL = os.path.join(BASE_DIR, "risk_model.tflite")

# ── ItemIDs MIMIC-IV pour les signes vitaux ───────────────────────────────────
ITEMID_HR     = 220045   # Heart Rate (bpm)
ITEMID_SPO2   = 220277   # SpO2 (%)
ITEMID_TEMP_C = 223762   # Température Celsius
ITEMID_TEMP_F = 224690   # Température Fahrenheit (sera convertie)

# ── Codes ICD pour les labels ─────────────────────────────────────────────────
# Classe 2 – Alerte
ALERT_PREFIXES = [
    "A41",    # Sepsis
    "R65",    # SIRS / sepsis sévère
    "J96",    # Insuffisance respiratoire
    "I46",    # Arrêt cardiaque
    "R57",    # Choc
    "I49",    # Troubles du rythme graves
    "99591", "99592",           # Sepsis ICD-9
    "51881", "51882", "4275",   # Insuffisance resp. / arrêt ICD-9
]
# Classe 1 – Attention
ATTENTION_PREFIXES = [
    "I10",  "4019",   # Hypertension
    "E11",  "2500",   # Diabète
    "J18",  "48241",  # Pneumonie
    "I50",  "4280",   # Insuffisance cardiaque légère
    "D64",  "2859",   # Anémie
    "J44",  "4960",   # BPCO
]

SEED = 42
np.random.seed(SEED)
tf.random.set_seed(SEED)


# ─────────────────────────────────────────────────────────────────────────────
# 1. VÉRIFICATION DE LA PRÉSENCE DES DONNÉES
# ─────────────────────────────────────────────────────────────────────────────

def check_data():
    needed = [
        os.path.join(MIMIC_PATH, "icu",  "chartevents.csv.gz"),
        os.path.join(MIMIC_PATH, "icu",  "icustays.csv.gz"),
        os.path.join(MIMIC_PATH, "hosp", "admissions.csv.gz"),
        os.path.join(MIMIC_PATH, "hosp", "diagnoses_icd.csv.gz"),
    ]
    missing = [f for f in needed if not os.path.exists(f)]
    if missing:
        print("\n❌ Fichiers MIMIC-IV manquants :")
        for f in missing:
            print(f"   {f}")
        print(f"""
Instructions :
  1. Aller sur https://physionet.org/content/mimic-iv-demo/2.2/
  2. Cliquer "Download the ZIP file"
  3. Extraire dans : {MIMIC_PATH}
""")
        sys.exit(1)
    print("✓ Données MIMIC-IV Demo trouvées")


# ─────────────────────────────────────────────────────────────────────────────
# 2. CHARGEMENT DES SIGNES VITAUX
# ─────────────────────────────────────────────────────────────────────────────

def load_vitals():
    print("\n[1/4] Chargement des signes vitaux (chartevents)...")
    cols = ["subject_id", "stay_id", "charttime", "itemid", "valuenum"]
    ce = pd.read_csv(
        os.path.join(MIMIC_PATH, "icu", "chartevents.csv.gz"),
        usecols=cols, compression="gzip", low_memory=False
    )

    items = [ITEMID_HR, ITEMID_SPO2, ITEMID_TEMP_C, ITEMID_TEMP_F]
    ce = ce[ce["itemid"].isin(items)].copy()
    ce["charttime"] = pd.to_datetime(ce["charttime"])

    # Fahrenheit → Celsius
    mask_f = ce["itemid"] == ITEMID_TEMP_F
    ce.loc[mask_f, "valuenum"] = (ce.loc[mask_f, "valuenum"] - 32) * 5 / 9
    ce.loc[mask_f, "itemid"] = ITEMID_TEMP_C

    # Filtres physiologiques
    ce = ce[ce["valuenum"].notna()]
    ce.loc[ce["itemid"] == ITEMID_HR,     "valuenum"] = ce.loc[ce["itemid"] == ITEMID_HR,     "valuenum"].clip(20, 300)
    ce.loc[ce["itemid"] == ITEMID_SPO2,   "valuenum"] = ce.loc[ce["itemid"] == ITEMID_SPO2,   "valuenum"].clip(50, 100)
    # Plage wearable : exclut hypothermie thérapeutique ICU (< 35.5°C)
    mask_temp = ce["itemid"] == ITEMID_TEMP_C
    ce = ce[~(mask_temp & ((ce["valuenum"] < 35.5) | (ce["valuenum"] > 41.0)))]

    name_map = {ITEMID_HR: "hr", ITEMID_SPO2: "spo2", ITEMID_TEMP_C: "temp"}
    ce["feature"] = ce["itemid"].map(name_map)

    print(f"   {len(ce):,} mesures chargées pour {ce['stay_id'].nunique()} séjours")
    return ce


# ─────────────────────────────────────────────────────────────────────────────
# 3. CRÉATION DES FENÊTRES TEMPORELLES (1 heure)
# ─────────────────────────────────────────────────────────────────────────────

def create_windows(vitals_df, window_h=1):
    print(f"\n[2/4] Création des fenêtres de {window_h}h...")
    records = []
    W = pd.Timedelta(hours=window_h)

    for stay_id, grp in vitals_df.groupby("stay_id"):
        grp = grp.sort_values("charttime")
        t0, t1 = grp["charttime"].min(), grp["charttime"].max()
        t = t0
        while t + W <= t1:
            win = grp[(grp["charttime"] >= t) & (grp["charttime"] < t + W)]
            hr_v   = win[win["feature"] == "hr"]["valuenum"].values
            spo2_v = win[win["feature"] == "spo2"]["valuenum"].values
            temp_v = win[win["feature"] == "temp"]["valuenum"].values

            if len(hr_v) >= 2 and len(spo2_v) >= 1:
                records.append({
                    "stay_id":  stay_id,
                    "bpm":      float(np.mean(hr_v)),
                    "hrv":      float(np.std(hr_v)),
                    "spo2":     float(np.mean(spo2_v)),
                    "temp":     float(np.mean(temp_v)) if len(temp_v) > 0 else np.nan,
                })
            t += W

    df = pd.DataFrame(records)
    # bpm_avg = moyenne de FC sur tout le séjour (contexte global du patient)
    df["bpm_avg"] = df.groupby("stay_id")["bpm"].transform("mean")
    print(f"   {len(df):,} fenêtres générées")
    return df


# ─────────────────────────────────────────────────────────────────────────────
# 4. LABELS DEPUIS LES DIAGNOSTICS ICD
# ─────────────────────────────────────────────────────────────────────────────

def load_labels():
    print("\n[3/4] Chargement des diagnostics...")
    diag = pd.read_csv(
        os.path.join(MIMIC_PATH, "hosp", "diagnoses_icd.csv.gz"),
        compression="gzip", usecols=["hadm_id", "icd_code"]
    )
    icu = pd.read_csv(
        os.path.join(MIMIC_PATH, "icu", "icustays.csv.gz"),
        compression="gzip", usecols=["stay_id", "hadm_id"]
    )

    merged = icu.merge(diag, on="hadm_id")

    def classify(codes):
        codes = [str(c).strip() for c in codes]
        for prefix in ALERT_PREFIXES:
            if any(c.startswith(prefix) for c in codes):
                return 2
        for prefix in ATTENTION_PREFIXES:
            if any(c.startswith(prefix) for c in codes):
                return 1
        return 0

    labels = (
        merged.groupby("stay_id")["icd_code"]
        .apply(list)
        .apply(classify)
        .reset_index()
        .rename(columns={"icd_code": "label"})
    )

    dist = labels["label"].value_counts().sort_index()
    for cls, name in [(0, "Normal"), (1, "Attention"), (2, "Alerte")]:
        print(f"   Classe {cls} ({name:9s}): {dist.get(cls, 0):4d} séjours")

    return labels


# ─────────────────────────────────────────────────────────────────────────────
# 5. ENTRAÎNEMENT ET EXPORT
# ─────────────────────────────────────────────────────────────────────────────

def train(df):
    print(f"\n[4/4] Entraînement...")
    print(f"   Dataset : {len(df):,} échantillons")

    FEATURES = ["bpm", "bpm_avg", "hrv", "temp", "spo2"]
    X = df[FEATURES].values.astype(np.float32)
    y = df["label"].values.astype(np.int32)

    X_train, X_test, y_train, y_test = train_test_split(
        X, y, test_size=0.2, random_state=SEED, stratify=y
    )

    scaler = StandardScaler()
    X_train_s = scaler.fit_transform(X_train)
    X_test_s  = scaler.transform(X_test)

    print(f"\n   Moyennes    : {np.round(scaler.mean_, 2)}")
    print(f"   Écarts-types: {np.round(scaler.scale_, 2)}")
    print("   ⚠ Mettre à jour ces valeurs dans RiskPredictor.kt !\n")

    # Poids de classes (compense le déséquilibre normal >> alerte)
    counts = np.bincount(y_train)
    weights = {i: len(y_train) / (len(counts) * c) for i, c in enumerate(counts)}

    model = tf.keras.Sequential([
        tf.keras.layers.Input(shape=(5,)),
        tf.keras.layers.Dense(32, activation="relu"),
        tf.keras.layers.Dropout(0.25),
        tf.keras.layers.Dense(16, activation="relu"),
        tf.keras.layers.Dense(3, activation="softmax"),
    ])
    model.compile(
        optimizer="adam",
        loss="sparse_categorical_crossentropy",
        metrics=["accuracy"]
    )

    model.fit(
        X_train_s, y_train,
        epochs=50, batch_size=32,
        validation_split=0.1,
        class_weight=weights,
        verbose=1
    )

    loss, acc = model.evaluate(X_test_s, y_test, verbose=0)
    print(f"\n   Test – Loss: {loss:.4f}  Accuracy: {acc:.4f}")

    y_pred = np.argmax(model.predict(X_test_s), axis=1)
    print(classification_report(
        y_test, y_pred,
        target_names=["Normal", "Attention", "Alerte"]
    ))

    # Export TFLite quantifié
    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    tflite_model = converter.convert()

    with open(OUTPUT_MODEL, "wb") as f:
        f.write(tflite_model)
    print(f"\n✓ Modèle exporté : {OUTPUT_MODEL}  ({len(tflite_model)/1024:.1f} Ko)")
    print("""
Étapes suivantes :
  1. Copier risk_model.tflite dans :
       BioSenseApp/app/src/main/assets/
  2. Mettre à jour normalize() dans RiskPredictor.kt
     avec les Moyennes et Écarts-types affichés ci-dessus
  3. Build → Make Project dans Android Studio
""")
    return scaler


# ─────────────────────────────────────────────────────────────────────────────
if __name__ == "__main__":
    check_data()

    vitals  = load_vitals()
    windows = create_windows(vitals)
    labels  = load_labels()

    # Fusion
    df = windows.merge(labels, on="stay_id")
    df = df.dropna(subset=["bpm", "spo2"])
    # Température manquante → 37.0°C (valeur normale, pas la médiane ICU biaisée)
    df["temp"] = df["temp"].fillna(37.0)
    df = df.reset_index(drop=True)

    print(f"\n   Distribution finale : {df['label'].value_counts().sort_index().to_dict()}")

    if len(df) < 30:
        print("\n⚠ Trop peu de données dans la version démo.")
        print("  Télécharger MIMIC-IV complet : https://physionet.org/content/mimiciv/")
        sys.exit(1)

    train(df)
