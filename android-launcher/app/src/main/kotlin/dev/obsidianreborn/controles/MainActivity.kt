package dev.obsidianreborn.controles

import androidx.compose.ui.focus.onFocusChanged
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    // Obsidian (entrada-fisica): el editor se maneja también con mando y teclado.
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean = super.dispatchKeyEvent(EntradaFisica.traducir(event))

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyControlsDisplayCutoutAlways()
        super.onCreate(savedInstanceState)
        MapaFisico.instalar(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyControlsDisplayCutoutAlways()
        hideControlsSystemBars()
        Sprites.iniciar(assets); Sonidos.iniciar(this); Haptica.iniciar(this)
        Acc.abrirTeclado = intent.getStringExtra("pantalla") == "teclado"
        Acc.superposicion = intent?.getBooleanExtra("superposicion", false) == true
        Acc.inventarioInicial = intent?.getBooleanExtra("inventario", false) == true
        val almacen = Almacen(this, intent?.getStringExtra("carpeta")?.let { java.io.File(it) })
        intent?.getBooleanExtra("espanol", Traduccion.espanol)?.let { Traduccion.espanol = it }
        runCatching { AccionRegistro.cargarMods(almacen.modsJson()) }
        Acc.sonidos = almacen.sonidos(); Sonidos.activos = Acc.sonidos; Acc.guardarSonidos = { almacen.ponerSonidos(it) }
        setContent { MaterialTheme(colorScheme = EsquemaObs, shapes = FormasObs) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides androidx.compose.ui.text.TextStyle(
                shadow = androidx.compose.ui.graphics.Shadow(Color(0xFF2B2B2B), Offset(3f, 3f), 0f), letterSpacing = 0.5.sp, fontFamily = FuenteObs)) { App(almacen, intent.getStringExtra("perfil"), intent.getStringExtra("pantalla")) } } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideControlsSystemBars()
    }

    private fun applyControlsDisplayCutoutAlways() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun hideControlsSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}

/** Captura real del juego como fondo (assets/fondos/juego.png), oscurecida para que los controles resalten. */
@Composable
fun FondoJuego(modifier: Modifier = Modifier, difuminado: Boolean = false) {
    // Sobre el juego (abierto desde sus Opciones): no se pinta una captura; la ventana es translúcida y se ve el juego de verdad, solo oscurecido.
    if (Acc.superposicion) { Box(modifier.background(Color(if (difuminado) 0x99000000 else 0x55000000))); return }
    val img = Sprites.get("juego")
    Box(modifier.background(Obs.Escena)) {
        if (img != null) Image(img, null, Modifier.matchParentSize().then(if (difuminado) Modifier.blur(7.dp) else Modifier), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
        Box(Modifier.matchParentSize().background(Color(if (difuminado) 0x66110C1A else 0x33000000)))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SelectorIcono(actual: String?, onSel: (String?) -> Unit) {
    var abierto by remember { mutableStateOf(false) }
    var pag by remember { mutableIntStateOf(0) }
    val todos = Sprites.catalogo
    val porPag = 40
    val paginas = (todos.size + porPag - 1) / porPag
    BotonObs({ abierto = true }, Modifier.width(150.dp), contentPadding = PaddingValues(6.dp, 2.dp)) {
        Text("Icono: ${actual ?: "ninguno"}", fontSize = 12.sp, maxLines = 1, color = Color.White)
    }
    if (abierto) androidx.compose.ui.window.Dialog({ abierto = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(640.dp).panelMC(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Elige un icono", fontSize = 15.sp, modifier = Modifier.weight(1f))
                BotonObs({ onSel(null); abierto = false }, Modifier.width(120.dp)) { Text("Ninguno", fontSize = 12.sp, color = Color.White) }
                BotonObs({ abierto = false }, Modifier.width(44.dp)) { Text("✕", fontSize = 14.sp, color = Color.White) }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (n in todos.drop(pag * porPag).take(porPag)) {
                    val img = Sprites.get(n)
                    Box(Modifier.size(52.dp).background(if (n == actual) Obs.Verde else Color(0xFF555555)).clickable { onSel(n); abierto = false }.padding(4.dp), contentAlignment = Alignment.Center) {
                        if (img != null) Image(img, n, Modifier.fillMaxSize(), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                BotonObs({ if (pag > 0) pag-- }, Modifier.width(60.dp), enabled = pag > 0) { Text("<", fontSize = 14.sp, color = Color.White) }
                Text("  ${pag + 1} / $paginas  ", fontSize = 13.sp)
                BotonObs({ if (pag < paginas - 1) pag++ }, Modifier.width(60.dp), enabled = pag < paginas - 1) { Text(">", fontSize = 14.sp, color = Color.White) }
            }
        }
    }
}

/** Minecraft solo suena en los botones de interfaz (chat, pausa, inventario…), no en saltar/atacar/agacharse/hotbar. */
fun sonidoDeInterfaz(c: Control): Boolean = c.tipo == "boton" && c.accion in setOf("chat", "pausa", "inventario", "comando", "f3", "ocultar_hud", "perspectiva", "soltar")

/** Interruptor de dos posiciones: una pista negra y una pieza gris que se desliza al lado elegido. Sirve para cambiar entre "En el juego" y "En el inventario". */
/** Fondo de los cuadros emergentes: el mismo panel de Minecraft (borde grisáceo con relieve) que usa el editor, no un gris liso. */
fun Modifier.panelMC(margen: androidx.compose.ui.unit.Dp = 18.dp): Modifier = this.drawBehind { drawRect(Color(0xF0110C1A)); panel9("editor_panel", Offset.Zero, size, 3, PX_MC.toPx()) }.padding(margen)

/** Pestañas del panel: cada una con su color para reconocerlas de un vistazo (verde = qué hace, azul = cómo se ve, oro = dónde aparece). */
@Composable
fun Pestanas(nombres: List<String>, sel: Int, onSel: (Int) -> Unit, col: List<Color> = listOf(Obs.Verde, Color(0xFF6CA6FF), Obs.Oro), tam: Int = 12) {
    Row(Modifier.fillMaxWidth().background(Color.Black).padding(PX_MC).background(Color(0xFF2B2B2B)).padding(PX_MC), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        nombres.forEachIndexed { i, n ->
            Box(Modifier.weight(1f).height(36.dp).focoVerde().clickable { Sonidos.click(); onSel(i) }, contentAlignment = Alignment.Center) {
                if (i == sel) {   // la pestaña elegida es el mismo botón de Minecraft; las demás quedan hundidas
                    Box(Modifier.matchParentSize().drawBehind { placaBoton(false) })
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.8f).height(3.dp).background(col[i % 3]))
                }
                Text(n, Modifier.padding(horizontal = 4.dp), fontSize = tam.sp, maxLines = 1, softWrap = false, color = if (i == sel) Color.White else Color(0xFF9A9A9A))
            }
        }
    }
}

@Composable
fun Conmutador(izq: String, der: String, enDer: Boolean, modifier: Modifier = Modifier, onCambio: (Boolean) -> Unit) {
    val x by androidx.compose.animation.core.animateFloatAsState(if (enDer) 1f else 0f, label = "conm")
    BoxWithConstraints(modifier.height(40.dp).background(Color.Black).padding(PX_MC).background(Color(0xFF2B2B2B))
        .focoVerde().clickable { Sonidos.click(); onCambio(!enDer) }) {
        val mitad = maxWidth / 2
        Box(Modifier.offset(x = mitad * x).width(mitad).fillMaxHeight()) {
            Box(Modifier.fillMaxSize().drawBehind { placaBoton(false) })
        }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Text(izq, fontSize = 12.sp, color = if (!enDer) Color.White else Color(0xFF9A9A9A)) }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Text(der, fontSize = 12.sp, color = if (enDer) Color.White else Color(0xFF9A9A9A)) }
        }
    }
}

/** Interruptor de Bedrock (craft_toggle_on/off) con su etiqueta; nada de interruptores morados de Material. */
/** Explicación con su propio lugar: una barrita blanca a la izquierda que la separa del resto y deja claro que es una nota. */
fun Modifier.notaBarra(color: Color = Color.White) = this.drawBehind { drawRect(color.copy(alpha = 0.9f), Offset.Zero, Size(3.dp.toPx(), size.height)) }.padding(start = 10.dp, top = 2.dp, bottom = 2.dp)

@Composable
fun Interruptor(valor: Boolean, texto: String, modifier: Modifier = Modifier.fillMaxWidth(), nota: String? = null, onCambio: (Boolean) -> Unit) {
    Column(modifier) {   // la explicación va pegada a su interruptor, no al final del panel
        Row(Modifier.fillMaxWidth().focoVerde().clickable { Sonidos.click(); onCambio(!valor) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Sprites.get(if (valor) "toggle_on" else "toggle_off")?.let {
                Image(it, null, Modifier.width(60.dp).height(32.dp), filterQuality = androidx.compose.ui.graphics.FilterQuality.None) }
            Spacer(Modifier.width(8.dp)); Text(texto, fontSize = 12.sp, maxLines = 2)
        }
        if (nota != null) Text(nota, fontSize = 11.sp, color = Color(0xFFE8E8E8), modifier = Modifier.fillMaxWidth().notaBarra())
    }
}

/** Caja de texto con aspecto de Bedrock: negro con borde gris, sin morado. */
/** El lanzador lo conecta (precarga: el juego oculto debe dejar el foco al teclado); solo, no hace nada. */
var alEnfocarTexto: (Boolean) -> Unit = {}

/** El primer toque en un campo de texto (antes de que el campo reaccione): ver [alEnfocarTexto]. */
fun Modifier.tocarTexto(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            if (e.changes.any { it.pressed && !it.previousPressed }) alEnfocarTexto(true)
        }
    }
}

@Composable
fun CajaTexto(valor: String, onCambio: (String) -> Unit, pista: String, modifier: Modifier = Modifier) {
    androidx.compose.foundation.text.BasicTextField(valor, onCambio, modifier.focoVerde().tocarTexto().onFocusChanged { alEnfocarTexto(it.isFocused) }.background(Color.Black).padding(PX_MC).background(Color(0xFF1E1E1E)).padding(10.dp),
        singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp, fontFamily = FuenteObs),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
        decorationBox = { campo -> Box { if (valor.isEmpty()) Text(pista, fontSize = 13.sp, color = Color(0xFF8B8B8B)); campo() } })
}

/** Campo para renombrar un botón u opción: máx. 12 caracteres, sin emojis ni símbolos raros. Registra un solo "deshacer" por sesión de escritura. */
@Composable
fun CampoNombre(valor: String, pista: String, onIni: () -> Unit, modifier: Modifier = Modifier.width(150.dp), onCambio: (String) -> Unit) {
    var nuevo by remember { mutableStateOf(true) }
    Column(modifier) {
        Text("Nombre", fontSize = 12.sp)
        CajaTexto(valor, { t ->
            val limpio = t.filter { c -> c.isLetterOrDigit() || c in " .+-/:_!?¿¡" }.take(12)
            if (limpio != valor) { if (nuevo) { onIni(); nuevo = false }; onCambio(limpio) }
        }, pista, Modifier.fillMaxWidth())
    }
}

@Composable
fun BotonObs(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
             contentPadding: PaddingValues = PaddingValues(10.dp, 3.dp), content: @Composable RowScope.() -> Unit) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pres by src.collectIsPressedAsState()
    Box(modifier.defaultMinSize(minHeight = 34.dp).alpha(if (enabled) 1f else 0.45f)
        .focoVerde().clickable(src, null, enabled, onClick = { Sonidos.click(); onClick() }), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().drawBehind { placaBoton(pres) })
        Row(Modifier.padding(contentPadding), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** Pestaña pegada al borde (como el lanzador de juegos de Xiaomi): alargada, redondeada solo hacia dentro, gris de Minecraft con contorno negro y una flecha. */
@Composable
fun Muesca(vertical: Boolean, alIzquierda: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, flecha: String? = null) {
    val r = 14.dp
    val forma = if (alIzquierda) RoundedCornerShape(topEnd = r, bottomEnd = r) else RoundedCornerShape(topStart = r, bottomStart = r)
    Box(modifier.width(48.dp).height(110.dp).focoVerde(14.dp).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { Sonidos.click(); onClick() },
        contentAlignment = if (alIzquierda) Alignment.CenterStart else Alignment.CenterEnd) {
        Box(Modifier.width(30.dp).height(92.dp).clip(forma).background(Color.Black).padding(3.dp).clip(forma).background(Color(0xFF8B8B8B)).padding(2.dp)
            .background(Color(0xFF6B6B6B)), contentAlignment = Alignment.Center) {
            Text(flecha ?: if (alIzquierda) ">" else "<", fontSize = 24.sp, color = Color.White)
        }
    }
}

@Composable
fun IconoObs(nombre: String, onClick: () -> Unit) {
    Sprites.get(nombre)?.let { Image(it, nombre, Modifier.size(48.dp).clickable { Sonidos.click(); onClick() }, filterQuality = androidx.compose.ui.graphics.FilterQuality.None) }
}

@Composable
fun App(almacen: Almacen, perfilInicial: String? = null, pantallaInicial: String? = null) {
    val ctx = LocalContext.current
    var perfiles by remember { mutableStateOf(almacen.cargarTodos()) }
    var actual by remember { mutableStateOf(perfilInicial?.takeIf { n -> perfiles.any { it.nombre == n } } ?: almacen.nombreActivo(perfiles) ?: perfiles.firstOrNull()?.nombre ?: "") }
    var pantalla by remember { mutableStateOf(pantallaInicial ?: "menu") }
    val registro = remember { Registro() }
    val perfil = perfiles.firstOrNull { it.nombre == actual } ?: perfiles.first()
    var inv by remember { mutableStateOf(almacen.cargarInventario()) }
    val perfilMezcla = remember(perfil, inv) { mezclar(perfil, inv) }
    fun refrescar() { perfiles = almacen.cargarTodos() }

    Box(Modifier.fillMaxSize()) {
    FondoJuego(Modifier.fillMaxSize(), pantalla != "jugar")   // el difuminado es de los menús; en gameplay desaparece
    Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = Obs.Texto) {
        when (pantalla) {
            "teclado" -> Box(Modifier.fillMaxSize()) { SelectorAccion("Al tocar", "atacar", (AccionRegistro.todas() + AccionRegistro.teclas).map { it.id to it.nombre }, { }) }
            "jugar" -> Jugar(perfilMezcla, registro, { n -> if (perfiles.any { it.nombre == n }) actual = n }, { p -> almacen.guardar(soloJuego(p)); refrescar() }) { pantalla = "menu" }
            "editar" -> Editar(perfilMezcla, perfiles.map { it.nombre }, { p ->
                // lo del inventario se guarda aparte: vale para todos los perfiles
                val ni = soloInventario(p, inv); almacen.guardarInventario(ni); inv = ni
                almacen.guardar(soloJuego(p)); refrescar(); actual = p.nombre
            }, { vista ->
                if (vista == "inventario") { almacen.borrarInventario(); inv = almacen.cargarInventario() }
                else { if (perfil.nombre in almacen.nombresFabrica()) almacen.borrar(perfil.nombre); refrescar() }   // en un perfil propio, restablecer solo vuelve a lo último guardado
            }) { pantalla = "menu" }   // en un perfil propio, restablecer solo vuelve a lo último guardado: nunca lo borra

            else -> Menu(perfiles, perfil, almacen,
                onSel = { actual = it }, onJugar = { if (Acc.superposicion) { almacen.usar(actual); var c: android.content.Context = ctx; while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext; (c as? android.app.Activity)?.finish() } else pantalla = "jugar" }, onEditar = { pantalla = "editar" },
                onCambio = { refrescar() }, onElegir = { actual = it })
        }
    }
    }
}

private fun portapapeles(ctx: Context) = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

/** Cuadro emergente con el panel de Minecraft. */
@Composable
fun Cuadro(onCerrar: () -> Unit, ancho: androidx.compose.ui.unit.Dp = 440.dp, contenido: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onCerrar, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(ancho).panelMC(), verticalArrangement = Arrangement.spacedBy(10.dp), content = contenido)
    }
}

private fun limpiarNombre(t: String) = t.filter { c -> c.isLetterOrDigit() || c in " .+-_" }.take(20)

/** Una tarjeta de la lista de perfiles: el nombre grande, de dónde viene y, si es el que usa el juego, la etiqueta EN USO. */
@Composable
fun TarjetaPerfil(p: Perfil, sel: Boolean, enUso: Boolean, detalle: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(66.dp).focoVerde().clickable { Sonidos.click(); onClick() }.background(if (sel) Obs.Verde else Color.Transparent).padding(PX_MC * 2)) {
        Box(Modifier.matchParentSize().drawBehind { placaBoton(sel) })
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center) {
            Text(p.nombre, fontSize = 16.sp, maxLines = 1, color = Color.White)
            Text(detalle, fontSize = 11.sp, maxLines = 1, color = Color(0xFFE0E0E0))
        }
        if (enUso) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).background(Color.Black).padding(PX_MC).background(Color(0xFF3C8527)).padding(horizontal = 6.dp, vertical = 1.dp)) { Text("EN USO", fontSize = 10.sp, color = Color.White, maxLines = 1) }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Menu(perfiles: List<Perfil>, perfil: Perfil, almacen: Almacen, onSel: (String) -> Unit, onJugar: () -> Unit,
         onEditar: () -> Unit, onCambio: () -> Unit, onElegir: (String) -> Unit) {
    val fabrica = remember { almacen.nombresFabrica() }
    var activo by remember { mutableStateOf(almacen.nombreActivo(perfiles) ?: perfiles.first().nombre) }
    var dialogo by remember { mutableStateOf("") }   // "", "nuevo", "nombre", "borrar"
    var texto by remember { mutableStateOf("") }
    var base by remember { mutableStateOf("") }      // perfil desde el que se crea uno nuevo ("" = en blanco)
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var aviso by remember { mutableStateOf("") }
    var codigo by remember { mutableStateOf("") }
    var importado by remember { mutableStateOf<CodigoHud.Importado?>(null) }
    val deFabrica = perfil.nombre in fabrica
    val modificado = deFabrica && almacen.esUsuario(perfil.nombre)
    val maximo = 8
    fun existe(n: String) = perfiles.any { it.nombre.equals(n.trim(), ignoreCase = true) }
    fun detalle(p: Perfil) = (if (p.nombre in fabrica) (if (almacen.esUsuario(p.nombre)) "De fábrica, cambiado" else "De fábrica") else "Creado por ti") + " · ${p.controles.count { it.tipo != "camara" }} controles"

    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Mis perfiles", fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro, maxLines = 1)
            Text("Cada perfil es una forma de jugar con los dedos. El que dice EN USO es el que verás en el juego.", fontSize = 12.sp, color = TxSuave)
            Spacer(Modifier.height(2.dp))
            val tarjetas: List<Perfil?> = perfiles.take(maximo) + (if (perfiles.size < maximo) listOf<Perfil?>(null) else emptyList())
            for (fila in tarjetas.chunked(2)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in fila) {
                    if (p != null) TarjetaPerfil(p, p.nombre == perfil.nombre, p.nombre == activo, detalle(p), Modifier.weight(1f)) { onSel(p.nombre) }
                    else Box(Modifier.weight(1f).height(66.dp).clickable { Sonidos.click(); texto = nombreLibre(perfiles, "Mi perfil"); base = perfil.nombre; dialogo = "nuevo" }.padding(PX_MC * 2)) {
                        Box(Modifier.matchParentSize().drawBehind { placaBoton(false) })
                        Text("+ Perfil nuevo", fontSize = 15.sp, color = Obs.Verde, modifier = Modifier.align(Alignment.Center), maxLines = 1)
                    }
                }
                if (fila.size == 1) Spacer(Modifier.weight(1f))
            }
            if (perfiles.size >= maximo) Text("Hay $maximo perfiles, que es el máximo. Borra uno tuyo para crear otro.", fontSize = 11.sp, color = TxSuave)
        }
        Column(Modifier.width(300.dp).fillMaxHeight().panelMC(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(perfil.nombre, fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro, maxLines = 2)
            Text(detalle(perfil), fontSize = 12.sp, color = TxSuave, maxLines = 1)
            if (perfil.estilo.isNotEmpty()) Text(perfil.estilo, fontSize = 12.sp, color = Color(0xFFE0E0E0), maxLines = 3, modifier = Modifier.fillMaxWidth().notaBarra())
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BotonObs(onJugar, Modifier.weight(1f).height(40.dp)) { Text("Probar", fontSize = 14.sp, color = Obs.Verde) }
                BotonObs(onEditar, Modifier.weight(1f).height(40.dp)) { Text("Editar", fontSize = 14.sp, color = Color.White) }
            }
            BotonObs({ almacen.usar(perfil.nombre); activo = perfil.nombre }, Modifier.fillMaxWidth().height(40.dp), enabled = activo != perfil.nombre) {
                Text(if (activo == perfil.nombre) "Es el perfil en uso" else "Usar en el juego", fontSize = 13.sp, color = Color.White) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BotonObs({
                    val c = CodigoHud.exportar(perfil)
                    portapapeles(contexto).setPrimaryClip(android.content.ClipData.newPlainText("HUD de Obsidian", c))
                    aviso = "Código de \"${perfil.nombre}\" copiado. Pégalo en un mensaje para compartirlo."
                }, Modifier.weight(1f).height(40.dp), contentPadding = PaddingValues(6.dp, 3.dp)) { Text("Copiar HUD", fontSize = 13.sp, color = Color.White, maxLines = 1) }
                BotonObs({
                    val pegado = portapapeles(contexto).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(contexto)?.toString().orEmpty()
                    codigo = if (CodigoHud.contiene(pegado)) pegado else ""
                    aviso = ""; dialogo = "codigo"
                }, Modifier.weight(1f).height(40.dp), contentPadding = PaddingValues(6.dp, 3.dp)) { Text("Pegar código", fontSize = 13.sp, color = Color.White, maxLines = 1) }
            }
            if (aviso.isNotEmpty() && dialogo.isEmpty()) Text(aviso, fontSize = 11.sp, color = Obs.Verde)
            if (!deFabrica) {
                BotonObs({ texto = perfil.nombre; dialogo = "nombre" }, Modifier.fillMaxWidth().height(40.dp)) { Text("Cambiar nombre", fontSize = 13.sp, color = Color.White) }
                BotonObs({ dialogo = "borrar" }, Modifier.fillMaxWidth().height(40.dp)) { Text("Borrar perfil", fontSize = 13.sp, color = Color(0xFFFF7B7B)) }
            } else if (modificado) BotonObs({ dialogo = "borrar" }, Modifier.fillMaxWidth().height(40.dp)) { Text("Volver al original", fontSize = 13.sp, color = Color(0xFFFF7B7B)) }
            else Text("Es de fábrica: puedes editarlo y siempre podrás volver al original.", fontSize = 11.sp, color = TxSuave)
        }
    }

    val nombreOk = texto.isNotBlank() && !existe(texto) || (dialogo == "nombre" && texto.trim().equals(perfil.nombre, ignoreCase = true) && texto.isNotBlank())
    if (dialogo == "nuevo") Cuadro({ dialogo = "" }, 520.dp) {
        Text("Perfil nuevo", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro)
        Text("Nombre", fontSize = 12.sp)
        CajaTexto(texto, { texto = limpiarNombre(it) }, "Por ejemplo: Mi PvP", Modifier.fillMaxWidth())
        if (texto.isNotBlank() && existe(texto)) Text("Ya tienes un perfil con ese nombre.", fontSize = 11.sp, color = Color(0xFFFF7B7B))
        Text("Empezar con los controles de", fontSize = 12.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (n in listOf("") + perfiles.map { it.nombre }) BotonObs({ base = n }, Modifier.height(36.dp), contentPadding = PaddingValues(10.dp, 2.dp)) {
                Text(if (n.isEmpty()) "En blanco" else n, fontSize = 12.sp, maxLines = 1, color = if (n == base) Obs.Verde else Color.White) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonObs({ dialogo = "" }, Modifier.weight(1f).height(40.dp)) { Text("Cancelar", fontSize = 13.sp, color = Color.White) }
            BotonObs({
                val nombre = texto.trim()
                val origen = perfiles.firstOrNull { it.nombre == base }
                val nuevo = if (origen != null) origen.copy(nombre = nombre, estilo = "Creado desde ${origen.nombre}")
                else Perfil(nombre = nombre, estilo = "Perfil en blanco: solo el joystick", controles = listOf(CAMARA_TOTAL, controlPorDefecto("joystick", 0.14f, 0.68f, "joy")))
                almacen.guardar(nuevo); onCambio(); onElegir(nombre); dialogo = ""
            }, Modifier.weight(1f).height(40.dp), enabled = texto.isNotBlank() && !existe(texto)) { Text("Crear", fontSize = 14.sp, color = Obs.Verde) }
        }
    }
    if (dialogo == "nombre") Cuadro({ dialogo = "" }, 440.dp) {
        Text("Cambiar nombre", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro)
        CajaTexto(texto, { texto = limpiarNombre(it) }, "Nombre del perfil", Modifier.fillMaxWidth())
        if (texto.isNotBlank() && existe(texto) && !texto.trim().equals(perfil.nombre, ignoreCase = true)) Text("Ya tienes un perfil con ese nombre.", fontSize = 11.sp, color = Color(0xFFFF7B7B))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonObs({ dialogo = "" }, Modifier.weight(1f).height(40.dp)) { Text("Cancelar", fontSize = 13.sp, color = Color.White) }
            BotonObs({ val n = texto.trim(); almacen.renombrar(perfil, n); onCambio(); onElegir(n); activo = almacen.activo() ?: activo; dialogo = "" },
                Modifier.weight(1f).height(40.dp), enabled = nombreOk) { Text("Guardar", fontSize = 14.sp, color = Obs.Verde) }
        }
    }
    if (dialogo == "codigo") Cuadro({ dialogo = "" }, 520.dp) {
        Text("Pegar código de HUD", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro)
        Text("Pega aquí el código que te pasaron (empieza con ${CodigoHud.PREFIJO}). Se copia solo si ya lo tenías en el portapapeles.", fontSize = 12.sp, color = TxSuave)
        CajaTexto(codigo, { codigo = it; aviso = "" }, "${CodigoHud.PREFIJO}…", Modifier.fillMaxWidth())
        if (aviso.isNotEmpty()) Text(aviso, fontSize = 11.sp, color = Color(0xFFFF7B7B))
        if (perfiles.size >= maximo) Text("Hay $maximo perfiles, que es el máximo. Borra uno tuyo para importar otro.", fontSize = 11.sp, color = Color(0xFFFF7B7B))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonObs({ dialogo = "" }, Modifier.weight(1f).height(40.dp)) { Text("Cancelar", fontSize = 13.sp, color = Color.White) }
            BotonObs({
                CodigoHud.importar(codigo).onSuccess { importado = it; texto = nombreLibre(perfiles, it.perfil.nombre); dialogo = "importar" }.onFailure { aviso = it.message ?: "El código no es válido." }
            }, Modifier.weight(1f).height(40.dp), enabled = codigo.isNotBlank() && perfiles.size < maximo) { Text("Revisar", fontSize = 14.sp, color = Obs.Verde) }
        }
    }
    val imp = importado
    if (dialogo == "importar" && imp != null) Cuadro({ dialogo = "" }, 520.dp) {
        Text("Importar HUD", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro)
        Text("${imp.perfil.controles.count { it.tipo != "camara" }} controles" + if (imp.perfil.estilo.isNotEmpty()) " · ${imp.perfil.estilo}" else "", fontSize = 12.sp, color = Color(0xFFE0E0E0), maxLines = 3)
        if (imp.mensajes.isNotEmpty()) {
            Text("Este HUD manda al chat, al tocar sus botones:", fontSize = 12.sp, color = Color(0xFFFFD27B))
            Text(imp.mensajes.take(8).joinToString("\n") { "• " + it.take(60) } + if (imp.mensajes.size > 8) "\n… y ${imp.mensajes.size - 8} más" else "", fontSize = 12.sp, modifier = Modifier.fillMaxWidth().notaBarra())
            Text("Los comandos empiezan con «/». Impórtalo solo si confías en quien te lo pasó.", fontSize = 11.sp, color = TxSuave)
        }
        Text("Nombre", fontSize = 12.sp)
        CajaTexto(texto, { texto = limpiarNombre(it) }, "Nombre del perfil", Modifier.fillMaxWidth())
        if (texto.isNotBlank() && existe(texto)) Text("Ya tienes un perfil con ese nombre.", fontSize = 11.sp, color = Color(0xFFFF7B7B))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonObs({ dialogo = "" }, Modifier.weight(1f).height(40.dp)) { Text("Cancelar", fontSize = 13.sp, color = Color.White) }
            BotonObs({
                val n = texto.trim()
                almacen.guardar(imp.perfil.copy(nombre = n)); onCambio(); onElegir(n); importado = null; aviso = "HUD \"$n\" importado."; dialogo = ""
            }, Modifier.weight(1f).height(40.dp), enabled = texto.isNotBlank() && !existe(texto)) { Text("Importar", fontSize = 14.sp, color = Obs.Verde) }
        }
    }
    if (dialogo == "borrar") Cuadro({ dialogo = "" }, 440.dp) {
        Text(if (deFabrica) "¿Volver al original?" else "¿Borrar este perfil?", fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro)
        Text(if (deFabrica) "\"${perfil.nombre}\" recupera los controles con los que vino. Tus cambios se pierden." else "\"${perfil.nombre}\" se borra para siempre. No se puede deshacer.", fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotonObs({ dialogo = "" }, Modifier.weight(1f).height(40.dp)) { Text("Cancelar", fontSize = 13.sp, color = Color.White) }
            BotonObs({
                val n = perfil.nombre; almacen.borrar(n)
                if (!deFabrica) { val resto = perfiles.filter { it.nombre != n }; if (activo == n) { activo = resto.first().nombre; almacen.usar(activo) }; onElegir(resto.first().nombre) }
                onCambio(); dialogo = ""
            }, Modifier.weight(1f).height(40.dp)) { Text(if (deFabrica) "Volver al original" else "Borrar", fontSize = 14.sp, color = Color(0xFFFF7B7B)) }
        }
    }
}

fun nombreLibre(perfiles: List<Perfil>, base: String): String {
    var n = base; var i = 2
    while (perfiles.any { it.nombre == n }) n = "$base $i".also { i++ }
    return n
}

// ---------------------------------------------------------------- JUGAR

@Composable
fun Jugar(perfil: Perfil, registro: Registro, cambiar: (String) -> Unit, guardarPerfil: (Perfil) -> Unit, salir: () -> Unit) {
    val vivo = remember { mutableStateMapOf<String, Vivo>() }
    val tm = rememberTextMeasurer()
    var verLog by remember { mutableStateOf(false) }
    val salida: SalidaControles = registro
    val cambiarAct by rememberUpdatedState(cambiar)
    val motor = remember(perfil) { Motor(salida, vivo) { cambiarAct(it) } }
    var oculto by remember { mutableStateOf(false) }
    var enInventario by remember { mutableStateOf(Acc.inventarioInicial) }   // simula "estoy en un inventario" para ver qué controles se muestran ahí
    val deContexto = perfil.copy(controles = perfil.controles.filter { it.contexto == "ambos" || it.contexto == (if (enInventario) "inventario" else "juego") || it.tipo == "camara" })
    val vis = if (oculto) deContexto.copy(controles = deContexto.controles.filter { it.accion == "ocultar_hud" }) else deContexto
    BackHandler { salir() }
    DisposableEffect(perfil) { onDispose { motor.cancelarTodo(perfil) } }
    LaunchedEffect(enInventario) { motor.cancelarTodo(perfil); EstadoJuego.enInventario = enInventario; EstadoJuego.destino = null; EstadoJuego.pendiente = null }
    // --- Las ruedas con objetos sirven como ampliación del inventario rápido: se llenan desde el inventario ---
    fun cambiarRueda(id: String, f: (List<Sector>) -> List<Sector>) { guardarPerfil(perfil.copy(controles = perfil.controles.map { if (it.id == id) it.copy(sectores = f(it.sectores)) else it })) }
    fun tocarHotbar(i: Int) {
        val obj = EstadoJuego.objetos.getOrNull(i) ?: return
        val dest = EstadoJuego.destino
        if (dest != null) {   // hay una rueda abierta para guardar: el objeto va a su primera casilla libre
            val r = perfil.controles.firstOrNull { it.id == dest } ?: return
            val libre = r.sectores.indexOfFirst { it.accion == "equipar" && it.icono == null }
            if (libre >= 0) { cambiarRueda(dest) { l -> l.mapIndexed { j, s -> if (j == libre) Sector("", "equipar", null, obj.icono) else s } }; Haptica.tic() }
            else if (r.sectores.size < 9) { cambiarRueda(dest) { it + Sector("", "equipar", null, obj.icono) }; Haptica.tic() }
            else { Haptica.fuerte(); registro.nota("la rueda está llena") }
        } else { val f = Fuente("hotbar", null, i); EstadoJuego.pendiente = if (EstadoJuego.pendiente == f) null else f; Haptica.tic() }
    }
    fun tocarDock(h: CasillaDock) {
        val r = perfil.controles.firstOrNull { it.id == h.radial } ?: return
        when {
            h.idx == -1 -> { EstadoJuego.destino = if (EstadoJuego.destino == r.id) null else r.id; EstadoJuego.pendiente = null }
            h.idx >= r.sectores.size -> { cambiarRueda(r.id) { it + Sector("", "equipar") }; EstadoJuego.destino = r.id }   // "+": una casilla libre más
            EstadoJuego.modoInv == "tirar" -> { cambiarRueda(r.id) { l -> l.mapIndexed { j, s -> if (j == h.idx) Sector("", "equipar") else s } }; motor.elegirModo("tomar") }   // "Tirar 1" en una casilla de rueda: la vacía
            else -> {
                val pen = EstadoJuego.pendiente; val casilla = r.sectores[h.idx]
                if (pen == null) {
                    if (casilla.accion == "equipar" && casilla.icono == null) EstadoJuego.destino = r.id   // casilla libre: desde aquí se guarda
                    else EstadoJuego.pendiente = Fuente("radial", r.id, h.idx)                          // con algo dentro: lo coges para moverlo
                } else if (pen.tipo == "hotbar") {
                    EstadoJuego.objetos.getOrNull(pen.idx)?.let { o -> cambiarRueda(r.id) { l -> l.mapIndexed { j, s -> if (j == h.idx) Sector("", "equipar", null, o.icono) else s } } }
                    EstadoJuego.pendiente = null
                } else {   // de una casilla a otra: se intercambian
                    val origen = perfil.controles.firstOrNull { it.id == pen.radial }
                    val a = origen?.sectores?.getOrNull(pen.idx)
                    if (origen != null && a != null) {
                        val nuevo = perfil.controles.map { c -> if (c.id == origen.id) c.copy(sectores = c.sectores.mapIndexed { j, s -> if (j == pen.idx) casilla else s }) else c }
                            .map { c -> if (c.id == r.id) c.copy(sectores = c.sectores.mapIndexed { j, s -> if (j == h.idx) a else s }) else c }
                        guardarPerfil(perfil.copy(controles = nuevo))
                    }
                    EstadoJuego.pendiente = null
                }
                Haptica.tic()
            }
        }
    }
    DisposableEffect(Unit) { onDispose { EstadoJuego.enInventario = false } }   // cambia el contexto (juego <-> inventario): se suelta todo
    val ciclo = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(ciclo, perfil) {   // la app pasa a segundo plano o pierde el foco: se suelta todo
        val ob = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) motor.cancelarTodo(perfil) }
        ciclo.addObserver(ob); onDispose { ciclo.removeObserver(ob) }
    }
    LaunchedEffect(perfil) { registro.nota("perfil ${perfil.nombre}") }

    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().pointerInput(perfil, oculto) {
            motor.w = size.width.toFloat(); motor.h = size.height.toFloat()
            val toques = motor.toques
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent()
                    for (ch in ev.changes) {
                        if (ch.pressed && !ch.previousPressed) {
                            if (enInventario) {   // en el inventario: las ruedas desplegadas y la hotbar sirven para llenar tu inventario rápido
                                val dh = hitDock(perfil, ch.position, motor.w, motor.h)
                                if (dh != null) { tocarDock(dh); ch.consume(); continue }
                                val hb = hit(vis, ch.position, motor.w, motor.h, true)
                                if (hb?.tipo == "hotbar") { val i = slotDe(hb, ch.position, motor.w, motor.h); if (i >= 0) tocarHotbar(i); ch.consume(); continue }
                            }
                            val c = hit(vis, ch.position, motor.w, motor.h, true)
                            if (c != null) { if (sonidoDeInterfaz(c)) Sonidos.click(); if (c.accion == "ocultar_hud") oculto = !oculto; if (c.accion == "inventario") motor.cancelarTodo(perfil); val t = Toque(c, ch.position); toques[ch.id] = t; motor.down(t) }
                        } else if (!ch.pressed && ch.previousPressed) {
                            toques.remove(ch.id)?.let { motor.soltar(it) }
                        } else if (ch.pressed) {
                            toques[ch.id]?.let { motor.mover(it, ch.position) }
                        }
                        ch.consume()
                    }
                }
            }
        }) {
            for (c in vis.controles.filter { it.tipo != "camara" }) dibujarControl(c, vivo[c.id], tm, false)   // la cámara siempre debajo
            if (enInventario) dibujarDock(perfil, tm)
            
        }
        // Ayuda de prueba: simula si el jugador está en el juego o en un inventario, para ver qué controles se muestran en cada sitio. Se sale con atrás.
        BotonObs({ enInventario = !enInventario }, Modifier.align(Alignment.TopCenter).padding(top = 4.dp).width(170.dp).height(34.dp)) {
            Text(if (enInventario) "Viendo: inventario" else "Viendo: juego", fontSize = 12.sp, color = Color.White) }
        if (verLog) Column(Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 6.dp).width(260.dp)
            .background(Color(0xCC110C1A)).padding(6.dp)) {
            Text("REGISTRO (no se envía al juego)", fontSize = 10.sp, color = Obs.Oro)
            for (l in registro.lineas.takeLast(10)) Text(l, fontSize = 11.sp, color = Color.White)
        }
    }
}

// ---------------------------------------------------------------- EDITAR

private fun sinAcentos(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

/** Vistas en miniatura de cada tipo de control, para elegir viendo lo que se va a obtener. */
@Composable
fun MiniControl(tipo: String, modifier: Modifier = Modifier) {
    val fq = androidx.compose.ui.graphics.FilterQuality.None
    Box(modifier.size(110.dp, 86.dp), contentAlignment = Alignment.Center) {
        when (tipo) {
            "boton" -> Sprites.get("attack")?.let { Image(it, null, Modifier.size(70.dp), filterQuality = fq) }
            "item" -> { Sprites.get("hotbar_0")?.let { Image(it, null, Modifier.size(66.dp), filterQuality = fq) }; Sprites.get("golden_apple")?.let { Image(it, null, Modifier.size(34.dp), filterQuality = fq) } }
            "hotbar" -> Sprites.get("juego_hotbar")?.let { Image(it, null, Modifier.width(108.dp).height(13.dp), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds, filterQuality = fq) }
            "modos" -> Row(Modifier.size(86.dp), horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                for (col in 0 until 2) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (i in 0 until 3) Sprites.get(if (col == 0 && i == 0) "placa_pressed" else "placa")?.let { Image(it, null, Modifier.size(24.dp), filterQuality = fq) } } }
            "radial", "mensajes" -> Box(Modifier.size(86.dp)) {
                for (i in 0 until 6) { val a = Math.toRadians(-90.0 + i * 60.0)
                    Sprites.get("placa")?.let { Image(it, null, Modifier.size(26.dp).align(Alignment.Center).offset(x = (Math.cos(a) * 30).dp, y = (Math.sin(a) * 30).dp), filterQuality = fq) } }
                Sprites.get("placa_pressed")?.let { Image(it, null, Modifier.size(26.dp).align(Alignment.Center), filterQuality = fq) } }
            "deslizar" -> Box(Modifier.size(86.dp)) {
                Sprites.get("placa")?.let { Image(it, null, Modifier.size(34.dp).align(Alignment.Center), filterQuality = fq) }
                Text("^", fontSize = 16.sp, modifier = Modifier.align(Alignment.TopCenter)); Text("v", fontSize = 16.sp, modifier = Modifier.align(Alignment.BottomCenter))
                Text("<", fontSize = 16.sp, modifier = Modifier.align(Alignment.CenterStart)); Text(">", fontSize = 16.sp, modifier = Modifier.align(Alignment.CenterEnd)) }
            else -> Box(Modifier.width(66.dp).height(40.dp), contentAlignment = Alignment.Center) {   // tecla
                Sprites.get("placa")?.let { Image(it, null, Modifier.size(40.dp), filterQuality = fq) }; Text("K", fontSize = 16.sp, color = Color(0xFF161616)) }
        }
    }
}

/** "Añadir": pantalla completa sobre el juego difuminado. Los seis tipos a la vista, cada uno con su vista previa; los avanzados llevan su etiqueta. */
@Composable
fun CatalogoAnadir(hayHotbar: Boolean, hayModos: Boolean, enInventario: Boolean, onElegir: (String) -> Unit, onCerrar: () -> Unit) {
    // La hotbar del juego se ve siempre (en el juego y en el inventario): no se añade otra.
    val tipos = listOf("boton", "item", "radial", "mensajes", "deslizar", "tecla", "modos").filter { it != "modos" || (enInventario && !hayModos) }
    BackHandler { onCerrar() }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onCerrar() } }) {
        FondoJuego(Modifier.fillMaxSize(), true)
        Column(Modifier.align(Alignment.Center).padding(horizontal = 14.dp).pointerInput(Unit) { detectTapGestures { } }, verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("¿Qué quieres añadir?", fontSize = 18.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (t in tipos) {
                    val nom = when (t) { "tecla" -> "Tecla"; "deslizar" -> "Gestos"; "mensajes" -> "Mensajes"; else -> nombreTipo(t) }
                    val des = when (t) { "mensajes" -> "9 casillas con mensajes o comandos que se mandan al chat sin abrirlo."; "tecla" -> "Un botón para cualquier tecla."; "deslizar" -> "Un toque y cuatro deslizamientos, cada uno con su acción."; else -> descTipo(t) }
                    val adv = t == "deslizar" || t == "tecla"
                    Column(Modifier.width(((806 - 8 * (tipos.size - 1)) / tipos.size).coerceAtMost(150).dp).height(196.dp).clickable { Sonidos.click(); onElegir(t) }.background(Color.Black).padding(PX_MC).background(Color(0xE04B4B4B)).padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.size(100.dp, 66.dp), contentAlignment = Alignment.Center) { MiniControl(t, Modifier.requiredSize(110.dp, 86.dp).graphicsLayer(scaleX = 0.74f, scaleY = 0.74f)) }
                        Text(nom, fontSize = 14.sp, color = Obs.Verde, maxLines = 1)
                        Text(if (adv) "Avanzado" else " ", fontSize = 11.sp, color = Obs.Oro, maxLines = 1)
                        Text(des, fontSize = 11.sp, color = Color(0xFFE8E8E8), maxLines = 5, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            BotonObs(onCerrar, Modifier.width(160.dp).height(38.dp)) { Text("Cancelar", fontSize = 13.sp, color = Color.White) }
        }
    }
}

/** Lo que hace cada tecla en Minecraft por defecto: se muestra pequeño bajo la tecla, así no hace falta una lista aparte de "acciones". */
private val LEYENDA = mapOf("adelante" to "Adelante", "atras" to "Atrás", "izq" to "Izq.", "der" to "Der.", "saltar" to "Saltar", "agachar" to "Agachar", "correr" to "Correr",
    "inventario" to "Inv.", "soltar" to "Soltar", "chat" to "Chat", "comando" to "Coman.", "f3" to "Debug", "perspectiva" to "Cámara", "ocultar_hud" to "HUD", "pausa" to "Pausa",
    "atacar" to "Atacar", "usar" to "Usar", "clic_central" to "Elegir")

/** Una tecla o clic puede tener un nombre "de juego" (la W es "adelante"): se guarda siempre con ese nombre para que el botón diga "Saltar" y no "Espacio". */
fun canonico(id: String): String {
    val t = AccionRegistro.get(id)?.tecla ?: return id
    if (t.contains("+")) return id
    return AccionRegistro.todas().firstOrNull { it.mod == null && it.tecla == t && !it.id.startsWith("tecla:") }?.id ?: id
}

/** Teclado dibujado como uno real (QWERTY) y, a la derecha, un ratón con sus clics. Cada tecla es un botón y debajo dice qué hace en Minecraft; las elegidas se marcan en verde. */
@Composable
fun TecladoVisual(marcadas: Set<String>, onSel: (String) -> Unit) {
    val u = 36   // lado de una tecla en dp; las teclas anchas son múltiplos exactos, así todas las filas terminan en el mismo borde
    @Composable fun tecla(id: String, txt: String, k: Float = 1f) {
        val c = canonico(id); val on = c in marcadas; val cap = LEYENDA[c]
        BotonObs({ onSel(id) }, Modifier.width((k * (u + 3) - 3).dp).height(u.dp), contentPadding = PaddingValues(0.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(txt, fontSize = if (cap != null) 11.sp else 12.sp, maxLines = 1, color = if (on) Obs.Verde else Color.White)
                if (cap != null) Text(cap, fontSize = 7.sp, maxLines = 1, softWrap = false, color = if (on) Obs.Verde else Obs.Oro)
            }
        }
    }
    @Composable fun hueco(k: Float) { Spacer(Modifier.width((k * (u + 3) - 3).dp)) }
    val sp = Arrangement.spacedBy(3.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = sp) {
            Row(horizontalArrangement = sp) {                                   // Esc · F1-F4 · F5-F8 · F9-F12 (agrupadas de a cuatro, como en un teclado real)
                tecla("tecla:escape", "Esc"); hueco(0.5f)
                for (i in 1..4) tecla("tecla:f$i", "F$i"); hueco(0.5f)
                for (i in 5..8) tecla("tecla:f$i", "F$i"); hueco(0.5f)
                for (i in 9..12) tecla("tecla:f$i", "F$i")
            }
            Row(horizontalArrangement = sp) {
                tecla("tecla:grave.accent", "`"); for (c in "1234567890") tecla("tecla:$c", "$c"); tecla("tecla:minus", "-"); tecla("tecla:equal", "="); tecla("tecla:backspace", "Borrar", 2f)
            }
            Row(horizontalArrangement = sp) {
                tecla("tecla:tab", "Tab", 1.5f); for (c in "qwertyuiop") tecla("tecla:$c", c.uppercase()); tecla("tecla:left.bracket", "["); tecla("tecla:right.bracket", "]"); tecla("tecla:backslash", "\\", 1.5f)
            }
            Row(horizontalArrangement = sp) {
                tecla("tecla:caps.lock", "Bloq", 1.75f); for (c in "asdfghjkl") tecla("tecla:$c", c.uppercase()); tecla("tecla:semicolon", ";"); tecla("tecla:apostrophe", "'"); tecla("tecla:enter", "Intro", 2.25f)
            }
            Row(horizontalArrangement = sp) {
                tecla("tecla:left.shift", "Shift", 2.25f); for (c in "zxcvbnm") tecla("tecla:$c", c.uppercase()); tecla("tecla:comma", ","); tecla("tecla:period", "."); tecla("tecla:slash", "/"); tecla("tecla:right.shift", "Shift", 2.75f)
            }
            Row(horizontalArrangement = sp) {
                tecla("tecla:left.control", "Ctrl", 1.5f); tecla("tecla:left.alt", "Alt", 1.5f); tecla("tecla:space", "Espacio", 7f); tecla("tecla:right.alt", "Alt", 1.5f); tecla("tecla:right.control", "Ctrl", 1.5f)
            }
        }
        Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Ratón", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {   // los tres botones del ratón, del mismo tamaño y en el orden real
                for ((id, n) in listOf("atacar" to "Izq.", "clic_central" to "Rueda", "usar" to "Der.")) {
                    val on = id in marcadas
                    BotonObs({ onSel(id) }, Modifier.width(47.dp).height(54.dp), contentPadding = PaddingValues(0.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(n, fontSize = 12.sp, maxLines = 1, color = if (on) Obs.Verde else Color.White)
                            Text(LEYENDA[id] ?: "", fontSize = 8.sp, maxLines = 1, softWrap = false, color = if (on) Obs.Verde else Obs.Oro)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Flechas", fontSize = 13.sp)
            Column(verticalArrangement = sp, horizontalAlignment = Alignment.CenterHorizontally) {
                tecla("tecla:up", "^")
                Row(horizontalArrangement = sp) { tecla("tecla:left", "<"); tecla("tecla:down", "v"); tecla("tecla:right", ">") }
            }
        }
    }
}

/** Selector único de teclado y ratón: el teclado dibujado (con lo que hace cada tecla), un buscador y, si quieres, una combinación de hasta 3 teclas a la vez. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PanelTeclas(valor: String, extras: List<Pair<String, String>>, conNinguna: Boolean, onSel: (String) -> Unit, onCerrar: () -> Unit) {
    val inicial = valor.split("+").filter { it.isNotEmpty() }.map { canonico(it) }
    var combo by remember { mutableStateOf(inicial.size > 1) }
    var elegidas by remember { mutableStateOf(inicial) }
    var texto by remember { mutableStateOf("") }
    fun toca(id: String) {
        if (AccionRegistro.get(id) == null) { onSel(id); return }   // perfil u objeto: no son teclas
        val c = canonico(id)
        if (!combo) onSel(c) else elegidas = if (c in elegidas) elegidas - c else if (elegidas.size < 3) elegidas + c else elegidas
    }
    val q = if (combo) "" else sinAcentos(texto.trim())
    Column(Modifier.width(800.dp).panelMC(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!combo) CajaTexto(texto, { texto = it }, "Buscar: saltar, F3, inventario...", Modifier.weight(1f))
            else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {   // en combinación el buscador cede su sitio a las teclas elegidas
                Text(if (elegidas.isEmpty()) "Toca hasta 3 teclas: se pulsan a la vez." else "Se pulsan juntas:", fontSize = 12.sp, color = TxSuave)
                elegidas.forEachIndexed { i, id ->
                    if (i > 0) Text("+", fontSize = 16.sp)
                    Box(Modifier.background(Color.Black).padding(PX_MC).background(Color(0xFF555555)).padding(10.dp, 5.dp)) { Text(AccionRegistro.get(id)?.corto ?: id, fontSize = 14.sp, color = Obs.Verde) }
                }
            }
            if (combo) BotonObs({ onSel(elegidas.joinToString("+")) }, Modifier.width(100.dp), enabled = elegidas.isNotEmpty()) { Text("Listo", fontSize = 13.sp, color = Obs.Verde) }
            BotonObs({ combo = !combo; elegidas = if (combo) elegidas else emptyList(); texto = "" }, Modifier.width(if (combo) 150.dp else 190.dp)) { Text(if (combo) "Una sola" else "Combinar teclas", fontSize = 12.sp, color = if (combo) Obs.Verde else Color.White) }
            if (conNinguna) BotonObs({ onSel("") }, Modifier.width(100.dp)) { Text("Ninguna", fontSize = 12.sp, color = Color.White) }
            BotonObs({ onCerrar() }, Modifier.width(44.dp)) { Text("X", fontSize = 14.sp, color = Color.White) }
        }
        if (q.isNotEmpty()) {
            val todo = extras + (AccionRegistro.todas().filter { it.mod == null } + AccionRegistro.teclas).map { it.id to it.nombre }
            val res = todo.filter { sinAcentos(it.second).contains(q) }.distinctBy { canonico(it.first) }.take(15)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, n) in res) BotonObs({ toca(k) }, Modifier.width(150.dp), contentPadding = PaddingValues(4.dp, 2.dp)) { Text(n, fontSize = 12.sp, maxLines = 2, color = if (canonico(k) in elegidas) Obs.Verde else Color.White) }
            }
            if (res.isEmpty()) Text("No hay resultados. Prueba con otra palabra.", fontSize = 12.sp, color = Obs.Oro)
        } else {
            TecladoVisual((if (combo) elegidas else inicial).toSet()) { toca(it) }
            if (extras.isNotEmpty()) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Más:", fontSize = 12.sp, color = TxSuave, modifier = Modifier.align(Alignment.CenterVertically))
                for ((k, n) in extras) BotonObs({ toca(k) }, Modifier.width(150.dp).height(32.dp), contentPadding = PaddingValues(4.dp, 2.dp)) { Text(n, fontSize = 11.sp, maxLines = 1, color = Color.White) }
            }
        }
    }
}

/** Elegir una acción: el botón muestra la elegida y abre el selector de teclado y ratón (o, en las listas cortas, una lista sencilla). */
@Composable
fun SelectorAccion(titulo: String, valor: String, opciones: List<Pair<String, String>>, onSel: (String) -> Unit, conNinguna: Boolean = false, compacto: Boolean = false, arriba: Boolean = !compacto) {
    var abierto by remember { mutableStateOf(Acc.abrirTeclado && !compacto) }
    val pref = opciones.any { it.first.startsWith("a:") }   // las opciones de rueda llevan "a:" (acción) o "p:" (perfil)
    val actual = if (valor.removePrefix("a:").startsWith("msg:")) "Mensaje: " + valor.removePrefix("a:").drop(4) else opciones.firstOrNull { it.first == valor }?.second ?: AccionRegistro.get(valor.removePrefix("a:"))?.nombre ?: valor.ifEmpty { "(ninguna)" }
    if (arriba) Column(Modifier.fillMaxWidth()) {   // el título va encima y el botón dice solo la elección: "Al tocar" / "[" 
        Text(titulo, fontSize = 12.sp, color = Color.White)
        BotonObs({ abierto = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(6.dp, 2.dp)) { Text(actual, fontSize = 13.sp, maxLines = 1, color = Color.White) }
    } else BotonObs({ abierto = true }, Modifier.width(150.dp), contentPadding = PaddingValues(6.dp, 2.dp)) {
        Text("$titulo: $actual", fontSize = 12.sp, maxLines = 2, color = Color.White)
    }
    if (abierto) androidx.compose.ui.window.Dialog({ abierto = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        if (compacto) Column(Modifier.width(640.dp).panelMC(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(titulo, fontSize = 15.sp, modifier = Modifier.weight(1f))
                BotonObs({ abierto = false }, Modifier.width(44.dp)) { Text("X", fontSize = 14.sp, color = Color.White) }
            }
            @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, n) in opciones) BotonObs({ onSel(k); abierto = false }, Modifier.width(196.dp), contentPadding = PaddingValues(4.dp, 2.dp)) { Text(n, fontSize = 12.sp, maxLines = 2, color = if (k == valor) Obs.Verde else Color.White) }
            }
        } else {
            val extras = opciones.filter { val r = it.first.removePrefix("a:"); it.first.startsWith("p:") || r == "equipar" || r.startsWith("msg:") || AccionRegistro.get(r)?.mod != null }.map { (if (it.first.startsWith("p:")) it.first else it.first.removePrefix("a:")) to it.second }
            PanelTeclas(valor.removePrefix("a:"), extras, conNinguna, { id -> onSel(if (pref && id.isNotEmpty() && !id.startsWith("p:")) "a:$id" else id); abierto = false }, { abierto = false })
        }
    }
}

/** Lista corta de opciones (sin buscador): mismo cuadro que SelectorAccion, estilo Bedrock. */
@Composable
fun Selector(titulo: String, valor: String, opciones: List<Pair<String, String>>, onSel: (String) -> Unit) {
    SelectorAccion(titulo, valor, opciones, onSel, compacto = true, arriba = false)
}

@Composable
fun Deslizador(titulo: String, v: Float, rango: ClosedFloatingPointRange<Float>, onIni: () -> Unit, modifier: Modifier = Modifier.width(150.dp), onCambio: (Float) -> Unit) {
    var nuevo by remember { mutableStateOf(true) }
    val cambio by rememberUpdatedState(onCambio); val ini by rememberUpdatedState(onIni); val rg by rememberUpdatedState(rango)
    val frac = ((v - rango.start) / (rango.endInclusive - rango.start)).coerceIn(0f, 1f)
    Column(modifier) {
        Text("$titulo: ${"%.2f".format(v)}", fontSize = 12.sp)
        Canvas(Modifier.fillMaxWidth().height(24.dp).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent(); val ch = ev.changes.first()
                    if (ch.pressed) {
                        if (nuevo) { ini(); nuevo = false }
                        cambio(rg.start + (ch.position.x / size.width).coerceIn(0f, 1f) * (rg.endInclusive - rg.start)); ch.consume()
                    } else nuevo = true
                }
            }
        }) {
            val th = size.height * 0.62f; val y0 = (size.height - th) / 2f
            drawRect(Color.Black, Offset(0f, y0), Size(size.width, th))
            drawRect(Color(0xFF3A3A3A), Offset(4f, y0 + 4f), Size(size.width - 8f, th - 8f))
            if (frac > 0.02f) drawRect(Obs.Verde, Offset(4f, y0 + 4f), Size((size.width - 8f) * frac, th - 8f))
            sprite("slider_button_default", Offset(size.width * frac, size.height / 2f), size.height * 0.5f)
        }
    }
}

/** Etiqueta pequeña con borde: el mismo aspecto para dispositivos, teclas y botones asignados. */
@Composable
fun Chip(texto: String, color: Color, modifier: Modifier = Modifier) {
    Text(texto, fontSize = 11.sp, color = color, maxLines = 1, softWrap = false,
        modifier = modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp))
}

/** La barra de abajo del editor con teclado o mando: cada tecla o botón y lo que hace (solo cuando se usa uno). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AyudaFisica(modifier: Modifier, conControl: Boolean) {
    val ctx = LocalContext.current
    val disp = remember(ctx) { EntradaFisica.dispositivos(ctx) }
    val siguiente = MapaFisico.nombre("siguiente")
    val anterior = MapaFisico.nombre("anterior")
    val opciones = MapaFisico.nombre("opciones")
    val deshacer = MapaFisico.nombre("deshacer")
    val rapido = MapaFisico.nombre("rapido")
    val mas = MapaFisico.nombre("tamano_mas")
    val menos = MapaFisico.nombre("tamano_menos")
    val salir = MapaFisico.nombre("salir")
    val partes = buildList {
        add(Traduccion.tClave("$siguiente · $anterior") to Traduccion.t("Seleccionar"))
        if (conControl) {
            add(Traduccion.t("Flechas · WASD") to Traduccion.t("Mover con teclado"))
            add(Traduccion.t("Joystick · Cruceta") to Traduccion.t("Mover con mando"))
            add(rapido to Traduccion.t("Más rápido"))
            add("$mas · $menos" to Traduccion.t("Tamaño"))
            add(opciones to Traduccion.t("Opciones"))
        }
        add(deshacer to Traduccion.t("Deshacer"))
        add(salir to Traduccion.t("Salir"))
    }
    FlowRow(modifier.background(Color(0xE6110C1A)).border(2.dp, Obs.Verde.copy(alpha = 0.7f)).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp), maxLines = 4) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            disp.etiquetas()
        }
        partes.forEach { (tecla, que) ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(tecla, Obs.Verde)
                Text(que, fontSize = 11.sp, color = Color.White, maxLines = 1, softWrap = false)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun Editar(inicial: Perfil, nombresPerfiles: List<String>, guardar: (Perfil) -> Unit, restablecer: (String) -> Unit, salir: () -> Unit) {
    var p by remember(inicial) { mutableStateOf(inicial) }
    val deshacer = remember(inicial) { mutableStateListOf<Perfil>() }
    var sel by remember { mutableStateOf<String?>(null) }
    var sucio by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var abierto by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var selSector by remember { mutableStateOf<Int?>(null) }
    var avanzado by remember { mutableStateOf(false) }
    var pest by remember { mutableIntStateOf(0) }
    LaunchedEffect(sel) { pest = 0; avanzado = false }
    var catalogo by remember { mutableStateOf(false) }
    var vista by remember { mutableStateOf("juego") }   // qué se está editando: la pantalla de juego o la del inventario
    val tm = rememberTextMeasurer()
    var confirmar by remember { mutableStateOf(false) }
    var confirmarReset by remember { mutableStateOf(false) }
    fun intentarSalir() { if (sucio) confirmar = true else salir() }
    BackHandler { if (abierto) abierto = false else intentarSalir() }
    DisposableEffect(Unit) { Acc.editando = true; onDispose { Acc.editando = false } }

    fun push() { deshacer.add(p); if (deshacer.size > 50) deshacer.removeAt(0); sucio = true }
    fun mod(f: (Control) -> Control) { p = p.copy(controles = p.controles.map { if (it.id == sel) f(it) else it }) }
    fun undo(): Boolean {
        if (deshacer.isEmpty()) return false
        p = deshacer.removeAt(deshacer.size - 1); sel = sel?.takeIf { s -> p.controles.any { it.id == s } }; return true
    }
    val c = p.controles.firstOrNull { it.id == sel }
    // Los gestos se registran una sola vez: NO pueden leer valores calculados al componer (quedarían con las posiciones viejas y el control ya no se dejaría agarrar
    // donde se soltó). Por eso leen el perfil actual a través de esta función, y se reinician cuando se guarda (cambia `inicial`).
    fun vistaAhora() = p.copy(controles = p.controles.filter { it.tipo != "camara" && it.contexto == vista })
    val enVista = vistaAhora()
    val acciones = (AccionRegistro.todas() + AccionRegistro.teclas).map { it.id to (it.nombre + (it.mod?.let { m -> " [$m]" } ?: "")) }
    val conNinguna = listOf("" to "(ninguna)") + acciones
    val accionesSector = listOf("a:equipar" to "Equipar un objeto", "a:msg:" to "Mensaje o comando") + acciones.map { "a:" + it.first to it.second } + nombresPerfiles.map { "p:$it" to "Perfil: $it" }
    val izq = (c?.x ?: 0.3f) > 0.5f      // el cajón se abre del lado contrario al control elegido
    val lado = if (izq) Alignment.CenterStart else Alignment.CenterEnd

    // Obsidian (entrada-fisica): el lienzo con teclado y mando (con el cajón cerrado). Tab, LB y RB eligen el control
    // siguiente o el anterior; las flechas, la cruceta o el stick lo mueven (Mayús: más rápido); + y -, o los
    // gatillos, cambian su tamaño; Enter o A abren sus opciones; Ctrl+Z o Y deshacen. B o Esc cierran o salen.
    val focoLienzo = remember { androidx.compose.ui.focus.FocusRequester() }
    var ayudaFisica by remember { mutableStateOf(false) }   // una tecla o un botón físico: aparece la barra que dice qué hace cada uno
    var mapaAbierto by remember { mutableStateOf(false) }
    var capturando by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(abierto) { if (!abierto) runCatching { focoLienzo.requestFocus() } }
    fun teclaLienzo(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        ayudaFisica = true
        val n0 = e.nativeKeyEvent
        if (capturando != null && n0.action == android.view.KeyEvent.ACTION_DOWN) {
            MapaFisico.capturar(capturando!!, n0.keyCode, n0.metaState)
            capturando = null
            Sonidos.click()
            return true
        }
        if (abierto || catalogo || confirmar || confirmarReset || mapaAbierto) return false
        val n = e.nativeKeyEvent
        if (n.action != android.view.KeyEvent.ACTION_DOWN) return false
        val rapido = n.isShiftPressed || n.keyCode == android.view.KeyEvent.KEYCODE_SHIFT_RIGHT ||
            n.keyCode == MapaFisico.codigo("rapido")
        val lista = vistaAhora().controles
        fun mover(dx: Float, dy: Float): Boolean {
            if (sel == null) return false
            if (n.repeatCount == 0) push()
            val paso = if (rapido) 0.05f else 0.01f
            mod { k -> k.copy(x = (k.x + dx * paso).coerceIn(0f, 1f), y = (k.y + dy * paso).coerceIn(0f, 1f)) }
            return true
        }
        fun tamano(f: Float): Boolean {
            if (sel == null) return false
            if (n.repeatCount == 0) push()
            mod { k -> if (k.tipo == "camara") k.copy(ancho = (k.ancho * f).coerceIn(0.1f, 1f), alto = (k.alto * f).coerceIn(0.1f, 1f))
                       else k.copy(tam = (k.tam * f).coerceIn(0.05f, 0.5f)) }
            return true
        }
        fun seleccionar(anterior: Boolean): Boolean {
            if (lista.isEmpty()) return false
            val i = lista.indexOfFirst { it.id == sel }
            val j = if (anterior) (if (i <= 0) lista.size - 1 else i - 1) else (i + 1) % lista.size
            sel = lista[j].id; selSector = null; Sonidos.click(); return true
        }
        fun abrirOpciones(): Boolean {
            if (sel == null) return false
            Sonidos.click(); tab = 1; abierto = true; return true
        }
        val codSiguiente = MapaFisico.codigo("siguiente")
        val codAnterior = MapaFisico.codigo("anterior")
        val codOpciones = MapaFisico.codigo("opciones")
        val codDeshacer = MapaFisico.codigo("deshacer")
        val codMas = MapaFisico.codigo("tamano_mas")
        val codMenos = MapaFisico.codigo("tamano_menos")
        val codSalir = MapaFisico.codigo("salir")
        return when (n.keyCode) {
            android.view.KeyEvent.KEYCODE_TAB -> seleccionar(n.isShiftPressed || (MapaFisico.meta("anterior") and n.metaState) != 0)
            codSiguiente -> seleccionar(false)
            codAnterior -> seleccionar(true)
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> mover(-1f, 0f)
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> mover(1f, 0f)
            android.view.KeyEvent.KEYCODE_DPAD_UP -> mover(0f, -1f)
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> mover(0f, 1f)
            android.view.KeyEvent.KEYCODE_PLUS, android.view.KeyEvent.KEYCODE_EQUALS, android.view.KeyEvent.KEYCODE_NUMPAD_ADD,
            android.view.KeyEvent.KEYCODE_PAGE_UP, codMas -> tamano(1.06f)
            android.view.KeyEvent.KEYCODE_MINUS, android.view.KeyEvent.KEYCODE_NUMPAD_SUBTRACT,
            android.view.KeyEvent.KEYCODE_PAGE_DOWN, codMenos -> tamano(1f / 1.06f)
            android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER,
            codOpciones -> abrirOpciones()
            codDeshacer, android.view.KeyEvent.KEYCODE_BUTTON_Y -> undo()
            android.view.KeyEvent.KEYCODE_Z -> if (n.isCtrlPressed) undo() else false
            codSalir -> { intentarSalir(); true }
            else -> false
        }
    }

    Box(Modifier.fillMaxSize()
        .focusRequester(focoLienzo)
        .onPreviewKeyEvent { teclaLienzo(it) }
        .pointerInput(Unit) {   // un dedo devuelve el control táctil: la barra de ayuda física se retira
            awaitEachGesture { awaitFirstDown(requireUnconsumed = false); ayudaFisica = false }
        }
        .focusable()) {
        if (ayudaFisica && !abierto) AyudaFisica(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), sel != null)
        Canvas(Modifier.fillMaxSize()
            .pointerInput(inicial) {   // pellizco con dos dedos: agranda o achica el control elegido
                awaitEachGesture {
                    var prev = 0f; var empezado = false
                    do {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        val dedos = ev.changes.filter { it.pressed }
                        if (dedos.size >= 2 && sel != null) {
                            val d = (dedos[0].position - dedos[1].position).getDistance()
                            if (prev > 0f && d > 0f) {
                                if (!empezado) { push(); empezado = true }
                                val f = (d / prev).coerceIn(0.8f, 1.25f)
                                mod { k -> if (k.tipo == "camara") k.copy(ancho = (k.ancho * f).coerceIn(0.1f, 1f), alto = (k.alto * f).coerceIn(0.1f, 1f))
                                           else k.copy(tam = (k.tam * f).coerceIn(0.05f, 0.5f)) }
                            }
                            prev = d
                            ev.changes.forEach { it.consume() }
                        } else prev = 0f
                    } while (ev.changes.any { it.pressed })
                }
            }
            .pointerInput(inicial) { detectTapGestures { o ->
                val rc = p.controles.firstOrNull { it.id == sel && it.tipo == "radial" }
                val hs = rc?.let { hitRueda(it, o, size.width.toFloat(), size.height.toFloat()) }
                if (rc != null && hs != null) {
                    Sonidos.click()
                    if (rc.vinculada) selSector = null   // espejo de la hotbar: sus 9 opciones no se editan una a una
                    else if (hs >= rc.sectores.size) { push(); p = p.copy(controles = p.controles.map { k -> if (k.id == rc.id) k.copy(sectores = k.sectores + Sector("", "equipar", null, "golden_apple")) else k }); selSector = rc.sectores.size }
                    else selSector = hs
                    tab = 1; abierto = true
                    return@detectTapGestures
                }
                selSector = null
                val k = hit(vistaAhora(), o, size.width.toFloat(), size.height.toFloat())
                if (k?.tipo == "camara" && abierto && tab == 0) return@detectTapGestures   // creando algo: tocar vacío no abre la cámara
                sel = k?.id
                if (sel != null) { Sonidos.click(); tab = 1; abierto = true } else abierto = false } }
            .pointerInput(inicial) {   // arrastre directo: el control sigue al dedo desde el primer píxel (sin la "holgura" de detectDragGestures)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    var raw = Offset.Zero
                    var mov: String? = null
                    var marca: String? = null
                    val jc = p.controles.firstOrNull { it.id == sel && it.tipo == "joystick" && it.correr }
                    val enMarca = jc != null && (down.position - Offset(jc.x * w, jc.y * h - jc.tam * h / 2 * jc.alturaAuto)).getDistance() <= jc.tam * h / 2 * 0.8f
                    val alt0 = jc?.alturaAuto ?: 0f
                    if (enMarca) marca = jc!!.id
                    else { val k = hit(vistaAhora(), down.position, w, h)?.takeIf { it.tipo != "camara" || it.id == sel }; if (k != null) { mov = k.id; raw = Offset(k.x * w, k.y * h) } }   // la cámara solo se mueve si ya está elegida
                    if (mov == null && marca == null) return@awaitEachGesture
                    var anterior = down.position; var empezo = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.count { it.pressed } > 1) return@awaitEachGesture   // dos dedos: lo gestiona el pellizco
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        if (!ch.pressed) return@awaitEachGesture
                        val d = ch.position - anterior; anterior = ch.position
                        if (!empezo && (ch.position - down.position).getDistance() < 4f) continue     // un temblor mínimo sigue siendo un toque
                        if (!empezo) { empezo = true; push(); if (mov != null) sel = mov; abierto = false }
                        ch.consume()
                        raw += d
                        if (marca != null) {
                            p = p.copy(controles = p.controles.map { k -> if (k.id == marca) { val nueva = (alt0 - raw.y / (k.tam * h / 2)).coerceIn(1.05f, alturaMaxAuto(k))   // relativo: parte de la altura que ya tenía y sigue lo que el dedo sube o baja
                                if ((nueva * 12).toInt() != (k.alturaAuto * 12).toInt()) Haptica.tic()   // un "clic" por cada paso: se siente cómo sube y baja
                                k.copy(alturaAuto = nueva) } else k })
                        } else {
                            val gx = 0.005f; val gy = gx * w / h      // rejilla fina: coloca con precisión sin que el control "salte"
                            val nx = (((raw.x / w) / gx).roundToInt() * gx).coerceIn(0f, 1f)
                            val ny = (((raw.y / h) / gy).roundToInt() * gy).coerceIn(0f, 1f)
                            p = p.copy(controles = p.controles.map { if (it.id == mov) it.copy(x = nx, y = ny) else it })
                        }
                    }
                }
            }) {
            for (k in enVista.controles.filter { it.tipo != "camara" && it.id != sel } + enVista.controles.filter { it.tipo != "camara" && it.id == sel }) dibujarControl(k, null, tm, k.id == sel)   // la cámara siempre debajo; el control elegido, encima
            p.controles.firstOrNull { it.id == sel && it.tipo == "radial" }?.let { ruedaEdicion(it, selSector, tm) }
        }
        if (c != null && !catalogo && c.tipo != "joystick" && c.tipo != "camara" && selSector == null) {
            val puedeBorrar = c.tipo != "hotbar" || c.contexto == "juego"
            val puedeDup = c.tipo != "hotbar" && c.tipo != "modos"
            if (puedeBorrar || puedeDup) BarraRapida(c, puedeDup, puedeBorrar, {
                push(); val n = c.copy(id = "c" + System.currentTimeMillis(), x = (c.x + 0.05f).coerceIn(0.03f, 0.97f), y = (c.y + 0.08f).coerceIn(0.05f, 0.95f))
                p = p.copy(controles = p.controles + n); sel = n.id; Haptica.tic()
            }, { push(); p = p.copy(controles = p.controles - c); sel = null; selSector = null; Haptica.fuerte() })
        }
        if (catalogo) CatalogoAnadir(p.controles.any { it.tipo == "hotbar" && it.contexto == vista }, p.controles.any { it.tipo == "modos" }, vista == "inventario", { t ->
            catalogo = false; push()
            val n = (if (t == "tecla") controlPorDefecto("boton", 0.5f, 0.5f).copy(accion = "tecla:e") else if (t == "mensajes") mensajesRapidos(0.5f, 0.5f, "c" + System.currentTimeMillis()) else controlPorDefecto(t, 0.5f, 0.5f)).copy(contexto = vista)
            p = p.copy(controles = p.controles + n); sel = n.id; abierto = true }, { catalogo = false })
        if (confirmarReset) androidx.compose.ui.window.Dialog({ confirmarReset = false }) {
            Column(Modifier.background(Color(0xFF3A3A3A)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (vista == "inventario") "¿Volver al inventario original?" else "¿Volver al diseño original?", fontSize = 16.sp)
                Text(if (vista == "inventario") "Se pierden tus cambios del inventario, que es el mismo en todos los perfiles." else "Se pierden tus cambios de este perfil.", fontSize = 13.sp, color = Color(0xFFE8E8E8))
                BotonObs({ confirmarReset = false; restablecer(vista); salir() }, Modifier.fillMaxWidth().height(44.dp)) { Text("Restablecer", fontSize = 14.sp, color = Obs.Verde) }
                BotonObs({ confirmarReset = false }, Modifier.fillMaxWidth().height(44.dp)) { Text("Cancelar", fontSize = 14.sp, color = Color.White) }
            }
        }
        if (mapaAbierto) androidx.compose.ui.window.Dialog({ mapaAbierto = false; capturando = null }) {
            val ctx = LocalContext.current
            val disp = remember(ctx) { EntradaFisica.dispositivos(ctx) }
            Column(Modifier.background(Color(0xFF191423)).widthIn(max = 520.dp).heightIn(max = 560.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(Traduccion.t("Botones físicos"), fontSize = 17.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro,
                            modifier = Modifier.weight(1f))
                        disp.etiquetas()
                    }
                    Text(Traduccion.t("Pulsa Capturar y luego la tecla o el botón que quieras usar. Mover sigue siendo con flechas, cruceta o stick."),
                        fontSize = 11.sp, color = Color(0xFFE8E8E8), modifier = Modifier.notaBarra(Obs.Verde))
                    Text(Traduccion.t("Movimiento (siempre disponible)"), fontSize = 12.sp, color = Obs.Lila)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip(Traduccion.t("Flechas · WASD"), Obs.Verde)
                        Chip(Traduccion.t("Joystick · Cruceta"), Obs.Verde)
                    }
                    Text(Traduccion.t("Asignaciones"), fontSize = 12.sp, color = Obs.Lila)
                    for (a in MapaFisico.acciones) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip(MapaFisico.nombre(a.id), if (capturando == a.id) Obs.Oro else Obs.Verde,
                                Modifier.widthIn(min = 76.dp))
                            Text(Traduccion.t(a.etiqueta), fontSize = 12.sp, color = Color.White,
                                modifier = Modifier.weight(1f))
                            BotonObs({ capturando = a.id }, Modifier.width(92.dp), contentPadding = PaddingValues(4.dp, 2.dp)) {
                                Text(if (capturando == a.id) Traduccion.t("Pulsa...") else Traduccion.t("Capturar"),
                                    fontSize = 11.sp, color = if (capturando == a.id) Obs.Oro else Obs.Verde)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().background(Color(0xFF120E1C)).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BotonObs({ MapaFisico.restablecer(); Sonidos.click() }, Modifier.weight(1f).height(40.dp), contentPadding = PaddingValues(6.dp, 2.dp)) {
                        Text(Traduccion.t("Restablecer"), fontSize = 12.sp, color = Color.White)
                    }
                    BotonObs({ mapaAbierto = false; capturando = null }, Modifier.weight(1f).height(40.dp), contentPadding = PaddingValues(6.dp, 2.dp)) {
                        Text(Traduccion.t("Listo"), fontSize = 12.sp, color = Obs.Verde)
                    }
                }
            }
        }
        if (confirmar) androidx.compose.ui.window.Dialog({ confirmar = false }) {
            Column(Modifier.background(Color(0xFF3A3A3A)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tienes cambios sin guardar", fontSize = 16.sp)
                Text("¿Qué quieres hacer?", fontSize = 13.sp, color = TxSuave)
                BotonObs({ guardar(p); confirmar = false; salir() }, Modifier.fillMaxWidth().height(44.dp)) { Text("Guardar y salir", fontSize = 14.sp, color = Obs.Verde) }
                BotonObs({ confirmar = false; salir() }, Modifier.fillMaxWidth().height(44.dp)) { Text("Salir sin guardar", fontSize = 14.sp, color = Color.White) }
                BotonObs({ confirmar = false }, Modifier.fillMaxWidth().height(44.dp)) { Text("Seguir editando", fontSize = 14.sp, color = Color.White) }
            }
        }
        if (!abierto) {
            Muesca(true, izq, { abierto = true }, Modifier.align(lado))
            if (!catalogo) Text("MODO EDICIÓN" + (if (vista == "inventario") "  ·  el inventario es el mismo en todos los perfiles" else "") + (if (sel != null) "  ·  pellizca para cambiar el tamaño" else "") + if (sucio) "  ● sin guardar" else "", fontSize = 12.sp, color = if (sucio) Obs.Oro else Obs.Lila, modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
            if (false) Text("● sin guardar", fontSize = 12.sp, color = Obs.Oro, modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
        }
        AnimatedVisibility(abierto && !catalogo, Modifier.align(lado),
            enter = slideInHorizontally { if (izq) -it else it }, exit = slideOutHorizontally { if (izq) -it else it }) {
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (!izq) Muesca(true, false, { abierto = false }, flecha = ">")
            Column(Modifier.width(344.dp).fillMaxHeight()
                .drawBehind { drawRect(Color(0xF0110C1A)); panel9("editor_panel", Offset.Zero, size, 3, PX_MC.toPx()) }
                .padding(12.dp)
                .pointerInput(Unit) { detectTapGestures { } }
                ,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val pad = PaddingValues(6.dp, 2.dp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Conmutador("En el juego", "En el inventario", vista == "inventario", Modifier.weight(1f)) { v -> vista = if (v) "inventario" else "juego"; sel = null; selSector = null }
                    BotonObs({ if (deshacer.isNotEmpty()) { p = deshacer.removeAt(deshacer.size - 1); sel = sel?.takeIf { s -> p.controles.any { it.id == s } } } },
                        Modifier.width(96.dp), enabled = deshacer.isNotEmpty(), contentPadding = pad) { Text("Deshacer", fontSize = 12.sp, color = Color.White) }
                    BotonObs({ mapaAbierto = true; capturando = null }, Modifier.width(96.dp), contentPadding = pad) { Text(Traduccion.t("Botones"), fontSize = 12.sp, color = Obs.Verde) }
                }
                when (if (c == null) 0 else 1) {
                    0 -> {
                        Text("Toca un control de la pantalla para editarlo.", fontSize = 12.sp, color = Color(0xFFE8E8E8), modifier = Modifier.fillMaxWidth().notaBarra())
                        BotonObs({ catalogo = true }, Modifier.fillMaxWidth().height(46.dp), contentPadding = pad) { Text("+ Añadir un control", fontSize = 14.sp, color = Obs.Verde) }
                        // Zurdos: pasa cada control al lado contrario (menos la hotbar, que va centrada). Se puede deshacer.
                        BotonObs({ push(); val ctx = if (vista == "inventario") "inventario" else "juego"
                            p = p.copy(controles = p.controles.map { k -> if (k.tipo != "hotbar" && k.contexto == ctx) k.copy(x = 1f - k.x) else k }) },
                            Modifier.fillMaxWidth().height(40.dp), contentPadding = pad) { Text("Invertir izquierda y derecha", fontSize = 13.sp, color = Color.White) }
                        var suenan by remember { mutableStateOf(Acc.sonidos) }
                        Interruptor(suenan, "Sonidos de los controles", nota = "Solo las selecciones y los radiales; golpear, saltar o agacharse nunca suenan.") { v -> suenan = v; Acc.sonidos = v; Acc.guardarSonidos(v); Sonidos.activos = v }
                    }
                    1 -> if (c == null) Text("Toca un control de la pantalla para editarlo. Arrástralo para moverlo.", fontSize = 13.sp, color = TxSuave, modifier = Modifier.fillMaxWidth()) else {
                        val si = if (c.tipo == "radial" && !c.vinculada) selSector?.takeIf { it < c.sectores.size } else null
                        val fijo = c.tipo == "joystick" || c.tipo == "camara"
                        val fila = c.tipo == "boton" || c.tipo == "deslizar" || c.tipo == "radial"
                        if (si != null) {
                            BotonObs({ selSector = null }, Modifier.fillMaxWidth(), contentPadding = pad) { Text("< Volver a la rueda", fontSize = 12.sp, color = Color.White) }
                                    val s = c.sectores[si]
                                    val v = s.perfil?.let { "p:$it" } ?: s.accion?.let { "a:$it" } ?: ""
                                    Text("Opción ${si + 1} de ${c.sectores.size} de la rueda", fontSize = 14.sp, color = Obs.Oro, modifier = Modifier.fillMaxWidth())
                                    SelectorAccion("Al elegirla", v, accionesSector, { x ->
                                        push()
                                        val ns = if (x.startsWith("p:")) Sector("", null, x.drop(2), s.icono) else Sector("", x.drop(2), null, s.icono ?: if (x == "a:equipar") "golden_apple" else null)
                                        mod { k -> k.copy(sectores = k.sectores.mapIndexed { j, o -> if (j == si) ns else o }) }
                                    })
                                    val esMsg = s.accion?.startsWith("msg:") == true
                                    var nuevoMsg by remember(si) { mutableStateOf(true) }
                                    if (esMsg) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        CampoNombre(s.etiqueta, s.accion!!.drop(4).take(8).ifEmpty { "Nombre" }, ::push, Modifier.width(110.dp)) { t -> mod { k -> k.copy(sectores = k.sectores.mapIndexed { j, o -> if (j == si) o.copy(etiqueta = t) else o }) } }
                                        Column(Modifier.weight(1f)) {
                                            Text("Mensaje o comando", fontSize = 12.sp)
                                            CajaTexto(s.accion.drop(4), { t -> if (nuevoMsg) { push(); nuevoMsg = false }; mod { k -> k.copy(sectores = k.sectores.mapIndexed { j, o -> if (j == si) o.copy(accion = "msg:" + t.take(60)) else o }) } }, "hola, GG o /lobby", Modifier.fillMaxWidth())
                                        }
                                    }
                                    if (s.accion?.startsWith("hotbar_") != true && s.accion != "equipar" && !esMsg) CampoNombre(s.etiqueta, "Sin nombre", ::push) { t -> mod { k -> k.copy(sectores = k.sectores.mapIndexed { j, o -> if (j == si) o.copy(etiqueta = t) else o }) } }
                                    if (s.accion?.startsWith("hotbar_") == true) Text("Muestra el objeto de esa ranura de tu barra: lo pone el jugador, no se elige textura.", fontSize = 12.sp, color = Color(0xFFE8E8E8), modifier = Modifier.fillMaxWidth().notaBarra())
                                    else if (!esMsg) { if (s.accion == "equipar") Text("Elige el objeto que se equipará al soltar sobre esta opción.", fontSize = 12.sp, color = Color(0xFFE8E8E8), modifier = Modifier.fillMaxWidth().notaBarra()); SelectorIcono(s.icono) { ic -> push(); mod { k -> k.copy(sectores = k.sectores.mapIndexed { j, o -> if (j == si) o.copy(icono = ic) else o }) } } }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        BotonObs({ if (si > 0) { push(); mod { k -> k.copy(sectores = k.sectores.toMutableList().also { l -> val t = l[si]; l[si] = l[si - 1]; l[si - 1] = t }) }; selSector = si - 1 } },
                                            Modifier.weight(1f), enabled = si > 0, contentPadding = pad) { Text("Antes", fontSize = 12.sp, color = Color.White) }
                                        BotonObs({ if (si < c.sectores.size - 1) { push(); mod { k -> k.copy(sectores = k.sectores.toMutableList().also { l -> val t = l[si]; l[si] = l[si + 1]; l[si + 1] = t }) }; selSector = si + 1 } },
                                            Modifier.weight(1f), enabled = si < c.sectores.size - 1, contentPadding = pad) { Text("Después", fontSize = 12.sp, color = Color.White) }
                                    }
                                    BotonObs({ if (c.sectores.size > 2) { push(); mod { k -> k.copy(sectores = k.sectores.filterIndexed { j, _ -> j != si }) }; selSector = null } },
                                        Modifier.fillMaxWidth(), enabled = c.sectores.size > 2, contentPadding = pad) { Text("Quitar esta opción", fontSize = 12.sp, color = Color.White) }
                            if (c.sectores.size <= 2) Text("La rueda necesita al menos 2 opciones.", fontSize = 12.sp, color = Color(0xFFE8E8E8), modifier = Modifier.fillMaxWidth().notaBarra())
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(nombreTipo(c.tipo) + (etiqueta(c).takeIf { it.isNotEmpty() && !fijo }?.let { " \"$it\"" } ?: ""), fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Obs.Oro, maxLines = 1, modifier = Modifier.weight(1f))
                                BotonObs({ sel = null; selSector = null; catalogo = true }, Modifier.width(120.dp), contentPadding = pad) { Text("+ Añadir", fontSize = 12.sp, color = Obs.Verde) }
                            }
                            val pestanas = if (c.tipo == "camara") listOf("Zona", "Aspecto") else listOf("Qué hace", "Cómo se ve")
                            val t = pest.coerceAtMost(pestanas.size - 1)
                            Pestanas(pestanas, t, { pest = it })
                            val nota = Color(0xFFE8E8E8)
                            val mini = Modifier.fillMaxWidth()
                            val giro: @Composable () -> Unit = { Interruptor(c.girar, if (c.girar) "Permitir rotación de cámara: sí" else "Permitir rotación de cámara: no") { v -> push(); mod { k -> k.copy(girar = v) } } }
                            when (pestanas[t]) {
                                "Qué hace", "Zona" -> { when (c.tipo) {
                                    "item" -> {
                                        Selector("Muestra", c.accion ?: "hotbar_1", listOf("hotbar_sel" to "Objeto en mano (espejo)") + (1..9).map { "hotbar_$it" to "Ranura $it" }) { a -> push(); mod { it.copy(accion = a) } }
                                        Text(if (c.accion == "hotbar_sel") "Muestra lo que tengas en la mano y lo usa: golpea con espadas y herramientas, y usa o coloca el resto." else "Enseña el objeto de esa ranura. Al tocarlo lo eliges.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                        if (c.accion != "hotbar_sel" && c.accion?.startsWith("hotbar_") == true) {
                                            // Uso rápido: el marco hace lo que pide el objeto que tenga (arco: tensar y soltar para disparar; comida: comer mientras lo mantienes;
                                            // cubo, bloque o huevo: colocar con un toque; espada: solo elegir la ranura).
                                            Interruptor(c.usoRapido, "Uso rápido", nota = if (c.usoRapido) "Al tocarlo elige la ranura y usa el objeto: arco = tensar y soltar; comida = comer; cubo o bloque = colocar." else "Al tocarlo solo elige la ranura.") { v -> push(); mod { k -> k.copy(usoRapido = v) } }
                                        }
                                    }
                                    "modos" -> {
                                        Text("Elige qué hace tocar una casilla. Es el mismo para todos tus perfiles.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                        for (m in MODOS_INV) Text("${m.nombre}: ${m.nota}", fontSize = 11.sp, color = if (m.unaVez) Obs.Oro else Color.White, modifier = mini)
                                    }
                                    "hotbar" -> {
                                        Text("Espejo de la hotbar del juego: no se duplica, pero puedes borrarla y volver a añadirla.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                        Interruptor(c.vertical, if (c.vertical) "En vertical" else "En horizontal", nota = "Cómo se pone en pantalla.") { v -> push(); mod { k -> k.copy(vertical = v) } }
                                        Text("Por ahora muestra objetos de ejemplo.", fontSize = 11.sp, color = Obs.Oro, modifier = mini.notaBarra(Obs.Oro))
                                    }
                                    "boton" -> {
                                        SelectorAccion("Al tocar", c.accion ?: "", acciones, { a -> push(); mod { it.copy(accion = a) } })
                                        Text("SE ACTIVA CON", fontSize = 11.sp, color = Obs.Oro, modifier = mini.padding(top = 2.dp))
                                        // El botón es inteligente: sostiene la tecla mientras lo tocas (saltar vuela y nada hacia arriba, golpear mina…) y da un solo pulso
                                        // en lo que no se mantiene (inventario, chat…). Por eso no hay «un toque» y «mantener»: solo lo que de verdad cambia el comportamiento.
                                        val modos = listOf("tap" to "Automático", "toggle" to "Interruptor", "doble" to "Doble")
                                        val modoActual = if (c.modo == "mantener") "tap" else c.modo
                                        Pestanas(modos.map { it.second }, modos.indexOfFirst { it.first == modoActual }.coerceAtLeast(0), { i -> push(); mod { it.copy(modo = modos[i].first) } }, List(3) { Obs.Verde }, 11)
                                        Text("CÁMARA", fontSize = 11.sp, color = Obs.Oro, modifier = mini.padding(top = 2.dp))
                                        giro()
                                        if (c.accion == "ocultar_hud") Text("Oculta todos los controles menos este.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                    }
                                    "deslizar" -> {
                                        Text("Toca para una acción. Desliza arriba, abajo, a un lado o al otro para otras.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                        SelectorAccion("Al tocar", c.accion ?: "", acciones, { a -> push(); mod { it.copy(accion = a.ifEmpty { null }) } }, conNinguna = true)
                                        for (d in DIRS) SelectorAccion(DIR_NOMBRE[d] ?: d, c.dirs[d] ?: "", acciones, { a ->
                                            push(); mod { it.copy(dirs = if (a.isEmpty()) it.dirs - d else it.dirs + (d to a)) } }, conNinguna = true, arriba = false)
                                    }
                                    "joystick" -> {
                                        Interruptor(c.flotante, if (c.flotante) "Sigue a tu dedo" else "Queda fijo", nota = if (c.flotante) "Aparece donde pones el pulgar." else "Siempre en el mismo sitio.") { v -> push(); mod { k -> k.copy(flotante = v) } }
                                        Interruptor(c.correr, "Poder correr", nota = if (c.correr) "Empuja más allá del círculo punteado." else "Solo se camina.") { v -> push(); mod { k -> k.copy(correr = v) } }
                                        if (c.correr) Text("Correr sin sujetar siempre está activo: sube el pulgar hasta la perilla de arriba y suelta. En pantalla, arrastra la perilla para elegir la altura.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra(Obs.Verde))
                                    }
                                    "radial" -> {
                                        Conmutador("Vinculada", "Independiente", !c.vinculada, Modifier.fillMaxWidth()) { ind ->
                                            push()
                                            mod { k -> if (ind) k.copy(vinculada = false) else k.copy(vinculada = true, sectores = (1..9).map { Sector("", "hotbar_$it") }) }
                                            selSector = null
                                        }
                                        Text(if (c.vinculada) "Copia tus 9 ranuras de la hotbar. Lo que lleves ahí, sale aquí." else "Tiene sus propias opciones: objetos, acciones o perfiles. Más accesos rápidos además de la hotbar.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                        if (!c.vinculada) Text("Toca una opción en pantalla para cambiarla, o el + verde para añadir otra.", fontSize = 11.sp, color = Obs.Oro, modifier = mini)
                                        else Text("Mantén y desliza hacia una ranura; al soltar se elige.", fontSize = 11.sp, color = Obs.Oro, modifier = mini)
                                    }
                                    "camara" -> {
                                        Deslizador("Ancho", c.ancho, 0.1f..1f, ::push) { v -> mod { it.copy(ancho = v) } }
                                        Deslizador("Alto", c.alto, 0.1f..1f, ::push) { v -> mod { it.copy(alto = v) } }
                                    }
                                    else -> { }
                                }
                                if (permiteGirar(c.tipo) && c.tipo != "boton") giro() }
                                "Cómo se ve", "Aspecto" -> {
                                    if (fila) CampoNombre(c.etiqueta, etiqueta(c).ifEmpty { "Sin nombre" }, ::push, Modifier.fillMaxWidth()) { t2 -> mod { it.copy(etiqueta = t2) } }
                                    if (fila) SelectorIcono(c.icono) { ic -> push(); mod { it.copy(icono = ic) } }
                                    if (c.tipo != "camara") Deslizador("Tamaño", c.tam, 0.05f..0.5f, ::push) { v -> mod { it.copy(tam = v) } }
                                    // El mínimo cómodo para el dedo es 48 dp (Material/Android): se avisa, no se impide.
                                    if (c.tipo != "camara" && c.tam * androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 48f)
                                        Text("Pequeño: menos de 48 dp, difícil de tocar con el dedo.", fontSize = 11.sp, color = Obs.Oro, modifier = Modifier.fillMaxWidth().notaBarra(Obs.Oro))
                                    Deslizador("Visibilidad", c.opacidad, 0.2f..1f, ::push) { v -> mod { it.copy(opacidad = v) } }
                                }
                                else -> {
                                    val enJ = c.contexto == "juego" || c.contexto == "ambos"; val enI = c.contexto == "inventario" || c.contexto == "ambos"
                                    Interruptor(enJ, "Mientras juegas", Modifier.width(200.dp)) { v -> if (v || enI) { push(); mod { it.copy(contexto = if (v && enI) "ambos" else if (v) "juego" else "inventario") } } }
                                    Interruptor(enI, "Con el inventario abierto", Modifier.width(250.dp)) { v -> if (v || enJ) { push(); mod { it.copy(contexto = if (v && enJ) "ambos" else if (v) "inventario" else "juego") } } }
                                    Text("Siempre debe quedar una activa.", fontSize = 11.sp, color = nota, modifier = mini.notaBarra())
                                }
                            }
                            if (!fijo) Row(mini, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (c.tipo != "hotbar" && c.tipo != "modos") Selector("Convertir en", c.tipo, TIPOS.filter { it != "joystick" && it != "camara" && it != "hotbar" }.map { it to nombreTipo(it) }) { tp ->
                                    if (tp != c.tipo) { push(); val n = controlPorDefecto(tp, c.x, c.y, c.id).copy(opacidad = c.opacidad, girar = c.girar && permiteGirar(tp))
                                        p = p.copy(controles = p.controles.map { if (it.id == c.id) n else it }) }
                                }
                            }
                        }
                    }
                    else -> { }
                }
            }
            if (izq) Muesca(true, true, { abierto = false }, flecha = "<")
            }
        }
    }
}

/** Mini barra sobre el control elegido: duplicar (portapapeles) y eliminar (X). Si no cabe arriba, baja debajo del control. */
@Composable
fun BarraRapida(c: Control, duplicar: Boolean, eliminar: Boolean, onDup: () -> Unit, onDel: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        val wPx = with(d) { maxWidth.toPx() }; val hPx = with(d) { maxHeight.toPx() }
        val bw = (if (duplicar && eliminar) 92.dp else 44.dp); val bh = 40.dp
        val bwPx = with(d) { bw.toPx() }; val bhPx = with(d) { bh.toPx() }; val sep = with(d) { 8.dp.toPx() }
        val r = c.tam * hPx / 2f
        val arriba = c.y * hPx - r - sep - bhPx
        val y = if (arriba >= 0f) arriba else (c.y * hPx + r + sep).coerceAtMost(hPx - bhPx)
        val x = (c.x * wPx - bwPx / 2f).coerceIn(0f, wPx - bwPx)
        Row(Modifier.offset { androidx.compose.ui.unit.IntOffset(x.roundToInt(), y.roundToInt()) }.size(bw, bh), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (duplicar) BotonObs({ Haptica.tic(); onDup() }, Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(0.dp)) {
                Canvas(Modifier.size(20.dp)) {
                    val s = size.width; val st = Stroke(width = s * 0.1f)
                    drawRect(Color.White, Offset(s * 0.08f, s * 0.08f), Size(s * 0.5f, s * 0.58f), style = st)
                    drawRect(Color(0xFF3A3A3A), Offset(s * 0.34f, s * 0.3f), Size(s * 0.56f, s * 0.62f))
                    drawRect(Obs.Verde, Offset(s * 0.34f, s * 0.3f), Size(s * 0.56f, s * 0.62f), style = st)
                    drawRect(Obs.Verde, Offset(s * 0.5f, s * 0.22f), Size(s * 0.24f, s * 0.14f))
                }
            }
            if (eliminar) BotonObs({ onDel() }, Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(0.dp)) {
                Canvas(Modifier.size(18.dp)) {
                    val s = size.width; val col = Color(0xFFFF7B7B); val w = s * 0.14f
                    drawLine(col, Offset(s * 0.12f, s * 0.12f), Offset(s * 0.88f, s * 0.88f), w)
                    drawLine(col, Offset(s * 0.88f, s * 0.12f), Offset(s * 0.12f, s * 0.88f), w)
                }
            }
        }
    }
}
