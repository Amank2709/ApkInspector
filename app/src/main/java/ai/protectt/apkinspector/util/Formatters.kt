package ai.protectt.apkinspector.util

import ai.protectt.apkinspector.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {

    fun bytes(size: Long): String {
        if (size < 0) return "—"
        if (size < 1024) return "$size B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = size.toDouble() / 1024.0
        var i = 0
        while (value >= 1024.0 && i < units.size - 1) {
            value /= 1024.0
            i++
        }
        return if (value >= 100) String.format(Locale.US, "%.0f %s", value, units[i])
        else String.format(Locale.US, "%.1f %s", value, units[i])
    }

    fun count(n: Int): String = when {
        n < 1000 -> n.toString()
        n < 1_000_000 -> String.format(Locale.US, "%.1fk", n / 1000.0)
        else -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    }

    private val dateFmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)

    fun date(millis: Long): String =
        if (millis <= 0) "—" else dateFmt.format(Date(millis))

    fun sdk(level: Int): String {
        if (level <= 0) return "—"
        val name = ANDROID_NAMES[level]
        return if (name != null) "API $level · $name" else "API $level"
    }

    private val ANDROID_NAMES = mapOf(
        16 to "4.1", 17 to "4.2", 18 to "4.3", 19 to "4.4", 21 to "5.0", 22 to "5.1",
        23 to "6.0", 24 to "7.0", 25 to "7.1", 26 to "8.0", 27 to "8.1", 28 to "9",
        29 to "10", 30 to "11", 31 to "12", 32 to "12L", 33 to "13", 34 to "14",
        35 to "15", 36 to "16"
    )

    /** Short, human label for a file inside the APK plus the accent colour to use. */
    fun typeOf(fileName: String, isDirectory: Boolean): FileType {
        if (isDirectory) return FileType("DIR", R.color.type_folder)
        val name = fileName.lowercase()
        val ext = name.substringAfterLast('.', "")
        return when {
            name.endsWith(".dex") -> FileType("DEX", R.color.type_dex)
            name == "androidmanifest.xml" -> FileType("MFT", R.color.type_xml)
            ext == "xml" -> FileType("XML", R.color.type_xml)
            ext == "arsc" -> FileType("ARSC", R.color.type_arsc)
            ext == "so" -> FileType("SO", R.color.type_native)
            ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") ->
                FileType(ext.uppercase(), R.color.type_image)
            ext == "9" || name.endsWith(".9.png") -> FileType("9PNG", R.color.type_image)
            ext in setOf("rsa", "dsa", "ec", "sf", "mf", "pem", "cer") ->
                FileType(ext.uppercase(), R.color.type_cert)
            ext in setOf("json", "txt", "properties", "pro", "version", "kotlin_module", "md") ->
                FileType("TXT", R.color.type_other)
            ext in setOf("ttf", "otf") -> FileType("FONT", R.color.type_other)
            ext in setOf("zip", "jar", "apk", "aab", "obb") -> FileType("ZIP", R.color.type_other)
            ext.isEmpty() -> FileType("BIN", R.color.type_other)
            else -> FileType(ext.take(4).uppercase(), R.color.type_other)
        }
    }

    fun accessFlags(flags: Int): String {
        val parts = ArrayList<String>(4)
        if (flags and 0x1 != 0) parts.add("public")
        if (flags and 0x2 != 0) parts.add("private")
        if (flags and 0x4 != 0) parts.add("protected")
        if (flags and 0x8 != 0) parts.add("static")
        if (flags and 0x10 != 0) parts.add("final")
        if (flags and 0x400 != 0) parts.add("abstract")
        if (flags and 0x200 != 0) parts.add("interface")
        if (flags and 0x4000 != 0) parts.add("enum")
        if (flags and 0x2000 != 0) parts.add("annotation")
        if (flags and 0x1000 != 0) parts.add("synthetic")
        return if (parts.isEmpty()) "class" else parts.joinToString(" ")
    }

    /** "Lcom/foo/Bar$Inner;" -> "com.foo.Bar$Inner" */
    fun typeToJavaName(type: String): String {
        var t = type
        if (t.startsWith("L") && t.endsWith(";")) t = t.substring(1, t.length - 1)
        return t.replace('/', '.')
    }

    fun hex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 3)
        for ((i, b) in bytes.withIndex()) {
            if (i > 0) sb.append(':')
            sb.append(String.format("%02X", b))
        }
        return sb.toString()
    }
}

data class FileType(val label: String, val colorRes: Int)
