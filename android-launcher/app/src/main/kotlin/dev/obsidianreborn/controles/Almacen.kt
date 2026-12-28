package dev.obsidianreborn.controles

import android.content.Context
import java.io.File

// Perfiles = JSON: assets/perfiles (incluidos) + filesDir/perfiles (usuario, ganan por nombre).
/**
 * `base`: la carpeta `obsidian-controles` del juego (así el lanzador y el juego leen y escriben los mismos archivos: la carpeta perfiles, inventario.json y `activo`).
 * Sin `base` (el prototipo solo), todo vive en la carpeta privada de la app.
 */
class Almacen(private val ctx: Context, private val base: File? = null) {
    private val raiz: File = base?.also { it.mkdirs() } ?: ctx.filesDir
    private val dir = File(raiz, "perfiles").also { it.mkdirs() }

    private fun archivo(nombre: String) = File(dir, nombre.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_') + ".json")

    fun cargarTodos(): List<Perfil> {
        val r = linkedMapOf<String, Perfil>()
        val nombres = ctx.assets.list("perfiles") ?: emptyArray()
        for (f in nombres.sorted()) runCatching {
            val p = Json.perfilDeJson(ctx.assets.open("perfiles/$f").bufferedReader().readText()); r[p.nombre] = p
        }
        for (f in (dir.listFiles() ?: emptyArray()).sortedBy { it.name }) runCatching {
            val p = Json.perfilDeJson(f.readText()); r[p.nombre] = p
        }
        return r.values.toList()
    }

    fun guardar(p: Perfil) { archivo(p.nombre).writeText(Json.perfilAJson(p).toString(2)) }
    fun borrar(nombre: String) { archivo(nombre).delete() }
    fun esUsuario(nombre: String) = archivo(nombre).exists()
    /** Perfiles que vienen con la app (no se pueden borrar ni renombrar; sí se pueden modificar y volver al original). */
    fun nombresFabrica(): Set<String> = (ctx.assets.list("perfiles") ?: emptyArray()).mapNotNull { f -> runCatching { Json.perfilDeJson(ctx.assets.open("perfiles/$f").bufferedReader().readText()).nombre }.getOrNull() }.toSet()
    private val prefs = ctx.getSharedPreferences("controles", Context.MODE_PRIVATE)
    /** Perfil que usará el juego. */
    /** El perfil en uso, por su nombre tal como está en la lista: el juego y el lanzador pueden haberlo escrito con otra forma («casual», «Casual»), así que se compara el nombre de archivo. */
    fun nombreActivo(perfiles: List<Perfil>): String? {
        val clave = activo()?.let { archivo(it).nameWithoutExtension } ?: return null
        return perfiles.firstOrNull { archivo(it.nombre).nameWithoutExtension == clave }?.nombre
    }
    fun activo(): String? = if (base != null) File(base, "activo").takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null } else prefs.getString("activo", null)
    /** ¿Suenan los controles? (el interruptor del editor; en el juego es el archivo `sin_sonidos` de la carpeta de controles). */
    fun sonidos(): Boolean = if (base != null) !File(base, "sin_sonidos").exists() else prefs.getBoolean("sonidos", true)
    fun ponerSonidos(v: Boolean) { if (base != null) { val f = File(base, "sin_sonidos"); if (v) f.delete() else f.writeText("1") } else prefs.edit().putBoolean("sonidos", v).apply() }
    fun usar(nombre: String) { if (base != null) File(base, "activo").writeText(nombre) else prefs.edit().putString("activo", nombre).apply() }
    fun renombrar(viejo: Perfil, nuevo: String) { guardar(viejo.copy(nombre = nuevo)); borrar(viejo.nombre); if (activo() == viejo.nombre) usar(nuevo) }
    /** El inventario compartido por todos los perfiles: assets/inventario.json, y lo que el jugador cambie en filesDir/inventario.json. */
    private val archInv = File(raiz, "inventario.json")
    fun cargarInventario(): Perfil = runCatching {
        Json.perfilDeJson(if (archInv.exists()) archInv.readText() else ctx.assets.open("inventario.json").bufferedReader().readText())
    }.getOrElse { Perfil(nombre = "Inventario", controles = listOf(CAMARA_TOTAL)) }
    fun guardarInventario(p: Perfil) { archInv.writeText(Json.perfilAJson(p).toString(2)) }
    fun borrarInventario() { archInv.delete() }
    fun modsJson(): String = runCatching { ctx.assets.open("acciones_mods.json").bufferedReader().readText() }.getOrDefault("[]")
}
