# Panel de inicio: composición de referencia

Referencia: [reference-composition.png](reference-composition.png) (1870 × 841, relación ~2.22:1).

Esta imagen define **composición, profundidad y atmósfera**. No es una captura de la app: el personaje, las ruinas y el portal son ejemplos de la escena, no contenido que haya que copiar tal cual.

## 1. Lectura general

- Una escena única con **un punto focal central**: la figura oscura de pie en la hierba, ligeramente a la izquierda del centro (≈ 45 % del ancho).
- El sol está detrás de la figura, a la izquierda del centro, y crea un **contraluz** que separa la silueta del fondo.
- Todo el encuadre se lee de un vistazo: cielo amplio arriba, hierba y figura abajo, obsidiante medio.
- Paleta dominante: **morados y violetas** en el cielo y la niebla lejana, **naranja cálido** en el sol, **verdes saturados** en el primer plano.

## 2. Capas de profundidad (de atrás hacia delante)

| Capa | Contenido | Función |
|------|-----------|---------|
| 0 | Cielo degradado: morado arriba, naranja junto al sol | Fondo atmosférico, no se mueve (o casi nada) |
| 1 | Nubes en bloques, pálidas y bajas | Movimiento lento, muy suave |
| 2 | Montañas nevadas, cascada | Parallax lento; la nieve es el pico de luz |
| 3 | Islas flotantes y portal morado | Elemento secundario a la derecha del centro |
| 4 | Ruinas de columnas, árboles lejanos, niebla | Capa de niebla que separa planos |
| 5 | Figura central, suelo de hierba | Plano principal, siempre nítido |
| 6 | Árboles enmarcando a izquierda y derecha, piedra y flores en primer plano | Marco visual; los bordes se salen del encuadre |

Regla de profundidad: **cuanto más lejos, más azul-morado y menos contraste**. Las capas cercanas son las más saturadas y oscuras.

## 3. Composición

- **Marco:** un tronco y copa a la izquierda y una copa a la derecha cierran la escena. Los bordes del encuadre están ocupados, no vacíos.
- **Línea de obsidiante:** a la altura de la mitad inferior de la figura, no en el centro exacto.
- **Equilibrio:** a la izquierda, ruinas y árbol grande; a la derecha, montaña y portal. Pesos parecidos.
- **Primer plano:** bloques de piedra y flores en las esquinas inferiores. Dan escala y encuadran sin tapar el centro.
- **Zona libre:** el cielo superior queda despejado; cualquier texto o botón de la app debe caer ahí o en un panel lateral, nunca sobre la figura.

## 4. Iluminación y atmósfera

- Luz de atardecer: sol bajo, sombra larga de la figura hacia la cámara.
- Niebla en las capas medias que suaviza los colores lejanos.
- Brillo suave alrededor del sol (bloom leve), no halo fuerte.
- Sin ruido, sin viñeta fuerte, sin efectos visibles de cristal o vidrio.

## 5. Para llegar a esta composición en el launcher

Lista de comprobación, en orden:

1. **Fondo:** una imagen o render base de cielo con el degradado morado-naranja, en una sola capa.
2. **Parallax:** 3 capas máximo (cielo, montañas y ruinas, marco). Desplazamiento lento y proporcional al movimiento del puntero o al tiempo; nada de rotaciones.
3. **Foco:** el elemento principal va en el centro-izquierda, con el contraste más alto de la pantalla.
4. **Marco:** árboles o piedra en las esquinas, sin llegar al centro.
5. **Niebla:** una capa semitransparente entre el fondo lejano y el medio.
6. **Un solo efecto destacado:** el portal o la cascada, no los dos a la vez.
7. **Tokens:** colores de cielo, niebla y hierba definidos como tokens (no valores sueltos), con su versión de modo claro/oscuro si aplica.

## 6. Qué no copiar

- Los bloques concretos (figura, ruinas, portal) como contenido fijo: son escena de referencia.
- Las nubes y la cascada animadas a la vez que el resto: elige uno.
- Textos sobre la figura o sobre el portal.

## 7. Comparación con la app actual

Captura: [current-app.png](current-app.png). Mockup: https://claude.ai/artifact/4SaYjfHTiZk6znGUmT2X7c

| # | Problema actual | Cambio propuesto |
|---|-----------------|------------------|
| 1 | Barra superior negra y opaca | Sin barra: degradado oscuro de arriba hacia transparente; navegación en una píldora translúcida |
| 2 | Personaje iluminado de frente, sin sombra | Contraluz: borde claro del lado del sol, cara oscurecida, sombra larga en la hierba |
| 3 | Nombre tapa los pies | Etiqueta pequeña sobre la cabeza |
| 4 | Botón JUGAR verde plano enorme | Botón en un panel translúcido morado; verde más contenido con relieve inferior (estilo bloque) |
| 5 | Versión y skin sueltos | Agrupados encima del botón JUGAR, en el mismo panel |
| 6 | "Optimizar" ilegible sobre hierba | Dentro del panel, texto claro sobre fondo oscuro |
| 7 | Fondo plano, sin profundidad | Degradado oscuro inferior + niebla en capas medias; texto de bienvenida abajo a la izquierda |

Tokens propuestos: fondo de panel `rgba(22,12,44,0.62)`, borde `rgba(255,255,255,0.14)`, texto `#f3eefc`, texto secundario `#d9c8ff`, acento morado `#8b5cf6`, acción `#5fd36a`. Tipografía: Pixelify Sans para títulos y JUGAR, Inter para el resto (a validar contra la fuente que ya usa la app).

## 8. Assets

- **No reutilizar texturas ni modelos de Mojang** en el repo (la regla de `check_public_tree.py` los rechaza). El personaje se renderiza en tiempo real con la skin del jugador, como ahora.
- **Fondo por capas generado con ChatGPT (imagen)**: pedir cada capa por separado, misma escena, mismo encuadre 2.22:1, PNG con transparencia salvo el cielo. Prompt base:

  > Escena de atardecer estilo voxel, paleta morada y naranja, sol bajo a la izquierda del centro, encuadre panorámico 2.22:1. Genera SOLO la capa [CIELO / MONTAÑAS LEJANAS CON NIEBLA / CAPA MEDIA: ruinas, islas, portal / MARCO: árboles izquierda y derecha, piedras y flores abajo] con fondo transparente, sin personajes, sin texto, mismo punto de vista que las demás capas.

  Las 4 capas alimentan el parallax (cielo fijo, montañas lentas, capa media, marco rápido). El hueco central queda libre para el personaje.

## 9. Pendiente

- Confirmar el mockup o pedir cambios.
- Decidir si el personaje lleva contraluz por shader o por una capa de luz pintada.
- Implementar en `android-launcher` y comparar la captura del POCO con el mockup.
