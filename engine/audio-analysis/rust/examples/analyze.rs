//! Herramienta de desarrollo: `cargo run --release --example analyze -- <archivo>` muestra lo que mide el motor.
fn main() {
    for path in std::env::args().skip(1) {
        match sonora_engine::analyze_file(path.clone(), None) {
            Ok(f) => println!(
                "{path}\n  bpm {:.1} (pulso {:.2}) · tonalidad {} {} ({:.2}) · energía {:.2} · {:.1} LUFS\n  corte {:.0} Hz · \
                 con pérdida {} · remuestreado {}\n  automix: entra {:?} ms · sale {:?} ms · fundido {:?} ms",
                f.bpm,
                f.beat_strength,
                f.key,
                if f.major { "mayor" } else { "menor" },
                f.key_confidence,
                f.energy,
                f.loudness_lufs,
                f.spectral_cutoff_hz,
                f.suspected_lossy,
                f.suspected_upsampled,
                f.mix_in_ms,
                f.mix_out_ms,
                f.mix_fade_ms,
            ),
            Err(e) => println!("{path}: {e}"),
        }
    }
}
