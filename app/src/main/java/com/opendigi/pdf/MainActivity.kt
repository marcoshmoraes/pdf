package com.opendigi.pdf

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity() {

    private lateinit var recents: RecentFiles
    private lateinit var adapter: RecentAdapter
    private lateinit var emptyView: TextView

    private val openPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
            }
            openViewer(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).applySystemBarInsets()
        recents = RecentFiles(this)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.main)
        toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.action_about) showAbout()
            true
        }

        setupAction(R.id.action_open, R.drawable.ic_folder_open, R.string.action_open_pdf, R.string.action_open_pdf_desc) {
            openPdf.launch(arrayOf("application/pdf"))
        }
        setupAction(R.id.action_camera, R.drawable.ic_camera, R.string.action_camera_pdf, R.string.action_camera_pdf_desc) {
            startActivity(CreatePdfActivity.intent(this, CreatePdfActivity.START_CAMERA))
        }
        setupAction(R.id.action_gallery, R.drawable.ic_image, R.string.action_gallery_pdf, R.string.action_gallery_pdf_desc) {
            startActivity(CreatePdfActivity.intent(this, CreatePdfActivity.START_GALLERY))
        }
        setupAction(R.id.action_text, R.drawable.ic_text, R.string.action_text_pdf, R.string.action_text_pdf_desc) {
            startActivity(CreatePdfActivity.intent(this, CreatePdfActivity.START_TEXT))
        }

        emptyView = findViewById(R.id.empty_recents)
        adapter = RecentAdapter(
            onClick = { openViewer(it.uri) },
            onLongClick = { file ->
                MaterialAlertDialogBuilder(this)
                    .setTitle(file.name)
                    .setItems(arrayOf(getString(R.string.remove_from_recents))) { _, _ ->
                        recents.remove(file.uri)
                        try {
                            contentResolver.releasePersistableUriPermission(file.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        } catch (_: Exception) {
                        }
                        refresh()
                    }
                    .show()
            }
        )
        findViewById<RecyclerView>(R.id.recents).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val list = recents.all()
        adapter.submit(list)
        emptyView.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openViewer(uri: Uri) {
        startActivity(Intent(this, ViewerActivity::class.java).setData(uri))
    }

    private fun setupAction(id: Int, icon: Int, title: Int, subtitle: Int, onClick: () -> Unit) {
        val card = findViewById<View>(id)
        card.findViewById<ImageView>(R.id.icon).setImageResource(icon)
        card.findViewById<TextView>(R.id.title).setText(title)
        card.findViewById<TextView>(R.id.subtitle).setText(subtitle)
        card.setOnClickListener { onClick() }
    }

    private fun showAbout() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.about_text, BuildConfig.VERSION_NAME))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private class RecentAdapter(
        val onClick: (RecentFile) -> Unit,
        val onLongClick: (RecentFile) -> Unit
    ) : RecyclerView.Adapter<RecentAdapter.Holder>() {
        private var items: List<RecentFile> = emptyList()

        fun submit(list: List<RecentFile>) {
            items = list
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        class Holder(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.name)
            val date: TextView = v.findViewById(R.id.date)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_recent, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            holder.name.text = item.name
            holder.date.text = DateUtils.getRelativeTimeSpanString(item.openedAt)
            holder.itemView.setOnClickListener { onClick(item) }
            holder.itemView.setOnLongClickListener { onLongClick(item); true }
        }
    }
}
