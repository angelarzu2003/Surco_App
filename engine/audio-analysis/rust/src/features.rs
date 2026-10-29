//! Características de una ventana mono: ritmo (autocorrelación de onsets), tonalidad (chroma + perfiles de
//! Krumhansl), energía, brillo, corte espectral y un embedding de 64 dimensiones que resume el timbre.
//!
//! Todo se calcula a la frecuencia original (sin remuestrear) con una ventana proporcional a ella, para que el
//! corte espectral de un FLAC convertido desde MP3 siga visible.

use std::f32::consts::PI;

use realfft::RealFftPlanner;

pub(crate) const EMBEDDING_DIM: usize = 64;
const MEL_BANDS: usize = 40;
const MFCC: usize = 13;
const MFCC_DELTAS: usize = 10;
const MEL_MAX_HZ: f32 = 16_000.0;
const CHROMA_MIN_HZ: f32 = 55.0;
const CHROMA_MAX_HZ: f32 = 5_000.0;
const MIN_BPM: f32 = 60.0;
const MAX_BPM: f32 = 200.0;
/// Bandas para la distribución de energía (graves → agudos).
const ENERGY_BANDS: [(f32, f32); 6] = [
    (20.0, 150.0),
    (150.0, 400.0),
    (400.0, 1_000.0),
    (1_000.0, 2_500.0),
    (2_500.0, 6_000.0),
    (6_000.0, 16_000.0),
];

const MAJOR_PROFILE: [f32; 12] = [
    6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88,
];
const MINOR_PROFILE: [f32; 12] = [
    6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17,
];

pub(crate) struct Analysis {
    pub bpm: f32,
    pub beat_strength: f32,
    pub key: u8,
    pub major: bool,
    pub key_confidence: f32,
    pub energy: f32,
    pub brightness: f32,
    pub spectral_cutoff_hz: f32,
    pub suspected_lossy: bool,
    pub suspected_upsampled: bool,
    pub embedding: Vec<f32>,
}

/// Ventana de análisis según la frecuencia: ~46 ms en 44.1/48 kHz y lo mismo en Hi-Res.
fn frame_size(sample_rate: u32) -> usize {
    match sample_rate {
        0..=48_000 => 2_048,
        48_001..=96_000 => 4_096,
        _ => 8_192,
    }
}

pub(crate) fn analyze(samples: &[f32], sample_rate: u32, loudness_lufs: f32) -> Analysis {
    let n = frame_size(sample_rate);
    let hop = n / 4;
    let bins = n / 2 + 1;
    let bin_hz = sample_rate as f32 / n as f32;
    let nyquist = sample_rate as f32 / 2.0;

    let window: Vec<f32> = (0..n)
        .map(|i| 0.5 - 0.5 * (2.0 * PI * i as f32 / n as f32).cos())
        .collect();
    let mel = MelBank::new(bins, bin_hz, MEL_MAX_HZ.min(nyquist));
    let dct = dct_matrix();
    let chroma_bins = ((CHROMA_MIN_HZ / bin_hz).ceil() as usize).max(1)
        ..((CHROMA_MAX_HZ / bin_hz) as usize).min(bins - 1);
    let flat_max_bin = ((MEL_MAX_HZ.min(nyquist)) / bin_hz) as usize;

    let mut planner = RealFftPlanner::<f32>::new();
    let fft = planner.plan_fft_forward(n);
    let mut input = fft.make_input_vec();
    let mut spectrum = fft.make_output_vec();
    let mut scratch = fft.make_scratch_vec();

    let mut mean_power = vec![0f64; bins];
    let mut magnitude = vec![0f32; bins];
    let mut previous_log = vec![0f32; bins];
    let mut mel_energy = vec![0f32; MEL_BANDS];
    let mut mfcc_sum = [0f64; MFCC];
    let mut mfcc_sq = [0f64; MFCC];
    let mut mfcc_delta = [0f64; MFCC_DELTAS];
    let mut previous_mfcc: Option<[f32; MFCC]> = None;
    let mut chroma = [0f64; 12];
    let mut onset = Vec::new();
    let mut frame_rms_db = Vec::new();
    let (mut centroid_sum, mut flatness_sum, mut zcr_sum) = (0f64, 0f64, 0f64);
    let mut frames = 0usize;

    let mut start = 0;
    while start + n <= samples.len() {
        let frame = &samples[start..start + n];
        for ((dst, &x), &w) in input.iter_mut().zip(frame).zip(&window) {
            *dst = x * w;
        }
        if fft
            .process_with_scratch(&mut input, &mut spectrum, &mut scratch)
            .is_err()
        {
            break;
        }

        let (mut weighted, mut total, mut flux, mut log_sum, mut lin_sum) =
            (0f64, 0f64, 0f64, 0f64, 0f64);
        for k in 0..bins {
            let mag = spectrum[k].norm() / n as f32;
            magnitude[k] = mag;
            let power = f64::from(mag * mag);
            mean_power[k] += power;
            weighted += f64::from(k as f32 * bin_hz) * f64::from(mag);
            total += f64::from(mag);
            let log_mag = (1.0 + 1_000.0 * mag).ln();
            flux += f64::from((log_mag - previous_log[k]).max(0.0));
            previous_log[k] = log_mag;
            if k > 0 && k <= flat_max_bin {
                log_sum += (power + 1e-12).ln();
                lin_sum += power + 1e-12;
            }
        }
        // Chroma solo con picos del espectro y en potencia: con ~21 Hz por bin, la fuga hacia los bins vecinos
        // ensuciaría las notas graves.
        // La frecuencia del pico se afina con interpolación parabólica (en dB): sin ella, 311 Hz (Mi♭) caería
        // en el bin de 301 Hz y contaría como Re.
        for k in chroma_bins.clone() {
            let mag = magnitude[k];
            if mag > magnitude[k - 1] && mag >= magnitude[k + 1] && mag > 1e-7 {
                let (a, b, c) = (
                    magnitude[k - 1].max(1e-12).ln(),
                    mag.ln(),
                    magnitude[k + 1].max(1e-12).ln(),
                );
                let denom = a - 2.0 * b + c;
                let offset = if denom.abs() > 1e-12 {
                    (0.5 * (a - c) / denom).clamp(-0.5, 0.5)
                } else {
                    0.0
                };
                let f = (k as f32 + offset) * bin_hz;
                let semis = (12.0 * (f / 440.0).log2()).round() as i32 + 9; // C = 0
                chroma[semis.rem_euclid(12) as usize] += f64::from(mag * mag);
            }
        }
        if total > 1e-9 {
            centroid_sum += weighted / total;
        }
        let flat_bins = flat_max_bin.max(1) as f64;
        flatness_sum += (log_sum / flat_bins).exp() / (lin_sum / flat_bins);
        onset.push(flux as f32);

        mel.apply(&magnitude, &mut mel_energy);
        let coeffs = mfcc(&mel_energy, &dct);
        for i in 0..MFCC {
            mfcc_sum[i] += f64::from(coeffs[i]);
            mfcc_sq[i] += f64::from(coeffs[i] * coeffs[i]);
        }
        if let Some(prev) = previous_mfcc {
            for i in 0..MFCC_DELTAS {
                mfcc_delta[i] += f64::from((coeffs[i + 1] - prev[i + 1]).abs());
            }
        }
        previous_mfcc = Some(coeffs);

        let rms = (frame.iter().map(|x| x * x).sum::<f32>() / n as f32).sqrt();
        frame_rms_db.push(20.0 * (rms + 1e-9).log10());
        let crossings = frame
            .windows(2)
            .filter(|w| (w[0] >= 0.0) != (w[1] >= 0.0))
            .count();
        zcr_sum += crossings as f64 / n as f64;

        frames += 1;
        start += hop;
    }

    let count = frames.max(1) as f64;
    let frame_rate = sample_rate as f32 / hop as f32;
    let (bpm, beat_strength) = tempo(&onset, frame_rate);
    let chroma: [f32; 12] = std::array::from_fn(|i| (chroma[i] / count) as f32);
    let (key, major, key_confidence) = detect_key(&chroma);
    for p in &mut mean_power {
        *p /= count;
    }
    let cutoff = spectral_cutoff(&mean_power, bin_hz);

    let centroid = (centroid_sum / count) as f32;
    let brightness = ((centroid.max(1.0) / 500.0).log2() / 4.0).clamp(0.0, 1.0); // 500 Hz → 0, 8 kHz → 1
    let rms_db = mean_f32(&frame_rms_db);
    let rms_norm = ((rms_db + 40.0) / 34.0).clamp(0.0, 1.0); // -40 dBFS → 0, -6 dBFS → 1
    let onset_density = onset_rate(&onset, frame_rate);
    let density_norm = (onset_density / 6.0).clamp(0.0, 1.0);
    let energy = (0.6 * rms_norm + 0.25 * density_norm + 0.15 * brightness).clamp(0.0, 1.0);

    // Embedding: timbre (MFCC), armonía relativa a la tónica, reparto de energía, ritmo y dinámica.
    let mut embedding = Vec::with_capacity(EMBEDDING_DIM);
    let mfcc_mean: Vec<f32> = mfcc_sum.iter().map(|s| (s / count) as f32).collect();
    embedding.extend(&mfcc_mean);
    embedding.extend(
        mfcc_sq
            .iter()
            .zip(&mfcc_mean)
            .map(|(sq, m)| ((sq / count) as f32 - m * m).max(0.0).sqrt()),
    );
    let chroma_total: f32 = chroma.iter().sum::<f32>().max(1e-9);
    embedding.extend((0..12).map(|i| chroma[(key as usize + i) % 12] / chroma_total));
    let band_energy: Vec<f32> = ENERGY_BANDS
        .iter()
        .map(|(lo, hi)| {
            let (a, b) = (
                (lo / bin_hz) as usize,
                ((hi.min(nyquist)) / bin_hz) as usize,
            );
            mean_power
                .get(a..b.min(bins))
                .map_or(0.0, |s| s.iter().sum::<f64>() as f32)
        })
        .collect();
    let band_total = band_energy.iter().sum::<f32>().max(1e-12);
    embedding.extend(band_energy.iter().map(|e| e / band_total));
    embedding.push((bpm / 120.0).log2());
    embedding.push(beat_strength);
    embedding.push(rms_norm);
    embedding.push(if loudness_lufs.is_finite() {
        ((loudness_lufs + 40.0) / 35.0).clamp(0.0, 1.0)
    } else {
        0.0
    });
    embedding.push(brightness);
    embedding.push(density_norm);
    embedding.push(std_f32(&frame_rms_db) / 10.0);
    embedding.push((zcr_sum / count) as f32);
    embedding.push(if major {
        key_confidence
    } else {
        -key_confidence
    });
    embedding.push((flatness_sum / count) as f32);
    embedding.extend(mfcc_delta.iter().map(|d| (d / count) as f32));
    debug_assert_eq!(embedding.len(), EMBEDDING_DIM);
    for v in &mut embedding {
        if !v.is_finite() {
            *v = 0.0;
        }
    }

    Analysis {
        bpm,
        beat_strength,
        key,
        major,
        key_confidence,
        energy,
        brightness,
        spectral_cutoff_hz: cutoff.hz,
        suspected_lossy: cutoff.cliff
            && cutoff.hz > 11_000.0
            && cutoff.hz < 0.88 * nyquist
            && nyquist <= 24_000.0,
        suspected_upsampled: cutoff.cliff && nyquist > 24_000.0 && cutoff.hz < 23_000.0,
        embedding,
    }
}

/// Tempo por autocorrelación de la envolvente de onsets, con preferencia suave por 120 BPM (una octava de σ)
/// para no confundir el doble o la mitad del tempo.
fn tempo(onset: &[f32], frame_rate: f32) -> (f32, f32) {
    if onset.len() < 16 {
        return (0.0, 0.0);
    }
    // Quita la tendencia lenta (media de ~1 s) y deja solo los ataques.
    let half = (frame_rate / 2.0) as usize;
    let mut env = Vec::with_capacity(onset.len());
    for i in 0..onset.len() {
        let (a, b) = (i.saturating_sub(half), (i + half + 1).min(onset.len()));
        let local = onset[a..b].iter().sum::<f32>() / (b - a) as f32;
        env.push((onset[i] - local).max(0.0));
    }
    let min_lag = ((60.0 * frame_rate / MAX_BPM).floor() as usize).max(1);
    let max_lag = ((60.0 * frame_rate / MIN_BPM).ceil() as usize).min(env.len() - 1);
    let acf = |lag: usize| -> f32 {
        let n = env.len() - lag;
        env[..n]
            .iter()
            .zip(&env[lag..])
            .map(|(a, b)| a * b)
            .sum::<f32>()
            / n as f32
    };
    let zero = acf(0);
    if zero <= 1e-12 || min_lag >= max_lag {
        return (0.0, 0.0);
    }
    let values: Vec<f32> = (0..=max_lag + 1)
        .map(|lag| {
            if lag >= min_lag.saturating_sub(1) {
                acf(lag)
            } else {
                0.0
            }
        })
        .collect();
    let mut best = min_lag;
    let mut best_score = f32::MIN;
    for (lag, value) in values.iter().enumerate().take(max_lag + 1).skip(min_lag) {
        let bpm = 60.0 * frame_rate / lag as f32;
        let prior = (-0.5 * (bpm / 120.0).log2().powi(2)).exp();
        let score = value * prior;
        if score > best_score {
            best_score = score;
            best = lag;
        }
    }
    // Interpolación parabólica para afinar el período entre dos cuadros.
    let (l, c, r) = (values[best - 1], values[best], values[best + 1]);
    let denom = l - 2.0 * c + r;
    let offset = if denom.abs() > 1e-12 {
        (0.5 * (l - r) / denom).clamp(-0.5, 0.5)
    } else {
        0.0
    };
    let bpm = 60.0 * frame_rate / (best as f32 + offset);
    (bpm, (c / zero).clamp(0.0, 1.0))
}

/// Ataques por segundo: picos de la envolvente sobre su media + una desviación.
fn onset_rate(onset: &[f32], frame_rate: f32) -> f32 {
    if onset.len() < 3 {
        return 0.0;
    }
    let threshold = mean_f32(onset) + std_f32(onset);
    let peaks = onset
        .windows(3)
        .filter(|w| w[1] > threshold && w[1] >= w[0] && w[1] > w[2])
        .count();
    peaks as f32 * frame_rate / onset.len() as f32
}

/// Tónica (C = 0 … B = 11), modo y confianza (correlación de Pearson con el perfil ganador).
fn detect_key(chroma: &[f32; 12]) -> (u8, bool, f32) {
    let mut best = (0u8, true, f32::MIN);
    for tonic in 0..12 {
        for (profile, major) in [(&MAJOR_PROFILE, true), (&MINOR_PROFILE, false)] {
            let rotated: [f32; 12] = std::array::from_fn(|i| chroma[(tonic + i) % 12]);
            let r = pearson(&rotated, profile);
            if r > best.2 {
                best = (tonic as u8, major, r);
            }
        }
    }
    (best.0, best.1, best.2.clamp(0.0, 1.0))
}

struct Cutoff {
    hz: f32,
    /// Caída brusca (> 30 dB en ~1 kHz): típico del filtro de un códec con pérdida o de un remuestreo.
    cliff: bool,
}

/// Frecuencia más alta con contenido real: desde Nyquist hacia abajo, el primer punto que supera el nivel medio
/// de 0.5–4 kHz menos 75 dB y, a la vez, el piso de ruido de la parte más aguda más 12 dB.
fn spectral_cutoff(mean_power: &[f64], bin_hz: f32) -> Cutoff {
    let db: Vec<f32> = mean_power
        .iter()
        .map(|p| (10.0 * (p + 1e-20).log10()) as f32)
        .collect();
    let smooth_bins = ((200.0 / bin_hz) as usize).max(1);
    let smoothed: Vec<f32> = (0..db.len())
        .map(|k| {
            let (a, b) = (
                k.saturating_sub(smooth_bins),
                (k + smooth_bins + 1).min(db.len()),
            );
            db[a..b].iter().sum::<f32>() / (b - a) as f32
        })
        .collect();
    let band = |lo: f32, hi: f32| -> f32 {
        let (a, b) = (
            (lo / bin_hz) as usize,
            ((hi / bin_hz) as usize).min(smoothed.len()),
        );
        if a >= b {
            f32::NEG_INFINITY
        } else {
            smoothed[a..b].iter().sum::<f32>() / (b - a) as f32
        }
    };
    let reference = band(500.0, 4_000.0);
    // Piso de ruido: la mediana del 5 % más agudo. Un archivo de 16 bits (también un MP3 convertido) tiene ruido de
    // cuantización en toda la banda; sin esto, ese piso contaba como "contenido hasta Nyquist".
    let mut top: Vec<f32> = smoothed[smoothed.len() * 95 / 100..].to_vec();
    top.sort_by(f32::total_cmp);
    let floor = top.get(top.len() / 2).copied().unwrap_or(f32::NEG_INFINITY);
    // Si lo más agudo está cerca del nivel medio, no es un piso: hay contenido real hasta el final.
    let threshold = if floor < reference - 40.0 {
        (reference - 75.0).max(floor + 12.0)
    } else {
        reference - 75.0
    };
    let top = smoothed
        .iter()
        .rposition(|&level| level > threshold)
        .unwrap_or(0);
    let hz = top as f32 * bin_hz;
    let below = band(hz - 1_500.0, hz - 500.0);
    let above = band(hz + 500.0, hz + 1_500.0);
    let cliff = above.is_finite() && below - above > 30.0;
    Cutoff { hz, cliff }
}

struct MelBank {
    /// Por banda: primer bin y pesos triangulares.
    filters: Vec<(usize, Vec<f32>)>,
}

impl MelBank {
    fn new(bins: usize, bin_hz: f32, max_hz: f32) -> Self {
        let to_mel = |f: f32| 2595.0 * (1.0 + f / 700.0).log10();
        let to_hz = |m: f32| 700.0 * (10f32.powf(m / 2595.0) - 1.0);
        let (lo, hi) = (to_mel(30.0), to_mel(max_hz));
        let edges: Vec<f32> = (0..MEL_BANDS + 2)
            .map(|i| to_hz(lo + (hi - lo) * i as f32 / (MEL_BANDS + 1) as f32))
            .collect();
        let filters = (0..MEL_BANDS)
            .map(|m| {
                let (left, center, right) = (edges[m], edges[m + 1], edges[m + 2]);
                let first = ((left / bin_hz).floor() as usize).min(bins - 1);
                let last = ((right / bin_hz).ceil() as usize).min(bins - 1);
                let weights = (first..=last)
                    .map(|k| {
                        let f = k as f32 * bin_hz;
                        if f < center {
                            (f - left) / (center - left)
                        } else {
                            (right - f) / (right - center)
                        }
                        .max(0.0)
                    })
                    .collect();
                (first, weights)
            })
            .collect();
        Self { filters }
    }

    fn apply(&self, magnitude: &[f32], out: &mut [f32]) {
        for (band, (first, weights)) in out.iter_mut().zip(&self.filters) {
            *band = weights
                .iter()
                .enumerate()
                .map(|(i, w)| w * magnitude[first + i] * magnitude[first + i])
                .sum();
        }
    }
}

fn dct_matrix() -> Vec<[f32; MEL_BANDS]> {
    (0..MFCC)
        .map(|i| {
            std::array::from_fn(|m| (PI * i as f32 * (m as f32 + 0.5) / MEL_BANDS as f32).cos())
        })
        .collect()
}

fn mfcc(mel_energy: &[f32], dct: &[[f32; MEL_BANDS]]) -> [f32; MFCC] {
    let log: Vec<f32> = mel_energy.iter().map(|e| (e + 1e-10).log10()).collect();
    std::array::from_fn(|i| {
        dct[i].iter().zip(&log).map(|(c, l)| c * l).sum::<f32>() / MEL_BANDS as f32
    })
}

fn pearson(a: &[f32; 12], b: &[f32; 12]) -> f32 {
    let (ma, mb) = (a.iter().sum::<f32>() / 12.0, b.iter().sum::<f32>() / 12.0);
    let (mut num, mut da, mut db) = (0.0, 0.0, 0.0);
    for i in 0..12 {
        let (x, y) = (a[i] - ma, b[i] - mb);
        num += x * y;
        da += x * x;
        db += y * y;
    }
    if da <= 0.0 || db <= 0.0 {
        0.0
    } else {
        num / (da * db).sqrt()
    }
}

fn mean_f32(values: &[f32]) -> f32 {
    values.iter().sum::<f32>() / values.len().max(1) as f32
}

fn std_f32(values: &[f32]) -> f32 {
    let m = mean_f32(values);
    (values.iter().map(|v| (v - m) * (v - m)).sum::<f32>() / values.len().max(1) as f32).sqrt()
}

#[cfg(test)]
mod tests {
    use super::*;

    const RATE: u32 = 44_100;

    fn tone(freqs: &[f32], seconds: f32) -> Vec<f32> {
        (0..(RATE as f32 * seconds) as usize)
            .map(|i| {
                let t = i as f32 / RATE as f32;
                freqs.iter().map(|f| (2.0 * PI * f * t).sin()).sum::<f32>() * 0.2
            })
            .collect()
    }

    /// Clics de 10 ms (ruido decreciente) cada 60/bpm s.
    fn clicks(bpm: f32, seconds: f32) -> Vec<f32> {
        let period = (60.0 / bpm * RATE as f32) as usize;
        let mut seed = 1u32;
        (0..(RATE as f32 * seconds) as usize)
            .map(|i| {
                let phase = i % period;
                if phase < 441 {
                    seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                    ((seed >> 9) as f32 / (1 << 23) as f32 - 1.0) * (1.0 - phase as f32 / 441.0)
                } else {
                    0.0
                }
            })
            .collect()
    }

    #[test]
    fn detects_tempo_of_a_click_track() {
        for bpm in [90.0, 120.0, 128.0] {
            let result = analyze(&clicks(bpm, 20.0), RATE, -10.0);
            assert!(
                (result.bpm - bpm).abs() / bpm < 0.03,
                "esperado {bpm}, salió {}",
                result.bpm
            );
            assert!(result.beat_strength > 0.2);
        }
    }

    #[test]
    fn detects_a_major_and_a_minor_triads() {
        // La mayor: A4, C#5, E5 (con la octava baja para reforzar la tónica).
        let a_major = analyze(&tone(&[220.0, 440.0, 554.37, 659.25], 6.0), RATE, -10.0);
        assert_eq!((a_major.key, a_major.major), (9, true));
        // Do menor: C4, Eb4, G4.
        let c_minor = analyze(&tone(&[130.81, 261.63, 311.13, 392.0], 6.0), RATE, -10.0);
        assert_eq!((c_minor.key, c_minor.major), (0, false));
    }

    #[test]
    fn embedding_has_fixed_size_and_finite_values() {
        let result = analyze(&tone(&[440.0], 3.0), RATE, -12.0);
        assert_eq!(result.embedding.len(), EMBEDDING_DIM);
        assert!(result.embedding.iter().all(|v| v.is_finite()));
    }

    #[test]
    fn brighter_sound_has_higher_brightness() {
        let dark = analyze(&tone(&[110.0, 220.0], 3.0), RATE, -12.0);
        let bright = analyze(&tone(&[3_000.0, 6_000.0], 3.0), RATE, -12.0);
        assert!(bright.brightness > dark.brightness + 0.3);
    }

    /// Ruido blanco filtrado a 16 kHz (como un MP3 de 128 kbps) frente a ruido de banda completa.
    #[test]
    fn spots_a_lossy_style_cutoff() {
        let mut seed = 7u32;
        let mut noise = || {
            seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            (seed >> 9) as f32 / (1 << 23) as f32 - 1.0
        };
        let full: Vec<f32> = (0..RATE as usize * 4).map(|_| noise() * 0.3).collect();
        let full_result = analyze(&full, RATE, -12.0);
        assert!(
            full_result.spectral_cutoff_hz > 20_000.0,
            "{}",
            full_result.spectral_cutoff_hz
        );
        assert!(!full_result.suspected_lossy);

        // Como un MP3 decodificado y guardado en 16 bits: la cuantización deja un piso de ruido en toda la banda.
        let lowpassed: Vec<f32> = brickwall(&full, 16_000.0)
            .iter()
            .map(|x| (x * 32_767.0).round() / 32_767.0)
            .collect();
        let lossy = analyze(&lowpassed, RATE, -12.0);
        assert!(
            (lossy.spectral_cutoff_hz - 16_000.0).abs() < 700.0,
            "{}",
            lossy.spectral_cutoff_hz
        );
        assert!(lossy.suspected_lossy);
    }

    /// El caso real: contenido moderado (acordes, percusión y poco ruido) cortado a 16 kHz y guardado en 16 bits.
    #[test]
    fn spots_a_cutoff_above_the_16_bit_noise_floor() {
        let mut seed = 11u32;
        let mut noise = || {
            seed = seed.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
            (seed >> 9) as f32 / (1 << 23) as f32 - 1.0
        };
        let n = RATE as usize * 6;
        let music: Vec<f32> = (0..n)
            .map(|i| {
                let t = i as f32 / RATE as f32;
                let chord = [220.0, 277.18, 329.63]
                    .iter()
                    .map(|f| (2.0 * PI * f * t).sin())
                    .sum::<f32>()
                    * 0.2;
                let beat = if t % 0.5 < 0.05 { noise() * 0.4 } else { 0.0 };
                chord + beat + noise() * 0.05
            })
            .collect();
        let peak = music.iter().fold(0f32, |m, x| m.max(x.abs()));
        let quantized: Vec<f32> = brickwall(&music, 16_000.0)
            .iter()
            .map(|x| (x / peak * 0.8 * 32_767.0).round() / 32_767.0)
            .collect();
        let result = analyze(&quantized, RATE, -12.0);
        assert!(
            (result.spectral_cutoff_hz - 16_000.0).abs() < 700.0,
            "{}",
            result.spectral_cutoff_hz
        );
        assert!(result.suspected_lossy);
    }

    /// Pasa bajos ideal con una sola FFT de toda la señal (sin artefactos de bloques).
    fn brickwall(signal: &[f32], cutoff: f32) -> Vec<f32> {
        let n = signal.len();
        let mut planner = RealFftPlanner::<f32>::new();
        let (fwd, inv) = (planner.plan_fft_forward(n), planner.plan_fft_inverse(n));
        let mut input = signal.to_vec();
        let mut spectrum = fwd.make_output_vec();
        fwd.process(&mut input, &mut spectrum).unwrap();
        let limit = (cutoff / RATE as f32 * n as f32) as usize;
        for bin in spectrum.iter_mut().skip(limit) {
            *bin = realfft::num_complex::Complex::new(0.0, 0.0);
        }
        let mut time = inv.make_output_vec();
        inv.process(&mut spectrum, &mut time).unwrap();
        time.iter().map(|x| x / n as f32).collect()
    }
}
