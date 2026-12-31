package dev.dsh.mobile

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

/**
 * Read-only DocumentsProvider exposing the app's workspace (~/ = files/home) so the
 * system file manager / DocumentsUI can browse and open private workspace folders.
 */
class WorkspaceDocumentsProvider : DocumentsProvider() {
    private lateinit var baseDir: File
    private val defaultRootProjection = arrayOf(
        Root.COLUMN_ROOT_ID,
        Root.COLUMN_DOCUMENT_ID,
        Root.COLUMN_TITLE,
        Root.COLUMN_SUMMARY,
        Root.COLUMN_ICON,
        Root.COLUMN_FLAGS,
        Root.COLUMN_MIME_TYPES,
        Root.COLUMN_AVAILABLE_BYTES
    )
    private val defaultDocumentProjection = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_LAST_MODIFIED,
        Document.COLUMN_SIZE,
        Document.COLUMN_FLAGS
    )

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        baseDir = File(ctx.filesDir, "home").canonicalFile
        if (!baseDir.exists()) baseDir.mkdirs()
        return true
    }

    private fun rootDocId() = "home"

    private fun toDocId(file: File): String? {
        return try {
            val path = file.canonicalPath
            if (path == baseDir.path) return rootDocId()
            if (!path.startsWith(baseDir.path + File.separator)) return null
            "home/" + path.substring(baseDir.path.length + 1).replace(File.separatorChar, '/')
        } catch (_: Throwable) {
            null
        }
    }

    private fun fromDocId(docId: String?): File {
        if (docId == null) throw FileNotFoundException("missing document id")
        if (docId == rootDocId()) return baseDir
        if (!docId.startsWith("home/")) throw FileNotFoundException("unknown document")
        return try {
            val file = File(baseDir, docId.substring(5)).canonicalFile
            val path = file.path
            if (path == baseDir.path || path.startsWith(baseDir.path + File.separator)) file
            else throw FileNotFoundException("outside workspace")
        } catch (e: FileNotFoundException) {
            throw e
        } catch (_: Throwable) {
            throw FileNotFoundException("bad document id")
        }
    }

    private fun mimeOf(file: File): String {
        if (file.isDirectory) return Document.MIME_TYPE_DIR
        val name = file.name
        val dot = name.lastIndexOf('.')
        if (dot >= 0 && dot < name.length - 1) {
            val ext = name.substring(dot + 1).lowercase()
            val mime = try { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) } catch (_: Throwable) { null }
            if (!mime.isNullOrEmpty()) return mime
        }
        return "application/octet-stream"
    }

    private fun addDocRow(c: MatrixCursor, cols: Array<String>, file: File, docId: String) {
        val row = arrayOfNulls<Any>(cols.size)
        for ((i, col) in cols.withIndex()) {
            row[i] = when (col) {
                Document.COLUMN_DOCUMENT_ID -> docId
                Document.COLUMN_MIME_TYPE -> mimeOf(file)
                Document.COLUMN_DISPLAY_NAME -> if (file == baseDir) "DSH 工作区" else file.name
                Document.COLUMN_LAST_MODIFIED -> file.lastModified()
                Document.COLUMN_SIZE -> if (file.isDirectory) 0L else file.length()
                Document.COLUMN_FLAGS -> 0
                else -> null
            }
        }
        c.addRow(row)
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cols = (projection ?: defaultRootProjection).map { it }.toTypedArray()
        val c = MatrixCursor(cols)
        val row = arrayOfNulls<Any>(cols.size)
        for ((i, col) in cols.withIndex()) {
            row[i] = when (col) {
                Root.COLUMN_ROOT_ID -> "dsh-home"
                Root.COLUMN_DOCUMENT_ID -> rootDocId()
                Root.COLUMN_TITLE -> "DSH 工作区"
                Root.COLUMN_SUMMARY -> "DSH Mobile 工作区文件"
                Root.COLUMN_ICON -> android.R.drawable.ic_menu_manage
                Root.COLUMN_FLAGS -> Root.FLAG_LOCAL_ONLY
                Root.COLUMN_MIME_TYPES -> "*/*"
                Root.COLUMN_AVAILABLE_BYTES -> baseDir.usableSpace
                else -> null
            }
        }
        c.addRow(row)
        return c
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val cols = (projection ?: defaultDocumentProjection).map { it }.toTypedArray()
        val file = fromDocId(documentId)
        if (!file.exists()) throw FileNotFoundException("not found")
        val c = MatrixCursor(cols)
        addDocRow(c, cols, file, toDocId(file) ?: documentId)
        return c
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val cols = (projection ?: defaultDocumentProjection).map { it }.toTypedArray()
        val parent = fromDocId(parentDocumentId)
        if (!parent.exists() || !parent.isDirectory) throw FileNotFoundException("not a directory")
        val children = try { parent.listFiles()?.toList() ?: emptyList() } catch (_: Throwable) { emptyList() }
        val ordered = children.sortedWith(compareBy<File>({ if (it.isDirectory) 0 else 1 }, { it.name.lowercase() }))
        val c = MatrixCursor(cols)
        for (child in ordered) {
            val id = toDocId(child) ?: continue
            addDocRow(c, cols, child, id)
        }
        return c
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode.contains("w")) throw FileNotFoundException("workspace documents are read-only")
        val file = fromDocId(documentId)
        if (!file.exists() || file.isDirectory) throw FileNotFoundException("not a regular file")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        return try {
            val parent = fromDocId(parentDocumentId)
            val child = fromDocId(documentId)
            val pp = parent.canonicalPath
            val cp = child.canonicalPath
            cp == pp || cp.startsWith(pp + File.separator)
        } catch (_: Throwable) {
            false
        }
    }
}
