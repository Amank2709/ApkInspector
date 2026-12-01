package ai.protectt.apkinspector.util

import ai.protectt.apkinspector.R
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

fun Context.dp(value: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

fun Context.spPx(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

fun View.show(visible: Boolean) {
    visibility = if (visible) View.VISIBLE else View.GONE
}

fun Context.toast(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}

fun Context.copyToClipboard(label: String, text: String) {
    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    toast(getString(R.string.copied))
}

fun Context.shareText(subject: String, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    startActivity(Intent.createChooser(intent, subject))
}

fun Context.shareFile(file: File, mime: String, title: String) {
    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(intent, title))
}

/**
 * Drops a text file into the shared Downloads collection. Returns the visible name on
 * success, or null when the platform is too old for scoped MediaStore writes.
 */
fun Context.saveToDownloads(fileName: String, mime: String, content: String): String? {
    if (android.os.Build.VERSION.SDK_INT < 29) return null
    val values = android.content.ContentValues().apply {
        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
        put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
        put(
            android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
            android.os.Environment.DIRECTORY_DOWNLOADS + "/ApkInspector"
        )
    }
    val uri = contentResolver.insert(
        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values
    ) ?: return null
    contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
    return "Downloads/ApkInspector/$fileName"
}

/** Writes text into our own files dir and hands it out through the FileProvider. */
fun Context.exportText(fileName: String, content: String): File {
    val dir = File(filesDir, "exports").apply { mkdirs() }
    val out = File(dir, fileName)
    out.writeText(content)
    return out
}
