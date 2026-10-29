//! Estructura de la canción para Automix (plan, Fase 5): dónde empieza a sonar, dónde entra en su final (outro) y en
//! qué pulsos conviene mezclar. Trabaja sobre la envolvente de energía de la pista completa (un valor cada 10 ms), así
//! que no guarda audio.

/// Paso de la envolvente: 10 ms.
pub(crate) const HOP_S: f64 = 0.01;

const MIN_TRACK_S: f64 = 30.0;
/// Suavizado para el nivel "de la canción" (no de cada golpe).
const SMOOTH_S: f64 = 1.0;
/// Bajo el nivel típico menos esto ya es silencio (antes del primer sonido).
const SILENCE_DB: f32 = 30.0;
/// Bajo el nivel típico menos esto empieza el final (la canción empieza a apagarse).
const OUTRO_DB: f32 = 3.0;
/// Fundido: 16 pulsos (4 compases de 4/4), entre 6 y 16 segundos.
const FADE_BEATS: f64 = 16.0;
const MIN_FADE_S: f64 = 6.0;
const MAX_FADE_S: f64 = 16.0;
/// Región donde se busca la fase del pulso alrededor de cada punto de mezcla.
const PHASE_BEFORE_S: f64 = 8.0;
const PHASE_AFTER_S: f64 = 4.0;
const INTRO_PHASE_S: f64 = 15.0;

pub(crate) struct Structure {
    /// Primer pulso con sonido: por donde entra la canción cuando es la siguiente.
    pub mix_in_ms: u64,
    /// Pulso en que empieza la mezcla cuando la canción se va.
    pub mix_out_ms: u64,
    pub fade_ms: u64,
}

/// [rms]: energía RMS por cada 10 ms de toda la pista; [bpm]: tempo medido (0 si no hubo pulso claro).
pub(crate) fn detect(rms: &[f32], bpm: f32) -> Option<Structure> {
    let hops_per_s = 1.0 / HOP_S;
    let n = rms.len();
    if (n as f64) < MIN_TRACK_S * hops_per_s {
        return None;
    }
    let db: Vec<f32> = rms.iter().map(|r| 20.0 * (r + 1e-9).log10()).collect();
    let smoothed = smooth_power(rms, (SMOOTH_S * hops_per_s) as usize);
    let level = median(smoothed.iter().copied().filter(|v| *v > -70.0).collect())?;

    // El comienzo del sonido sobre la energía sin suavizar: el promedio de 1 s lo "vería" medio segundo antes.
    let sound_start = db
        .iter()
        .position(|v| *v >= level - SILENCE_DB)
        .unwrap_or(0);
    let outro_start = smoothed
        .iter()
        .rposition(|v| *v >= level - OUTRO_DB)
        .unwrap_or(n - 1);

    // Ataques: subida de energía que termina en cada paso (así el golpe queda en el paso donde suena, sin sesgo).
    let onset: Vec<f32> = std::iter::once(0.0)
        .chain(db.windows(2).map(|w| (w[1] - w[0]).max(0.0)))
        .collect();
    let period = if bpm > 0.0 {
        60.0 / f64::from(bpm) * hops_per_s
    } else {
        0.0
    };

    let fade_s = if period > 0.0 {
        (FADE_BEATS * period / hops_per_s).clamp(MIN_FADE_S, MAX_FADE_S)
    } else {
        MIN_FADE_S
    };
    let fade_hops = (fade_s * hops_per_s) as usize;

    // Entrada: el primer pulso desde que hay sonido.
    let intro_end = (sound_start + (INTRO_PHASE_S * hops_per_s) as usize).min(n);
    let mix_in = if period > 0.0 {
        first_beat(&onset, sound_start, intro_end, period)
    } else {
        sound_start
    };

    // Salida: cuando empieza el final o, si la canción termina de golpe, un fundido antes del final; nunca antes de
    // la mitad (si no, se oiría media canción mezclada).
    let latest = n.saturating_sub(fade_hops + hops_per_s as usize);
    let desired = outro_start.min(latest).max(n / 2);
    let mix_out = if period > 0.0 {
        beat_at_or_before(&onset, desired, period, hops_per_s)
    } else {
        desired
    };

    Some(Structure {
        mix_in_ms: hops_to_ms(mix_in),
        mix_out_ms: hops_to_ms(mix_out),
        fade_ms: (fade_s * 1000.0) as u64,
    })
}

/// Fase del pulso (en pasos, 0 ≤ φ < período) que mejor coincide con los ataques en [from, to).
fn best_phase(onset: &[f32], from: usize, to: usize, period: f64) -> f64 {
    let steps = period.ceil() as usize;
    (0..steps)
        .map(|phase| {
            let mut score = 0f32;
            let mut t = from as f64 + phase as f64;
            while (t as usize) < to.min(onset.len()) {
                score += onset[t.round() as usize % onset.len()];
                t += period;
            }
            (phase, score)
        })
        .max_by(|a, b| a.1.total_cmp(&b.1))
        .map_or(0.0, |(phase, _)| phase as f64)
}

fn first_beat(onset: &[f32], from: usize, to: usize, period: f64) -> usize {
    (from as f64 + best_phase(onset, from, to, period)).round() as usize
}

/// El pulso más cercano a [target] sin pasarse, con la fase medida alrededor de ese punto.
fn beat_at_or_before(onset: &[f32], target: usize, period: f64, hops_per_s: f64) -> usize {
    let from = target.saturating_sub((PHASE_BEFORE_S * hops_per_s) as usize);
    let to = (target + (PHASE_AFTER_S * hops_per_s) as usize).min(onset.len());
    let phase = best_phase(onset, from, to, period);
    let mut beat = from as f64 + phase;
    while beat + period <= target as f64 {
        beat += period;
    }
    beat.round() as usize
}

/// Media de potencia en una ventana centrada, en dB.
fn smooth_power(rms: &[f32], window: usize) -> Vec<f32> {
    let half = (window / 2).max(1);
    let power: Vec<f64> = rms.iter().map(|r| f64::from(r * r)).collect();
    let mut prefix = vec![0f64; power.len() + 1];
    for (i, p) in power.iter().enumerate() {
        prefix[i + 1] = prefix[i] + p;
    }
    (0..power.len())
        .map(|i| {
            let (a, b) = (i.saturating_sub(half), (i + half + 1).min(power.len()));
            let mean = (prefix[b] - prefix[a]) / (b - a) as f64;
            (10.0 * (mean + 1e-18).log10()) as f32
        })
        .collect()
}

fn median(mut values: Vec<f32>) -> Option<f32> {
    if values.is_empty() {
        return None;
    }
    values.sort_by(f32::total_cmp);
    Some(values[values.len() / 2])
}

fn hops_to_ms(hops: usize) -> u64 {
    (hops as f64 * HOP_S * 1000.0).round() as u64
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Envolvente de una pista de prueba: 2 s de silencio, golpes a 120 BPM sobre un fondo, y 10 s que se apagan.
    fn track(seconds: f64, fade_out_s: f64) -> Vec<f32> {
        let n = (seconds / HOP_S) as usize;
        (0..n)
            .map(|i| {
                let t = i as f64 * HOP_S;
                if t < 2.0 {
                    return 0.0;
                }
                let beat = ((t - 2.0) % 0.5) < 0.03;
                let base = if beat { 0.8 } else { 0.2 };
                let fade_from = seconds - fade_out_s;
                let gain = if t > fade_from {
                    (1.0 - (t - fade_from) / fade_out_s).max(0.0)
                } else {
                    1.0
                };
                (base * gain) as f32
            })
            .collect()
    }

    #[test]
    fn enters_on_the_first_beat_and_leaves_on_a_beat_before_the_outro() {
        let s = detect(&track(80.0, 10.0), 120.0).unwrap();
        assert!(
            (s.mix_in_ms as i64 - 2_000).abs() <= 20,
            "entrada {}",
            s.mix_in_ms
        );
        // Sobre la rejilla de 500 ms que empieza en 2 s.
        let offset = (s.mix_out_ms as i64 - 2_000).rem_euclid(500);
        assert!(
            offset <= 20 || offset >= 480,
            "salida {} fuera de pulso",
            s.mix_out_ms
        );
        // Mientras empieza a apagarse (desde 70 s), con lugar para todo el fundido, y no antes de la mitad.
        assert!(
            (40_000..=72_000).contains(&s.mix_out_ms),
            "salida {}",
            s.mix_out_ms
        );
        assert!(s.mix_out_ms + s.fade_ms <= 80_000);
        assert_eq!(s.fade_ms, 8_000); // 16 pulsos a 120 BPM
    }

    #[test]
    fn an_abrupt_ending_leaves_room_for_the_whole_fade() {
        let s = detect(&track(80.0, 0.01), 120.0).unwrap();
        assert!(
            s.mix_out_ms + s.fade_ms <= 80_000,
            "{} + {}",
            s.mix_out_ms,
            s.fade_ms
        );
    }

    #[test]
    fn short_or_silent_tracks_have_no_structure() {
        assert!(detect(&track(20.0, 1.0), 120.0).is_none());
        assert!(detect(&vec![0.0; 6_000], 120.0).is_none());
    }
}
