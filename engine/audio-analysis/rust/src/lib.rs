//! Motor nativo de Sonora (expuesto a Kotlin con UniFFI): análisis de audio y operaciones de vectores para el
//! recomendador. Sin estado global; cada llamada es independiente y puede correr en cualquier hilo.

mod decode;
mod features;
mod loudness;
mod structure;
mod tagging;
mod vector;

use std::fs::File;

use std::sync::atomic::{AtomicBool, Ordering};
pub use tagging::{AcousticFingerprint, TagEdit};

pub use vector::{Clustering, VectorIndex};

uniffi::setup_scaffolding!();

/// Cambia cuando cambian las características: las canciones analizadas con otra versión se vuelven a analizar.
pub const ANALYSIS_VERSION: u32 = 3;

/// Segundos centrales que se analizan de cada canción.
const WINDOW_SECONDS: f64 = 30.0;
/// Menos de esto no da para tempo ni tonalidad fiables.
const MIN_SECONDS: f64 = 3.0;

/// Huella SHA-256 (hex, minúsculas, sin ":") del certificado de producción, fijada al compilar con
/// `SONORA_CERT_SHA256`. Sin ella (compilaciones de prueba) el motor no se bloquea.
const EXPECTED_CERT: Option<&str> = option_env!("SONORA_CERT_SHA256");

static UNLOCKED: AtomicBool = AtomicBool::new(EXPECTED_CERT.is_none());

/// Desbloquea el motor con la huella del certificado con que está firmada la app (plan, Seguridad: "el motor Rust se
/// niega a iniciar si la firma no coincide"). Devuelve si quedó desbloqueado.
#[uniffi::export]
pub fn engine_unlock(cert_sha256: String) -> bool {
    let matches = match EXPECTED_CERT {
        None => true,
        Some(expected) => normalize_fingerprint(expected) == normalize_fingerprint(&cert_sha256),
    };
    if matches {
        UNLOCKED.store(true, Ordering::SeqCst);
    }
    UNLOCKED.load(Ordering::SeqCst)
}

fn normalize_fingerprint(value: &str) -> String {
    value
        .chars()
        .filter(|c| *c != ':' && !c.is_whitespace())
        .collect::<String>()
        .to_lowercase()
}

fn ensure_unlocked() -> Result<(), AnalysisError> {
    if UNLOCKED.load(Ordering::SeqCst) {
        Ok(())
    } else {
        Err(AnalysisError::Locked)
    }
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum AnalysisError {
    #[error("el motor está bloqueado: la firma de la app no es la esperada")]
    Locked,
    #[error("no se pudo leer el archivo: {reason}")]
    Io { reason: String },
    #[error("formato no soportado: {reason}")]
    Unsupported { reason: String },
    #[error("audio demasiado corto")]
    TooShort,
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum VectorError {
    #[error("el tamaño de los datos no es múltiplo de la dimensión")]
    BadShape,
    #[error("el motor está bloqueado: la firma de la app no es la esperada")]
    Locked,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct AudioFeatures {
    pub bpm: f32,
    /// 0–1: qué tan marcado y regular es el pulso (sirve como "bailabilidad").
    pub beat_strength: f32,
    /// Tónica: 0 = C … 11 = B.
    pub key: u8,
    pub major: bool,
    pub key_confidence: f32,
    /// 0–1: volumen RMS, densidad de ataques y brillo.
    pub energy: f32,
    pub loudness_lufs: f32,
    /// 0–1: centroide espectral en escala logarítmica (500 Hz → 0, 8 kHz → 1).
    pub brightness: f32,
    pub spectral_cutoff_hz: f32,
    /// Corte abrupto por debajo de lo esperado: un archivo sin pérdida que probablemente viene de un MP3/AAC.
    pub suspected_lossy: bool,
    /// Frecuencia Hi-Res pero sin contenido por encima de ~22 kHz: probablemente remuestreado desde CD.
    pub suspected_upsampled: bool,
    pub sample_rate: u32,
    pub duration_ms: u64,
    pub embedding: Vec<f32>,
    pub version: u32,
    /// Automix: primer pulso con sonido (por donde entra), pulso donde empieza a irse y duración del fundido.
    /// None si la pista es corta, muy larga o parcial.
    pub mix_in_ms: Option<u64>,
    pub mix_out_ms: Option<u64>,
    pub mix_fade_ms: Option<u64>,
}

#[uniffi::export]
pub fn analysis_version() -> u32 {
    ANALYSIS_VERSION
}

#[uniffi::export]
pub fn embedding_dimensions() -> u32 {
    features::EMBEDDING_DIM as u32
}

/// Analiza un archivo por ruta (descargas de la app, pruebas). [extension] es una pista de formato opcional.
#[uniffi::export]
pub fn analyze_file(
    path: String,
    extension: Option<String>,
) -> Result<AudioFeatures, AnalysisError> {
    ensure_unlocked()?;
    let file = File::open(&path).map_err(|e| AnalysisError::Io {
        reason: e.to_string(),
    })?;
    let extension = extension.or_else(|| {
        std::path::Path::new(&path)
            .extension()
            .and_then(|e| e.to_str())
            .map(str::to_owned)
    });
    analyze_source(Box::new(file), extension.as_deref(), true)
}

/// Analiza el comienzo de un archivo incompleto (los primeros segundos de un stream en línea, descargados con un
/// pedido de rango): no salta al centro porque esa parte no está.
#[uniffi::export]
pub fn analyze_partial_file(
    path: String,
    extension: Option<String>,
) -> Result<AudioFeatures, AnalysisError> {
    ensure_unlocked()?;
    let file = File::open(&path).map_err(|e| AnalysisError::Io {
        reason: e.to_string(),
    })?;
    analyze_source(Box::new(file), extension.as_deref(), false)
}

/// Analiza desde un descriptor abierto por Kotlin (`ContentResolver` para `content://`). Toma posesión del
/// descriptor y lo cierra al terminar. No se reabre por `/proc/self/fd/N`: con el almacenamiento FUSE de Android
/// esa ruta pierde el permiso que dio el `ContentResolver` y falla con "Permission denied".
#[uniffi::export]
pub fn analyze_fd(fd: i32, extension: Option<String>) -> Result<AudioFeatures, AnalysisError> {
    ensure_unlocked()?;
    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;
        if fd < 0 {
            return Err(AnalysisError::Io {
                reason: "descriptor inválido".into(),
            });
        }
        // SAFETY: Kotlin entrega un descriptor recién separado (`detachFd`) que nadie más usa ni cierra.
        let file = unsafe { File::from_raw_fd(fd) };
        analyze_source(Box::new(file), extension.as_deref(), true)
    }
    #[cfg(not(unix))]
    {
        let _ = (fd, extension);
        Err(AnalysisError::Io {
            reason: "descriptores solo en Android/Linux".into(),
        })
    }
}

/// Huella acústica de un archivo por ruta (descargas, pruebas en la computadora).
#[uniffi::export]
pub fn fingerprint_file(
    path: String,
    extension: Option<String>,
) -> Result<AcousticFingerprint, AnalysisError> {
    ensure_unlocked()?;
    let file = File::open(&path).map_err(|e| AnalysisError::Io {
        reason: e.to_string(),
    })?;
    tagging::fingerprint(Box::new(file), extension.as_deref())
}

/// Huella acústica de una canción del teléfono por su descriptor (como [analyze_fd]); Rust lo cierra al terminar.
#[uniffi::export]
pub fn fingerprint_fd(
    fd: i32,
    extension: Option<String>,
) -> Result<AcousticFingerprint, AnalysisError> {
    ensure_unlocked()?;
    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;
        if fd < 0 {
            return Err(AnalysisError::Io {
                reason: "descriptor inválido".into(),
            });
        }
        // SAFETY: Kotlin entrega un descriptor recién separado (`detachFd`) que nadie más usa ni cierra.
        let file = unsafe { File::from_raw_fd(fd) };
        tagging::fingerprint(Box::new(file), extension.as_deref())
    }
    #[cfg(not(unix))]
    {
        let _ = (fd, extension);
        Err(AnalysisError::Io {
            reason: "descriptores solo en Android/Linux".into(),
        })
    }
}

/// Huella de audio ya decodificado por Android (f32 little-endian, mono, desde el inicio): el respaldo para formatos
/// que Symphonia no trae, como Opus.
#[uniffi::export]
pub fn fingerprint_pcm(
    samples: Vec<u8>,
    sample_rate: u32,
    duration_ms: u64,
) -> Result<AcousticFingerprint, AnalysisError> {
    ensure_unlocked()?;
    let (chunks, _) = samples.as_chunks::<4>();
    let mono: Vec<f32> = chunks.iter().map(|b| f32::from_le_bytes(*b)).collect();
    tagging::fingerprint_mono(&mono, sample_rate, duration_ms as f64 / 1000.0)
}

/// Escribe las etiquetas en un archivo por ruta (descargas de la app, pruebas en la computadora).
#[uniffi::export]
pub fn write_tags_file(path: String, edit: TagEdit) -> Result<(), AnalysisError> {
    ensure_unlocked()?;
    let mut file = File::options()
        .read(true)
        .write(true)
        .open(&path)
        .map_err(|e| AnalysisError::Io {
            reason: e.to_string(),
        })?;
    tagging::write_tags(&mut file, &edit)
}

/// Escribe título, artista y álbum en el archivo abierto para lectura y escritura (permiso del sistema concedido).
#[uniffi::export]
pub fn write_tags_fd(fd: i32, edit: TagEdit) -> Result<(), AnalysisError> {
    ensure_unlocked()?;
    #[cfg(unix)]
    {
        use std::os::fd::FromRawFd;
        if fd < 0 {
            return Err(AnalysisError::Io {
                reason: "descriptor inválido".into(),
            });
        }
        // SAFETY: descriptor separado con `detachFd` (modo "rw"); al salir, Rust lo cierra.
        let mut file = unsafe { File::from_raw_fd(fd) };
        tagging::write_tags(&mut file, &edit)
    }
    #[cfg(not(unix))]
    {
        let _ = (fd, edit);
        Err(AnalysisError::Io {
            reason: "descriptores solo en Android/Linux".into(),
        })
    }
}

/// Analiza audio ya decodificado (f32 little-endian, mono) por el decodificador de Android: el respaldo para
/// formatos que Symphonia no trae, como Opus. [samples] es la ventana central que eligió Kotlin.
#[uniffi::export]
pub fn analyze_pcm(
    samples: Vec<u8>,
    sample_rate: u32,
    duration_ms: u64,
) -> Result<AudioFeatures, AnalysisError> {
    ensure_unlocked()?;
    let (chunks, _) = samples.as_chunks::<4>();
    let mono: Vec<f32> = chunks.iter().map(|b| f32::from_le_bytes(*b)).collect();
    if sample_rate == 0 || (mono.len() as f64) < MIN_SECONDS * f64::from(sample_rate) {
        return Err(AnalysisError::TooShort);
    }
    let mut meter = loudness::LoudnessMeter::new(sample_rate, 1);
    meter.push(&mono);
    let loudness_lufs = meter.integrated();
    let result = features::analyze(&mono, sample_rate, loudness_lufs);
    Ok(build(result, loudness_lufs, sample_rate, duration_ms, None))
}

fn analyze_source(
    source: Box<dyn symphonia::core::io::MediaSource>,
    extension: Option<&str>,
    from_center: bool,
) -> Result<AudioFeatures, AnalysisError> {
    let decoded = decode::decode_window(source, extension, WINDOW_SECONDS, from_center)?;
    if (decoded.mono.len() as f64) < MIN_SECONDS * f64::from(decoded.sample_rate) {
        return Err(AnalysisError::TooShort);
    }
    let result = features::analyze(&decoded.mono, decoded.sample_rate, decoded.loudness_lufs);
    let structure = decoded
        .envelope
        .as_deref()
        .and_then(|env| structure::detect(env, result.bpm));
    Ok(build(
        result,
        decoded.loudness_lufs,
        decoded.sample_rate,
        (decoded.duration_s * 1000.0) as u64,
        structure,
    ))
}

fn build(
    result: features::Analysis,
    loudness_lufs: f32,
    sample_rate: u32,
    duration_ms: u64,
    structure: Option<structure::Structure>,
) -> AudioFeatures {
    AudioFeatures {
        bpm: result.bpm,
        beat_strength: result.beat_strength,
        key: result.key,
        major: result.major,
        key_confidence: result.key_confidence,
        energy: result.energy,
        loudness_lufs,
        brightness: result.brightness,
        spectral_cutoff_hz: result.spectral_cutoff_hz,
        suspected_lossy: result.suspected_lossy,
        suspected_upsampled: result.suspected_upsampled,
        sample_rate,
        duration_ms,
        embedding: result.embedding,
        version: ANALYSIS_VERSION,
        mix_in_ms: structure.as_ref().map(|s| s.mix_in_ms),
        mix_out_ms: structure.as_ref().map(|s| s.mix_out_ms),
        mix_fade_ms: structure.as_ref().map(|s| s.fade_ms),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    /// WAV PCM de 16 bits estéreo escrito a mano: prueba la decodificación con Symphonia de punta a punta.
    fn write_wav(path: &std::path::Path, rate: u32, seconds: u32, freq: f32) {
        let frames = rate * seconds;
        let data_len = frames * 4;
        let mut bytes = Vec::with_capacity(44 + data_len as usize);
        bytes.extend(b"RIFF");
        bytes.extend((36 + data_len).to_le_bytes());
        bytes.extend(b"WAVEfmt ");
        bytes.extend(16u32.to_le_bytes());
        bytes.extend(1u16.to_le_bytes());
        bytes.extend(2u16.to_le_bytes());
        bytes.extend(rate.to_le_bytes());
        bytes.extend((rate * 4).to_le_bytes());
        bytes.extend(4u16.to_le_bytes());
        bytes.extend(16u16.to_le_bytes());
        bytes.extend(b"data");
        bytes.extend(data_len.to_le_bytes());
        for i in 0..frames {
            let s = ((2.0 * std::f32::consts::PI * freq * i as f32 / rate as f32).sin()
                * 0.5
                * 32_767.0) as i16;
            bytes.extend(s.to_le_bytes());
            bytes.extend(s.to_le_bytes());
        }
        File::create(path).unwrap().write_all(&bytes).unwrap();
    }

    #[test]
    fn analyzes_a_wav_file_end_to_end() {
        let path = std::env::temp_dir().join("sonora_engine_test.wav");
        write_wav(&path, 44_100, 70, 440.0);
        let features = analyze_file(path.to_string_lossy().into_owned(), None).unwrap();
        std::fs::remove_file(&path).ok();

        assert_eq!(features.sample_rate, 44_100);
        assert_eq!(features.duration_ms, 70_000);
        assert_eq!(features.key, 9); // La
        assert_eq!(features.embedding.len(), 64);
        // Seno de 440 Hz a -6 dBFS en ambos canales: 2 × 0.125 de potencia (-6.02 dB), filtro K ≈ +0.03 dB y
        // -0.691 de BS.1770 ≈ -6.68 LUFS.
        assert!(
            (features.loudness_lufs + 6.68).abs() < 0.15,
            "{}",
            features.loudness_lufs
        );
        assert_eq!(features.version, ANALYSIS_VERSION);
    }

    #[test]
    fn pcm_from_the_platform_decoder_is_analyzed_too() {
        let rate = 48_000u32;
        let bytes: Vec<u8> = (0..rate * 6)
            .flat_map(|i| {
                ((2.0 * std::f32::consts::PI * 440.0 * i as f32 / rate as f32).sin() * 0.5)
                    .to_le_bytes()
            })
            .collect();
        let features = analyze_pcm(bytes, rate, 180_000).unwrap();
        assert_eq!(features.key, 9);
        assert_eq!(features.duration_ms, 180_000);
        assert!(matches!(
            analyze_pcm(vec![0; 400], rate, 1),
            Err(AnalysisError::TooShort)
        ));
    }

    /// Un WAV cortado a la mitad (como una descarga parcial) se analiza desde el inicio.
    #[test]
    fn partial_files_are_analyzed_from_the_start() {
        let path = std::env::temp_dir().join("sonora_engine_partial.wav");
        write_wav(&path, 44_100, 60, 440.0);
        let bytes = std::fs::read(&path).unwrap();
        std::fs::write(&path, &bytes[..bytes.len() / 3]).unwrap();
        let features = analyze_partial_file(path.to_string_lossy().into_owned(), None).unwrap();
        std::fs::remove_file(&path).ok();
        assert_eq!(features.key, 9);
    }

    /// Sin huella fijada al compilar (pruebas), el motor está abierto y cualquier huella lo deja abierto.
    #[test]
    fn engine_is_unlocked_without_an_expected_fingerprint() {
        assert!(EXPECTED_CERT.is_none());
        assert!(engine_unlock("AB:CD".into()));
        assert_eq!(normalize_fingerprint("AB:cd 12"), "abcd12");
    }

    #[test]
    fn too_short_and_missing_files_fail_cleanly() {
        let path = std::env::temp_dir().join("sonora_engine_short.wav");
        write_wav(&path, 44_100, 1, 440.0);
        assert!(matches!(
            analyze_file(path.to_string_lossy().into_owned(), None),
            Err(AnalysisError::TooShort)
        ));
        std::fs::remove_file(&path).ok();
        assert!(matches!(
            analyze_file("/no/existe.flac".into(), None),
            Err(AnalysisError::Io { .. })
        ));
    }
}
