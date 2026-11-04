# Rendimiento medido

Mediciones con Macrobenchmark (módulo `:baselineprofile`) en un emulador con Android 13 (API 33, x86_64, WHPX), variante
`benchmark` (R8, sin ofuscar, firmada con la llave de depuración). Son medianas; un teléfono real da números distintos,
pero sirve para comparar versiones **medidas en la misma sesión del emulador**. Cómo medir: [tools/baseline-profile.md](../tools/baseline-profile.md).

## Fluidez al desplazarse (1.8.6 → 1.8.7)

`ScrollBenchmark`: arranque tibio, Ajustes → Rendimiento en el modo indicado, 3 deslizamientos hacia abajo y uno hacia
arriba en la lista más alta de la pantalla, 5 repeticiones. *CPU* es lo que tarda la app en preparar un cuadro;
*retraso* (`frameOverrunMs`), cuánto se pasó del tiempo de la pantalla (positivo = tirón visible). Menos es mejor.

| Pantalla y modo | CPU p50 | CPU p90 | Retraso p50 | Retraso p90 |
| --- | --- | --- | --- | --- |
| Inicio, todos los efectos | 150,5 → **112,3** ms | 400,9 → **162,0** ms | 160,0 → **140,0** ms | 510,6 → **216,1** ms |
| Inicio, Modo Eco | 84,7 → 97,2 ms | 178,4 → **126,8** ms | 88,1 → 124,1 ms | 212,1 → **160,8** ms |
| Canciones, todos los efectos | 211,0 → **145,6** ms | 412,0 → **245,6** ms | 304,0 → **194,7** ms | 581,6 → **337,8** ms |
| Canciones, Modo Eco | 126,0 → **114,0** ms | 240,7 → **186,1** ms | 163,1 → **146,5** ms | 339,2 → **247,5** ms |

Lo que más baja es el p90, los cuadros lentos que se notan como tirones: entre 23 % y 60 % menos de CPU. Viene de dos
cambios de la 1.8.7: el Baseline Profile regenerado (ahora incluye Biblioteca, Búsqueda, Ajustes y Explorar, no solo
Inicio) y `TrackRow` sin capa gráfica extra en cada fila cuando no está atenuada. La 1.8.7 se midió en la sesión en
que el emulador ya iba más lento (ver arranque), así que lo más probable es que la mejora real sea igual o mayor. La excepción es el p50
de Inicio en Modo Eco, que subió (12 ms de CPU); con pocos cuadros por repetición puede ser ruido, pero no está
demostrado.

## Arranque en frío (sin resultado concluyente)

`StartupBenchmark`, 10 arranques en frío, tiempo hasta la primera pantalla (TTID):

| Medición | Sin perfil | Con perfil |
| --- | --- | --- |
| 1.8.6, primera sesión | 1049,8 ms | 921,1 ms |
| 1.8.7, sesión posterior | 1455,7 ms | 1484,8 ms |
| 1.8.6, sesión posterior (misma APK de antes, recompilada) | 1657 ms | 1619 ms |

La 1.8.6 medida más tarde salió más lenta que la 1.8.7: la diferencia la produjo el emulador, que se volvió más lento
entre sesiones, no el código. La comparación alternada (1.8.6 y 1.8.7 en la misma sesión) se interrumpió dos veces
porque se cayó el sistema del emulador, así que **falta una medición limpia del arranque**. Antes de publicar la 1.8.7,
repítela (ver abajo) o mide en un teléfono real.

Para que el arranque no dependa de disco, el diálogo de reporte de cierres lee su archivo fuera del hilo principal
(`LaunchedEffect` + `Dispatchers.IO`).

## Cómo repetir la comparación

1. Compila las dos versiones en carpetas distintas con `:app:assembleBenchmark` y el mismo `:baselineprofile`.
2. Reinicia el emulador o el teléfono, y no lo uses durante la medición.
3. Alterna: instala una, corre `StartupBenchmark`, desinstala, instala la otra, corre, y así 3 rondas. Compara
   medianas de la misma ronda, nunca de sesiones distintas.
