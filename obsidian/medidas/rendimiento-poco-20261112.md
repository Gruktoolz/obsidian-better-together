# Rendimiento en el POCO (Mali-G720, pantalla 120 Hz, 2026-11-12, `medir_fps.py`, mundo «Mundo nuevo» asentado)
| Escena | Distancia | FPS medio | p50 | p99 | 1 % bajo | Dentro de 60 FPS | GPU | CPU |
|---|---|---|---|---|---|---|---|---|
| quieto | 12 | 93–95 | 10,3–10,5 ms | 16,2 ms | 61,6 FPS | 100 % | 9,4 ms | 3,5 ms |
| vuelo 14 b/s | 12 | 94–101 | 9,3–10,3 ms | 16,0–16,9 ms | 59–62 FPS | 99–100 % | 7,5–8,8 ms | 3,2–3,4 ms |
| quieto | 24 | 74,5 | 13,3 ms | 18,9 ms | 53 FPS | 99 % | 12,4 ms | 4,6 ms |
| vuelo 14 b/s | 24 | 79,8 | 11,5 ms | 25,3 ms | 39,6 FPS | 93 % | 11,0 ms | 4,9 ms |

Conclusión: con la distancia por defecto (12) el teléfono sostiene >90 FPS y el 99–100 % de los fotogramas dentro de 60 FPS; con 24 baja a ~75–80 FPS y aparecen caídas al volar (p99 25 ms). Los controles y el chat no aparecen en la medición (CPU 3–5 ms). Un primer intento con vuelo de 30 s agotó el tiempo de la herramienta una vez y no se repitió (dos repeticiones sin problema); línea base guardada: `fps-poco-rd24-20261112.json`.
