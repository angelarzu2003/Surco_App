# Baseline Profile y medición del arranque

El Baseline Profile (`app/src/main/baseline-prof.txt`) le dice a Android qué clases y métodos precompilar al instalar
la app: arranque y desplazamiento sin pasar por el intérprete. Lo genera el módulo `:baselineprofile` recorriendo la
app como un usuario (abrir, desplazar Inicio, Biblioteca, Descargas, Explorar).

Conviene regenerarlo cuando cambian mucho las pantallas de arranque (Inicio, tema, navegación).

## Regenerar (emulador o teléfono con Android 13+)

La variante `benchmark` es otra app (`dev.angel.sonora.benchmark`): convive con la estable y la experimental.

Se instala a mano en vez de usar `connectedCheck`, que al terminar desinstala la app y borra sus datos.

```powershell
.\gradlew.bat :app:assembleBenchmark :baselineprofile:assembleBenchmark
adb install -r app\build\outputs\apk\benchmark\app-benchmark.apk
adb install -r -t baselineprofile\build\outputs\apk\benchmark\baselineprofile-benchmark.apk

adb shell am instrument -w -e class dev.angel.sonora.baselineprofile.BaselineProfileGenerator `
  -e androidx.benchmark.enabledRules BaselineProfile -e androidx.benchmark.suppressErrors EMULATOR `
  dev.angel.sonora.baselineprofile/androidx.test.runner.AndroidJUnitRunner

adb pull /storage/emulated/0/Android/media/dev.angel.sonora.baselineprofile/BaselineProfileGenerator_generate-startup-prof.txt app\src\main\baseline-prof.txt
```

La variante `benchmark` es como `release` pero firmada con la llave de depuración, `profileable` y sin ofuscar
(`app/benchmark-rules.pro`): así el perfil lleva los nombres reales y R8 los reescribe al compilar el release.

## Medir el arranque en frío

```powershell
adb shell am instrument -w -e class dev.angel.sonora.baselineprofile.StartupBenchmark `
  -e androidx.benchmark.suppressErrors EMULATOR dev.angel.sonora.baselineprofile/androidx.test.runner.AndroidJUnitRunner
```

Compara `startupWithoutProfile` y `startupWithBaselineProfile` (`timeToInitialDisplayMs` y `timeToFullDisplayMs`). En
un emulador los números sirven para comparar entre sí, no como tiempos reales: la meta del plan (< 1 s) se mide en un
teléfono.
