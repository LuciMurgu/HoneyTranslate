package com.honeytranslate.fakechat

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Shares like WhatsApp's "Export chat" (a .txt, or a .zip holding _chat.txt) or like the
 * gallery sharing a chat screenshot, straight to Honey Translate.
 *
 *   --es kind export --es chat Alex     (WhatsApp Chat with Alex.txt)
 *   --es kind zip    --es chat Alex     (WhatsApp Chat with Alex.zip)
 *   --es kind shot                      (a drawn chat screenshot, PNG)
 *   --es kind text   --es text "..."    (one message shared as text)
 *   --es target com.honeytranslate.app.test   (which app gets it; default the main app)
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = intent.getStringExtra("kind") ?: "export"
        val chat = intent.getStringExtra("chat") ?: "Alex"
        val target = intent.getStringExtra("target") ?: "com.honeytranslate.app"
        if (kind == "text") {
            // Press and hold a message > Share, as WhatsApp sends it: plain text, in this app's task.
            startActivity(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, intent.getStringExtra("text") ?: "")
                setClassName(target, "com.honeytranslate.app.MainActivity")
            })
            finish()
            return
        }
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val asset = "WhatsApp Chat with $chat.txt"
        val file: File = when (kind) {
            "zip" -> File(dir, "WhatsApp Chat with $chat.zip").also { f ->
                ZipOutputStream(f.outputStream()).use { z ->
                    z.putNextEntry(ZipEntry("_chat.txt"))
                    assets.open(asset).use { it.copyTo(z) }
                    z.closeEntry()
                }
            }
            "shot" -> File(dir, "Screenshot_chat.png").also { f -> f.outputStream().use { drawChat().compress(Bitmap.CompressFormat.PNG, 100, it) } }
            else -> File(dir, asset).also { f -> assets.open(asset).use { a -> f.outputStream().use { a.copyTo(it) } } }
        }
        val uri = Uri.parse("content://${Files.AUTHORITY}/share/${Uri.encode(file.name)}")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = Files.typeOf(file.name)
            putExtra(Intent.EXTRA_STREAM, uri)
            if (kind != "shot") putExtra(Intent.EXTRA_SUBJECT, "WhatsApp Chat with $chat")
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setClassName(target, "com.honeytranslate.app.MainActivity")
        }
        startActivity(send)
        finish()
    }

    private fun drawChat(): Bitmap {
        val w = 1080
        val h = 1800
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.parseColor("#0B141A"))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 44f; color = Color.WHITE }
        c.drawRect(0f, 0f, w.toFloat(), 160f, Paint().apply { color = Color.parseColor("#1F2C34") })
        c.drawText("Alex", 60f, 100f, p.apply { textSize = 54f })
        p.textSize = 42f
        var y = 230f
        val lines = listOf(
            false to "I waited for an hour and you didn't even text me.",
            true to "I'm so sorry, my phone died.",
            false to "It's always something. I feel like I'm the only one trying here.",
        )
        for ((mine, text) in lines) {
            val bubble = Paint().apply { color = Color.parseColor(if (mine) "#005C4B" else "#202C33") }
            val words = text.split(' ')
            val rows = mutableListOf<String>()
            var row = ""
            for (word in words) {
                val next = if (row.isEmpty()) word else "$row $word"
                if (p.measureText(next) > 760) { rows += row; row = word } else row = next
            }
            rows += row
            val left = if (mine) 260f else 40f
            c.drawRoundRect(RectF(left, y, left + 800f, y + 40f + rows.size * 56f), 24f, 24f, bubble)
            rows.forEachIndexed { i, r -> c.drawText(r, left + 24f, y + 70f + i * 56f, p) }
            y += 80f + rows.size * 56f
        }
        return b
    }
}
