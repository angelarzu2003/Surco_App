# ADR 0011 — Fase 6: auditoría de seguridad y resumen mensual/anual

**Estado:** aceptada · 2026-10-28

## Contexto
La Fase 6 del plan pide revisar toda la app contra OWASP MASVS v2 (nivel L1 y resiliencia), cerrar los huecos de la
tabla "Vulnerabilidades posibles y su medida", la opción de descargas cifradas, y el extra "Resumen anual (y
mensual)" con tarjetas para compartir.

## Decisiones de seguridad

### Integridad de la instalación (`AndroidDeviceIntegrity`)
- Firma: la huella SHA-256 del certificado con que está firmada la instalación se compara con la esperada, que se
  pasa al compilar la versión de producción (`-Psonora.certSha256=AB:CD:…`; es pública, no un secreto). Sin ella
  (versiones de desarrollo) el estado es "sin huella esperada".
- Root (rutas de `su`/Magisk, `test-keys`) y frameworks de inyección (Frida, Xposed, LSPosed, Substrate en
  `/proc/self/maps` y clases de Xposed).
- No se bloquea la app (es tuya): con firma distinta, root o inyección se apagan solo las funciones con credenciales
  (servicio yt-dlp con token, client_id de Jamendo) en `CurrentSettings`.
- El motor Rust recibe la huella esperada al compilar (`SONORA_CERT_SHA256`) y se niega a analizar o indexar hasta
  que la app lo desbloquea con la huella real (`engine_unlock`). Un APK modificado y vuelto a firmar se queda sin
  análisis ni recomendaciones personales (Inicio cae a "Selección rápida").
- Ajustes → Diagnóstico muestra la tarjeta "Seguridad" con todo esto.

### Clave maestra en hardware (`MasterKeys`)
AES-256-GCM en el Android Keystore, en StrongBox si el teléfono lo tiene (API 28+); si falla, en el TEE. Protege el
keyset de Tink de los ajustes y el de las descargas.

### Pinning del servicio yt-dlp (`PinningInterceptor`)
El certificado del Plan B lo emite tu tailnet, así que no se conoce al compilar: confianza en el primer uso. La
primera respuesta HTTPS guarda las huellas SPKI de toda la cadena (la hoja y la intermedia, que hace de pin de
respaldo al renovar la hoja). Después, si ninguna coincide, se corta antes de enviar el token. Cambiar la URL borra
las huellas; "Certificado del servicio fijado" en Ajustes permite olvidarlas a mano.

### Descargas cifradas (opcional, apagada por defecto)
Tink Streaming AEAD `AES256_GCM_HKDF_1MB`: segmentos de 1 MB autenticados, clave derivada por archivo. Se cifra al
escribir (el audio nunca queda en claro) y el nombre base (`fuente_id`) va como dato asociado: un archivo copiado
sobre el de otra canción no se descifra. El reproductor lee con `EncryptedFileDataSource` (canal con posición: un
salto descifra solo el segmento de destino). El análisis usa una copia descifrada temporal en la caché privada que se
borra al terminar (y al empezar el siguiente, por si el proceso murió). Activar la opción no toca descargas previas.

### Dependencias
`cargo audit` y `cargo deny` (avisos, licencias y origen de cada crate) para el motor, además de osv-scanner y
gitleaks, en CI. Única excepción razonada: `basic-toml` sin mantenimiento (RUSTSEC-2026-0374), que solo usa la
herramienta que genera los enlaces Kotlin al compilar y no va en el APK.

## Lista de control MASVS L1 (revisada)

| Grupo | Estado |
| --- | --- |
| STORAGE | Base de datos SQLCipher (clave cruda, sin PBKDF2 por conexión), ajustes en DataStore cifrado con Tink, descargas cifradas opcionales, `dataExtractionRules` sin base de datos ni claves, sin logs en release. |
| CRYPTO | Solo Tink y Keystore (AES-GCM, HKDF); clave maestra en hardware; nada de criptografía propia. |
| AUTH | Token por dispositivo hacia tu servicio; se apaga en dispositivos no confiables. |
| NETWORK | Solo HTTPS (`cleartextTrafficPermitted=false`, TLS de la plataforma), pinning TOFU con respaldo hacia el Plan B, esquemas y tipos de archivo permitidos por proveedor. |
| PLATFORM | Todo `exported=false` salvo la sesión de medios; FileProvider no exportado que solo expone `cache/shared/` y da permiso por imagen; `PendingIntent` inmutables; WebView sin puente JS ni archivos. |
| CODE | R8 completo, dependencias con versiones fijas y checksums, motor Rust (memoria segura) con límites a etiquetas, portadas y letras. |
| RESILIENCE | Firma verificada al arrancar, motor bloqueado si no coincide, detección de root y de inyección con aviso. |
| PRIVACY | Todo el historial y el perfil se quedan en el teléfono; "Tus datos" permite ver, pausar y borrar. |

## Verificación (antes de esta versión)
- Lint (incluye seguridad), Detekt, ktlint y `cargo clippy -D warnings` sin hallazgos; `cargo audit` y
  `cargo deny check` en orden.
- APK release revisado a mano (equivalente a jadx: cadenas de los `.dex` y de las `.so`): sin claves, tokens, IPs
  privadas ni nombres de tailnet; solo URLs públicas de las APIs; las etiquetas de log desaparecen con R8.
- Repositorio: sin secretos (las únicas coincidencias son ejemplos de documentación `mi-pc.tailnet.ts.net`).
- En el emulador: release con la huella correcta → "Firma: la de la versión original" y recomendaciones
  personales; release que espera otra huella → "distinta a la original", funciones con credenciales apagadas y motor
  bloqueado sin errores; descarga cifrada guardada como `.senc` sin cabecera legible, analizada, y reproducida con
  saltos en modo avión.
- MobSF 4.5.3 (local): puntaje 65/100, sin rastreadores ni hallazgos altos del código; ver [docs/security/mobsf-1.0.0.md](../security/mobsf-1.0.0.md).

## Resumen mensual y anual
- `RecapCalculator` (dominio, sin Android) calcula sobre `play_events`: minutos escuchados (todo lo oído),
  reproducciones (30 s o la mitad de la canción), top 5 de artistas, canciones y géneros (agrupa "rock"/"Rock" y
  separa "Rock; Pop", pero no "Hip-Hop/Rap"), BPM promedio ponderado por tiempo, hora favorita en la zona del
  teléfono, canciones nuevas y el "descubrimiento" (la que más sonó entre las escuchadas por primera vez en el
  periodo).
- `RecapDao` hace tres consultas: las escuchas del periodo con su artista, género y BPM; las primeras escuchas que
  caen en el periodo; y las horas con escuchas (para listar meses en cualquier zona horaria).
- Pantalla "Tu resumen" (tarjeta en Inicio cuando ya hay escuchas): selector de meses y años, y la tarjeta con
  colores fijos y solo texto (la captura no depende de portadas que aún cargan). "Compartir imagen" la captura de su
  capa gráfica a PNG y la comparte por el FileProvider.

## Consecuencias
- Un APK de producción debe compilarse con `-Psonora.certSha256` de su llave; sin ella, la verificación de firma y el
  bloqueo del motor quedan apagados (como en desarrollo).
- Las descargas cifradas gastan algo más de batería (descifrado AES por hardware) y el análisis necesita espacio
  temporal del tamaño de la canción.
