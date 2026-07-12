"""
Validation des algorithmes d'extraction PPG (BPM, fréquence respiratoire,
HRV) de biosense_mothers_firmware/include/HeartRateProcessor.h contre le
dataset réel BIDMC PPG and Respiration Dataset (PhysioNet, 53 patients ICU
avec référence HR/RESP/SpO2 issue d'un moniteur de chevet).

Ce script porte fidèlement en Python la même logique que le firmware C++ :
filtre passe-bas EMA, détection de pic par changement de signe de la
dérivée au-dessus d'une ligne de base adaptative, réfractaire 300 ms,
moyenne des intervalles RR pour le BPM, enveloppe 1 Hz + lissage + comptage
de pics pour la fréquence respiratoire. Le signal PLETH (125 Hz) est
ré-échantillonné à 100 Hz pour être fidèle au SAMPLE_RATE du firmware.

IMPORTANT — ce que ce dataset NE valide PAS : le SpO2. BIDMC ne fournit
qu'un seul canal PPG (PLETH), pas les deux longueurs d'onde rouge/IR
nécessaires à la formule SpO2 = 110 - 25*R du firmware. Cette formule reste
donc non validée par ce script.

Usage : python validate_extraction_bidmc.py
Prérequis : fichiers bidmc_XX_Signals.csv / bidmc_XX_Numerics.csv dans
train_model/bidmc_validation/ (téléchargés depuis physionet.org/files/bidmc/1.0.0/bidmc_csv/)
"""

import glob
import os

import numpy as np
import pandas as pd
from scipy.signal import resample

DATA_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "bidmc_validation")
FIRMWARE_SAMPLE_RATE = 100  # Hz, cf. config_mothers.h SAMPLE_RATE
SOURCE_SAMPLE_RATE = 125    # Hz, PLETH dans BIDMC

RR_BUFFER_LEN = 40
ENV_BUFFER_LEN = 64
ALPHA = 0.2
BETA_BASELINE = 0.02
ENV_SMOOTH_K = 0.3
REFRACTORY_MS = 300
RR_MIN_MS, RR_MAX_MS = 300, 2000


def resample_to_100hz(signal, source_rate=SOURCE_SAMPLE_RATE, target_rate=FIRMWARE_SAMPLE_RATE):
    n_target = int(len(signal) * target_rate / source_rate)
    return resample(signal, n_target)


def run_heart_rate_processor(ir_like_signal, sample_rate=FIRMWARE_SAMPLE_RATE):
    """Port fidèle de HeartRateProcessor::addSample / detectPeak /
    accumulateRespirationEnvelope, exécuté sur un signal PLETH complet.
    Retourne les timestamps (s) et valeurs de BPM/FR calculées toutes les
    secondes, comme le ferait processingTask() dans main.cpp."""
    dt_ms = 1000.0 / sample_rate

    last_filtered = 0.0
    ema_baseline = 0.0
    last_derivative = 0.0
    last_peak_ms = None
    rr_intervals = []  # liste chronologique complète (pas de limite ici, on tronque nous-mêmes ensuite)

    env_buffer = []
    env_sample_accum = 0.0
    env_sample_count = 0
    last_env_ms = 0.0

    bpm_series, fr_series, t_series = [], [], []
    next_report_ms = 1000.0

    for i, ir_raw in enumerate(ir_like_signal):
        now_ms = i * dt_ms

        filtered = ALPHA * ir_raw + (1 - ALPHA) * last_filtered
        derivative = filtered - last_filtered
        last_filtered = filtered
        ema_baseline = BETA_BASELINE * filtered + (1 - BETA_BASELINE) * ema_baseline

        rising_edge = last_derivative > 0 and derivative <= 0
        last_derivative = derivative
        if rising_edge and filtered > ema_baseline:
            if last_peak_ms is None or (now_ms - last_peak_ms) > REFRACTORY_MS:
                if last_peak_ms is not None:
                    rr_intervals.append(now_ms - last_peak_ms)
                last_peak_ms = now_ms

        env_sample_accum += filtered
        env_sample_count += 1
        if now_ms - last_env_ms >= 1000:
            avg = env_sample_accum / max(1, env_sample_count)
            env_buffer.append(avg)
            env_sample_accum = 0.0
            env_sample_count = 0
            last_env_ms = now_ms

        if now_ms >= next_report_ms:
            bpm = compute_bpm(rr_intervals[-RR_BUFFER_LEN:])
            fr = compute_fr(env_buffer[-ENV_BUFFER_LEN:])
            bpm_series.append(bpm)
            fr_series.append(fr)
            t_series.append(now_ms / 1000.0)
            next_report_ms += 1000.0

    return np.array(t_series), np.array(bpm_series), np.array(fr_series)


def compute_bpm(rr_window):
    valid = [rr for rr in rr_window if RR_MIN_MS < rr < RR_MAX_MS]
    if not valid:
        return np.nan
    return 60000.0 / np.mean(valid)


def compute_fr(env_window):
    m = len(env_window)
    if m < 10:
        return np.nan
    smoothed = np.zeros(m)
    smoothed[0] = env_window[0]
    for i in range(1, m):
        smoothed[i] = ENV_SMOOTH_K * env_window[i] + (1 - ENV_SMOOTH_K) * smoothed[i - 1]
    peaks = 0
    for i in range(1, m - 1):
        if smoothed[i] > smoothed[i - 1] and smoothed[i] >= smoothed[i + 1]:
            peaks += 1
    if peaks == 0:
        return np.nan
    return peaks * 60.0 / m


def mae_and_corr(pred, ref):
    mask = ~np.isnan(pred) & ~np.isnan(ref)
    if mask.sum() < 5:
        return np.nan, np.nan, int(mask.sum())
    mae = np.mean(np.abs(pred[mask] - ref[mask]))
    corr = np.corrcoef(pred[mask], ref[mask])[0, 1]
    return mae, corr, int(mask.sum())


def validate_patient(patient_id):
    signals_path = os.path.join(DATA_DIR, f"bidmc_{patient_id}_Signals.csv")
    numerics_path = os.path.join(DATA_DIR, f"bidmc_{patient_id}_Numerics.csv")
    if not (os.path.exists(signals_path) and os.path.exists(numerics_path)):
        return None

    signals = pd.read_csv(signals_path)
    signals.columns = [c.strip() for c in signals.columns]
    numerics = pd.read_csv(numerics_path)
    numerics.columns = [c.strip() for c in numerics.columns]

    pleth = signals["PLETH"].to_numpy(dtype=float)
    pleth_100hz = resample_to_100hz(pleth)

    t_pred, bpm_pred, fr_pred = run_heart_rate_processor(pleth_100hz)

    ref_hr = numerics.set_index("Time [s]")["HR"]
    ref_resp = numerics.set_index("Time [s]")["RESP"]

    hr_ref_aligned = np.array([ref_hr.get(int(round(t)), np.nan) for t in t_pred])
    resp_ref_aligned = np.array([ref_resp.get(int(round(t)), np.nan) for t in t_pred])

    bpm_mae, bpm_corr, bpm_n = mae_and_corr(bpm_pred, hr_ref_aligned)
    fr_mae, fr_corr, fr_n = mae_and_corr(fr_pred, resp_ref_aligned)

    return {
        "patient": patient_id,
        "duration_s": len(pleth) / SOURCE_SAMPLE_RATE,
        "bpm_mae": bpm_mae, "bpm_corr": bpm_corr, "bpm_n": bpm_n,
        "fr_mae": fr_mae, "fr_corr": fr_corr, "fr_n": fr_n,
    }


def main():
    patient_files = sorted(glob.glob(os.path.join(DATA_DIR, "bidmc_*_Signals.csv")))
    patient_ids = [os.path.basename(f).split("_")[1] for f in patient_files]

    if not patient_ids:
        print(f"Aucun fichier trouvé dans {DATA_DIR}")
        return

    results = []
    for pid in patient_ids:
        print(f"Traitement patient {pid}...")
        r = validate_patient(pid)
        if r:
            results.append(r)
            print(f"  BPM  MAE={r['bpm_mae']:.1f} bpm, corr={r['bpm_corr']:.2f}  (n={r['bpm_n']})")
            print(f"  FR   MAE={r['fr_mae']:.1f} /min, corr={r['fr_corr']:.2f}  (n={r['fr_n']})")

    if not results:
        print("Aucun résultat.")
        return

    df = pd.DataFrame(results)
    print("\n=== Résumé agrégé sur", len(df), "patients BIDMC (réels, ICU) ===")
    print(f"BPM : MAE moyenne = {df['bpm_mae'].mean():.2f} bpm | corrélation moyenne = {df['bpm_corr'].mean():.2f}")
    print(f"FR  : MAE moyenne = {df['fr_mae'].mean():.2f} /min | corrélation moyenne = {df['fr_corr'].mean():.2f}")
    print("\nSpO2 : NON VALIDÉ — BIDMC ne fournit qu'un canal PPG unique (PLETH),")
    print("pas les deux longueurs d'onde rouge/IR nécessaires à la formule du firmware.")

    df.to_csv(os.path.join(DATA_DIR, "validation_results.csv"), index=False)
    print(f"\nRésultats détaillés : {os.path.join(DATA_DIR, 'validation_results.csv')}")


if __name__ == "__main__":
    main()
