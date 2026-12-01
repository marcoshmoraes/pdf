package com.opendigi.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

enum class PageSize { A4, FIT_IMAGE }

/**
 * Gera um PDF com uma imagem por página. As fotos são gravadas como JPEG dentro do PDF
 * (filtro DCTDecode), o que deixa o arquivo bem menor do que o PdfDocument do Android.
 */
object ImagesToPdf {
    private const val MAX_SIDE = 2400
    private const val JPEG_QUALITY = 85
    private const val A4_W = 595f
    private const val A4_H = 842f
    private const val MARGIN = 18f

    fun write(context: Context, images: List<Uri>, pageSize: PageSize, out: OutputStream) {
        val pdf = PdfStreamWriter(out)
        val catalog = pdf.reserve()
        val pagesObj = pdf.reserve()
        val pageIds = ArrayList<Int>()

        for (uri in images) {
            val bitmap = loadBitmap(context, uri) ?: continue
            val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray()
            val iw = bitmap.width
            val ih = bitmap.height
            bitmap.recycle()

            val pageW: Float
            val pageH: Float
            val drawW: Float
            val drawH: Float
            if (pageSize == PageSize.FIT_IMAGE) {
                // 1 pixel = 72/150 pontos (150 dpi), com limite para não gerar páginas enormes.
                val s = min(72f / 150f, 14400f / max(iw, ih))
                pageW = iw * s; pageH = ih * s; drawW = pageW; drawH = pageH
            } else {
                val landscape = iw > ih
                pageW = if (landscape) A4_H else A4_W
                pageH = if (landscape) A4_W else A4_H
                val s = min((pageW - 2 * MARGIN) / iw, (pageH - 2 * MARGIN) / ih)
                drawW = iw * s; drawH = ih * s
            }
            val x = (pageW - drawW) / 2
            val y = (pageH - drawH) / 2

            val imageId = pdf.beginObject()
            pdf.write("<< /Type /XObject /Subtype /Image /Width $iw /Height $ih /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
            pdf.write(jpeg)
            pdf.write("\nendstream\n")
            pdf.endObject()

            val content = "q ${f(drawW)} 0 0 ${f(drawH)} ${f(x)} ${f(y)} cm /Im0 Do Q\n".toByteArray(Charsets.US_ASCII)
            val contentId = pdf.beginObject()
            pdf.write("<< /Length ${content.size} >>\nstream\n")
            pdf.write(content)
            pdf.write("\nendstream\n")
            pdf.endObject()

            val pageId = pdf.beginObject()
            pdf.write("<< /Type /Page /Parent $pagesObj 0 R /MediaBox [0 0 ${f(pageW)} ${f(pageH)}] /Resources << /XObject << /Im0 $imageId 0 R >> >> /Contents $contentId 0 R >>\n")
            pdf.endObject()
            pageIds.add(pageId)
        }
        require(pageIds.isNotEmpty()) { "nenhuma imagem válida" }

        pdf.beginObject(pagesObj)
        pdf.write("<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>\n")
        pdf.endObject()
        pdf.beginObject(catalog)
        pdf.write("<< /Type /Catalog /Pages $pagesObj 0 R >>\n")
        pdf.endObject()
        pdf.finish(catalog)
    }

    private fun f(v: Float) = String.format(java.util.Locale.US, "%.2f", v)

    /** Lê a imagem já na orientação correta e reduzida para no máximo [MAX_SIDE] pixels. */
    fun loadBitmap(context: Context, uri: Uri, maxSide: Int = MAX_SIDE): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 28) {
            val src = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = min(1f, maxSide.toFloat() / max(w, h))
                decoder.setTargetSize(max(1, (w * scale).toInt()), max(1, (h * scale).toInt()))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
            }.let { flattenToRgb(it) }
        } else {
            legacyLoad(context, uri, maxSide)
        }
    } catch (_: Throwable) {
        null
    }

    /** Remove a transparência (PNG): JPEG não tem canal alfa, então o fundo vira branco. */
    private fun flattenToRgb(src: Bitmap): Bitmap {
        if (!src.hasAlpha() && src.config == Bitmap.Config.ARGB_8888) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        if (out != src) src.recycle()
        return out
    }

    private fun legacyLoad(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val rotation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).rotationDegrees
        } ?: 0
        val scale = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
        if (rotation != 0 || scale < 1f) {
            val m = Matrix().apply {
                postScale(scale, scale)
                postRotate(rotation.toFloat())
            }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated != bmp) bmp.recycle()
            bmp = rotated
        }
        return flattenToRgb(bmp)
    }
}

/** Escritor mínimo de PDF 1.4: objetos numerados, tabela xref e trailer. */
private class PdfStreamWriter(private val out: OutputStream) {
    private var position = 0L
    private val offsets = HashMap<Int, Long>()
    private var nextId = 1

    init {
        write("%PDF-1.4\n")
        write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))
    }

    fun reserve(): Int = nextId++

    fun beginObject(id: Int = reserve()): Int {
        offsets[id] = position
        write("$id 0 obj\n")
        return id
    }

    fun endObject() = write("endobj\n")

    fun write(s: String) = write(s.toByteArray(Charsets.US_ASCII))

    fun write(b: ByteArray) {
        out.write(b)
        position += b.size
    }

    fun finish(rootId: Int) {
        val xref = position
        val count = nextId
        val sb = StringBuilder()
        sb.append("xref\n0 $count\n")
        sb.append("0000000000 65535 f \n")
        for (id in 1 until count) {
            sb.append(String.format(java.util.Locale.US, "%010d 00000 n \n", offsets[id] ?: 0L))
        }
        sb.append("trailer\n<< /Size $count /Root $rootId 0 R >>\nstartxref\n$xref\n%%EOF\n")
        write(sb.toString())
        out.flush()
    }
}

/** Gera um PDF A4 a partir de texto simples, quebrando linhas e páginas automaticamente. */
object TextToPdf {
    fun write(text: String, out: OutputStream) {
        val doc = PdfDocument()
        val pageW = 595
        val pageH = 842
        val margin = 56f
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            color = android.graphics.Color.BLACK
        }
        val width = (pageW - 2 * margin).toInt()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.25f)
            .build()
        val usable = pageH - 2 * margin
        var line = 0
        var pageNo = 1
        while (line < layout.lineCount) {
            val top = layout.getLineTop(line)
            var last = line
            while (last + 1 < layout.lineCount && layout.getLineBottom(last + 1) - top <= usable) last++
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
            val c = page.canvas
            c.save()
            c.translate(margin, margin - top)
            c.clipRect(0f, top.toFloat(), width.toFloat(), layout.getLineBottom(last).toFloat())
            layout.draw(c)
            c.restore()
            doc.finishPage(page)
            line = last + 1
            pageNo++
        }
        if (pageNo == 1) doc.finishPage(doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()))
        doc.writeTo(out)
        doc.close()
    }
}
