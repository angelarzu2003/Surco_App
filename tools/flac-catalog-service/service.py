"""Catálogo FLAC autohospedado para Surco.

Solo sirve archivos locales que administra el dueño. No consulta catálogos externos ni convierte audio.
Ejecutar: `python service.py --root . --host 127.0.0.1 --port 8787`.
"""

from __future__ import annotations

import argparse
import json
import mimetypes
import re
from dataclasses import dataclass
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, quote, urlparse

MAX_LIMIT = 30
SAFE_ID = re.compile(r"[A-Za-z0-9_-]{1,120}")


@dataclass(frozen=True)
class Track:
    id: str
    title: str
    artist: str
    album: str
    duration_ms: int
    file: str
    artwork_url: str | None = None
    genre: str | None = None


class Catalog:
    def __init__(self, root: Path) -> None:
        self.root = root.resolve()
        self.media = (self.root / "media").resolve()

    def tracks(self) -> list[Track]:
        raw = json.loads((self.root / "catalog.json").read_text(encoding="utf-8"))
        entries = raw.get("items", [])
        if not isinstance(entries, list):
            raise ValueError("catalog.json: items debe ser una lista")
        return [self._track(item) for item in entries if isinstance(item, dict)]

    def _track(self, item: dict) -> Track:
        track = Track(
            id=str(item.get("id", "")),
            title=str(item.get("title", "")),
            artist=str(item.get("artist", "")),
            album=str(item.get("album", "")),
            duration_ms=int(item.get("durationMs", 0)),
            file=str(item.get("file", "")),
            artwork_url=item.get("artworkUrl"),
            genre=item.get("genre"),
        )
        if not SAFE_ID.fullmatch(track.id) or not track.title or not track.artist or not track.file.endswith(".flac"):
            raise ValueError(f"entrada inválida: {track.id!r}")
        self.file_for(track)
        return track

    def file_for(self, track: Track) -> Path:
        path = (self.media / track.file).resolve()
        if self.media not in path.parents or not path.is_file():
            raise ValueError(f"archivo fuera del catálogo o inexistente: {track.file}")
        if path.read_bytes()[:4] != b"fLaC":
            raise ValueError(f"no es un FLAC válido: {track.file}")
        return path


class Handler(BaseHTTPRequestHandler):
    server_version = "SurcoFlacCatalog/1"
    catalog: Catalog

    def do_GET(self) -> None:  # noqa: N802
        parsed = urlparse(self.path)
        try:
            if parsed.path == "/health":
                self.reply(HTTPStatus.OK, {"ok": True})
            elif parsed.path == "/v1/search":
                self.search(parse_qs(parsed.query))
            elif parsed.path == "/v1/resolve":
                self.resolve(parse_qs(parsed.query))
            elif parsed.path.startswith("/media/"):
                self.media(parsed.path.removeprefix("/media/"))
            else:
                self.reply(HTTPStatus.NOT_FOUND, {"error": "no existe"})
        except (OSError, ValueError, json.JSONDecodeError) as error:
            self.reply(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": str(error)[:160]})

    def search(self, params: dict[str, list[str]]) -> None:
        query = (params.get("q") or [""])[0].strip().lower()
        limit = min(MAX_LIMIT, max(1, int((params.get("limit") or ["20"])[0])))
        if not query:
            self.reply(HTTPStatus.BAD_REQUEST, {"error": "falta q"})
            return
        words = [word for word in query.split() if word]
        found = [track for track in self.catalog.tracks() if all(word in f"{track.title} {track.artist} {track.album}".lower() for word in words)]
        self.reply(HTTPStatus.OK, {"items": [self.item(track) for track in found[:limit]]})

    def resolve(self, params: dict[str, list[str]]) -> None:
        wanted = (params.get("id") or [""])[0]
        track = next((item for item in self.catalog.tracks() if item.id == wanted), None)
        if track is None:
            self.reply(HTTPStatus.NOT_FOUND, {"error": "no existe"})
            return
        file = self.catalog.file_for(track)
        rate, depth = flac_streaminfo(file.read_bytes()[:42])
        self.reply(HTTPStatus.OK, {"path": f"media/{quote(track.file)}", "sampleRateHz": rate, "bitDepth": depth, "sizeBytes": file.stat().st_size})

    def media(self, encoded: str) -> None:
        name = Path(encoded).name
        file = (self.catalog.media / name).resolve()
        if self.catalog.media not in file.parents or not file.is_file():
            self.reply(HTTPStatus.NOT_FOUND, {"error": "no existe"})
            return
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "audio/flac")
        self.send_header("Content-Length", str(file.stat().st_size))
        self.send_header("Accept-Ranges", "bytes")
        self.end_headers()
        with file.open("rb") as source:
            while chunk := source.read(1024 * 1024):
                self.wfile.write(chunk)

    @staticmethod
    def item(track: Track) -> dict:
        return {"id": track.id, "title": track.title, "artist": track.artist, "album": track.album, "durationMs": track.duration_ms, "artworkUrl": track.artwork_url, "genre": track.genre}

    def reply(self, status: HTTPStatus, body: dict) -> None:
        data = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, fmt: str, *args) -> None:
        return


def flac_streaminfo(head: bytes) -> tuple[int, int]:
    if len(head) < 18 or head[:4] != b"fLaC":
        raise ValueError("el archivo no empieza con fLaC")
    value = int.from_bytes(head[18:26], "big")
    return (value >> 44) & 0xFFFFF, ((value >> 36) & 0x1F) + 1


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, default=Path(__file__).parent)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8787)
    args = parser.parse_args()
    Handler.catalog = Catalog(args.root)
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"Catálogo FLAC en http://{args.host}:{args.port}")
    server.serve_forever()


if __name__ == "__main__":
    main()
