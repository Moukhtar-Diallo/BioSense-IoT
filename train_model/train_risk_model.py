"""
BioSense for Mothers — entraînement du modèle de prédiction de risque.

1. Génère un dataset synthétique de profils maternels à partir des seuils
   cliniques MEOWS (OMS / NICE / ACOG).
2. Entraîne un DecisionTreeClassifier (scikit-learn) comme modèle de
   référence interprétable — utile pour la soutenance (feature importance,
   arbre lisible).
3. tf.lite.TFLiteConverter ne sait convertir que des modèles TensorFlow/
   Keras, pas un estimateur scikit-learn. Un petit réseau dense (Keras) est
   donc entraîné sur le même dataset/labels pour reproduire les frontières
   de décision de l'arbre, puis converti en .tflite : c'est cet artefact
   qui est embarqué dans l'application (RiskPredictor.kt).
4. Sauvegarde le .tflite dans BioSenseMothersApp/app/src/main/assets/.

Règles de génération des labels (cf. brief AFYAFEST) :
  - "normal"        si MEOWS <= 2 et tous les paramètres dans les plages normales
  - "à_surveiller"   si MEOWS = 3-4 OU un paramètre borderline (score partiel = 1)
  - "alerte"         si MEOWS >= 5 OU SpO2 < 92 OU BPM > 120 OU T° > 39 OU T° < 36.5
"""

import os

import numpy as np
from sklearn.tree import DecisionTreeClassifier
from sklearn.model_selection import train_test_split
from sklearn.metrics import accuracy_score, classification_report

import tensorflow as tf
from tensorflow import keras

SEED = 42
N_SAMPLES = 5000
LABELS = ["normal", "à_surveiller", "alerte"]

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
ASSETS_DIR = os.path.join(
    SCRIPT_DIR, "..", "BioSenseMothersApp", "app", "src", "main", "assets"
)
TFLITE_PATH = os.path.join(ASSETS_DIR, "risk_model_mothers.tflite")


# ─── Scores partiels MEOWS (miroir de MeowsCalculator.h / .kt) ─────────────

def score_hr(bpm):
    if bpm > 120 or bpm < 50:
        return 2
    if bpm > 100 or bpm < 70:
        return 1
    return 0


def score_spo2(spo2):
    if spo2 < 92:
        return 2
    if spo2 <= 94:
        return 1
    return 0


def score_temp(temp):
    if temp >= 38.1 or temp < 36.5:
        return 2
    if temp > 37.5:
        return 1
    return 0


def score_fr(fr):
    if fr > 25 or fr < 12:
        return 2
    if fr > 22:
        return 1
    return 0


def label_for(bpm, spo2, temp, fr, meows):
    alerte = meows >= 5 or spo2 < 92 or bpm > 120 or temp > 39 or temp < 36.5
    if alerte:
        return "alerte"

    borderline = (
        score_hr(bpm) == 1
        or score_spo2(spo2) == 1
        or score_temp(temp) == 1
        or score_fr(fr) == 1
    )
    if meows in (3, 4) or borderline:
        return "à_surveiller"

    return "normal"


# ─── Génération du dataset synthétique ──────────────────────────────────────

def generate_dataset(n=N_SAMPLES, seed=SEED):
    rng = np.random.default_rng(seed)

    bpm = np.clip(rng.normal(85, 22, n), 40, 170)
    spo2 = np.clip(rng.normal(96, 4.5, n), 70, 100)
    temp = np.clip(rng.normal(37.0, 0.9, n), 34, 41)
    fr = np.clip(rng.normal(18, 6, n), 5, 40)
    hrv = np.clip(np.abs(rng.normal(40, 22, n)), 0, 120)
    # Moyenne BPM sur les 5 dernières mesures : proche de la valeur
    # instantanée, avec un léger bruit de mesure/de tendance.
    bpm_avg5 = np.clip(bpm + rng.normal(0, 5, n), 40, 170)

    meows = np.array([
        score_hr(b) + score_spo2(s) + score_temp(t) + score_fr(f)
        for b, s, t, f in zip(bpm, spo2, temp, fr)
    ])

    labels = np.array([
        label_for(b, s, t, f, m)
        for b, s, t, f, m in zip(bpm, spo2, temp, fr, meows)
    ])

    features = np.column_stack([
        (bpm - 40) / (170 - 40),
        (bpm_avg5 - 40) / (170 - 40),
        (spo2 - 70) / (100 - 70),
        (temp - 34) / (41 - 34),
        (fr - 5) / (40 - 5),
        hrv / 120,
        meows / 8,
    ]).astype(np.float32)

    label_indices = np.array([LABELS.index(l) for l in labels], dtype=np.int64)
    return features, label_indices, labels


def train_decision_tree(X_train, y_train, X_test, y_test):
    tree = DecisionTreeClassifier(max_depth=6, random_state=SEED)
    tree.fit(X_train, y_train)
    preds = tree.predict(X_test)
    print("=== Arbre de décision (modèle de référence interprétable) ===")
    print(f"Accuracy: {accuracy_score(y_test, preds):.3f}")
    print(classification_report(y_test, preds, target_names=LABELS))
    feature_names = ["bpm", "bpm_avg5", "spo2", "temp", "fr", "hrv", "meows"]
    for name, importance in zip(feature_names, tree.feature_importances_):
        print(f"  importance[{name}] = {importance:.3f}")
    return tree


def train_and_convert_tflite(X_train, y_train, X_test, y_test):
    model = keras.Sequential([
        keras.layers.Input(shape=(7,)),
        keras.layers.Dense(16, activation="relu"),
        keras.layers.Dense(8, activation="relu"),
        keras.layers.Dense(3, activation="softmax"),
    ])
    model.compile(optimizer="adam", loss="sparse_categorical_crossentropy", metrics=["accuracy"])
    model.fit(X_train, y_train, epochs=40, batch_size=32, verbose=0,
              validation_data=(X_test, y_test))

    loss, acc = model.evaluate(X_test, y_test, verbose=0)
    print("\n=== Réseau dense (converti en .tflite pour l'app) ===")
    print(f"Accuracy validation: {acc:.3f}")

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    tflite_model = converter.convert()

    os.makedirs(ASSETS_DIR, exist_ok=True)
    with open(TFLITE_PATH, "wb") as f:
        f.write(tflite_model)
    print(f"Modèle .tflite sauvegardé : {TFLITE_PATH}")


def main():
    X, y_idx, y_labels = generate_dataset()
    print(f"Dataset généré : {len(X)} profils")
    unique, counts = np.unique(y_labels, return_counts=True)
    for label, count in zip(unique, counts):
        print(f"  {label}: {count} ({100 * count / len(y_labels):.1f}%)")

    X_train, X_test, y_train, y_test = train_test_split(
        X, y_idx, test_size=0.2, random_state=SEED, stratify=y_idx
    )

    train_decision_tree(X_train, y_train, X_test, y_test)
    train_and_convert_tflite(X_train, y_train, X_test, y_test)


if __name__ == "__main__":
    main()
