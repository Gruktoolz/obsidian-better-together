package dev.obsidianreborn.android.storage

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

/** Exposes the complete game folder through Android Files; account data stays private. */
class ObsidianFilesProvider : DocumentsProvider() {
  private val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
    DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS, DocumentsContract.Document.COLUMN_SIZE,
    DocumentsContract.Document.COLUMN_LAST_MODIFIED)
  private val folders get() = linkedMapOf(
    "game" to ("Datos del juego" to ObsidianStorage.gameHome(context!!)),
    // obsidian:hook archivos - shortcuts to what the player manages most
    "saves" to ("Mundos" to File(ObsidianStorage.gameHome(context!!),"saves")),
    "backups" to ("Copias de mundos" to File(ObsidianStorage.gameHome(context!!),"backups")),
    "packs" to ("Paquetes de recursos" to File(ObsidianStorage.gameHome(context!!),"resourcepacks")),
    "shaders" to ("Shaders" to File(ObsidianStorage.gameHome(context!!),"shaderpacks")),
    "mods" to ("Contenido Obsidian" to File(ObsidianStorage.gameHome(context!!),"obsidian-mods")),
    "reports" to ("Reportes" to File(ObsidianStorage.gameHome(context!!),"reports")),
    "logs" to ("Registros" to File(ObsidianStorage.gameHome(context!!),"logs")),
    "versions" to ("Versiones" to File(ObsidianStorage.gameHome(context!!),"versions")),
    "screenshots" to ("Capturas" to File(ObsidianStorage.gameHome(context!!),"screenshots")),
    "traces" to ("Rendimiento" to File(ObsidianStorage.gameHome(context!!),"performance")),
  )
  override fun onCreate() = true
  private fun parts(id: String): List<String> {
    val parts=id.split('/')
    if(parts.any { it.isEmpty() || it=="." || it==".." || it.startsWith('.') || it.length>220 || it.any { c -> c.isISOControl() || c in "\\:\u0000" } }) throw FileNotFoundException("Ruta no válida")
    return parts
  }
  private fun resolve(id: String): File {
    val components=parts(id)
    val base=folders[components[0]]?.second ?: throw FileNotFoundException("Carpeta no disponible")
    var checked=base
    // Include existing ancestors as well as each descendant to reject redirected roots.
    var parent: File?=base
    while(parent!=null && parent.absolutePath!=context!!.dataDir.parentFile?.absolutePath) {
      if(Files.isSymbolicLink(parent.toPath())) throw FileNotFoundException("No se permiten enlaces")
      parent=parent.parentFile
    }
    for(name in components.drop(1)){checked=File(checked,name);if(Files.isSymbolicLink(checked.toPath()))throw FileNotFoundException("No se permiten enlaces")}
    if(checked.canonicalPath!=base.canonicalPath && !checked.canonicalPath.startsWith(base.canonicalPath+File.separator))throw FileNotFoundException("Ruta fuera de Obsidian")
    return checked
  }
  private fun writable(id:String)=id.substringBefore('/') in setOf("game","packs","shaders","mods","saves","backups")
  private fun mime(file:File):String = if(file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else
    when(file.extension.lowercase()){ "hmod"->"application/octet-stream";"jsonl"->"application/x-ndjson";else->MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream" }
  override fun queryRoots(projection: Array<out String>?): Cursor {
    val cols=projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID,DocumentsContract.Root.COLUMN_DOCUMENT_ID,
      DocumentsContract.Root.COLUMN_TITLE,DocumentsContract.Root.COLUMN_FLAGS,DocumentsContract.Root.COLUMN_MIME_TYPES,DocumentsContract.Root.COLUMN_AVAILABLE_BYTES,
      DocumentsContract.Root.COLUMN_ICON,DocumentsContract.Root.COLUMN_SUMMARY)
    return MatrixCursor(cols).apply { val row=newRow();for(column in cols)row.add(column,when(column){
      DocumentsContract.Root.COLUMN_ROOT_ID->"obsidian";DocumentsContract.Root.COLUMN_DOCUMENT_ID->"obsidian";
      DocumentsContract.Root.COLUMN_TITLE->"Obsidian";DocumentsContract.Root.COLUMN_FLAGS->DocumentsContract.Root.FLAG_LOCAL_ONLY or DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD;
      DocumentsContract.Root.COLUMN_MIME_TYPES->"*/*";DocumentsContract.Root.COLUMN_AVAILABLE_BYTES->ObsidianStorage.availableBytes(context!!);
      DocumentsContract.Root.COLUMN_ICON->dev.obsidianreborn.android.R.mipmap.ic_launcher;
      DocumentsContract.Root.COLUMN_SUMMARY->"Mundos, ajustes, packs y capturas";else->null}) }
  }
  private fun add(cursor:MatrixCursor,id:String) {
    val root=id=="obsidian"
    val file=if(root)null else resolve(id).also {if('/' !in id)it.mkdirs()}
    if(!root && file?.exists()!=true)throw FileNotFoundException("El archivo no existe")
    val directory=root || file!!.isDirectory
    var flags=0
    if(!root && writable(id))flags=if(directory)DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE else DocumentsContract.Document.FLAG_SUPPORTS_WRITE
    if('/' in id)flags=flags or DocumentsContract.Document.FLAG_SUPPORTS_DELETE
    if('/' in id && writable(id))flags=flags or DocumentsContract.Document.FLAG_SUPPORTS_RENAME
    val row=cursor.newRow()
    for(column in cursor.columnNames)row.add(column,when(column){
      DocumentsContract.Document.COLUMN_DOCUMENT_ID->id;
      DocumentsContract.Document.COLUMN_DISPLAY_NAME->if(root)"Obsidian" else folders[id]?.first ?: file!!.name;
      DocumentsContract.Document.COLUMN_MIME_TYPE->if(directory)DocumentsContract.Document.MIME_TYPE_DIR else mime(file!!);
      DocumentsContract.Document.COLUMN_FLAGS->flags;DocumentsContract.Document.COLUMN_SIZE->if(directory)null else file!!.length();
      DocumentsContract.Document.COLUMN_LAST_MODIFIED->file?.lastModified();else->null})
  }
  override fun queryDocument(documentId:String,projection:Array<out String>?):Cursor=MatrixCursor(projection ?: columns).also {add(it,documentId)}
  override fun queryChildDocuments(parentDocumentId:String,projection:Array<out String>?,sortOrder:String?):Cursor {
    val cursor=MatrixCursor(projection ?: columns)
    if(parentDocumentId=="obsidian")folders.keys.forEach{add(cursor,it)}
    else {val parent=resolve(parentDocumentId);if(!parent.isDirectory)throw FileNotFoundException("No es una carpeta")
      parent.listFiles()?.sortedWith(compareBy<File>({!it.isDirectory},{it.name.lowercase()}))?.take(4096)?.forEach {file->
        if(!file.name.startsWith('.') && !Files.isSymbolicLink(file.toPath()))add(cursor,"$parentDocumentId/${file.name}")}}
    return cursor
  }
  override fun getDocumentType(documentId:String):String=if(documentId=="obsidian")DocumentsContract.Document.MIME_TYPE_DIR else mime(resolve(documentId))
  override fun isChildDocument(parentDocumentId:String,documentId:String):Boolean {
    if(documentId=="obsidian")return false
    return runCatching{resolve(documentId);parentDocumentId=="obsidian" || documentId.startsWith("$parentDocumentId/")}.getOrDefault(false)
  }

  override fun findDocumentPath(parentDocumentId:String?,childDocumentId:String):DocumentsContract.Path {
    if(childDocumentId!="obsidian")resolve(childDocumentId)
    if(parentDocumentId!=null && parentDocumentId!=childDocumentId && !isChildDocument(parentDocumentId,childDocumentId))throw FileNotFoundException("El archivo no pertenece a esta carpeta")
    val path=mutableListOf("obsidian")
    if(childDocumentId!="obsidian") {var id="";for(part in parts(childDocumentId)){id=if(id.isEmpty())part else "$id/$part";path+=id}}
    val result=if(parentDocumentId==null)path else path.dropWhile{it!=parentDocumentId}
    return DocumentsContract.Path(if(parentDocumentId==null)"obsidian" else null,result)
  }
  override fun renameDocument(documentId:String,displayName:String):String {
    if('/' !in documentId || !writable(documentId) || parts(displayName).size!=1)throw FileNotFoundException("Nombre no válido")
    val parent=documentId.substringBeforeLast('/')
    val targetId="$parent/$displayName";val target=resolve(targetId)
    if(target.exists() || !resolve(documentId).renameTo(target))throw FileNotFoundException("No se pudo cambiar el nombre")
    return targetId
  }
  override fun openDocument(documentId:String,mode:String,signal:CancellationSignal?):ParcelFileDescriptor {
    signal?.throwIfCanceled()
    if(mode !in setOf("r","w","wt","wa","rw","rwt"))throw FileNotFoundException("Modo no permitido")
    if(mode!="r" && !writable(documentId))throw FileNotFoundException("Los reportes son de sólo lectura")
    if('/' !in documentId)throw FileNotFoundException("Selecciona un archivo")
    return ParcelFileDescriptor.open(resolve(documentId),ParcelFileDescriptor.parseMode(mode))
  }
  override fun createDocument(parentDocumentId:String,mimeType:String,displayName:String):String {
    if(!writable(parentDocumentId))throw FileNotFoundException("No puedes crear archivos aquí")
    if(parts(displayName).size!=1)throw FileNotFoundException("Nombre no válido")
    val parent=resolve(parentDocumentId);if(!parent.isDirectory)throw FileNotFoundException("La carpeta no existe")
    if(mimeType!=DocumentsContract.Document.MIME_TYPE_DIR && File(displayName).extension.isBlank())throw FileNotFoundException("El archivo necesita una extensión")
    var name=displayName;var file=resolve("$parentDocumentId/$name");var n=1
    while(file.exists()){if(n>999)throw FileNotFoundException("Demasiados archivos con ese nombre");name=File(displayName).nameWithoutExtension+"-${n++}"+File(displayName).extension.let{if(it.isEmpty())"" else ".$it"};file=resolve("$parentDocumentId/$name")}
    if(!(if(mimeType==DocumentsContract.Document.MIME_TYPE_DIR)file.mkdir() else file.createNewFile()))throw FileNotFoundException("No se pudo crear el archivo")
    return "$parentDocumentId/$name"
  }
  override fun deleteDocument(documentId:String) {
    if('/' !in documentId)throw FileNotFoundException("No se puede borrar esta carpeta")
    fun remove(id:String){val file=resolve(id);if(file.isDirectory)file.listFiles()?.forEach{remove("$id/${it.name}")};if(!file.delete())throw FileNotFoundException("No se pudo borrar el archivo")}
    remove(documentId)
  }
}
