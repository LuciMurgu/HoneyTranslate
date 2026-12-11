package com.honeytranslate.fakechat

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File

/** Serves the files ShareActivity made, the way WhatsApp's own provider does. */
class Files : ContentProvider() {
    override fun onCreate() = true
    private fun file(uri: Uri) = File(context!!.cacheDir, "share/" + uri.lastPathSegment!!.substringAfterLast('/'))
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun getType(uri: Uri): String = typeOf(uri.lastPathSegment ?: "")
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val f = file(uri)
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(f.name, f.length())) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "com.whatsapp.e2efiles"
        fun typeOf(name: String) = when {
            name.endsWith(".zip") -> "application/zip"
            name.endsWith(".png") -> "image/png"
            else -> "text/plain"
        }
    }
}
