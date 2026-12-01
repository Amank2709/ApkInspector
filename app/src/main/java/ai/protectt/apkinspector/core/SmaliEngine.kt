package ai.protectt.apkinspector.core

import ai.protectt.apkinspector.model.SmaliClass
import ai.protectt.apkinspector.util.Formatters
import com.android.tools.smali.baksmali.Baksmali
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import java.io.File
import java.io.FileOutputStream
import java.io.StringWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The bytecode side of the app: reads a DEX and turns one class into smali.
 * Everything runs on the device; a DEX is parsed once and kept around so opening
 * several classes stays instant.
 */
object SmaliEngine {

    private val loaded = LinkedHashMap<String, DexBackedDexFile>()
    private val classCache = LinkedHashMap<String, List<SmaliClass>>()

    fun clearCache() {
        loaded.clear()
        classCache.clear()
    }

    fun options(): BaksmaliOptions = BaksmaliOptions().apply {
        apiLevel = 34
        parameterRegisters = true
        localsDirective = true
        sequentialLabels = true
        debugInfo = true
        codeOffsets = false
        // needs a SyntheticAccessorResolver, which we deliberately do not build
        accessorComments = false
        allowOdex = false
        deodex = false
        implicitReferences = false
        normalizeVirtualMethods = false
        registerInfo = 0
        inlineResolver = null
    }

    @Throws(Exception::class)
    fun load(dex: File): DexBackedDexFile {
        val key = dex.absolutePath
        loaded[key]?.let { return it }
        val parsed = DexBackedDexFile(Opcodes.getDefault(), dex.readBytes())
        if (loaded.size > 3) loaded.remove(loaded.keys.first())
        loaded[key] = parsed
        return parsed
    }

    /** Class list for a DEX, with method/field counts. Run this off the main thread. */
    @Throws(Exception::class)
    fun classes(dex: File, onProgress: ((Int, Int) -> Unit)? = null): List<SmaliClass> {
        val key = dex.absolutePath
        classCache[key]?.let { return it }

        val parsed = load(dex)
        val defs = parsed.classes.toList()
        val out = ArrayList<SmaliClass>(defs.size)
        defs.forEachIndexed { index, def ->
            val type = def.type
            val java = Formatters.typeToJavaName(type)
            val dot = java.lastIndexOf('.')
            out.add(
                SmaliClass(
                    type = type,
                    displayName = java,
                    packageName = if (dot > 0) java.substring(0, dot) else "(default package)",
                    simpleName = if (dot > 0) java.substring(dot + 1) else java,
                    accessFlags = def.accessFlags,
                    methodCount = countOf(def.methods),
                    fieldCount = countOf(def.fields),
                    superClass = def.superclass?.let { Formatters.typeToJavaName(it) }
                )
            )
            if (index % 200 == 0) onProgress?.invoke(index, defs.size)
        }
        out.sortBy { it.displayName }
        if (classCache.size > 3) classCache.remove(classCache.keys.first())
        classCache[key] = out
        return out
    }

    private fun countOf(iterable: Iterable<*>): Int {
        var n = 0
        for (ignored in iterable) n++
        return n
    }

    /** Disassemble one class to smali source. */
    @Throws(Exception::class)
    fun smaliFor(dex: File, type: String): String {
        val parsed = load(dex)
        val def: ClassDef = parsed.classes.firstOrNull { it.type == type }
            ?: throw IllegalArgumentException("$type is not in ${dex.name}")
        return smaliFor(def)
    }

    @Throws(Exception::class)
    fun smaliFor(def: ClassDef): String {
        val sw = StringWriter(64 * 1024)
        BaksmaliWriter(sw).use { writer ->
            ClassDefinition(options(), def).writeTo(writer)
        }
        return sw.toString()
    }

    /**
     * Disassembles a whole DEX and zips it up so it can be shared out of the app.
     * Returns the zip that was written.
     */
    @Throws(Exception::class)
    fun exportSmaliZip(
        dex: File,
        dexLabel: String,
        cacheDir: File,
        onStage: (String) -> Unit
    ): File {
        val parsed = load(dex)
        val outDir = File(cacheDir, "smali_out")
        if (outDir.exists()) outDir.deleteRecursively()
        outDir.mkdirs()

        onStage("Disassembling $dexLabel…")
        val jobs = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val ok = Baksmali.disassembleDexFile(parsed, outDir, jobs, options())
        if (!ok) throw IllegalStateException("The disassembler reported errors on this DEX")

        onStage("Packing zip…")
        val zip = File(cacheDir, dexLabel.replace('.', '_') + "_smali.zip")
        if (zip.exists()) zip.delete()
        ZipOutputStream(FileOutputStream(zip).buffered()).use { zos ->
            val base = outDir.absolutePath.length + 1
            outDir.walkTopDown().filter { it.isFile }.forEach { f ->
                zos.putNextEntry(ZipEntry(f.absolutePath.substring(base).replace('\\', '/')))
                f.inputStream().use { it.copyTo(zos, 64 * 1024) }
                zos.closeEntry()
            }
        }
        outDir.deleteRecursively()
        return zip
    }

    data class DexHeader(
        val version: String,
        val checksum: String,
        val fileSize: Long,
        val stringIds: Int,
        val typeIds: Int,
        val protoIds: Int,
        val fieldIds: Int,
        val methodIds: Int,
        val classDefs: Int
    )

    /** Reads the 112-byte DEX header directly — cheap enough to do for every DEX up front. */
    fun header(dex: File): DexHeader? = try {
        val buf = ByteArray(112)
        dex.inputStream().use { input ->
            var read = 0
            while (read < buf.size) {
                val n = input.read(buf, read, buf.size - read)
                if (n <= 0) break
                read += n
            }
            if (read < buf.size) return null
        }

        fun u32(off: Int): Long =
            (buf[off].toLong() and 0xFF) or
                    ((buf[off + 1].toLong() and 0xFF) shl 8) or
                    ((buf[off + 2].toLong() and 0xFF) shl 16) or
                    ((buf[off + 3].toLong() and 0xFF) shl 24)

        DexHeader(
            version = String(buf, 4, 3, Charsets.US_ASCII),
            checksum = "0x%08X".format(u32(8)),
            fileSize = u32(32),
            stringIds = u32(56).toInt(),
            typeIds = u32(64).toInt(),
            protoIds = u32(72).toInt(),
            fieldIds = u32(80).toInt(),
            methodIds = u32(88).toInt(),
            classDefs = u32(96).toInt()
        )
    } catch (t: Throwable) {
        null
    }
}
