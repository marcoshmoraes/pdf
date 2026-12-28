package com.opendigi.pdf

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.os.BundleCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Cria PDFs a partir de fotos da câmera, imagens da galeria, ou texto.
 * Também recebe imagens e textos compartilhados por outros apps ("Converter em PDF").
 */
class CreatePdfActivity : AppCompatActivity() {

    private val images = ArrayList<Uri>()
    private var textMode = false
    private var pageSize = PageSize.A4
    private var pendingCameraUri: Uri? = null

    private lateinit var toolbar: MaterialToolbar
    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private lateinit var textInput: EditText
    private lateinit var working: View
    private lateinit var pageSizeButton: MaterialButton
    private val adapter = ImageAdapter()

    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (ok && uri != null) {
            addImages(listOf(uri))
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.create_another_photo)
                .setPositiveButton(R.string.create_another_photo_yes) { _, _ -> launchCamera() }
                .setNegativeButton(R.string.create_another_photo_no, null)
                .show()
        } else if (images.isEmpty() && intent.getStringExtra(EXTRA_START) == START_CAMERA) {
            finish()
        }
    }

    /**
     * Scanner de documentos: detecta as bordas automaticamente, recorta, corrige a perspectiva,
     * permite ajustar os cantos, girar e aplicar filtros. As páginas voltam como JPEG já recortado.
     */
    private val scanDocument = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val pages = if (result.resultCode == RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages.orEmpty().map { it.imageUri }
        } else emptyList()
        if (pages.isNotEmpty()) {
            addImages(pages.mapNotNull { keepScannedPage(it) })
        } else if (images.isEmpty() && intent.getStringExtra(EXTRA_START) == START_CAMERA) {
            finish()
        }
    }

    private val pickImages = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris ->
        if (uris.isNotEmpty()) addImages(uris)
        else if (images.isEmpty() && intent.getStringExtra(EXTRA_START) == START_GALLERY) finish()
    }

    private val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) generate(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_create)
        findViewById<View>(R.id.root).applySystemBarInsets()

        toolbar = findViewById(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }
        list = findViewById(R.id.images)
        empty = findViewById(R.id.empty)
        textInput = findViewById(R.id.text_input)
        working = findViewById(R.id.working)
        pageSizeButton = findViewById(R.id.page_size)

        list.layoutManager = GridLayoutManager(this, if (resources.configuration.screenWidthDp >= 600) 4 else 2)
        list.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0
        ) {
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val a = from.bindingAdapterPosition
                val b = to.bindingAdapterPosition
                if (a < 0 || b < 0) return false
                images.add(b, images.removeAt(a))
                adapter.notifyItemMoved(a, b)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(rv: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(rv, viewHolder)
                @Suppress("NotifyDataSetChanged")
                adapter.notifyDataSetChanged() // atualiza os números das páginas
            }
        }).attachToRecyclerView(list)

        findViewById<View>(R.id.add_camera).setOnClickListener { launchScanner() }
        findViewById<View>(R.id.add_gallery).setOnClickListener { launchGallery() }
        pageSizeButton.setOnClickListener {
            pageSize = if (pageSize == PageSize.A4) PageSize.FIT_IMAGE else PageSize.A4
            updatePageSizeLabel()
        }
        findViewById<View>(R.id.generate).setOnClickListener { onGenerateClicked() }

        if (savedInstanceState != null) {
            textMode = savedInstanceState.getBoolean(STATE_TEXT_MODE)
            pageSize = PageSize.valueOf(savedInstanceState.getString(STATE_PAGE_SIZE, PageSize.A4.name))
            pendingCameraUri = BundleCompat.getParcelable(savedInstanceState, STATE_CAMERA, Uri::class.java)
            savedInstanceState.getStringArrayList(STATE_IMAGES)?.forEach { images.add(Uri.parse(it)) }
        } else {
            handleIntent(intent)
        }
        applyMode()
        updatePageSizeLabel()
    }

    private fun handleIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    textMode = true
                    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    textInput.setText(if (!subject.isNullOrBlank() && !text.startsWith(subject)) "$subject\n\n$text" else text)
                } else {
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { images.add(it) }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let { images.addAll(it) }
            }
            else -> when (intent.getStringExtra(EXTRA_START)) {
                START_TEXT -> textMode = true
                START_CAMERA -> launchScanner()
                START_GALLERY -> launchGallery()
            }
        }
    }

    private fun applyMode() {
        toolbar.setTitle(if (textMode) R.string.create_title_text else R.string.create_title_images)
        textInput.visibility = if (textMode) View.VISIBLE else View.GONE
        list.visibility = if (textMode) View.GONE else View.VISIBLE
        listOf(R.id.add_camera, R.id.add_gallery, R.id.page_size).forEach {
            findViewById<View>(it).visibility = if (textMode) View.GONE else View.VISIBLE
        }
        refreshImages()
    }

    private fun updatePageSizeLabel() {
        pageSizeButton.setText(if (pageSize == PageSize.A4) R.string.page_size_a4 else R.string.page_size_fit)
        pageSizeButton.contentDescription = getString(R.string.page_size) + ": " + pageSizeButton.text
    }

    private fun refreshImages() {
        empty.visibility = if (!textMode && images.isEmpty()) View.VISIBLE else View.GONE
        if (!textMode) toolbar.subtitle = if (images.isEmpty()) null else getString(R.string.create_page_count, images.size)
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    private fun addImages(uris: List<Uri>) {
        images.addAll(uris)
        refreshImages()
        list.scrollToPosition(images.size - 1)
    }

    private fun launchScanner() {
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(MAX_SCAN_PAGES)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .build()
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { sender ->
                try {
                    scanDocument.launch(IntentSenderRequest.Builder(sender).build())
                } catch (_: Exception) {
                    launchCamera()
                }
            }
            // Sem Google Play services (ou scanner indisponível): usa a câmera comum.
            .addOnFailureListener { launchCamera() }
    }

    /** Copia a página escaneada para o cache do app, para ela continuar disponível até gerar o PDF. */
    private fun keepScannedPage(uri: Uri): Uri? = try {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "scan_${System.nanoTime()}.jpg")
        contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
            ?: throw IllegalStateException()
        Uri.fromFile(file)
    } catch (_: Exception) {
        null
    }

    private fun launchCamera() {
        val dir = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "foto_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        pendingCameraUri = uri
        try {
            takePicture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingCameraUri = null
            toast(R.string.error_no_camera)
        }
    }

    private fun launchGallery() {
        pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun onGenerateClicked() {
        if (textMode && textInput.text.isNullOrBlank()) {
            toast(R.string.create_text_empty)
            return
        }
        if (!textMode && images.isEmpty()) {
            launchGallery()
            return
        }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        savePdf.launch("Pdf-Opendigi_$stamp.pdf")
    }

    private fun generate(target: Uri) {
        working.visibility = View.VISIBLE
        val text = textInput.text.toString()
        val snapshot = ArrayList(images)
        val size = pageSize
        val mode = textMode
        thread(name = "gerar-pdf") {
            val ok = try {
                contentResolver.openOutputStream(target, "wt")?.use { out ->
                    val buffered = out.buffered(1 shl 16)
                    if (mode) TextToPdf.write(text, buffered) else ImagesToPdf.write(this, snapshot, size, buffered)
                    buffered.flush()
                } != null
            } catch (_: Throwable) {
                false
            }
            runOnUiThread {
                working.visibility = View.GONE
                if (!ok) {
                    toast(R.string.error_create_pdf)
                    return@runOnUiThread
                }
                try {
                    contentResolver.takePersistableUriPermission(
                        target, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                }
                File(cacheDir, "camera").listFiles()?.forEach { it.delete() }
                toast(R.string.create_saved)
                startActivity(Intent(this, ViewerActivity::class.java).setData(target))
                finish()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_TEXT_MODE, textMode)
        outState.putString(STATE_PAGE_SIZE, pageSize.name)
        outState.putParcelable(STATE_CAMERA, pendingCameraUri)
        outState.putStringArrayList(STATE_IMAGES, ArrayList(images.map { it.toString() }))
    }

    override fun onDestroy() {
        thumbExecutor.shutdownNow()
        super.onDestroy()
    }

    private val thumbExecutor = Executors.newFixedThreadPool(2)
    private val thumbs = object : LruCache<Uri, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.byteCount
    }

    private inner class ImageAdapter : RecyclerView.Adapter<ImageAdapter.Holder>() {
        inner class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val thumb: ImageView = v.findViewById(R.id.thumb)
            val number: TextView = v.findViewById(R.id.number)
            val remove: ImageButton = v.findViewById(R.id.remove)
            var uri: Uri? = null
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_image, parent, false))

        override fun getItemCount() = images.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val uri = images[position]
            holder.uri = uri
            holder.number.text = (position + 1).toString()
            holder.remove.setOnClickListener {
                val p = holder.bindingAdapterPosition
                if (p >= 0) {
                    images.removeAt(p)
                    refreshImages()
                }
            }
            val cached = thumbs.get(uri)
            if (cached != null) {
                holder.thumb.setImageBitmap(cached)
                return
            }
            holder.thumb.setImageDrawable(null)
            if (thumbExecutor.isShutdown) return
            thumbExecutor.execute {
                val bmp = ImagesToPdf.loadBitmap(this@CreatePdfActivity, uri, 480) ?: return@execute
                thumbs.put(uri, bmp)
                runOnUiThread { if (holder.uri == uri) holder.thumb.setImageBitmap(bmp) }
            }
        }
    }

    companion object {
        const val EXTRA_START = "start"
        const val START_CAMERA = "camera"
        private const val MAX_SCAN_PAGES = 100
        const val START_GALLERY = "gallery"
        const val START_TEXT = "text"
        private const val STATE_TEXT_MODE = "text_mode"
        private const val STATE_PAGE_SIZE = "page_size"
        private const val STATE_CAMERA = "camera_uri"
        private const val STATE_IMAGES = "images"

        fun intent(context: Context, start: String) =
            Intent(context, CreatePdfActivity::class.java).putExtra(EXTRA_START, start)
    }
}
