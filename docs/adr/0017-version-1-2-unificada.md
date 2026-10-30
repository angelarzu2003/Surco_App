# ADR 0017: 1.2.0, la versión experimental pasa a ser la estable

## Contexto
El usuario aprobó la interfaz experimental (ADR 0015) y pidió fusionarla, reemplazar el Plan C (Piped, sin servidores
públicos que respondan), una forma más técnica de encontrar canciones que no se reconocen por su nombre, y los
pendientes opcionales.

## Decisión
- **Fusión**: `main` avanzó hasta `experimental/ui` (que ya incluía todo lo de `main`). El tipo de compilación
  `experimental` se conserva para futuros experimentos.
- **Plan C: YouTube directo** (`InnerTubeProvider`): `POST /youtubei/v1/player` con el cliente de iPhone, que recibe
  direcciones de audio directas (sin firma que descifrar) y se descargan con su mismo agente. Independiente de NewPipe
  (Plan A) y sin servidores de terceros (el B usa Invidious). Solo reproduce; la versión del cliente vive en
  `StreamingConfig` para actualizarla si YouTube la rechaza. Se quitaron Piped, sus ajustes y su lista de servidores.
  En la prueba: los clientes Android VR y TV pedían iniciar sesión; el de iPhone entregó Opus a 134 kbps.
- **Reconocer por el sonido** (`AcoustIdSoundRecognition`): cuando el nombre no sirve, "Buscar carátulas" (todas o
  una) saca la huella acústica con Chromaprint, pregunta a AcoustID (puntaje ≥ 0.7) y busca la canción con ese título
  y artista; si la encuentra, le pone su portada y su nombre. Versión de la búsqueda 3: lo revisado antes se revisa.
- **Elegir a mano** (`ArtworkPickerSheet`): menú ⋮ → "Elegir carátula…", o el botón "Elegir" del aviso "No se
  encontró". Se busca escribiendo (`ArtworkSearch.candidates`: Deezer, YouTube Music e iTunes sin filtrar, sin
  repetidos), se ven las portadas y se toca la correcta (`ArtworkFixer.choose`: portada y nombre).
- **Nombres "sucios" aunque haya etiquetas** (`SongNameParser.looksMessy`): sitio, id de video, calidad, guiones bajos,
  adornos que nunca son título ("Lyrics", "Official", "MV"…), paréntesis de adorno o el artista repetido en el título
  ("Zedd - Candyman" con artista Zedd). Esas también se renombran; las limpias conservan sus etiquetas.
- **Notificación** de "Buscar carátulas" con el nombre de la canción ("12 de 300 · Caravan Palace · Aftermath").
- **Copia de Me gusta y listas** (`FileLibraryBackup`, Ajustes → Tus datos → Exportar / Importar): un JSON con las
  canciones del teléfono (id de MediaStore, título, artista, duración) y las de internet (catálogo e id). Al importar:
  primero por id (mismo teléfono) y si no por título, artista y duración (±3 s); las de internet se vuelven a guardar.
  No duplica listas por nombre ni Me gusta. Sirve entre la estable y la experimental, o a otro teléfono.
- **Paging 3** en Biblioteca → Canciones (`pageTracks`, páginas de 60, `room-paging`): con miles de canciones solo se
  lee lo que se ve; al tocar una, la cola es la lista completa en el mismo orden.
- **Importar listas**: si una canción de Spotify no aparece, se busca otra vez con el título simplificado (sin
  "(feat. …)", " - Remastered…").
- **Historial**: los archivos de otra sesión que entraron por error en `experimental/ui` se quitaron de sus commits
  con `git filter-branch` (contenido final idéntico). Reemplazar la rama en GitHub necesita un `push --force` que
  decide el usuario.

## Verificación
296 pruebas (sonido, nombres sucios, elegir a mano, copia ida y vuelta entre dos bases, Plan C con su contrato), detekt
y lint limpios. En vivo: Plan C y Plan B entregan audio; en el emulador, "Elegir carátula" con "YO ESTOY JAPI" y la
lista de Canciones por páginas (desplazar y reproducir).
