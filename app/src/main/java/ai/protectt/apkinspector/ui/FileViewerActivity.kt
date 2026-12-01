package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.core.AxmlDecoder
import ai.protectt.apkinspector.databinding.ActivityFileViewerBinding
import ai.protectt.apkinspector.util.Errors
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.Highlighter
import ai.protectt.apkinspector.util.PlainHighlighter
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.padForSystemBars
import ai.protectt.apkinspector.util.XmlHighlighter
import ai.protectt.apkinspector.util.copyToClipboard
import ai.protectt.apkinspector.util.shareFile
import ai.protectt.apkinspector.util.show
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class FileViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "zip_path"
        private const val TEXT_LIMIT = 2 * 1024 * 1024
        private const val HEX_LIMIT = 256 * 1024
    }

    private lateinit var binding: ActivityFileViewerBinding
    private lateinit var code: CodeViewController
    private var file: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFileViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        val zipPath = intent.getStringExtra(EXTRA_PATH)
        if (zipPath == null) {
            finish()
            return
        }
        val node = ApkSession.nodeAt(zipPath)
        val onDisk = ApkSession.extractedFile(zipPath)
        file = onDisk

        binding.toolbar.title = zipPath.substringAfterLast('/')
        binding.toolbar.subtitle = "/$zipPath"
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.txtMeta.text = buildString {
            append(Formatters.bytes(node?.size ?: onDisk?.length() ?: 0))
            if (node != null) {
                append("  ·  packed ").append(Formatters.bytes(node.compressedSize))
                append("  ·  ").append(node.method)
                append("  ·  crc ").append("%08X".format(node.crc))
            }
        }

        val highlighter: Highlighter =
            if (zipPath.lowercase().endsWith(".xml")) XmlHighlighter else PlainHighlighter
        code = CodeViewController(this, binding.code, highlighter)
        code.setWrap(Prefs.wrap(this))
        code.setLineNumbers(true)
        code.setFontSize(Prefs.fontSizeSp(this))

        binding.toolbar.menu.findItem(R.id.action_wrap)?.isChecked = Prefs.wrap(this)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_copy -> {
                    copyToClipboard(binding.toolbar.title.toString(), code.text()); true
                }
                R.id.action_share -> {
                    file?.let { shareFile(it, "application/octet-stream", "Share file") }
                    true
                }
                R.id.action_wrap -> {
                    item.isChecked = !item.isChecked
                    Prefs.setWrap(this, item.isChecked)
                    code.setWrap(item.isChecked)
                    true
                }
                else -> false
            }
        }

        if (onDisk == null) {
            code.showError("That entry was not unpacked — it may be a directory or a broken entry.")
            return
        }
        load(onDisk, zipPath)
    }

    private fun load(target: File, zipPath: String) {
        val lower = zipPath.lowercase()
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")
        ) {
            val bitmap = try {
                BitmapFactory.decodeFile(target.absolutePath)
            } catch (t: Throwable) {
                null
            }
            if (bitmap != null) {
                binding.imgPreview.show(true)
                binding.code.root.show(false)
                binding.imgPreview.setImageBitmap(bitmap)
                binding.txtMeta.append("  ·  ${bitmap.width}×${bitmap.height} px")
                return
            }
        }

        code.showLoading(true)
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) { decode(target) }
            code.setContent(text)
        }
    }

    private fun decode(target: File): String {
        return try {
            if (target.length() > TEXT_LIMIT) {
                return hexDump(target, "File is ${Formatters.bytes(target.length())}; " +
                        "showing the first ${Formatters.bytes(HEX_LIMIT.toLong())} as hex.")
            }
            val bytes = target.readBytes()
            if (AxmlDecoder.looksBinary(bytes)) {
                return try {
                    AxmlDecoder.decode(bytes)
                } catch (t: Throwable) {
                    hexDump(target, "Binary XML, but decoding failed: ${t.message}")
                }
            }
            if (isProbablyText(bytes)) String(bytes) else hexDump(target, null)
        } catch (t: Throwable) {
            "Could not read this entry: ${t.message}"
        }
    }

    private fun isProbablyText(bytes: ByteArray): Boolean {
        val sample = bytes.take(4096)
        if (sample.isEmpty()) return true
        var control = 0
        for (b in sample) {
            val v = b.toInt() and 0xFF
            if (v == 0) return false
            if (v < 0x09 || (v in 0x0E..0x1F)) control++
        }
        return control * 100 / sample.size < 5
    }

    private fun hexDump(target: File, note: String?): String {
        val sb = StringBuilder()
        if (note != null) sb.append("# ").append(note).append("\n\n")
        val bytes = ByteArray(HEX_LIMIT)
        val read = target.inputStream().use { it.read(bytes) }.coerceAtLeast(0)
        var offset = 0
        val ascii = StringBuilder(16)
        while (offset < read) {
            sb.append("%08X  ".format(offset))
            ascii.setLength(0)
            for (i in 0 until 16) {
                if (offset + i < read) {
                    val v = bytes[offset + i].toInt() and 0xFF
                    sb.append("%02X ".format(v))
                    ascii.append(if (v in 0x20..0x7E) v.toChar() else '.')
                } else {
                    sb.append("   ")
                    ascii.append(' ')
                }
                if (i == 7) sb.append(' ')
            }
            sb.append(" |").append(ascii).append("|\n")
            offset += 16
        }
        return sb.toString()
    }
}
