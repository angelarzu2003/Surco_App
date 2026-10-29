//! Decodificación con Symphonia: solo la ventana central de la canción, en bloques, sin cargar el archivo entero.

use symphonia::core::codecs::audio::AudioDecoderOptions;
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::formats::probe::Hint;
use symphonia::core::formats::{FormatOptions, SeekMode, SeekTo, TrackType};
use symphonia::core::io::{MediaSource, MediaSourceStream};
use symphonia::core::meta::MetadataOptions;
use symphonia::core::units::Time;

use crate::AnalysisError;
use crate::loudness::LoudnessMeter;

/// Ventana mezclada a mono, con la sonoridad medida sobre los canales originales.
pub(crate) struct Decoded {
    pub mono: Vec<f32>,
    pub sample_rate: u32,
    pub duration_s: f64,
    pub loudness_lufs: f32,
    /// RMS cada 10 ms de toda la pista (solo en la pasada completa).
    pub envelope: Option<Vec<f32>>,
}

/// Pistas más largas (sesiones de DJ, podcasts) no se recorren enteras: Automix no las necesita.
const MAX_FULL_PASS_S: f64 = 15.0 * 60.0;

/// Energía RMS por bloques de 10 ms, sin guardar las muestras.
struct Envelope {
    hop: usize,
    count: usize,
    energy: f64,
    values: Vec<f32>,
}

impl Envelope {
    fn new(sample_rate: u32) -> Self {
        let hop = ((f64::from(sample_rate) * crate::structure::HOP_S) as usize).max(1);
        Self {
            hop,
            count: 0,
            energy: 0.0,
            values: Vec::new(),
        }
    }

    fn push(&mut self, sample: f32) {
        self.energy += f64::from(sample * sample);
        self.count += 1;
        if self.count == self.hop {
            self.values
                .push((self.energy / self.hop as f64).sqrt() as f32);
            self.count = 0;
            self.energy = 0.0;
        }
    }

    fn finish(self) -> Vec<f32> {
        self.values
    }
}

/// Archivo abierto y listo para decodificar su pista de audio principal.
pub(crate) struct Opened {
    pub format: Box<dyn symphonia::core::formats::FormatReader>,
    pub decoder: Box<dyn symphonia::core::codecs::audio::AudioDecoder>,
    pub track_id: u32,
    pub sample_rate: u32,
    pub duration_s: f64,
}

/// Detecta el formato, elige la pista de audio y crea su decodificador.
pub(crate) fn open(
    source: Box<dyn MediaSource>,
    extension: Option<&str>,
) -> Result<Opened, AnalysisError> {
    let stream = MediaSourceStream::new(source, Default::default());
    let mut hint = Hint::new();
    if let Some(ext) = extension {
        hint.with_extension(ext);
    }
    let format = symphonia::default::get_probe()
        .probe(
            &hint,
            stream,
            FormatOptions::default(),
            MetadataOptions::default(),
        )
        .map_err(|e| AnalysisError::Unsupported {
            reason: e.to_string(),
        })?;

    let track =
        format
            .default_track(TrackType::Audio)
            .ok_or_else(|| AnalysisError::Unsupported {
                reason: "sin pista de audio".into(),
            })?;
    let track_id = track.id;
    let params = track
        .codec_params
        .as_ref()
        .and_then(|p| p.audio())
        .cloned()
        .ok_or_else(|| AnalysisError::Unsupported {
            reason: "sin parámetros de audio".into(),
        })?;
    let sample_rate = params
        .sample_rate
        .ok_or_else(|| AnalysisError::Unsupported {
            reason: "sin frecuencia de muestreo".into(),
        })?;
    let duration_s = track
        .num_frames
        .map(|n| n as f64 / f64::from(sample_rate))
        .or_else(|| {
            let tb = track.time_base?;
            tb.calc_duration(track.duration?).map(|t| t.as_secs_f64())
        })
        .unwrap_or(0.0);

    let decoder = symphonia::default::get_codecs()
        .make_audio_decoder(&params, &AudioDecoderOptions::default())
        .map_err(|e| AnalysisError::Unsupported {
            reason: e.to_string(),
        })?;
    Ok(Opened {
        format,
        decoder,
        track_id,
        sample_rate,
        duration_s,
    })
}

/// Decodifica `window_s` segundos centrados en la mitad de la pista, o desde el inicio si [from_center] es falso
/// (muestras parciales de un stream: el centro no se descargó) o si no se puede saltar.
pub(crate) fn decode_window(
    source: Box<dyn MediaSource>,
    extension: Option<&str>,
    window_s: f64,
    from_center: bool,
) -> Result<Decoded, AnalysisError> {
    let Opened {
        mut format,
        mut decoder,
        track_id,
        sample_rate,
        duration_s,
    } = open(source, extension)?;

    // Los ~30 s centrales representan mejor la canción que la intro. Las pistas normales se recorren enteras (solo
    // se guarda esa ventana y la envolvente de energía, para Automix); las muy largas saltan directo al centro.
    let start_s = if from_center {
        (duration_s / 2.0 - window_s / 2.0).max(0.0)
    } else {
        0.0
    };
    let full_pass = from_center && duration_s > 0.0 && duration_s <= MAX_FULL_PASS_S;
    if from_center
        && !full_pass
        && start_s > 1.0
        && let Some(time) = Time::try_from_secs_f64(start_s)
        && format
            .seek(
                SeekMode::Coarse,
                SeekTo::Time {
                    time,
                    track_id: Some(track_id),
                },
            )
            .is_ok()
    {
        decoder.reset();
    }
    let window_start = if full_pass {
        (start_s * f64::from(sample_rate)) as usize
    } else {
        0
    };

    let max_frames = (window_s * f64::from(sample_rate)) as usize;
    let mut mono = Vec::with_capacity(max_frames);
    let mut interleaved: Vec<f32> = Vec::new();
    let mut meter: Option<LoudnessMeter> = None;
    let mut envelope = full_pass.then(|| Envelope::new(sample_rate));
    let mut position = 0usize;

    loop {
        let packet = match format.next_packet() {
            Ok(Some(packet)) => packet,
            Ok(None) => break,
            // Fin de archivo truncado o error de lectura: se analiza lo que ya se tiene.
            Err(SymphoniaError::IoError(_)) | Err(SymphoniaError::ResetRequired) => break,
            Err(e) => {
                return Err(AnalysisError::Unsupported {
                    reason: e.to_string(),
                });
            }
        };
        if packet.track_id != track_id {
            continue;
        }
        let buffer = match decoder.decode(&packet) {
            Ok(buffer) => buffer,
            Err(SymphoniaError::DecodeError(_)) => continue,
            Err(_) => break,
        };
        let channels = buffer.spec().channels().count().max(1);
        interleaved.resize(buffer.samples_interleaved(), 0.0);
        buffer.copy_to_slice_interleaved(&mut interleaved);

        meter
            .get_or_insert_with(|| LoudnessMeter::new(sample_rate, channels))
            .push(&interleaved);
        let scale = 1.0 / channels as f32;
        for frame in interleaved.chunks_exact(channels) {
            let sample = frame.iter().sum::<f32>() * scale;
            if let Some(env) = envelope.as_mut() {
                env.push(sample);
            }
            if position >= window_start && mono.len() < max_frames {
                mono.push(sample);
            }
            position += 1;
        }
        if envelope.is_none() && mono.len() >= max_frames {
            break;
        }
    }

    let loudness_lufs = meter.map_or(f32::NEG_INFINITY, |m| m.integrated());
    let envelope = envelope.map(Envelope::finish);
    Ok(Decoded {
        mono,
        sample_rate,
        duration_s,
        loudness_lufs,
        envelope,
    })
}
