# Obsidian — Better Together · UI Asset Kit v1.0

Assets PNG separados para integrar en la interfaz Android del launcher, recreados a partir de la captura y las dos guías visuales suministradas. No son botones funcionales hasta conectarlos a la lógica real del launcher.

## Carpetas
- `01_branding` logotipo, wordmark y emblema.
- `02_backgrounds` arte de portada, fondo y decoración independiente.
- `03_buttons` botones reutilizables en cuatro estados (sin palabras incrustadas).
- `04_cards` tarjetas, panel, modal y toast (sin textos).
- `05_navigation` barra y fondos de pestañas.
- `06_icons` iconos PNG individuales normal/activo.
- `07_controls` controles genéricos, separadores e indicadores.
- `08_animation_reference` secuencias de frames de estados como referencia; se recomienda animación nativa.
- `09_references` imágenes de referencia completas (NO usar como botones).

## Integración
Los assets PNG son independientes; coloca contenido y etiquetas como elementos nativos accesibles. Las medidas originales vienen en `manifest.json`. Para redimensionar botones/paneles, usar 9-slice indicado en cada recurso para evitar estirar bordes. Si la UI es Jetpack Compose preferir reproducción procedural de componentes con tokens de diseño para elementos que deben escalar. En cualquier caso, preservar funcionalidades, controles reales y buen rendimiento.

## Matiz importante
El arte de referencia fue entregado como imagen aplanada, sin elementos fuente editables. El fondo de la ilustración se extrae de esa imagen; botones, controles e iconos se reconstruyeron como recursos reutilizables basados en la guía, no son recortes idénticos pixel-a-pixel de un archivo de diseño original.

## Scripts y tokens
`design_tokens.json` contiene colores y duraciones sugeridas; `manifest.json` enumera dimensiones y áreas seguras para 9-slice. `PROMPT_PARA_WORK.md` es el brief listo para Work.
