package com.opendigi.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class PasswordRequiredException : Exception()

/**
 * Um PDF aberto com o PdfRenderer nativo do Android.
 * O PdfRenderer só aceita uma página aberta por vez, então todo acesso passa por uma única thread.
 */
class PdfSource private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    /** Cópia local, quando o provedor não permitiu acesso direto ao arquivo. */
    val localCopy: File?
) {
    val executor: ExecutorService = Executors.newSingleThreadExecutor()
    val pageCount: Int = renderer.pageCount

    /** Largura e altura de cada página, em pontos. */
    val pageSizes: List<Pair<Int, Int>> = (0 until pageCount).map { i ->
        renderer.openPage(i).use { it.width to it.height }
    }

    /** Desenha a página com a largura pedida, em pixels. Chamar só a partir de [executor]. */
    fun renderSync(index: Int, widthPx: Int): Bitmap {
        val (w, h) = pageSizes[index]
        val heightPx = (widthPx.toLong() * h / w).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        renderer.openPage(index).use { it.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        return bitmap
    }

    fun close() {
        executor.execute {
            try {
                renderer.close()
                pfd.close()
            } catch (_: Exception) {
            }
        }
        executor.shutdown()
    }

    companion object {
        /** Abre o PDF. Executar fora da thread principal. */
        @Throws(IOException::class, PasswordRequiredException::class)
        fun open(context: Context, uri: Uri, password: String?): PdfSource {
            try {
                val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("sem descritor")
                return create(pfd, password, null)
            } catch (e: PasswordRequiredException) {
                throw e
            } catch (e: SecurityException) {
                throw e
            } catch (_: Exception) {
                // Alguns provedores (e-mail, mensageiros) entregam um fluxo sem acesso aleatório:
                // copiamos para o cache e abrimos a cópia.
            }
            val dir = File(context.cacheDir, "docs").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val copy = File(dir, "aberto.pdf")
            context.contentResolver.openInputStream(uri)?.use { input ->
                copy.outputStream().use { input.copyTo(it) }
            } ?: throw IOException("sem conteúdo")
            val pfd = ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
            return create(pfd, password, copy)
        }

        private fun create(pfd: ParcelFileDescriptor, password: String?, copy: File?): PdfSource {
            val renderer = try {
                if (Build.VERSION.SDK_INT >= 35 && password != null) {
                    PdfRenderer(pfd, LoadParams.Builder().setPassword(password).build())
                } else {
                    PdfRenderer(pfd)
                }
            } catch (e: SecurityException) {
                pfd.close()
                throw PasswordRequiredException()
            } catch (e: Exception) {
                pfd.close()
                throw IOException(e)
            }
            return PdfSource(pfd, renderer, copy)
        }
    }
}
