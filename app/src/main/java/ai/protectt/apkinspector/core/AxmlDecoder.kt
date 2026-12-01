package ai.protectt.apkinspector.core

import java.nio.charset.Charset

/**
 * A self-contained decoder for Android's binary XML (the compiled AndroidManifest.xml
 * and everything under res/). No external tools involved — it walks the chunk format
 * and prints indented XML.
 */
object AxmlDecoder {

    private const val CHUNK_AXML_FILE = 0x0003
    private const val CHUNK_STRING_POOL = 0x0001
    private const val CHUNK_RESOURCE_MAP = 0x0180
    private const val CHUNK_START_NAMESPACE = 0x0100
    private const val CHUNK_END_NAMESPACE = 0x0101
    private const val CHUNK_START_TAG = 0x0102
    private const val CHUNK_END_TAG = 0x0103
    private const val CHUNK_CDATA = 0x0104

    private val UTF16LE: Charset = Charset.forName("UTF-16LE")
    private val UTF8: Charset = Charset.forName("UTF-8")

    fun looksBinary(data: ByteArray): Boolean =
        data.size > 8 && u16(data, 0) == CHUNK_AXML_FILE

    class DecodeException(message: String) : Exception(message)

    fun decode(data: ByteArray): String {
        if (data.size < 8) throw DecodeException("File is too small to be binary XML")
        if (u16(data, 0) != CHUNK_AXML_FILE) {
            throw DecodeException("Not compiled binary XML (magic 0x%04X)".format(u16(data, 0)))
        }

        var strings: StringPool? = null
        var resourceMap: IntArray = IntArray(0)
        val nsPrefixByUri = LinkedHashMap<String, String>()
        val declaredNamespaces = LinkedHashMap<String, String>() // prefix -> uri

        val out = StringBuilder(64 * 1024)
        out.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")

        var indent = 0
        var pendingStart: PendingTag? = null
        var rootWritten = false

        val fileSize = u32(data, 4).toInt().let { if (it in 1..data.size) it else data.size }
        var pos = u16(data, 2).coerceAtLeast(8)

        fun flushPending(closing: Boolean) {
            val p = pendingStart ?: return
            pendingStart = null
            out.append(p.render(closing))
            if (!closing) indent++
        }

        while (pos + 8 <= fileSize) {
            val type = u16(data, pos)
            val headerSize = u16(data, pos + 2)
            var chunkSize = u32(data, pos + 4).toInt()
            if (chunkSize <= 0 || pos + chunkSize > fileSize) chunkSize = fileSize - pos
            val body = pos + headerSize.coerceAtLeast(8)

            when (type) {
                CHUNK_STRING_POOL -> strings = StringPool.parse(data, pos, headerSize)

                CHUNK_RESOURCE_MAP -> {
                    val n = (chunkSize - headerSize) / 4
                    resourceMap = IntArray(n) { u32(data, body + it * 4).toInt() }
                }

                CHUNK_START_NAMESPACE -> {
                    val prefix = strings?.get(u32(data, body).toInt()) ?: ""
                    val uri = strings?.get(u32(data, body + 4).toInt()) ?: ""
                    if (uri.isNotEmpty()) {
                        nsPrefixByUri[uri] = prefix
                        declaredNamespaces[prefix.ifEmpty { "ns" }] = uri
                    }
                }

                CHUNK_END_NAMESPACE -> Unit

                CHUNK_START_TAG -> {
                    flushPending(false)
                    val name = strings?.get(u32(data, body + 4).toInt()) ?: "unknown"
                    val attrCount = u16(data, body + 12)
                    val attrStart = u16(data, body + 8)
                    val attrSize = u16(data, body + 10).let { if (it == 0) 20 else it }
                    val attrs = ArrayList<Pair<String, String>>(attrCount)

                    if (!rootWritten) {
                        for ((prefix, uri) in declaredNamespaces) {
                            attrs.add("xmlns:$prefix" to uri)
                        }
                        rootWritten = true
                    }

                    // attributeStart counts from the beginning of the tag's extended header.
                    val a = body + (if (attrStart > 0) attrStart else 20)

                    for (i in 0 until attrCount) {
                        val off = a + i * attrSize
                        if (off + 20 > fileSize) break
                        val nsIdx = u32(data, off).toInt()
                        val nameIdx = u32(data, off + 4).toInt()
                        val rawIdx = u32(data, off + 8).toInt()
                        val valType = data[off + 15].toInt() and 0xFF
                        val valData = u32(data, off + 16).toInt()

                        val nsUri = strings?.get(nsIdx) ?: ""
                        val prefix = nsPrefixByUri[nsUri].orEmpty()
                        var attrName = strings?.get(nameIdx).orEmpty()
                        if (attrName.isEmpty() && nameIdx in resourceMap.indices) {
                            attrName = AndroidAttrNames.nameFor(resourceMap[nameIdx])
                                ?: "attr_0x%08X".format(resourceMap[nameIdx])
                        }
                        val fullName = if (prefix.isNotEmpty()) "$prefix:$attrName" else attrName
                        val value = formatValue(strings, valType, valData, rawIdx)
                        attrs.add(fullName to value)
                    }

                    pendingStart = PendingTag(name, attrs, indent)
                }

                CHUNK_END_TAG -> {
                    val name = strings?.get(u32(data, body + 4).toInt()) ?: "unknown"
                    if (pendingStart != null && pendingStart!!.name == name) {
                        flushPending(true)
                    } else {
                        indent = (indent - 1).coerceAtLeast(0)
                        out.append(pad(indent)).append("</").append(name).append(">\n")
                    }
                }

                CHUNK_CDATA -> {
                    flushPending(false)
                    val text = strings?.get(u32(data, body).toInt()).orEmpty().trim()
                    if (text.isNotEmpty()) out.append(pad(indent)).append(escape(text)).append('\n')
                }
            }
            pos += chunkSize
        }
        flushPending(true)
        return out.toString()
    }

    private class PendingTag(
        val name: String,
        val attrs: List<Pair<String, String>>,
        val indent: Int
    ) {
        fun render(selfClosing: Boolean): String {
            val sb = StringBuilder()
            val p = pad(indent)
            sb.append(p).append('<').append(name)
            if (attrs.size == 1) {
                sb.append(' ').append(attrs[0].first).append("=\"")
                    .append(escape(attrs[0].second)).append('"')
            } else if (attrs.size > 1) {
                for (attr in attrs) {
                    sb.append('\n').append(p).append("    ").append(attr.first)
                        .append("=\"").append(escape(attr.second)).append('"')
                }
            }
            sb.append(if (selfClosing) " />" else ">").append('\n')
            return sb.toString()
        }
    }

    private fun pad(level: Int): String {
        val sb = StringBuilder(level * 4)
        repeat(level) { sb.append("    ") }
        return sb.toString()
    }

    private fun escape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun formatValue(pool: StringPool?, type: Int, data: Int, rawIdx: Int): String = when (type) {
        0x00 -> "@null"
        0x01 -> resRef(data, "@")
        0x02 -> resRef(data, "?")
        0x03 -> pool?.get(if (rawIdx >= 0) rawIdx else data).orEmpty()
        0x04 -> java.lang.Float.intBitsToFloat(data).toString()
        0x05 -> dimension(data)
        0x06 -> fraction(data)
        0x10 -> data.toString()
        0x11 -> "0x%08X".format(data)
        0x12 -> if (data != 0) "true" else "false"
        in 0x1C..0x1F -> "#%08X".format(data)
        else -> "0x%08X".format(data)
    }

    private fun resRef(id: Int, marker: String): String {
        if (id == 0) return "@null"
        val pkg = (id ushr 24) and 0xFF
        val known = if (marker == "?") AndroidAttrNames.nameFor(id) else null
        if (known != null) return "?android:attr/$known"
        return if (pkg == 0x01) "${marker}android:0x%08X".format(id)
        else "$marker" + "0x%08X".format(id)
    }

    private val DIM_UNITS = arrayOf("px", "dp", "sp", "pt", "in", "mm")

    private fun dimension(data: Int): String {
        val unit = data and 0xF
        val value = complexToFloat(data)
        val suffix = if (unit < DIM_UNITS.size) DIM_UNITS[unit] else ""
        return trimFloat(value) + suffix
    }

    private fun fraction(data: Int): String {
        val value = complexToFloat(data) * 100f
        val suffix = if (data and 0xF == 0) "%" else "%p"
        return trimFloat(value) + suffix
    }

    /** Same radix table AOSP's ResourceTypes.h uses for complex (dimension/fraction) values. */
    private val RADIX_MULTS = floatArrayOf(
        1.0f / (1 shl 8),
        1.0f / (1 shl 15),
        1.0f / (1 shl 23),
        1.0f / (1L shl 31).toFloat()
    )

    private fun complexToFloat(complex: Int): Float =
        (complex and 0xFFFFFF00.toInt()).toFloat() * RADIX_MULTS[(complex shr 4) and 0x3]

    private fun trimFloat(f: Float): String {
        val asLong = f.toLong()
        return if (f == asLong.toFloat()) asLong.toString() else "%.2f".format(f)
    }

    /** The compiled string pool shared by every chunk in the file. */
    class StringPool(
        private val data: ByteArray,
        private val offsets: IntArray,
        private val stringsBase: Int,
        private val utf8: Boolean
    ) {
        private val cache = HashMap<Int, String>()

        val size: Int get() = offsets.size

        fun get(index: Int): String {
            if (index < 0 || index >= offsets.size) return ""
            cache[index]?.let { return it }
            val value = try {
                readAt(stringsBase + offsets[index])
            } catch (t: Throwable) {
                ""
            }
            cache[index] = value
            return value
        }

        private fun readAt(off: Int): String {
            if (off < 0 || off >= data.size) return ""
            return if (utf8) {
                var p = off
                val u16 = readVarByte(p); p = u16.second
                val u8 = readVarByte(p); p = u8.second
                val len = u8.first.coerceAtMost(data.size - p)
                String(data, p, len, UTF8)
            } else {
                var len = u16(data, off)
                var p = off + 2
                if (len and 0x8000 != 0) {
                    len = ((len and 0x7FFF) shl 16) or u16(data, p)
                    p += 2
                }
                val bytes = (len * 2).coerceAtMost(data.size - p)
                String(data, p, bytes, UTF16LE)
            }
        }

        private fun readVarByte(p: Int): Pair<Int, Int> {
            val b = data[p].toInt() and 0xFF
            return if (b and 0x80 != 0) {
                Pair(((b and 0x7F) shl 8) or (data[p + 1].toInt() and 0xFF), p + 2)
            } else {
                Pair(b, p + 1)
            }
        }

        companion object {
            fun parse(data: ByteArray, chunkStart: Int, headerSize: Int): StringPool {
                val stringCount = u32(data, chunkStart + 8).toInt()
                val flags = u32(data, chunkStart + 16).toInt()
                val stringsStart = u32(data, chunkStart + 20).toInt()
                val offsetsBase = chunkStart + headerSize.coerceAtLeast(28)
                val safeCount = stringCount.coerceIn(0, (data.size - offsetsBase) / 4)
                val offsets = IntArray(safeCount) { u32(data, offsetsBase + it * 4).toInt() }
                return StringPool(
                    data = data,
                    offsets = offsets,
                    stringsBase = chunkStart + stringsStart,
                    utf8 = (flags and 0x100) != 0
                )
            }
        }
    }

    private fun u16(data: ByteArray, off: Int): Int {
        if (off + 1 >= data.size) return 0
        return (data[off].toInt() and 0xFF) or ((data[off + 1].toInt() and 0xFF) shl 8)
    }

    private fun u32(data: ByteArray, off: Int): Long {
        if (off + 3 >= data.size) return 0
        return (data[off].toLong() and 0xFF) or
                ((data[off + 1].toLong() and 0xFF) shl 8) or
                ((data[off + 2].toLong() and 0xFF) shl 16) or
                ((data[off + 3].toLong() and 0xFF) shl 24)
    }
}
