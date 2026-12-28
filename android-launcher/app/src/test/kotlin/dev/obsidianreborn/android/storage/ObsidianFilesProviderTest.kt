package dev.obsidianreborn.android.storage
import android.app.Application
import android.content.pm.ProviderInfo
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[29])
class ObsidianFilesProviderTest {
 private fun provider():ObsidianFilesProvider {
  val app=RuntimeEnvironment.getApplication()
  return ObsidianFilesProvider().apply{attachInfo(app,ProviderInfo().apply{authority="dev.obsidianreborn.android.debug.files";exported=true;grantUriPermissions=true;readPermission="android.permission.MANAGE_DOCUMENTS";writePermission="android.permission.MANAGE_DOCUMENTS"})}
 }
 @Test fun createReadWriteAndDeleteStayInsideContentFolder() {
  val p=provider();p.queryChildDocuments(parentDocumentId="obsidian",projection=null,sortOrder=null).use{assertTrue(it.count >= 5)}
  val id=p.createDocument("packs","application/zip","fixture.zip")
  android.os.ParcelFileDescriptor.AutoCloseOutputStream(p.openDocument(id,"wt",null)).use{it.write(byteArrayOf(1,2,3))}
  android.os.ParcelFileDescriptor.AutoCloseInputStream(p.openDocument(id,"r",null)).use{assertArrayEquals(byteArrayOf(1,2,3),it.readBytes())}
  p.deleteDocument(id)
  try{p.queryDocument(id,null);fail()}catch(_:FileNotFoundException){}
 }
 @Test fun traversalSymlinksAndWritingReportsAreRejected() {
  val p=provider();p.queryChildDocuments(parentDocumentId="obsidian",projection=null,sortOrder=null).close()
  for(id in listOf("packs/../launcher-account.xml","packs//secret","unknown/key")) {
   try{p.queryDocument(id,null);fail(id)}catch(_:FileNotFoundException){}
  }
  try{p.openDocument("reports/new.txt","w",null);fail()}catch(_:FileNotFoundException){}
  val app=RuntimeEnvironment.getApplication()
  val link=File(app.filesDir,"game/resourcepacks/link")
  val target=File(app.cacheDir,"outside-private-provider").apply{mkdirs()}
  Files.createSymbolicLink(link.toPath(),target.toPath())
  try{try{p.queryDocument("packs/link",null);fail()}catch(_:FileNotFoundException){}}finally{Files.deleteIfExists(link.toPath())}
 }
}
