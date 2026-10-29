# Escaneo MobSF — Sonora 1.0.0

**Fecha:** 2026-10-28 · **Herramienta:** MobSF 4.5.3 (análisis estático, local) · **APK:** release con R8.

Puntaje de seguridad: **65/100**, **0 rastreadores**. Ningún hallazgo alto del código de Sonora.

## Hallazgo alto
| Hallazgo | Estado |
| --- | --- |
| Firmado con certificado de depuración | Solo en el APK escaneado (se firmó con la llave de depuración para la prueba). Con `keystore.properties` el release sale con la llave de producción. |

## Corregidos tras el primer escaneo (puntaje 64 → 65)
- `toString()` de los ajustes de streaming incluía la clave de Last.fm, el token de yt-dlp y el client_id de Jamendo:
  ahora los oculta (prueba `StreamingSettingsTest`).
- `android:allowBackup` en `false` (los datos cifrados con la clave del Keystore no sirven en otro teléfono).

## Avisos revisados (sin cambio)
| Aviso | Motivo |
| --- | --- |
| minSdk 26 (Android 8) | Decisión del plan: compatibilidad con teléfonos viejos. |
| Servicio de reproducción exportado | Es la sesión de medios (notificación, Android Auto, audífonos); el plan lo permite. |
| Componentes de AndroidX con permisos del sistema | WorkManager, ProfileInstaller y Media3: protegidos por permisos de nivel firma/sistema. |
| SQL directo | Room y SQLCipher, siempre con argumentos enlazados. |
| "Información sensible en el código" / "secretos" | Constantes de librerías (Coil, Tink, vectores de prueba criptográficos). Revisión manual del APK en ADR 0011. |
| Números aleatorios inseguros / SHA-1 | Barajar la cola y el bandido (no es seguridad) y el respaldo SHA1PRNG de Tink. |
| Pide root | Es la detección de root de la propia app (rutas de `su`). |
| Revela una IP | Una versión del cliente de YouTube dentro de NewPipe (`25.6.0.23O471`). |
| Archivo temporal | JNA al extraer su librería nativa. |

Seguro según MobSF: tráfico en claro prohibido, pinning del servicio yt-dlp, protección contra tapjacking, detección de
root, sin rastreadores.
