# ADR 0037: Más letras, videos descargados y suscripción propia de TIDAL

Estado: aceptada (versiones 2.0.72 a 2.0.74, experimental). **TIDAL se retiró en la 2.0.76** (ver al final).

- **Letras:**
  - Las fuentes en línea pasan a ser una lista ordenable (LRCLIB y LyricsPlus) detrás de `OnlineLyricsProvider`.
  - Gana la primera letra sincronizada.
  - Hay tarjeta para compartir hasta 5 líneas.
  - La pronunciación (romanización) sale solo si hay líneas en otro alfabeto.
  - Ideas tomadas de SpotiFLAC. De sus "proveedores" no se usó nada: no trae ninguno propio, y las extensiones que usa
    sacan la música de servicios de pago.
- **Videos descargados:**
  - Se leen de MediaStore (Películas/Surco). Sin permisos, solo se ven los que bajó esta instalación.
  - La ventana flotante tiene ✕ y pausa como acciones del sistema. No pueden estar siempre visibles: Android las
    muestra al tocar la ventana.
- **TIDAL:**
  - Se usa el SDK oficial (auth, player, eventproducer) en el módulo `feature:tidal`, con pantalla propia, sin tocar
    la cola ni las descargas de Surco.
  - El inicio de sesión se hace en el navegador, con PKCE y regreso por `surco://tidal-login`.
  - Se pide FLAC Hi-Res en Wi-Fi y FLAC con datos. La calidad que se muestra es la que reporta el reproductor.
  - Se envían a TIDAL los avisos de reproducción, que son obligatorios. Las estadísticas y la publicidad van
    bloqueadas.
  - No se descarga nada y la música se detiene al cerrar la pantalla.
  - Sin confirmar: que TIDAL dé la canción completa a apps de terceros. Si da una muestra, la pantalla lo dice.
- **Retiro de TIDAL (2.0.76):**
  - En el teléfono del dueño la sesión funcionó, pero TIDAL solo entregó la muestra de 30 s.
  - Al adelantar la canción, la app se cerraba: el SDK se hizo para Media3 1.5 y Surco usa la 1.11.
  - Además, una función que exige una suscripción de pago no sirve para el objetivo del dueño: escuchar sin pagar
    plataformas.
  - Se quitaron el módulo, la dependencia y la entrada de Ajustes.
- Análisis completo (requisitos, patrones, verificación y validación, ciclo de vida): `docs/ingenieria-de-software.md`.
