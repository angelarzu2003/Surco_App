# Servicio yt-dlp (Plan B)

Plan B de la cadena de respaldo de Sonora (ver [ADR 0007](../../docs/adr/0007-streaming-y-cadena-de-respaldo.md)):
tu PC resuelve el audio de YouTube con [yt-dlp](https://github.com/yt-dlp/yt-dlp), el extractor que más rápido se
actualiza cuando YouTube cambia. El teléfono le pide la URL por tu red privada de Tailscale.

## Requisitos

- Python 3.10 o más reciente.
- [Tailscale](https://tailscale.com/download) en la PC y en el teléfono, con la misma cuenta.

## Instalar y arrancar

```bash
cd tools/ytdlp-service
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements.txt   # en Linux/macOS: .venv/bin/python
```

Elige un token largo y arranca el servicio (Windows PowerShell):

```powershell
$env:SONORA_TOKEN = "<un token largo y aleatorio>"
.venv\Scripts\python service.py
```

Si no defines `SONORA_TOKEN`, el servicio genera uno y lo muestra una sola vez al arrancar.

El servicio escucha solo en `127.0.0.1:8765`. Cada 24 h ejecuta `pip install -U yt-dlp` (desactívalo con
`SONORA_AUTO_UPDATE=0`); como yt-dlp corre como subproceso, la versión nueva se usa sin reiniciar.

## Publicarlo con HTTPS por Tailscale

```bash
tailscale serve --bg 8765
tailscale serve status      # muestra la dirección, p. ej. https://mi-pc.tu-tailnet.ts.net
```

`tailscale serve` da HTTPS con un certificado válido solo dentro de tu tailnet. **No abras el puerto en el router**
ni uses `tailscale funnel`: el servicio no debe quedar expuesto a internet.

## Configurar la app

Ajustes → Fuentes en línea → YouTube:

- **Plan B · Servicio yt-dlp en tu PC**: la dirección de `tailscale serve status` (debe empezar con `https://`).
- **Token**: el mismo valor de `SONORA_TOKEN`.

Ambos se guardan cifrados en el teléfono. En Ajustes → Diagnóstico verás sus éxitos, fallos y latencia.

## API

Todas las rutas piden `Authorization: Bearer <token>` y responden JSON. Tras 20 tokens equivocados en un minuto, esa
dirección recibe 429 durante ese minuto aunque luego use el correcto. Detrás de `tailscale serve` todas las peticiones
llegan desde `127.0.0.1`, así que el bloqueo es para todo el servicio. El detalle de un error de yt-dlp solo queda en
el registro de la PC. Pruebas: `python -m unittest test_service`.

| Ruta | Respuesta |
| --- | --- |
| `GET /v1/health` | `{"ok": true, "ytdlp": "2026.10.21"}` |
| `GET /v1/search?q=<texto>&limit=<1-30>` | `{"items": [{id, title, artist, album, duration, thumbnail}]}` |
| `GET /v1/resolve?id=<videoId>` | `{"id", "formats": [{url, mime, abr, asr, filesize, expires, http_headers}]}` |

## Seguridad

- Token comparado en tiempo constante; límite de 120 peticiones por minuto por cliente.
- El id de video se valida (`[A-Za-z0-9_-]{11}`) antes de llamar a yt-dlp, y se pasa después de `--`.
- Los registros solo guardan método y ruta: nunca consultas, ids ni URLs firmadas.
