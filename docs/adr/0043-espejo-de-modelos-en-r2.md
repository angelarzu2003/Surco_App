# ADR 0043: espejo de los modelos de IA en Cloudflare R2 y descargas en pedazos

Estado: aceptada (2.0.96, 14 de diciembre de 2026). Pedida por el dueño ("sí, usa R2") después de medir que la IA
completa tardaba horas en bajar.

## Contexto

Los modelos se publican como Releases `ia-<modelo>-v<N>` en `angelarzu2003/sonora-releases` (ADR 0035). El 13/12/2026
GitHub entregaba esos archivos muy lento, en dos redes distintas:

| Medido desde | GitHub (archivo del Release) | Cloudflare |
|---|---|---|
| Vivo con datos (Telcel) | 66 KB/s | 9 MB/s (speed.cloudflare.com), 21 MB/s (R2) |
| PC (internet de casa) | ~140 KB/s por conexión; ~0.9–1.4 MB/s con 6–8 a la vez | 12.7 MB/s |

GitHub limita cada conexión pero no tanto el total. La IA completa (1.5 GB) por una sola conexión tardaba de 2 a 6
horas. Además se cortaba al cambiar de red.

## Decisión

1. **Espejo en R2.** Bucket `surco-modelos` y Worker `surco-modelos` (`https://surco-modelos.surco-angel.workers.dev`,
   código en `tools/cloudflare/modelos`). Sirve `GET/HEAD /<tag>/<archivo>` con `Range` (206) y caché inmutable. Subir
   o borrar pide el secreto `SUBIDA`.
2. **La app prueba primero el espejo.** `IaReleases.Asset.mirror = "$MIRROR/$tag/$name"`. `IaDownloadWorker.fetch` baja
   del espejo y, ante cualquier `IOException` (404 si esa versión no se subió, red, 5xx), anota
   "espejo de <archivo>: …; sigue desde GitHub" y continúa desde GitHub con lo ya bajado (son los mismos bytes).
3. **Archivos grandes en pedazos.** Los de 16 MB o más se bajan en 6 rangos a la vez (`<archivo>.parteN` en la carpeta
   `.parcial`, cada uno sigue donde quedó) y al final se pegan en la primera parte y se renombra. Si la primera parte
   es más grande que su rango (una unión cortada), ese archivo se baja de nuevo. Lo que quedó a medias de una sola
   conexión (versiones anteriores) sigue por una sola conexión.
4. **La confianza no cambia.** La firma del manifiesto (`manifiesto.firma`) se sigue leyendo de GitHub y las sumas
   sha256 se comprueban antes de instalar. Un espejo con otros bytes no pasa la comprobación.

## Consecuencias

- Medido en el Vivo (Exp): IA ligera v3 desde el espejo en ~25 s (bajar, comprobar e instalar). IA completa v3 desde
  GitHub en pedazos en 12.5 min (antes, horas).
- Costo: R2 gratis hasta 10 GB guardados; las descargas no se cobran. Hoy hay ~2.3 GB (ligero v3 y completo v3). Cada
  descarga completa son unos 40 pedidos al Worker (plan gratis: 100 000 al día).
- **Cada modelo nuevo hay que subirlo también a R2** (`node tools/cloudflare/modelos/subir.mjs <tag> <carpeta ia>`,
  o desde `F:\IA\modelos`). Si no se sube, la app baja de GitHub (lento pero funciona). Al publicar la v4, borrar la v3
  del espejo.
- Las versiones 2.0.95 y anteriores no conocen el espejo: siguen bajando de GitHub por una sola conexión.

## Relacionado

- ADR 0035 (IA de recomendaciones), 0039 y 0042 (cifrado y portero).
- 2.0.95: la app lee todas las páginas de la lista de Releases (`ReleasePages`); antes solo la primera, y como todas
  las publicaciones tienen la misma fecha, la IA completa quedaba fuera.
