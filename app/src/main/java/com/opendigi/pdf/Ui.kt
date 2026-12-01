package com.opendigi.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.view.View
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/** Aplica as margens das barras do sistema (o Android 15+ desenha de ponta a ponta). */
fun View.applySystemBarInsets() {
    val start = paddingLeft
    val top = paddingTop
    val end = paddingRight
    val bottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        )
        v.updatePadding(start + bars.left, top + bars.top, end + bars.right, bottom + bars.bottom)
        WindowInsetsCompat.CONSUMED
    }
}

fun Context.toast(resId: Int) = Toast.makeText(this, resId, Toast.LENGTH_LONG).show()

fun Context.displayName(uri: Uri): String {
    if (uri.scheme == "content") {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (_: Exception) {
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "documento.pdf"
}
