package de.wa2signal

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract as DC
import android.widget.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var status: TextView
    private var folder: Uri? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        status = TextView(this).apply { text = "Wähle den Ordner „WhatsApp Stickers“." }
        val button = Button(this).apply {
            text = "Ordner wählen"
            setOnClickListener { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 1) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(48, 48, 48, 48)
            addView(button)
            addView(status)
        })
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (res != RESULT_OK) return
        if (req == 1) {
            folder = uri
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, "signal-sticker.zip"), 2)
        } else {
            val source = folder ?: return
            status.text = "Konvertiere …"
            thread {
                val msg = try { export(source, uri) } catch (e: Exception) { "Fehler: ${e.message}" }
                runOnUiThread { status.text = msg }
            }
        }
    }

    // Neueste zuerst, maximal 200 (Limit pro Signal-Paket)
    private fun stickers(tree: Uri): List<Uri> {
        val children = DC.buildChildDocumentsUriUsingTree(tree, DC.getTreeDocumentId(tree))
        val cols = arrayOf(DC.Document.COLUMN_DOCUMENT_ID, DC.Document.COLUMN_DISPLAY_NAME,
            DC.Document.COLUMN_LAST_MODIFIED)
        val found = mutableListOf<Pair<Long, Uri>>()
        contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1).endsWith(".webp", true))
                    found += c.getLong(2) to DC.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        }
        return found.sortedByDescending { it.first }.map { it.second }
    }

    private fun export(source: Uri, target: Uri): String {
        var ok = 0
        var skipped = 0
        ZipOutputStream(contentResolver.openOutputStream(target)!!).use { zip ->
            for (uri in stickers(source)) {
                if (ok == 200) break
                val raw = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                val animated = String(raw, 0, minOf(raw.size, 64), Charsets.ISO_8859_1).contains("ANIM")
                val png = if (animated) null else convert(raw)
                if (png == null) { skipped++; continue }
                zip.putNextEntry(ZipEntry("sticker_%03d.png".format(++ok)))
                zip.write(png)
                zip.closeEntry()
            }
        }
        return "$ok Sticker exportiert, $skipped übersprungen (animiert, defekt oder zu groß)."
    }

    private fun convert(raw: ByteArray): ByteArray? {
        val src = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
        val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val s = 512f / maxOf(src.width, src.height)
        val w = src.width * s
        val h = src.height * s
        val dst = RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2)
        Canvas(out).drawBitmap(src, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        val bytes = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.PNG, 100, bytes)
        return bytes.toByteArray().takeIf { it.size <= 300 * 1024 }
    }
}
