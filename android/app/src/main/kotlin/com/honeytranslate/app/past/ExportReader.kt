package com.honeytranslate.app.past

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * Reads a WhatsApp chat export shared to the app (a .txt, or a .zip holding _chat.txt)
 * straight into memory. Nothing is copied to the phone's storage.
 *
 * Years of chat can be many megabytes; only the newest part is kept, because the
 * moments worth reading are the recent ones.
 */
object ExportReader {
    /** About the last few months of a busy chat. */
    private const val KEEP_CHARS = 3_000_000
    /** Stop reading a zip entry past this, so a broken or hostile file can't fill memory. */
    private const val MAX_READ_BYTES = 200L * 1024 * 1024

    class Export(val text: String, val name: String?)

    fun read(context: Context, uri: Uri, subject: String?): Export? {
        val name = displayName(context, uri)
        val text = context.contentResolver.openInputStream(uri)?.use { raw ->
            val input = BufferedInputStream(raw)
            input.mark(4)
            val magic = ByteArray(2)
            val n = input.read(magic)
            input.reset()
            if (n == 2 && magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte()) readZip(input) else tail(input)
        } ?: return null
        // The share subject ("WhatsApp Chat with Ana") or file name says whose chat it is.
        return Export(text, listOfNotNull(subject, name).joinToString(" ").ifBlank { null })
    }

    private fun readZip(input: InputStream): String? {
        val zip = ZipInputStream(input)
        var seen = 0
        while (true) {
            val entry = zip.nextEntry ?: return null
            if (++seen > 2000) return null
            val n = entry.name.substringAfterLast('/')
            if (!entry.isDirectory && n.endsWith(".txt", ignoreCase = true)) return tail(zip)
        }
    }

    /** The newest [KEEP_CHARS] characters of a UTF-8 text stream. */
    private fun tail(input: InputStream): String {
        val reader = InputStreamReader(input, Charsets.UTF_8)
        val buf = CharArray(64 * 1024)
        val out = StringBuilder()
        var total = 0L
        while (true) {
            val n = reader.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_READ_BYTES) break
            out.appendRange(buf, 0, n)
            if (out.length > KEEP_CHARS * 2) {
                // Drop the older half, starting at a line break so no line is cut.
                val cut = out.indexOf("\n", out.length - KEEP_CHARS).takeIf { it >= 0 } ?: (out.length - KEEP_CHARS)
                out.delete(0, cut + 1)
            }
        }
        if (out.length > KEEP_CHARS) {
            val cut = out.indexOf("\n", out.length - KEEP_CHARS).takeIf { it >= 0 } ?: (out.length - KEEP_CHARS)
            out.delete(0, cut + 1)
        }
        return out.toString().removePrefix("﻿")
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
