package dev.obsidianreborn.controles

import java.util.Locale

/**
 * Textos en español e inglés. El prototipo y el editor del lanzador escriben el texto en español en el código; todo pasa por `Text` (Texto.kt) o por
 * `texto` (Dibujo.kt), que llaman a [t]. En español no cambia nada; en cualquier otro idioma se busca el texto en [EN] y, si lleva números o nombres
 * ($x, ${x}), por su forma. Un texto que no está aquí se ve en español (nunca vacío ni roto).
 */
object Traduccion {
    /** Se puede forzar (el lanzador lo fija con su idioma); por defecto, el idioma del sistema. */
    @Volatile var espanol: Boolean = Locale.getDefault().language == "es"

    fun t(s: String): String {
        if (espanol || s.isEmpty()) return s
        EN[s]?.let { return it }
        val limpio = s.trim()
        if (limpio != s) EN[limpio]?.let { return s.replace(limpio, it) }
        for ((re, plantilla) in PATRONES) {
            val m = re.matchEntire(s) ?: continue
            var out = plantilla
            for (i in 1 until m.groupValues.size) out = out.replace("{$i}", t(m.groupValues[i]))
            return out
        }
        // «Texto: valor» y «Texto ...»: se traduce la parte conocida
        val d = s.indexOf(": ")
        if (d > 0) EN[s.substring(0, d)]?.let { return it + s.substring(d) }
        return s
    }

    /** Combinaciones de teclas/botones («Mayús+LB · RT»): traduce cada pieza, no la cadena entera. */
    fun tClave(s: String): String = s.split(" · ").joinToString(" · ") { parte ->
        parte.split("+").joinToString("+") { t(it) }
    }

    private val PATRONES: List<Pair<Regex, String>> = listOf(
        Regex("Hotbar (\\d+)") to "Hotbar {1}",
        Regex("Ranura (\\d+)") to "Slot {1}",
        Regex("Hay (\\d+) perfiles, que es el máximo\\. Borra uno tuyo para crear otro\\.") to "There are {1} profiles, the maximum. Delete one of yours to create another.",
        Regex("Creado desde (.+)") to "Created from {1}",
        Regex("Opción (\\d+) de (\\d+) de la rueda") to "Wheel option {1} of {2}",
        Regex("Guardando en \"(.+)\": toca un objeto de tu barra") to "Saving to \"{1}\": tap an item of your bar",
        Regex("\"(.+)\" recupera los controles con los que vino\\. Tus cambios se pierden\\.") to "\"{1}\" gets its original controls back. Your changes are lost.",
        Regex("\"(.+)\" se borra para siempre\\. No se puede deshacer\\.") to "\"{1}\" is deleted for good. This cannot be undone.",
        Regex("Icono: (.+)") to "Icon: {1}",
        Regex(" · (\\d+) controles") to " · {1} controls",
        Regex("(.+) controles") to "{1} controls",
        Regex("Perfil: (.+)") to "Profile: {1}",
        Regex("perfil (.+)") to "profile {1}",
        Regex("Mensaje: (.*)") to "Message: {1}",
    )

    private val EN: Map<String, String> = mapOf(
        // teclas y nombres de acciones
        "Espacio" to "Space", "Esp" to "Space", "Tabulador" to "Tab", "Intro" to "Enter", "Escape" to "Escape", "Esc" to "Esc", "Mayúsculas" to "Shift",
        "Control" to "Control", "Borrar atrás" to "Backspace", "Borrar" to "Delete", "Suprimir" to "Delete", "Supr" to "Del", "Flecha arriba" to "Up arrow",
        "Flecha abajo" to "Down arrow", "Flecha izquierda" to "Left arrow", "Flecha derecha" to "Right arrow", "Inicio" to "Home", "Fin" to "End",
        "Re Pág" to "Page Up", "Av Pág" to "Page Down", "Acento grave" to "Backtick", "Bloq Mayús" to "Caps Lock", "Bloq" to "Lock",
        "Barra invertida" to "Backslash", "Apóstrofo" to "Apostrophe", "Mayúsculas der." to "Right Shift", "Alt der." to "Right Alt", "Control der." to "Right Control",
        "Coma" to "Comma", "Punto" to "Period", "Barra /" to "Slash /", "Punto y coma" to "Semicolon", "Guion" to "Minus", "Igual" to "Equals",
        "Adelante" to "Forward", "Atrás" to "Back", "Izquierda" to "Left", "Derecha" to "Right", "Saltar" to "Jump", "Agacharse" to "Sneak", "Agachar" to "Sneak",
        "Correr" to "Sprint", "Atacar / romper" to "Attack / break", "Atacar" to "Attack", "Usar / colocar" to "Use / place", "Usar" to "Use",
        "Elegir bloque (clic de rueda)" to "Pick block (middle click)", "Bloque" to "Block", "Inventario" to "Inventory", "Inv" to "Inv",
        "Soltar objeto" to "Drop item", "Soltar" to "Drop", "Chat" to "Chat", "Comando (/)" to "Command (/)", "Depuración F3" to "Debug F3",
        "Cambiar cámara (F5)" to "Change camera (F5)", "Cámara" to "Camera", "Ocultar HUD (F1)" to "Hide HUD (F1)", "Pausa" to "Pause",
        // dibujo
        "Objeto" to "Item", "una vez" to "one time", "Modo" to "Mode", "Una vez" to "One time", "ZONA DE CÁMARA" to "CAMERA AREA",
        "correr sin sujetar" to "run lock", "Correr sin sujetar" to "Run lock", "Arrastra la perilla" to "Drag the knob", "arriba o abajo" to "up or down",
        "Cancelar" to "Cancel", "Desliza" to "Slide", "Rueda" to "Wheel", "la rueda" to "the wheel", "Toca una casilla de una rueda para colocarlo" to "Tap a slot of a wheel to place it",
        "flotante" to "floating",
        // perfiles
        "Elige un icono" to "Choose an icon", "Ninguno" to "None", "En el juego" to "In the game", "En el inventario" to "In the inventory", "Nombre" to "Name",
        "Al tocar" to "On touch", "EN USO" to "IN USE", "De fábrica, cambiado" to "Default, changed", "De fábrica" to "Default", "Creado por ti" to "Made by you",
        "Copiar HUD" to "Copy HUD", "Pegar código" to "Paste code", "Pegar código de HUD" to "Paste HUD code", "Revisar" to "Review", "Importar HUD" to "Import HUD", "Importar" to "Import",
        "Este HUD manda al chat, al tocar sus botones:" to "This HUD sends to the chat when you tap its buttons:", "Los comandos empiezan con «/». Impórtalo solo si confías en quien te lo pasó." to "Commands start with \"/\". Import it only if you trust whoever sent it.",
        "Mis perfiles" to "My profiles", "Cada perfil es una forma de jugar con los dedos. El que dice EN USO es el que verás en el juego." to "Each profile is a way to play with your fingers. The one marked IN USE is what you will see in the game.",
        "Mi perfil" to "My profile", "+ Perfil nuevo" to "+ New profile", "Probar" to "Try", "Editar" to "Edit", "Es el perfil en uso" to "This is the profile in use",
        "Usar en el juego" to "Use in the game", "Cambiar nombre" to "Rename", "Borrar perfil" to "Delete profile", "Volver al original" to "Back to the original",
        "Es de fábrica: puedes editarlo y siempre podrás volver al original." to "This one ships with the game: you can edit it and always go back to the original.",
        "Perfil nuevo" to "New profile", "Por ejemplo: Mi PvP" to "For example: My PvP", "Ya tienes un perfil con ese nombre." to "You already have a profile with that name.",
        "Empezar con los controles de" to "Start with the controls of", "En blanco" to "Blank", "Perfil en blanco: solo el joystick" to "Blank profile: only the joystick",
        // entrada física (editor con mando y teclado)
        "Seleccionar" to "Select", "Mover" to "Move", "Mayús" to "Shift", "Más rápido" to "Faster",
        "Tamaño" to "Size", "Opciones" to "Options", "Deshacer" to "Undo", "Salir" to "Exit",
        "Tab · LB/RB" to "Tab · LB/RB", "Flechas · Cruceta" to "Arrows · D-pad", "Flechas · WASD" to "Arrows · WASD",
        "Joystick · Cruceta" to "Joystick · D-pad", "Mover con teclado" to "Move with keyboard", "Mover con mando" to "Move with gamepad",
        "+/− · LT/RT" to "+/− · LT/RT", "Enter · A" to "Enter · A",
        "Ctrl+Z · Y" to "Ctrl+Z · Y", "Esc · B" to "Esc · B", "Mayús: más rápido" to "Shift: faster",
        "Botones" to "Buttons", "Botones físicos" to "Physical buttons", "Pulsa Capturar y luego la tecla o el botón que quieras usar. Mover sigue siendo con flechas, cruceta o stick." to "Press Capture, then the key or button you want. Moving is still arrows, D-pad or stick.",
        "Mando" to "Gamepad", "Teclado" to "Keyboard", "Ratón" to "Mouse", "Solo táctil" to "Touch only",
        "Movimiento (siempre disponible)" to "Movement (always available)", "Asignaciones" to "Assignments",
        "Capturar" to "Capture", "Pulsa..." to "Press...", "Listo" to "Done", "Restablecer" to "Reset",
        "Siguiente control" to "Next control", "Control anterior" to "Previous control", "Opciones del control" to "Control options", "Deshacer" to "Undo",
        "Aumentar tamaño" to "Increase size", "Reducir tamaño" to "Decrease size", "Salir" to "Exit",
        "Izquierda" to "Left", "Derecha" to "Right", "Arriba" to "Up", "Abajo" to "Down", "Ninguna" to "None",
        "Crear" to "Create", "Nombre del perfil" to "Profile name", "Guardar" to "Save", "¿Volver al original?" to "Go back to the original?", "¿Borrar este perfil?" to "Delete this profile?",
        "Tirar 1" to "Drop 1", "Viendo: inventario" to "Viewing: inventory", "Viendo: juego" to "Viewing: game",
        "REGISTRO (no se envía al juego)" to "LOG (not sent to the game)", "Añadir" to "Add", "¿Qué quieres añadir?" to "What do you want to add?",
        "Tecla" to "Key", "Gestos" to "Swipe", "Mensajes" to "Messages",
        "9 casillas con mensajes o comandos que se mandan al chat sin abrirlo." to "9 slots with messages or commands sent to the chat without opening it.",
        "Un botón para cualquier tecla." to "A button for any key.", "Un toque y cuatro deslizamientos, cada uno con su acción." to "One tap and four swipes, each with its own action.",
        "Avanzado" to "Advanced", "Elegir" to "Choose", "de juego" to "of the game", "Ratón" to "Mouse", "Flechas" to "Arrows",
        "Buscar: saltar, F3, inventario..." to "Search: jump, F3, inventory...", "Toca hasta 3 teclas: se pulsan a la vez." to "Tap up to 3 keys: they are pressed together.",
        "Se pulsan juntas:" to "Pressed together:", "Listo" to "Done", "Una sola" to "Just one", "Combinar teclas" to "Combine keys", "Ninguna" to "None",
        "No hay resultados. Prueba con otra palabra." to "No results. Try another word.", "Equipar un objeto" to "Equip an item", "Mensaje o comando" to "Message or command",
        "¿Volver al inventario original?" to "Go back to the original inventory?", "¿Volver al diseño original?" to "Go back to the original layout?",
        "Se pierden tus cambios del inventario, que es el mismo en todos los perfiles." to "You lose your inventory changes, which are the same in every profile.",
        "Se pierden tus cambios de este perfil." to "You lose your changes to this profile.", "Restablecer" to "Reset",
        "Tienes cambios sin guardar" to "You have unsaved changes", "¿Qué quieres hacer?" to "What do you want to do?", "Guardar y salir" to "Save and exit",
        "Salir sin guardar" to "Exit without saving", "Seguir editando" to "Keep editing", "MODO EDICIÓN" to "EDIT MODE",
        "  ·  el inventario es el mismo en todos los perfiles" to "  ·  the inventory is the same in every profile", "  ·  pellizca para cambiar el tamaño" to "  ·  pinch to resize",
        "  ● sin guardar" to "  ● unsaved", "● sin guardar" to "● unsaved", "Deshacer" to "Undo", "Guardado" to "Saved",
        "Toca un control de la pantalla para editarlo." to "Tap a control on the screen to edit it.", "+ Añadir un control" to "+ Add a control",
        "Toca un control de la pantalla para editarlo. Arrástralo para moverlo." to "Tap a control on the screen to edit it. Drag it to move it.",
        "< Volver a la rueda" to "< Back to the wheel", "Al elegirla" to "When chosen", "hola, GG o /lobby" to "hi, GG or /lobby", "Sin nombre" to "No name",
        "Muestra el objeto de esa ranura de tu barra: lo pone el jugador, no se elige textura." to "Shows the item of that slot of your bar: the player decides it, no texture is chosen.",
        "Elige el objeto que se equipará al soltar sobre esta opción." to "Choose the item that will be equipped when you release on this option.",
        "Antes" to "Before", "Después" to "After", "Quitar esta opción" to "Remove this option", "La rueda necesita al menos 2 opciones." to "The wheel needs at least 2 options.",
        "+ Añadir" to "+ Add", "Zona" to "Area", "Aspecto" to "Look", "Qué hace" to "What it does", "Cómo se ve" to "How it looks", "Muestra la ranura" to "Shows the slot",
        "Enseña el objeto que lleves en esa ranura. Al tocarlo lo eliges." to "Shows the item you carry in that slot. Tap it to choose.",
        "Elige qué hace tocar una casilla. Es el mismo para todos tus perfiles." to "Choose what tapping a slot does. It is the same for all your profiles.",
        "Espejo de la hotbar del juego: no se duplica, pero puedes borrarla y volver a añadirla." to "A mirror of the game's hotbar: it cannot be duplicated, but you can delete it and add it back.",
        "En vertical" to "Vertical", "En horizontal" to "Horizontal", "Cómo se pone en pantalla." to "How it sits on the screen.", "Por ahora muestra objetos de ejemplo." to "For now it shows sample items.",
        "Se activa con" to "Activated by", "Un toque" to "One tap", "Mantener" to "Hold", "Interruptor" to "Switch", "Doble" to "Double",
        "Oculta todos los controles menos este." to "Hides every control except this one.", "Funciona mientras mantienes el dedo encima." to "Works while you keep your finger on it.",
        "Un toque lo enciende y otro lo apaga." to "One tap turns it on and another turns it off.", "Tócalo dos veces seguidas." to "Tap it twice in a row.", "Funciona en cuanto lo tocas." to "Works as soon as you touch it.",
        "Toca para una acción. Desliza arriba, abajo, a un lado o al otro para otras." to "Tap for an action. Swipe up, down, left or right for others.",
        "Sigue a tu dedo" to "Follows your finger", "Queda fijo" to "Stays fixed", "Aparece donde pones el pulgar." to "Appears where you put your thumb.", "Siempre en el mismo sitio." to "Always in the same place.",
        "Poder correr" to "Can sprint", "Empuja más allá del círculo punteado." to "Push past the dotted circle.", "Solo se camina." to "Walking only.",
        "Correr sin sujetar siempre está activo: sube el pulgar hasta la perilla de arriba y suelta. En pantalla, arrastra la perilla para elegir la altura." to "Run lock is always on: slide your thumb up to the top knob and let go. On screen, drag the knob to choose the height.",
        "Vinculada" to "Linked", "Independiente" to "Independent", "Copia tus 9 ranuras de la hotbar. Lo que lleves ahí, sale aquí." to "Copies your 9 hotbar slots. What you carry there shows here.",
        "Tiene sus propias opciones: objetos, acciones o perfiles. Más accesos rápidos además de la hotbar." to "Has its own options: items, actions or profiles. More quick access besides the hotbar.",
        "Toca una opción en pantalla para cambiarla, o el + verde para añadir otra." to "Tap an option on screen to change it, or the green + to add another.",
        "Mantén y desliza hacia una ranura; al soltar se elige." to "Hold and slide to a slot; release to choose it.", "Ancho" to "Width", "Alto" to "Height", "Tamaño" to "Size", "Visibilidad" to "Visibility",
        "Mientras juegas" to "While playing", "Con el inventario abierto" to "With the inventory open", "Siempre debe quedar una activa." to "One must always stay on.", "Convertir en" to "Turn into",
        // tipos y modos
        "Botón" to "Button", "Hotbar" to "Hotbar", "Botón de gestos" to "Swipe button", "Modos de inventario" to "Inventory modes", "Joystick" to "Joystick",
        "Hace una acción al tocarlo." to "Does an action when tapped.", "Una ranura de la hotbar, con tu objeto." to "A hotbar slot, with your item.", "Tu hotbar del juego: muestra tus objetos." to "Your game hotbar: shows your items.",
        "Toca para una acción; desliza arriba, abajo, izq. o der. para otras." to "Tap for an action; swipe up, down, left or right for others.", "Mantén y desliza hacia una opción; suelta para elegirla." to "Hold and slide to an option; release to choose it.",
        "Elige qué hace tocar una casilla: tomar, mitad, mover rápido o tirar." to "Choose what tapping a slot does: take, half, quick move or drop.",
        "↑ Arriba" to "↑ Up", "↓ Abajo" to "↓ Down", "← Izquierda" to "← Left", "→ Derecha" to "→ Right", "Tomar" to "Take",
        "Tocar una casilla coge la pila o la suelta (clic izquierdo)." to "Tapping a slot picks up the stack or drops it (left click).", "Mitad" to "Half",
        "Coge la mitad de la pila o suelta una sola unidad (clic derecho)." to "Picks up half the stack or drops a single unit (right click).", "Rápido" to "Quick",
        "Un toque manda la pila al otro lado al instante (Shift + clic)." to "A tap sends the stack to the other side at once (Shift + click).",
        "Una vez: tira UN objeto de la casilla que toques (Q). En una casilla de rueda, la vacía." to "One time: drops ONE item from the slot you tap (Q). On a wheel slot, it empties it.",
        "Tirar pila" to "Drop stack", "Una vez: tira toda la pila de la casilla que toques (Ctrl + Q)." to "One time: drops the whole stack of the slot you tap (Ctrl + Q).",
        "Mano 2" to "Offhand", "Una vez: cambia la casilla que toques con la mano secundaria (F)." to "One time: swaps the slot you tap with the offhand (F).",
        "Iguales" to "Same", "Una vez: recoge todos los objetos iguales a la casilla que toques (doble clic)." to "One time: picks up every item equal to the slot you tap (double click).",
        "Uso rápido" to "Quick use", "Al tocarlo elige la ranura y usa el objeto: arco = tensar y soltar; comida = comer; cubo o bloque = colocar." to "Touch it to pick the slot and use the item: bow = draw and release; food = eat; bucket or block = place.", "Al tocarlo solo elige la ranura." to "Touch it only picks the slot.", "Mientras lo mantienes puedes arrastrar el dedo para apuntar." to "While you hold it you can drag your finger to aim.", "El dedo se queda en el marco: la cámara no se mueve." to "The finger stays on the frame: the camera does not move.", "Permitir rotación de cámara" to "Allow camera rotation",
        "Hola" to "Hi", "Gracias" to "Thanks", "Ayuda" to "Help", "Lobby" to "Lobby", "Spawn" to "Spawn", "Home" to "Home",
    )
}
