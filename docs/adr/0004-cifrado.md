# ADR 0004 — Cifrado de datos locales

**Estado:** aceptada · 2026-10-24

## Decisión
- **Clave maestra** en el Android Keystore (con hardware cuando existe). Nunca sale del Keystore.
- **Tink (AES-256-GCM)** con un juego de claves guardado cifrado por esa clave maestra (`:core:security`).
- **Base de datos:** SQLCipher con una contraseña aleatoria de 32 bytes, guardada cifrada con Tink en `noBackupFilesDir`.
  La clave se obtiene al abrir la base (en segundo plano), nunca al inyectarla en el hilo principal (`DeferredOpenHelperFactory`).
- **Ajustes:** DataStore con JSON cifrado (EncryptedSharedPreferences está obsoleto).
- **Respaldos:** se excluyen la base, el juego de claves y los ajustes cifrados; en otro teléfono serían ilegibles.

## Recuperación
Si la clave ya no puede descifrarse (por ejemplo, se borró el Keystore), se crea una nueva y se descarta la base:
la biblioteca se reconstruye sola al escanear; las listas y el historial se pierden.

## Consecuencias
El APK universal pesa ~10 MB por la librería nativa de SQLCipher (≈4 MB por arquitectura en un App Bundle).
SQLCipher y el Keystore solo se pueden probar en un teléfono (`EncryptedDatabaseTest`); el resto se prueba en la JVM.
