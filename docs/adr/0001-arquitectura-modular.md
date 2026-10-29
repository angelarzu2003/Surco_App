# ADR 0001 — Arquitectura modular en capas

**Estado:** aceptada · 2026-10-23

## Contexto
El plan pide arquitectura limpia (UI → dominio → datos) y módulos Gradle independientes.

## Decisión
- Se agrega `:core:domain` (no estaba en la lista del plan) para que el dominio realmente no dependa de nada externo: modelos, interfaces de repositorios y `PlaybackController` viven ahí.
- Las funcionalidades (`:feature:*`) solo dependen de `:core:domain` y `:core:ui`. Las acciones que cruzan pantallas (menú ⋮, "Guardar en lista", snackbar con Deshacer) se exponen como `TrackActions` y `Messenger` en `:core:ui`, y las implementa `:app`.
- Configuración común en plugins de convención (`build-logic`); todas las versiones en `libs.versions.toml`.
- Inyección con Hilt; los números de comportamiento en clases de configuración tipadas (`LibraryConfig`, `PlaybackConfig`).

## Consecuencias
Quitar o agregar una funcionalidad no rompe las demás. El costo es algo más de código de enlace en `:app`.
