//! Sonoridad integrada (LUFS) según ITU-R BS.1770-4: filtro K, bloques de 400 ms con paso de 100 ms y doble
//! compuerta (absoluta -70 LUFS, relativa -10 LU).

use std::f64::consts::PI;

#[derive(Clone, Copy)]
struct Biquad {
    b0: f64,
    b1: f64,
    b2: f64,
    a1: f64,
    a2: f64,
    z1: f64,
    z2: f64,
}

impl Biquad {
    fn new(b: [f64; 3], a: [f64; 3]) -> Self {
        Self {
            b0: b[0] / a[0],
            b1: b[1] / a[0],
            b2: b[2] / a[0],
            a1: a[1] / a[0],
            a2: a[2] / a[0],
            z1: 0.0,
            z2: 0.0,
        }
    }

    /// Estante alto de la etapa 1 del filtro K, válido para cualquier frecuencia de muestreo (parametrización de
    /// B. De Man; a 48 kHz da exactamente los coeficientes de BS.1770).
    fn high_shelf(rate: f64) -> Self {
        let (gain_db, q, fc) = (
            3.999_843_853_973_347,
            0.707_175_236_955_419_3,
            1_681.974_450_955_532,
        );
        let k = (PI * fc / rate).tan();
        let vh = 10f64.powf(gain_db / 20.0);
        let vb = vh.powf(0.499_666_774_154_541_6);
        Self::new(
            [
                vh + vb * k / q + k * k,
                2.0 * (k * k - vh),
                vh - vb * k / q + k * k,
            ],
            [
                1.0 + k / q + k * k,
                2.0 * (k * k - 1.0),
                1.0 - k / q + k * k,
            ],
        )
    }

    /// Pasa altos de la etapa 2 (curva RLB).
    fn high_pass(rate: f64) -> Self {
        let (q, fc) = (0.500_327_037_323_877_3, 38.135_470_876_024_44);
        let k = (PI * fc / rate).tan();
        let a0 = 1.0 + k / q + k * k;
        Self::new(
            [a0, -2.0 * a0, a0],
            [a0, 2.0 * (k * k - 1.0), 1.0 - k / q + k * k],
        )
    }

    #[inline]
    fn process(&mut self, x: f64) -> f64 {
        let y = self.b0 * x + self.z1;
        self.z1 = self.b1 * x - self.a1 * y + self.z2;
        self.z2 = self.b2 * x - self.a2 * y;
        y
    }
}

pub(crate) struct LoudnessMeter {
    channels: usize,
    filters: Vec<(Biquad, Biquad)>,
    step_frames: usize,
    frames_in_step: usize,
    step_energy: f64,
    /// Energía media (suma de canales) de cada paso de 100 ms.
    steps: Vec<f64>,
}

impl LoudnessMeter {
    pub fn new(sample_rate: u32, channels: usize) -> Self {
        let rate = f64::from(sample_rate);
        Self {
            channels,
            filters: (0..channels)
                .map(|_| (Biquad::high_shelf(rate), Biquad::high_pass(rate)))
                .collect(),
            step_frames: (sample_rate / 10).max(1) as usize,
            frames_in_step: 0,
            step_energy: 0.0,
            steps: Vec::new(),
        }
    }

    /// Muestras intercaladas con el número de canales con que se creó el medidor.
    pub fn push(&mut self, interleaved: &[f32]) {
        for frame in interleaved.chunks_exact(self.channels) {
            for (sample, (shelf, pass)) in frame.iter().zip(self.filters.iter_mut()) {
                let y = pass.process(shelf.process(f64::from(*sample)));
                self.step_energy += y * y;
            }
            self.frames_in_step += 1;
            if self.frames_in_step == self.step_frames {
                self.steps.push(self.step_energy / self.step_frames as f64);
                self.step_energy = 0.0;
                self.frames_in_step = 0;
            }
        }
    }

    pub fn integrated(&self) -> f32 {
        let blocks: Vec<f64> = self
            .steps
            .windows(4)
            .map(|w| w.iter().sum::<f64>() / 4.0)
            .collect();
        let loudness = |power: f64| -0.691 + 10.0 * power.log10();
        let above_absolute: Vec<f64> = blocks
            .into_iter()
            .filter(|p| loudness(*p) > -70.0)
            .collect();
        if above_absolute.is_empty() {
            return f32::NEG_INFINITY;
        }
        let relative_gate = loudness(mean(&above_absolute)) - 10.0;
        let gated: Vec<f64> = above_absolute
            .into_iter()
            .filter(|p| loudness(*p) > relative_gate)
            .collect();
        loudness(mean(&gated)) as f32
    }
}

fn mean(values: &[f64]) -> f64 {
    values.iter().sum::<f64>() / values.len().max(1) as f64
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Referencia de BS.1770: un seno de 1 kHz a 0 dBFS en un canal mide ≈ -3.01 LUFS.
    #[test]
    fn full_scale_sine_measures_minus_three_lufs() {
        let rate = 48_000;
        let samples: Vec<f32> = (0..rate * 5)
            .map(|i| (2.0 * std::f32::consts::PI * 1000.0 * i as f32 / rate as f32).sin())
            .collect();
        let mut meter = LoudnessMeter::new(rate, 1);
        meter.push(&samples);
        let lufs = meter.integrated();
        assert!((lufs + 3.01).abs() < 0.1, "{lufs}");
    }

    #[test]
    fn silence_has_no_loudness() {
        let mut meter = LoudnessMeter::new(44_100, 2);
        meter.push(&vec![0.0; 44_100 * 4]);
        assert!(meter.integrated().is_infinite());
    }
}
