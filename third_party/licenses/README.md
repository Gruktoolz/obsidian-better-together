# Licencias de terceros

Piezas de terceros que Obsidian incluye, para qué sirven y bajo qué licencia. Todos los textos
están en esta carpeta, que también va dentro del APK (`assets/third_party_licenses/`).

Los archivos de Minecraft (jar, bibliotecas, assets) **no** están incluidos: el teléfono los
descarga de los servidores de Mojang, como el lanzador oficial.

## Motor Java (Minecraft Java 1.8.9)

| Pieza | Para qué | Titular | Licencia | Texto |
|---|---|---|---|---|
| Zalith Launcher 2 (puente JNI `com.movtery.zalithlauncher.bridge.*`, `com.oracle.dalvik.VMLauncher`, `org.lwjgl.glfw.CallbackBridge`; bibliotecas nativas `libpojavexec`, `libpojavexec_awt`, `libexithook`, `liblinkerhook`, `libdriver_helper`, `libcutils`, `libjsound`, `libawt_headless`, `libawt_xawt`; LWJGL 3.3.3 empaquetado; `log4j-1.7.xml`) | Arrancar Java dentro de la app, la ventana del juego, la entrada y la salida de la JVM | © 2025-2026 MovTery y colaboradores | GPL-3.0-or-later | [ZalithLauncher2-GPL-3.0.txt](ZalithLauncher2-GPL-3.0.txt) |
| PojavLauncher (origen del puente nativo y de `CallbackBridge`) | Lo mismo: Zalith lo hereda de PojavLauncher | © PojavLauncherTeam | LGPL-3.0 | [PojavLauncher-LGPL-3.0.txt](PojavLauncher-LGPL-3.0.txt) |
| OpenJDK 8 para Android (`jre-8`), `libunpack200` | La máquina virtual Java que ejecuta Minecraft | © Oracle y colaboradores de OpenJDK | GPL-2.0 con *Classpath Exception* | [OpenJDK-GPL-2.0.txt](OpenJDK-GPL-2.0.txt), [OpenJDK-Classpath-Exception.txt](OpenJDK-Classpath-Exception.txt), [OpenJDK-THIRD_PARTY_README.txt](OpenJDK-THIRD_PARTY_README.txt) |
| Caciocavallo (`caciocavallo/*.jar`) | AWT sin escritorio para Java 8 | © colaboradores de Caciocavallo | GPL-2.0 con *Classpath Exception* | [OpenJDK-GPL-2.0.txt](OpenJDK-GPL-2.0.txt), [OpenJDK-Classpath-Exception.txt](OpenJDK-Classpath-Exception.txt) |
| LWJGL 3.3.3 y su capa LWJGL 2 (`lwjgl-lwjglx.jar`), `liblwjgl*.so` | La API de gráficos, entrada y sonido que usa Minecraft | © 2012-present Lightweight Java Game Library | BSD-3-Clause | [LWJGL-BSD-3-Clause.txt](LWJGL-BSD-3-Clause.txt) |
| gl4es (`libgl4es_114.so`) | Traduce el OpenGL 2.1 de la 1.8.9 a OpenGL ES del teléfono | © 2016-2018 Sebastien Chevalier; © 2013-2016 Ryan Hileman | MIT | [gl4es-MIT.txt](gl4es-MIT.txt) |
| OpenAL Soft (`libopenal.so`) | El sonido del juego | © colaboradores de OpenAL Soft | LGPL-2.1 | [OpenAL-Soft-LGPL-2.1.txt](OpenAL-Soft-LGPL-2.1.txt) |
| Oboe (dentro de `libopenal.so`) | Salida de audio por AAudio | © The Android Open Source Project | Apache-2.0 | [Apache-2.0.txt](Apache-2.0.txt) |
| ByteHook (`libbytehook.so`, `com.bytedance:bytehook`) | Engancha la salida de la JVM para cerrar el juego limpio | © 2020-2024 ByteDance, Inc. | MIT | [ByteHook-MIT.txt](ByteHook-MIT.txt) |
| JNA (`libjnidispatch.so`) | Llamadas nativas que hacen algunas bibliotecas de Minecraft | © Timothy Wall y colaboradores | Apache-2.0 (o LGPL-2.1) | [Apache-2.0.txt](Apache-2.0.txt) |
| FreeType (`libfreetype.so`) | Fuentes para Java y LWJGL | © 1996-2002, 2006 David Turner, Robert Wilhelm y Werner Lemberg | FreeType License (FTL) | [FreeType-FTL.txt](FreeType-FTL.txt) |
| LLVM libc++ (`libc++_shared.so`) | Biblioteca estándar de C++ que usan las piezas nativas | © LLVM Project | Apache-2.0 con *LLVM Exceptions* | [LLVM-libc++-Apache-2.0-with-LLVM-Exceptions.txt](LLVM-libc++-Apache-2.0-with-LLVM-Exceptions.txt) |

Al incluir código GPL-3.0 de Zalith Launcher 2, el APK que lo contiene se distribuye bajo las
condiciones de la GPL-3.0: quien reciba el APK tiene derecho al código fuente correspondiente.

## Dónde está cada pieza

- Clases Java/Kotlin copiadas (con su cabecera de licencia): `android-launcher/app/src/main/java/`.
- Binarios: los prepara `tools/prepare_java_engine.sh` desde un checkout de
  [ZalithLauncher2](https://github.com/ZalithLauncher/ZalithLauncher2) y su APK compilado; viven en
  `.local/android/java-engine/`, fuera de git.
