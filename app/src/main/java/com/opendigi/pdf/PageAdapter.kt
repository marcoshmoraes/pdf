package com.opendigi.pdf

import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.RejectedExecutionException

class PageAdapter(private val source: PdfSource) : RecyclerView.Adapter<PageAdapter.Holder>() {

    class Holder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        @Volatile var boundIndex = -1
        var shownKey: String? = null
    }

    private val main = Handler(Looper.getMainLooper())

    /** Largura disponível para cada página, em pixels. */
    var itemWidth = 0
        set(value) {
            if (field != value) {
                field = value
                cache.evictAll()
                @Suppress("NotifyDataSetChanged")
                notifyDataSetChanged()
            }
        }

    /** Fator de nitidez: 1.5 normal; maior quando o leitor está com zoom. */
    var quality = 1.5f
        set(value) {
            if (field != value) {
                field = value
                @Suppress("NotifyDataSetChanged")
                notifyDataSetChanged()
            }
        }

    var nightMode = false
        set(value) {
            field = value
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    override fun getItemCount() = source.pageCount

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_page, parent, false) as ImageView)

    override fun onBindViewHolder(holder: Holder, position: Int) {
        if (itemWidth <= 0) return
        val (w, h) = source.pageSizes[position]
        val height = (itemWidth.toLong() * h / w).toInt()
        val lp = holder.image.layoutParams
        if (lp.height != height) {
            lp.height = height
            holder.image.layoutParams = lp
        }
        holder.image.colorFilter = if (nightMode) INVERT else null
        holder.image.contentDescription = holder.image.context.getString(
            R.string.page_indicator, position + 1, source.pageCount
        )

        val renderWidth = (itemWidth * quality).toInt().coerceAtMost(MAX_RENDER_WIDTH).coerceAtLeast(1)
        val key = "$position@$renderWidth"
        val samePage = holder.boundIndex == position
        holder.boundIndex = position

        cache.get(key)?.let {
            holder.image.setImageBitmap(it)
            holder.shownKey = key
            return
        }
        // Mantém a imagem antiga da mesma página enquanto a versão mais nítida é desenhada.
        if (!samePage) {
            holder.image.setImageDrawable(null)
            holder.shownKey = null
        }
        try {
            source.executor.execute {
                if (holder.boundIndex != position) return@execute
                val bmp = cache.get(key) ?: try {
                    source.renderSync(position, renderWidth).also { cache.put(key, it) }
                } catch (_: Throwable) {
                    null
                } ?: return@execute
                main.post {
                    if (holder.boundIndex == position) {
                        holder.image.setImageBitmap(bmp)
                        holder.shownKey = key
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            // Documento já fechado.
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.boundIndex = -1
        holder.shownKey = null
        holder.image.setImageDrawable(null)
    }

    fun clear() = cache.evictAll()

    companion object {
        private const val MAX_RENDER_WIDTH = 2048
        private val INVERT = ColorMatrixColorFilter(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }
}
