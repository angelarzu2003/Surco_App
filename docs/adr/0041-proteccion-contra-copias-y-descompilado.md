# ADR 0041: más difícil de descompilar, modificar y redistribuir

Estado: aceptada (2.0.93, 10 de diciembre de 2026). Pedida por el dueño: "no quiero que alguien descompile el app".
Amplía el ADR 0011 (firma, root e inyección).

## Contexto

**Un APK de Android siempre se puede descompilar:** el teléfono tiene que poder leerlo, y quien lo tiene puede leerlo
también. Lo que sí se puede es que:
- lo descompilado cueste mucho entender;
- las claves que van dentro no se lean a simple vista;
- una copia modificada y vuelta a firmar no sirva.

Lo que ya había:
- **R8:** cambia los nombres del código y borra lo que no se usa.
- **Al arrancar:** revisa la firma y detecta root y Frida/Xposed.
- **Motor nativo:** solo se desbloquea con la huella de producción.
- **Credenciales:** se apagan si algo no cuadra.
- **Modelos de IA:** van firmados, y los cifrados pasan por el portero (ADR 0039).

## Decisión

### 1. Ofuscación fija (`app/proguard-rules.pro`)

Medido en el APK de la 2.0.92: R8 en modo completo ya hacía casi todo esto por su cuenta (un solo paquete sin nombre,
sin nombres de archivo `.kt`, sin `checkNotNullParameter`). Solo quedan legibles ~160 clases, las que Android busca
por nombre: pantallas, servicios, workers y los enlaces del motor nativo. Las reglas lo dejan escrito para que no
dependa de lo que haga por omisión una versión futura de R8.


- **`-repackageclasses ''` y `-allowaccessmodification`:**
  - todas las clases renombradas van a un solo paquete sin nombre, así que no se ve la estructura de módulos;
  - R8 puede mezclar más.
  - Lo que se busca por nombre ya estaba protegido en las reglas de cada módulo: JNA/UniFFI, Rhino, los protobuf de
    NewPipe, y los workers y Room por sus reglas propias.
- **`-renamesourcefileattribute SourceFile`:** todos los archivos se llaman igual. Los números de línea se quedan,
  para leer los cierres con el `mapping.txt` de cada versión (se guarda en `app/release`).
- **Comprobaciones de null de Kotlin:** se quitan las que llevan el nombre de cada parámetro (`checkNotNullParameter`
  y parecidas). En un APK ofuscado regalaban los nombres originales. `checkNotNull` (el de `!!`) se queda.

### 2. Claves escondidas con la huella de la firma

- **Qué se esconde:** las claves de AcoustID, Last.fm y Jamendo, y la dirección del catálogo FLAC.
- **Cómo:**
  - en la versión de producción (y la experimental, misma firma) van con XOR contra `SHA-256("<huella>:surco:<n>")`, en
    Base64 y con el prefijo `h1:`;
  - las esconde `sonoraHiddenSecret` (build-logic) y las recupera `HiddenSecrets` (app), con la huella con que está
    firmada la instalación.
- **Con otra firma:** sale basura y se usa vacía, así que la app pide la clave en Ajustes, como sin `secrets.properties`.
- **Las compilaciones de prueba** (debug, benchmark) llevan las claves tal cual.
- **Es ocultación, no cifrado fuerte:** quien entienda el código puede repetir el cálculo con la huella pública. Sirve
  para que no aparezcan con `strings` ni en un buscador de claves, y para que una copia modificada no las use.

### 3. Una copia modificada no abre

- **Cuándo se bloquea:** si la firma no es la de Surco (APK modificado y vuelto a firmar), `IntegrityReport.blocked`.
  `MainActivity` muestra solo "Esta copia de Surco fue modificada", con el botón a la descarga oficial y "Cerrar".
- **Cuándo no:**
  - si la huella propia no se pudo leer (vacía): mejor no dejar fuera a quien tiene la original por un fallo del
    teléfono;
  - con root o Frida/Xposed: el teléfono es del usuario. Solo se apagan las credenciales, como antes.

### 4. Antidepuración

En la versión de producción (con huella esperada), un depurador conectado o esperando, o el APK marcado como
depurable (la de producción nunca lo está; solo una recompilada para desarmarla), cuenta como `debugged`: la app no
abre y no hay credenciales. Las compilaciones de prueba no se revisan.

## Consecuencias

- **Sin dependencias nuevas.** DexGuard y otros protectores comerciales cifrarían también los textos y el código, pero
  son de pago.
- **Cierres más difíciles de leer:** los informes traen nombres ofuscados. Para leerlos hace falta el `mapping.txt` de
  esa versión (`app/build/outputs/mapping/release/mapping.txt`, copiado a `app/release/mapping-<versión>.txt`).
- **La variante benchmark** sigue con `-dontobfuscate`, para medir. La ofuscación nueva solo se ve en la de producción,
  así que se prueba con ese APK en el emulador o el teléfono antes de publicar.
- **Pruebas:**
  - `HiddenSecretsTest`: la clave vuelve solo con la firma original; con otra, vacía;
  - `IntegrityReportTest`: una copia modificada o un depurador bloquean; root no; una firma ilegible no deja fuera.
- **Lo que sigue siendo posible:** con root y mucho trabajo, alguien puede leer el código ofuscado o sacar las torres de
  la IA de la memoria mientras se usan. Lo que protege de verdad lo valioso es lo que vive fuera del APK: el portero de
  las llaves (ADR 0039) y la firma de los modelos.
