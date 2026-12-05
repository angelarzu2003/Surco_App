# Catálogo FLAC propio

Servidor mínimo para archivos FLAC que controlas. Sirve rutas directas, por lo que Surco conserva su descarga reanudable y valida la firma `fLaC` antes de guardar el archivo.

Si `ownedFlacCatalogUrl` queda vacío, Surco usa el buscador FLAC integrado en lugar de este servicio.

1. Copia `catalog.example.json` como `catalog.json`.
2. Crea `media/` junto a `service.py` y coloca allí los FLAC indicados por cada campo `file`.
3. Ejecuta `python service.py --root .`.
4. En producción publícalo solo por HTTPS y escribe su URL en `secrets.properties` de la app:

```properties
ownedFlacCatalogUrl=https://catalogo.tu-dominio.example
```

La API es:

- `GET /health`
- `GET /v1/search?q=<texto>&limit=<1..30>`
- `GET /v1/resolve?id=<id>`
- `GET /media/<archivo>.flac`

`resolve` devuelve exclusivamente una ruta relativa dentro de `media/`; la app no acepta URL externas para esta fuente.
