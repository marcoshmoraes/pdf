package com.opendigi.pdf

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class RecentFile(val uri: Uri, val name: String, val openedAt: Long, val lastPage: Int)

/** Lista de PDFs abertos recentemente, guardada só no aparelho. */
class RecentFiles(context: Context) {
    private val prefs = context.getSharedPreferences("recents", Context.MODE_PRIVATE)

    fun all(): List<RecentFile> {
        val json = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                RecentFile(
                    Uri.parse(o.getString("uri")),
                    o.getString("name"),
                    o.getLong("at"),
                    o.optInt("page", 0)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun lastPage(uri: Uri): Int = all().firstOrNull { it.uri == uri }?.lastPage ?: 0

    fun add(uri: Uri, name: String, page: Int = lastPage(uri)) {
        val list = all().filterNot { it.uri == uri }.toMutableList()
        list.add(0, RecentFile(uri, name, System.currentTimeMillis(), page))
        save(list.take(MAX))
    }

    fun updatePage(uri: Uri, page: Int) {
        val list = all()
        if (list.none { it.uri == uri }) return
        save(list.map { if (it.uri == uri) it.copy(lastPage = page) else it })
    }

    fun remove(uri: Uri) = save(all().filterNot { it.uri == uri })

    private fun save(list: List<RecentFile>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("uri", it.uri.toString()).put("name", it.name)
                    .put("at", it.openedAt).put("page", it.lastPage)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    companion object {
        private const val KEY = "list"
        private const val MAX = 30
    }
}
