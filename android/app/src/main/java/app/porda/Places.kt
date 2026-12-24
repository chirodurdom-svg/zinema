package app.porda

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel

/** Where downloads are kept: the phone, a memory card, or a folder the user picked. A saved file is named by its path or its content address. */
class Places(private val context: Context, private val settings: Settings) {
    class Opened(val channel: FileChannel, private val fd: ParcelFileDescriptor?) { fun close() { try { channel.close() } catch (e: IOException) { }; try { fd?.close() } catch (e: IOException) { } } }
    class Place(val id: String, val name: String, val free: Long)

    val phone: File get() = (context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(context.filesDir, "movies")).also { it.mkdirs() }
    private val card: File? get() = try { context.getExternalFilesDirs(Environment.DIRECTORY_MOVIES).drop(1).firstOrNull { it != null && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED } } catch (e: Exception) { null }
    private val tree: Uri? get() = settings["folder"].takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }?.takeIf { t -> context.contentResolver.persistedUriPermissions.any { it.uri == t && it.isWritePermission } }

    fun list(): List<Place> = listOfNotNull(Place("phone", "Phone storage", phone.usableSpace), card?.let { Place("card", "Memory card", it.usableSpace) }, tree?.let { Place("folder", settings["foldername"].ifEmpty { "Your folder" }, freeIn(it)) })
    val current: String get() = settings["place"].let { p -> if (p == "card" && card != null || p == "folder" && tree != null) p else "phone" }
    fun free(): Long = when (current) { "card" -> card!!.usableSpace; "folder" -> freeIn(tree!!); else -> phone.usableSpace }

    /** Cards are usually formatted so that writing far ahead in a file first fills the gap: one connection is faster there. */
    fun manyAtOnce(where: String): Boolean = if (where.startsWith("content:")) where.contains("primary%3A") else where.startsWith(phone.path) || !where.startsWith("/storage/") || where.startsWith("/storage/emulated")

    private fun freeIn(t: Uri): Long = try {
        val id = DocumentsContract.getTreeDocumentId(t)
        if (id.startsWith("primary:")) phone.usableSpace else card?.takeIf { it.path.contains(id.substringBefore(':')) }?.usableSpace ?: -1L
    } catch (e: Exception) { -1L }

    fun useFolder(t: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(t, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val id = DocumentsContract.getTreeDocumentId(t); val path = id.substringAfter(':')
        settings["folder"] = t.toString(); settings["foldername"] = (if (id.startsWith("primary:")) "Phone" else "Card") + if (path.isEmpty()) "" else "/$path"; settings["place"] = "folder"; true
    } catch (e: Exception) { false }

    /** Makes room for a new download in the chosen place. */
    fun create(id: String, name: String): String {
        when (current) {
            "folder" -> {
                val t = tree!!; val parent = DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t))
                return DocumentsContract.createDocument(context.contentResolver, parent, "application/octet-stream", name.replace(Regex("[\\\\/:*?\"<>|]"), "_"))?.toString() ?: throw IOException("the folder does not take files")
            }
            "card" -> { val d = card!!; d.mkdirs(); return File(d, id + "." + name.substringAfterLast('.').lowercase()).path }
            else -> return File(phone, id + "." + name.substringAfterLast('.').lowercase()).path
        }
    }
    fun open(where: String): Opened =
        if (where.startsWith("content:")) { val fd = try { context.contentResolver.openFileDescriptor(Uri.parse(where), "rw") } catch (e: Exception) { null } ?: throw IOException("the folder cannot be reached"); Opened(FileOutputStream(fd.fileDescriptor).channel, fd) }
        else { File(where).parentFile?.mkdirs(); Opened(java.io.RandomAccessFile(where, "rw").channel, null) }
    /** -1 when it is gone. */
    fun length(where: String): Long =
        if (where.startsWith("content:")) try { context.contentResolver.openFileDescriptor(Uri.parse(where), "r")?.use { it.statSize } ?: -1 } catch (e: Exception) { -1 }
        else File(where).let { if (it.exists()) it.length() else -1 }
    fun freeAt(where: String): Long = try { if (where.startsWith("content:")) context.contentResolver.openFileDescriptor(Uri.parse(where), "r")!!.use { Os.fstatvfs(it.fileDescriptor).let { s -> s.f_bavail * s.f_frsize } } else File(where).parentFile!!.usableSpace } catch (e: Exception) { -1 }
    /** Removes the file itself, not into a bin. @return true only when it is really gone, or its folder cannot be asked any more */
    fun delete(where: String): Boolean {
        if (where.startsWith("content:")) {
            try { DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(where)) } catch (e: Exception) { }
            return length(where) < 0
        }
        val f = File(where); if (f.exists() && !f.delete()) try { java.io.RandomAccessFile(f, "rw").use { it.setLength(0) }; f.delete() } catch (e: Exception) { }
        return !f.exists()
    }
    /** The app's own folders, where nothing else puts files. */
    fun own(): List<File> = listOfNotNull(phone, card)
    fun uri(where: String): Uri = if (where.startsWith("content:")) Uri.parse(where) else Uri.fromFile(File(where))
}
