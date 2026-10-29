//! "Corregir etiquetas" (extra del plan): huella acústica Chromaprint para preguntar a AcoustID qué canción es, y
//! escritura de título, artista y álbum en el archivo.

use std::fs::File;
use std::io::{Seek, SeekFrom};

use base64::Engine;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use lofty::config::WriteOptions;
use lofty::file::{AudioFile, TaggedFileExt};
use lofty::tag::{Accessor, Tag};
use rusty_chromaprint::{Configuration, FingerprintCompressor, Fingerprinter};
use symphonia::core::errors::Error as SymphoniaError;
use symphonia::core::io::MediaSource;

use crate::AnalysisError;
use crate::decode::{Opened, open};

/// Como `fpcalc` (la herramienta de AcoustID): los primeros 120 s alcanzan para reconocer la canción.
const FINGERPRINT_SECONDS: f64 = 120.0;

/// Huella en el formato que pide la API de AcoustID (comprimida, base64 para URL) y la duración de la canción.
#[derive(Debug, Clone, uniffi::Record)]
pub struct AcousticFingerprint {
    pub fingerprint: String,
    pub duration_s: u32,
}

/// Etiquetas nuevas; `album` vacío deja el que tenga el archivo.
#[derive(Debug, Clone, uniffi::Record)]
pub struct TagEdit {
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
}

pub(crate) fn fingerprint(
    source: Box<dyn MediaSource>,
    extension: Option<&str>,
) -> Result<AcousticFingerprint, AnalysisError> {
    let Opened {
        mut format,
        mut decoder,
        track_id,
        sample_rate,
        duration_s,
    } = open(source, extension)?;
    let config = Configuration::preset_test2();
    let mut printer = Fingerprinter::new(&config);
    let mut started_channels = 0u32;
    let mut interleaved: Vec<f32> = Vec::new();
    let mut pcm: Vec<i16> = Vec::new();
    let max_samples = (FINGERPRINT_SECONDS * f64::from(sample_rate)) as usize;
    let mut frames = 0usize;

    while frames < max_samples {
        let packet = match format.next_packet() {
            Ok(Some(packet)) => packet,
            Ok(None) | Err(SymphoniaError::IoError(_)) | Err(SymphoniaError::ResetRequired) => {
                break;
            }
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
        let channels = buffer.spec().channels().count().max(1) as u32;
        if started_channels != channels {
            printer
                .start(sample_rate, channels)
                .map_err(|e| AnalysisError::Unsupported {
                    reason: format!("{e:?}"),
                })?;
            started_channels = channels;
        }
        interleaved.resize(buffer.samples_interleaved(), 0.0);
        buffer.copy_to_slice_interleaved(&mut interleaved);
        pcm.clear();
        pcm.extend(
            interleaved
                .iter()
                .map(|s| (s.clamp(-1.0, 1.0) * f32::from(i16::MAX)) as i16),
        );
        printer.consume(&pcm);
        frames += interleaved.len() / channels as usize;
    }
    if frames == 0 {
        return Err(AnalysisError::TooShort);
    }
    let duration = if duration_s > 0.0 {
        duration_s
    } else {
        frames as f64 / f64::from(sample_rate)
    };
    Ok(finish(printer, &config, duration))
}

/// Huella de audio ya decodificado por Android (mono, f32): el respaldo para Opus, que Symphonia no trae.
pub(crate) fn fingerprint_mono(
    mono: &[f32],
    sample_rate: u32,
    duration_s: f64,
) -> Result<AcousticFingerprint, AnalysisError> {
    if sample_rate == 0 || mono.is_empty() {
        return Err(AnalysisError::TooShort);
    }
    let config = Configuration::preset_test2();
    let mut printer = Fingerprinter::new(&config);
    printer
        .start(sample_rate, 1)
        .map_err(|e| AnalysisError::Unsupported {
            reason: format!("{e:?}"),
        })?;
    let max_samples = (FINGERPRINT_SECONDS * f64::from(sample_rate)) as usize;
    let pcm: Vec<i16> = mono
        .iter()
        .take(max_samples)
        .map(|s| (s.clamp(-1.0, 1.0) * f32::from(i16::MAX)) as i16)
        .collect();
    printer.consume(&pcm);
    let duration = if duration_s > 0.0 {
        duration_s
    } else {
        mono.len() as f64 / f64::from(sample_rate)
    };
    Ok(finish(printer, &config, duration))
}

/// Comprime y codifica como `fpcalc`: lo que espera la API de AcoustID.
fn finish(mut printer: Fingerprinter, config: &Configuration, duration_s: f64) -> AcousticFingerprint {
    printer.finish();
    let compressed = FingerprintCompressor::from(config).compress(printer.fingerprint());
    AcousticFingerprint {
        fingerprint: URL_SAFE_NO_PAD.encode(compressed),
        duration_s: duration_s.round() as u32,
    }
}

/// Escribe las etiquetas en el archivo (ID3 en MP3, Vorbis en FLAC/Ogg, átomos en M4A) sin tocar el audio.
pub(crate) fn write_tags(file: &mut File, edit: &TagEdit) -> Result<(), AnalysisError> {
    let io = |e: std::io::Error| AnalysisError::Io {
        reason: e.to_string(),
    };
    file.seek(SeekFrom::Start(0)).map_err(io)?;
    let mut tagged = lofty::read_from(file).map_err(|e| AnalysisError::Unsupported {
        reason: e.to_string(),
    })?;
    if tagged.primary_tag().is_none() {
        let kind = tagged.primary_tag_type();
        tagged.insert_tag(Tag::new(kind));
    }
    let tag = tagged
        .primary_tag_mut()
        .ok_or_else(|| AnalysisError::Unsupported {
            reason: "formato sin etiquetas".into(),
        })?;
    tag.set_title(edit.title.clone());
    tag.set_artist(edit.artist.clone());
    if let Some(album) = edit.album.as_ref().filter(|a| !a.trim().is_empty()) {
        tag.set_album(album.clone());
    }
    file.seek(SeekFrom::Start(0)).map_err(io)?;
    tagged
        .save_to(file, WriteOptions::default())
        .map_err(|e| AnalysisError::Io {
            reason: e.to_string(),
        })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::f32::consts::PI;

    /// WAV PCM 16-bit mono (cabecera mínima) con un acorde que cambia cada medio segundo.
    fn wav(seconds: u32) -> Vec<u8> {
        let rate = 22_050u32;
        let samples: Vec<i16> = (0..rate * seconds)
            .map(|i| {
                let t = i as f32 / rate as f32;
                let note = [220.0, 277.18, 329.63, 440.0][(t * 2.0) as usize % 4];
                ((2.0 * PI * note * t).sin() * 0.4 * f32::from(i16::MAX)) as i16
            })
            .collect();
        let data = samples.len() as u32 * 2;
        let mut out = Vec::new();
        out.extend_from_slice(b"RIFF");
        out.extend_from_slice(&(36 + data).to_le_bytes());
        out.extend_from_slice(b"WAVEfmt ");
        out.extend_from_slice(&16u32.to_le_bytes());
        out.extend_from_slice(&1u16.to_le_bytes());
        out.extend_from_slice(&1u16.to_le_bytes());
        out.extend_from_slice(&rate.to_le_bytes());
        out.extend_from_slice(&(rate * 2).to_le_bytes());
        out.extend_from_slice(&2u16.to_le_bytes());
        out.extend_from_slice(&16u16.to_le_bytes());
        out.extend_from_slice(b"data");
        out.extend_from_slice(&data.to_le_bytes());
        for s in samples {
            out.extend_from_slice(&s.to_le_bytes());
        }
        out
    }

    #[test]
    fn same_audio_gives_the_same_fingerprint_and_the_duration() {
        let audio = wav(20);
        let a = fingerprint(Box::new(std::io::Cursor::new(audio.clone())), Some("wav"))
            .expect("huella");
        let b = fingerprint(Box::new(std::io::Cursor::new(audio)), Some("wav")).expect("huella");
        assert_eq!(a.fingerprint, b.fingerprint);
        assert_eq!(a.duration_s, 20);
        // Base64 para URL, sin relleno: lo que espera la API de AcoustID.
        assert!(
            !a.fingerprint.contains('=')
                && !a.fingerprint.contains('+')
                && !a.fingerprint.contains('/')
        );
        assert!(a.fingerprint.len() > 20);
    }

    #[test]
    fn decoded_mono_audio_gives_a_fingerprint_like_the_file() {
        let rate = 22_050u32;
        let mono: Vec<f32> = (0..rate * 20)
            .map(|i| {
                let t = i as f32 / rate as f32;
                let note = [220.0, 277.18, 329.63, 440.0][(t * 2.0) as usize % 4];
                (2.0 * PI * note * t).sin() * 0.4
            })
            .collect();
        let from_pcm = fingerprint_mono(&mono, rate, 0.0).expect("huella");
        let from_file =
            fingerprint(Box::new(std::io::Cursor::new(wav(20))), Some("wav")).expect("huella");
        assert_eq!(from_pcm.duration_s, 20);
        assert_eq!(from_pcm.fingerprint, from_file.fingerprint);
        assert!(fingerprint_mono(&[], rate, 0.0).is_err());
    }

    #[test]
    fn tags_are_written_and_read_back() {
        let dir = std::env::temp_dir().join(format!("sonora-tags-{}", std::process::id()));
        std::fs::create_dir_all(&dir).expect("carpeta");
        let path = dir.join("cancion.wav");
        std::fs::write(&path, wav(2)).expect("archivo");
        let mut file = File::options()
            .read(true)
            .write(true)
            .open(&path)
            .expect("abrir");
        let edit = TagEdit {
            title: "Luz de neón".into(),
            artist: "Faros".into(),
            album: Some("Ruta".into()),
        };
        write_tags(&mut file, &edit).expect("escribir");
        drop(file);

        let mut reread = File::open(&path).expect("abrir");
        let tagged = lofty::read_from(&mut reread).expect("leer");
        let tag = tagged.primary_tag().expect("etiqueta");
        assert_eq!(tag.title().as_deref(), Some("Luz de neón"));
        assert_eq!(tag.artist().as_deref(), Some("Faros"));
        assert_eq!(tag.album().as_deref(), Some("Ruta"));
        // El audio sigue decodificándose igual después de escribir.
        assert!(fingerprint(Box::new(File::open(&path).expect("abrir")), Some("wav")).is_ok());
        let _ = std::fs::remove_dir_all(dir);
    }
}
