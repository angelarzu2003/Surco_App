"""
Servicio del Plan B de Sonora: resuelve audio de YouTube con yt-dlp en tu PC.

- Solo escucha en 127.0.0.1: se publica a tus dispositivos con `tailscale serve` (HTTPS dentro de tu tailnet),
  nunca con un puerto abierto en el router.
- Cada petición necesita `Authorization: Bearer <SONORA_TOKEN>`.
- yt-dlp corre como subproceso, así la actualización diaria (`pip install -U yt-dlp`) aplica sin reiniciar.

Endpoints (JSON):
  GET /v1/health                      -> {"ok": true, "ytdlp": "<versión>"}
  GET /v1/search?q=<texto>&limit=<n>  -> {"items": [{id, title, artist, album, duration, thumbnail}]}
  GET /v1/resolve?id=<videoId>        -> {"id", "formats": [{url, mime, abr, asr, filesize, expires, http_headers}]}
"""

from __future__ import annotations

import hmac
import json
import logging
import os
import re
import secrets
import subprocess
import sys
import threading
import time
from collections import defaultdict, deque
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

HOST = os.environ.get("SONORA_HOST", "127.0.0.1")
PORT = int(os.environ.get("SONORA_PORT", "8765"))
UPDATE_EVERY_S = 24 * 60 * 60
YTDLP_TIMEOUT_S = 25
MAX_LIMIT = 30
RATE_LIMIT_PER_MINUTE = 120
# Tokens equivocados por minuto antes de dejar de responder a esa dirección: adivinar el token no sale gratis.
FAILED_AUTH_PER_MINUTE = 20
# Una conexión que no manda nada se cierra: si no, cada una ocupa un hilo para siempre.
CONNECTION_TIMEOUT_S = 30
VIDEO_ID = re.compile(r"[A-Za-z0-9_-]{11}")
EXPIRE = re.compile(r"[?&]expire=(\d+)")
URL_IN_TEXT = re.compile(r"https?://\S+")

log = logging.getLogger("sonora-ytdlp")


def token() -> str:
    value = os.environ.get("SONORA_TOKEN", "").strip()
    if not value:
        value = secrets.token_urlsafe(32)
        os.environ["SONORA_TOKEN"] = value
        # Se muestra una sola vez para copiarlo en Ajustes → Fuentes en línea → yt-dlp → Token.
        print(f"SONORA_TOKEN no estaba definido; usa este token en la app: {value}", flush=True)
    return value


def run_ytdlp(*args: str) -> dict:
    command = [sys.executable, "-m", "yt_dlp", "--dump-single-json", "--no-warnings", "--no-progress", *args]
    result = subprocess.run(command, capture_output=True, text=True, timeout=YTDLP_TIMEOUT_S, check=False)
    if result.returncode != 0:
        # El detalle se queda en la PC (puede traer rutas) y sin URLs (pueden ir firmadas): la app solo sabe que falló.
        last = (result.stderr.strip().splitlines() or ["sin detalle"])[-1]
        log.warning("yt-dlp falló: %s", URL_IN_TEXT.sub("<url>", last)[:200])
        raise RuntimeError("yt-dlp falló")
    return json.loads(result.stdout)


def mime_of(fmt: dict) -> str | None:
    ext = fmt.get("ext")
    codec = fmt.get("acodec") or ""
    if ext == "webm":
        return f'audio/webm; codecs="{codec}"' if codec else "audio/webm"
    if ext in ("m4a", "mp4"):
        return "audio/mp4"
    if ext == "mp3":
        return "audio/mpeg"
    if ext == "opus":
        return "audio/ogg; codecs=opus"
    return None


def resolve(video_id: str) -> dict:
    info = run_ytdlp("--no-playlist", "--", f"https://www.youtube.com/watch?v={video_id}")
    formats = []
    for fmt in info.get("formats", []):
        url = fmt.get("url") or ""
        audio_only = fmt.get("vcodec") in (None, "none") and fmt.get("acodec") not in (None, "none")
        # Solo audio directo por HTTPS (sin manifiestos DASH/HLS).
        if not audio_only or not url.startswith("https://") or fmt.get("protocol") not in ("https", "http"):
            continue
        expire = EXPIRE.search(url)
        formats.append(
            {
                "url": url,
                "mime": mime_of(fmt),
                "abr": fmt.get("abr"),
                "asr": fmt.get("asr"),
                "filesize": fmt.get("filesize") or fmt.get("filesize_approx"),
                "expires": int(expire.group(1)) if expire else None,
                "http_headers": fmt.get("http_headers") or {},
            }
        )
    formats.sort(key=lambda f: f.get("abr") or 0, reverse=True)
    return {"id": video_id, "formats": formats}


def search(query: str, limit: int) -> dict:
    # La búsqueda de YouTube Music en modo plano no trae artista ni duración; la normal sí.
    info = run_ytdlp("--flat-playlist", "--", f"ytsearch{limit}:{query}")
    items = []
    for entry in info.get("entries") or []:
        video_id = entry.get("id") or ""
        if not VIDEO_ID.fullmatch(video_id):
            continue
        artist = entry.get("artist") or entry.get("channel") or entry.get("uploader") or ""
        title = entry.get("title") or ""
        # "Daft Punk - One More Time" → "One More Time" cuando el canal es el artista.
        if artist and title.lower().startswith(f"{artist.lower()} - "):
            title = title[len(artist) + 3 :]
        items.append(
            {
                "id": video_id,
                "title": title,
                "artist": artist.removesuffix(" - Topic"),
                "album": entry.get("album"),
                "duration": entry.get("duration"),
                "thumbnail": f"https://i.ytimg.com/vi/{video_id}/hqdefault.jpg",
            }
        )
    return {"items": items[:limit]}

class RateLimiter:
    def __init__(self, per_minute: int) -> None:
        self.per_minute = per_minute
        self.calls: dict[str, deque[float]] = defaultdict(deque)
        self.lock = threading.Lock()

    def allow(self, key: str) -> bool:
        with self.lock:
            calls = self.recent(key)
            if len(calls) >= self.per_minute:
                return False
            calls.append(time.monotonic())
            return True

    def exhausted(self, key: str) -> bool:
        """Como allow, pero solo pregunta: no cuenta como una llamada."""
        with self.lock:
            return len(self.recent(key)) >= self.per_minute

    def recent(self, key: str) -> deque[float]:
        now = time.monotonic()
        calls = self.calls[key]
        while calls and now - calls[0] > 60:
            calls.popleft()
        return calls


LIMITER = RateLimiter(RATE_LIMIT_PER_MINUTE)
FAILED_AUTH = RateLimiter(FAILED_AUTH_PER_MINUTE)


def parse_limit(raw: str) -> int | None:
    try:
        return max(1, min(MAX_LIMIT, int(raw)))
    except ValueError:
        return None


class Handler(BaseHTTPRequestHandler):
    server_version = "SonoraYtDlp/1"
    sys_version = ""
    timeout = CONNECTION_TIMEOUT_S

    def do_GET(self) -> None:  # noqa: N802 (nombre que exige http.server)
        client = self.client_address[0]
        # Antes de mirar el token, y también para el token correcto: si no, seguir probando seguiría revelando cuál es.
        if FAILED_AUTH.exhausted(client):
            self.reply(HTTPStatus.TOO_MANY_REQUESTS, {"error": "demasiados intentos"})
            return
        if not self.authorized():
            FAILED_AUTH.allow(client)
            self.reply(HTTPStatus.UNAUTHORIZED, {"error": "token inválido"})
            return
        if not LIMITER.allow(client):
            self.reply(HTTPStatus.TOO_MANY_REQUESTS, {"error": "demasiadas peticiones"})
            return
        url = urlparse(self.path)
        params = parse_qs(url.query)
        try:
            if url.path == "/v1/health":
                self.reply(HTTPStatus.OK, {"ok": True, "ytdlp": ytdlp_version()})
            elif url.path == "/v1/resolve":
                video_id = (params.get("id") or [""])[0]
                if not VIDEO_ID.fullmatch(video_id):
                    self.reply(HTTPStatus.BAD_REQUEST, {"error": "id inválido"})
                    return
                self.reply(HTTPStatus.OK, resolve(video_id))
            elif url.path == "/v1/search":
                query = (params.get("q") or [""])[0].strip()[:200]
                limit = parse_limit((params.get("limit") or ["20"])[0])
                if not query:
                    self.reply(HTTPStatus.BAD_REQUEST, {"error": "falta q"})
                    return
                if limit is None:
                    self.reply(HTTPStatus.BAD_REQUEST, {"error": "limit inválido"})
                    return
                self.reply(HTTPStatus.OK, search(query, limit))
            else:
                self.reply(HTTPStatus.NOT_FOUND, {"error": "no existe"})
        except subprocess.TimeoutExpired:
            self.reply(HTTPStatus.GATEWAY_TIMEOUT, {"error": "yt-dlp tardó demasiado"})
        except (RuntimeError, ValueError):
            self.reply(HTTPStatus.BAD_GATEWAY, {"error": "yt-dlp falló"})

    def authorized(self) -> bool:
        header = self.headers.get("Authorization", "")
        expected = f"Bearer {os.environ['SONORA_TOKEN']}"
        return hmac.compare_digest(header.encode(), expected.encode())

    def reply(self, status: HTTPStatus, body: dict) -> None:
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, fmt: str, *args) -> None:
        # Nunca se registran consultas ni URLs: solo ruta y estado.
        # Una conexión que se cierra sin haber pedido nada no tiene comando ni ruta.
        log.info("%s %s", getattr(self, "command", None), urlparse(getattr(self, "path", "")).path)


def ytdlp_version() -> str:
    result = subprocess.run([sys.executable, "-m", "yt_dlp", "--version"], capture_output=True, text=True, check=False)
    return result.stdout.strip() or "desconocida"


def auto_update() -> None:
    """yt-dlp sale seguido con arreglos para YouTube: se actualiza una vez al día."""
    while True:
        result = subprocess.run(
            [sys.executable, "-m", "pip", "install", "--quiet", "--upgrade", "yt-dlp"],
            capture_output=True,
            text=True,
            check=False,
        )
        log.info("Actualización de yt-dlp: %s (versión %s)", "ok" if result.returncode == 0 else "falló", ytdlp_version())
        time.sleep(UPDATE_EVERY_S)


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    token()
    if os.environ.get("SONORA_AUTO_UPDATE", "1") == "1":
        threading.Thread(target=auto_update, daemon=True).start()
    server = ThreadingHTTPServer((HOST, PORT), Handler)
    log.info("Sonora yt-dlp escuchando en http://%s:%d (publícalo con `tailscale serve`)", HOST, PORT)
    server.serve_forever()


if __name__ == "__main__":
    main()
