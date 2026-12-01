package com.opendigi.pdf

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.print.PrintManager
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class ViewerActivity : AppCompatActivity() {

    private lateinit var uri: Uri
    private lateinit var name: String
    private lateinit var pages: ZoomRecyclerView
    private lateinit var indicator: TextView
    private lateinit var toolbar: MaterialToolbar
    private val layoutManager by lazy { LinearLayoutManager(this) }
    private val recents by lazy { RecentFiles(this) }
    private val prefs by lazy { getSharedPreferences("viewer", MODE_PRIVATE) }
    private val main = Handler(Looper.getMainLooper())
    private val hideIndicator = Runnable { indicator.visibility = View.GONE }

    private var source: PdfSource? = null
    private var adapter: PageAdapter? = null
    private var pendingPage = 0
    private var inRecents = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val data = intent.data
        if (data == null) {
            finish()
            return
        }
        uri = data
        setContentView(R.layout.activity_viewer)
        findViewById<View>(R.id.root).applySystemBarInsets()

        name = displayName(uri)
        toolbar = findViewById(R.id.toolbar)
        toolbar.title = name
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.viewer)
        toolbar.menu.findItem(R.id.action_night).isChecked = prefs.getBoolean(KEY_NIGHT, false)
        toolbar.setOnMenuItemClickListener { onMenu(it.itemId) }

        indicator = findViewById(R.id.page_indicator)
        pages = findViewById(R.id.pages)
        pages.layoutManager = layoutManager
        pages.setItemViewCacheSize(2)
        pages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = showIndicator()
        })
        pages.onZoomSettled = { scale -> adapter?.quality = if (scale > 1.4f) 3f else 1.5f }
        pages.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val margin = (8 * resources.displayMetrics.density).toInt()
            val w = v.width - v.paddingLeft - v.paddingRight - margin
            if (w > 0) adapter?.itemWidth = w
        }

        takePersistablePermission()
        pendingPage = savedInstanceState?.getInt(KEY_PAGE) ?: recents.lastPage(uri)
        load(null)
    }

    private fun takePersistablePermission() {
        if (uri.scheme != "content") return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
        inRecents = contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    private fun load(password: String?) {
        findViewById<View>(R.id.progress).visibility = View.VISIBLE
        thread(name = "abrir-pdf") {
            val result = try {
                Result.success(PdfSource.open(this, uri, password))
            } catch (e: Throwable) {
                Result.failure(e)
            }
            runOnUiThread {
                findViewById<View>(R.id.progress).visibility = View.GONE
                if (isDestroyed) {
                    result.getOrNull()?.close()
                    return@runOnUiThread
                }
                result.onSuccess { show(it) }.onFailure { onLoadError(it, password != null) }
            }
        }
    }

    private fun onLoadError(e: Throwable, triedPassword: Boolean) {
        if (e is PasswordRequiredException) {
            if (Build.VERSION.SDK_INT >= 35) askPassword(triedPassword) else fail(R.string.password_unsupported)
        } else if (e is SecurityException || e is java.io.FileNotFoundException) {
            recents.remove(uri)
            fail(R.string.error_file_unavailable)
        } else {
            fail(R.string.error_open_pdf)
        }
    }

    private fun fail(message: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(name)
            .setMessage(message)
            .setPositiveButton(R.string.ok) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun askPassword(wrong: Boolean) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = getString(R.string.password_hint)
        }
        val box = FrameLayout(this).apply {
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 2, p, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.password_title)
            .setMessage(if (wrong) getString(R.string.password_wrong) else name)
            .setView(box)
            .setPositiveButton(R.string.ok) { _, _ -> load(input.text.toString()) }
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun show(src: PdfSource) {
        source = src
        if (inRecents) recents.add(uri, name)
        val a = PageAdapter(src)
        a.nightMode = prefs.getBoolean(KEY_NIGHT, false)
        adapter = a
        val margin = (8 * resources.displayMetrics.density).toInt()
        val w = pages.width - pages.paddingLeft - pages.paddingRight - margin
        if (w > 0) a.itemWidth = w
        pages.adapter = a
        if (pendingPage in 1 until src.pageCount) layoutManager.scrollToPositionWithOffset(pendingPage, 0)
        showIndicator()
    }

    private fun currentPage(): Int = layoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)

    private fun showIndicator() {
        val src = source ?: return
        val first = layoutManager.findFirstVisibleItemPosition()
        if (first < 0) return
        // Página "atual" = a que ocupa o centro da tela.
        val center = layoutManager.findLastVisibleItemPosition().let { last ->
            if (last > first) {
                val v = layoutManager.findViewByPosition(first)
                if (v != null && v.bottom < pages.height / 2) first + 1 else first
            } else first
        }
        indicator.text = getString(R.string.page_indicator, center + 1, src.pageCount)
        indicator.visibility = View.VISIBLE
        main.removeCallbacks(hideIndicator)
        main.postDelayed(hideIndicator, 1500)
    }

    private fun onMenu(id: Int): Boolean {
        val src = source
        when (id) {
            R.id.action_go_to_page -> if (src != null) goToPage(src)
            R.id.action_night -> {
                val item = toolbar.menu.findItem(R.id.action_night)
                item.isChecked = !item.isChecked
                prefs.edit().putBoolean(KEY_NIGHT, item.isChecked).apply()
                adapter?.nightMode = item.isChecked
            }
            R.id.action_share -> share(src)
            R.id.action_print -> if (src != null) print(src)
        }
        return true
    }

    private fun goToPage(src: PdfSource) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.go_to_page_hint, src.pageCount)
        }
        val box = FrameLayout(this).apply {
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 2, p, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.menu_go_to_page)
            .setView(box)
            .setPositiveButton(R.string.ok) { _, _ ->
                val n = input.text.toString().toIntOrNull() ?: return@setPositiveButton
                pages.zoomTo(1f, 0f, 0f)
                layoutManager.scrollToPositionWithOffset((n - 1).coerceIn(0, src.pageCount - 1), 0)
                pages.post { showIndicator() }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun shareableUri(src: PdfSource?): Uri {
        val copy = src?.localCopy
        return if (copy != null) FileProvider.getUriForFile(this, "$packageName.files", copy) else uri
    }

    private fun share(src: PdfSource?) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, shareableUri(src))
            .putExtra(Intent.EXTRA_TITLE, name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(send, getString(R.string.menu_share)))
        } catch (_: Exception) {
            toast(R.string.error_open_pdf)
        }
    }

    private fun print(src: PdfSource) {
        try {
            val pm = getSystemService(PRINT_SERVICE) as PrintManager
            pm.print(name, PdfPrintAdapter(this, shareableUri(src), name, src.pageCount), null)
        } catch (_: Exception) {
            toast(R.string.error_print)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (source != null) outState.putInt(KEY_PAGE, currentPage())
    }

    override fun onPause() {
        super.onPause()
        if (source != null && inRecents) recents.updatePage(uri, currentPage())
    }

    override fun onDestroy() {
        main.removeCallbacks(hideIndicator)
        adapter?.clear()
        source?.close()
        super.onDestroy()
    }

    companion object {
        private const val KEY_PAGE = "page"
        private const val KEY_NIGHT = "night"
    }
}
