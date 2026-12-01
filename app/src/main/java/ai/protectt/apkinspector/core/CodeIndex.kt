package ai.protectt.apkinspector.core

import ai.protectt.apkinspector.model.DexEntry
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import java.io.File

/**
 * One flat, package-organised index over every classes*.dex in the APK — the tree the
 * code browser walks: package -> sub-package -> class -> members -> code.
 *
 * Deliberately cheap: only the class_def table is read while indexing. Method and field
 * details are pulled per class, when a class is actually opened.
 */
object CodeIndex {

    /** Kinds shown as the coloured badge in class lists. */
    enum class ClassKind { CLASS, INTERFACE, ENUM, ANNOTATION, ABSTRACT }

    data class ClassRef(
        val type: String,
        val fqName: String,
        val packageName: String,
        val simpleName: String,
        val accessFlags: Int,
        val dexName: String,
        val dexPath: String
    ) {
        val kind: ClassKind
            get() = when {
                accessFlags and 0x2000 != 0 -> ClassKind.ANNOTATION
                accessFlags and 0x200 != 0 -> ClassKind.INTERFACE
                accessFlags and 0x4000 != 0 -> ClassKind.ENUM
                accessFlags and 0x400 != 0 -> ClassKind.ABSTRACT
                else -> ClassKind.CLASS
            }

        /** True for anonymous / synthetic inner classes such as `Foo$1`. */
        val isInner: Boolean get() = simpleName.contains('$')
    }

    class PackageDir(val name: String, val fqName: String) {
        val subPackages = LinkedHashMap<String, PackageDir>()
        val classes = ArrayList<ClassRef>()
        var parent: PackageDir? = null

        /** Classes in this package and everything under it. */
        var totalClasses: Int = 0

        fun trail(): List<PackageDir> {
            val out = ArrayList<PackageDir>()
            var node: PackageDir? = this
            while (node != null) {
                out.add(0, node)
                node = node.parent
            }
            return out
        }

        /** Collapses chains such as `com` -> `example` -> `app` into one hop. */
        fun singleChildChain(): PackageDir? =
            if (classes.isEmpty() && subPackages.size == 1) subPackages.values.first() else null
    }

    @Volatile
    var root: PackageDir? = null
        private set

    @Volatile
    var classes: List<ClassRef> = emptyList()
        private set

    @Volatile
    var totalMethodIds: Int = 0
        private set

    val isBuilt: Boolean get() = root != null

    fun clear() {
        root = null
        classes = emptyList()
        totalMethodIds = 0
    }

    /**
     * Reads every DEX class table and builds the package tree. Call off the main thread.
     */
    @Throws(Exception::class)
    fun build(dexEntries: List<DexEntry>, onProgress: (String, Int) -> Unit = { _, _ -> }) {
        val newRoot = PackageDir("", "")
        val all = ArrayList<ClassRef>(4096)
        var methods = 0

        dexEntries.forEachIndexed { index, entry ->
            onProgress(
                "Indexing ${entry.name} (${index + 1}/${dexEntries.size})",
                index * 100 / dexEntries.size.coerceAtLeast(1)
            )
            SmaliEngine.header(entry.file)?.let { methods += it.methodIds }
            val dex = DexBackedDexFile(Opcodes.getDefault(), entry.file.readBytes())
            for (def in dex.classes) {
                val ref = toRef(def, entry) ?: continue
                all.add(ref)
                insert(newRoot, ref)
            }
        }

        onProgress("Sorting ${all.size} classes", 95)
        all.sortBy { it.fqName }
        sortTree(newRoot)
        measure(newRoot)

        classes = all
        totalMethodIds = methods
        root = newRoot
    }

    private fun toRef(def: ClassDef, entry: DexEntry): ClassRef? {
        val type = def.type
        if (type.length < 3 || !type.startsWith("L")) return null
        val fq = type.substring(1, type.length - 1).replace('/', '.')
        val dot = fq.lastIndexOf('.')
        return ClassRef(
            type = type,
            fqName = fq,
            packageName = if (dot > 0) fq.substring(0, dot) else "",
            simpleName = if (dot > 0) fq.substring(dot + 1) else fq,
            accessFlags = def.accessFlags,
            dexName = entry.name,
            dexPath = entry.file.absolutePath
        )
    }

    private fun insert(root: PackageDir, ref: ClassRef) {
        if (ref.packageName.isEmpty()) {
            root.classes.add(ref)
            return
        }
        var node = root
        val parts = ref.packageName.split('.')
        for (i in parts.indices) {
            val name = parts[i]
            node = node.subPackages.getOrPut(name) {
                PackageDir(name, parts.subList(0, i + 1).joinToString(".")).also { it.parent = node }
            }
        }
        node.classes.add(ref)
    }

    private fun sortTree(node: PackageDir) {
        node.classes.sortWith(compareBy({ it.isInner }, { it.simpleName.lowercase() }))
        val sorted = node.subPackages.entries.sortedBy { it.key.lowercase() }
        val copy = LinkedHashMap(node.subPackages)
        node.subPackages.clear()
        for (e in sorted) node.subPackages[e.key] = copy[e.key]!!
        node.subPackages.values.forEach { sortTree(it) }
    }

    private fun measure(node: PackageDir): Int {
        var total = node.classes.size
        for (child in node.subPackages.values) total += measure(child)
        node.totalClasses = total
        return total
    }

    fun packageAt(fqName: String): PackageDir? {
        val r = root ?: return null
        if (fqName.isEmpty()) return r
        var node = r
        for (part in fqName.split('.')) {
            node = node.subPackages[part] ?: return null
        }
        return node
    }

    fun classFor(fqName: String): ClassRef? = classes.firstOrNull { it.fqName == fqName }

    /** Every class whose name contains [query], best matches (simple name) first. */
    fun search(query: String, limit: Int = 300): List<ClassRef> {
        if (query.isBlank()) return emptyList()
        val q = query.trim()
        val simple = ArrayList<ClassRef>()
        val full = ArrayList<ClassRef>()
        for (ref in classes) {
            if (ref.simpleName.contains(q, ignoreCase = true)) {
                simple.add(ref)
                if (simple.size >= limit) break
            } else if (ref.fqName.contains(q, ignoreCase = true)) {
                if (full.size < limit) full.add(ref)
            }
        }
        return (simple + full).take(limit)
    }

    // ---------------------------------------------------------------- members

    enum class MemberKind { FIELD, METHOD, CONSTRUCTOR, STATIC_INIT }

    data class MemberRef(
        val kind: MemberKind,
        val name: String,
        /** `void onCreate(Bundle)` — Java-ish, simple type names. */
        val signature: String,
        val accessFlags: Int,
        /** Raw dex descriptor of the return type or the field type. */
        val typeDescriptor: String,
        val parameterDescriptors: List<String>,
        val instructionCount: Int
    ) {
        val isStatic: Boolean get() = accessFlags and 0x8 != 0
    }

    data class ClassDetail(
        val ref: ClassRef,
        val superName: String?,
        val interfaces: List<String>,
        val sourceFile: String?,
        val fields: List<MemberRef>,
        val methods: List<MemberRef>
    )

    /** Fields and methods of one class, read straight from its DEX. Off the main thread. */
    @Throws(Exception::class)
    fun detailOf(ref: ClassRef): ClassDetail {
        val dex = SmaliEngine.load(File(ref.dexPath))
        val def = dex.classes.firstOrNull { it.type == ref.type }
            ?: throw IllegalStateException("${ref.fqName} is no longer in ${ref.dexName}")

        val fields = def.fields.map { field ->
            MemberRef(
                kind = MemberKind.FIELD,
                name = field.name,
                signature = "${simpleType(field.type)} ${field.name}",
                accessFlags = field.accessFlags,
                typeDescriptor = field.type,
                parameterDescriptors = emptyList(),
                instructionCount = 0
            )
        }.sortedWith(compareByDescending<MemberRef> { it.isStatic }.thenBy { it.name })

        val methods = def.methods.map { method ->
            val params = method.parameterTypes.map { it.toString() }
            val kind = when (method.name) {
                "<init>" -> MemberKind.CONSTRUCTOR
                "<clinit>" -> MemberKind.STATIC_INIT
                else -> MemberKind.METHOD
            }
            val shown = when (kind) {
                MemberKind.CONSTRUCTOR -> ref.simpleName.substringAfterLast('$')
                MemberKind.STATIC_INIT -> "static { }"
                else -> method.name
            }
            val paramText = params.joinToString(", ") { simpleType(it) }
            val signature = when (kind) {
                MemberKind.STATIC_INIT -> "static { }"
                MemberKind.CONSTRUCTOR -> "$shown($paramText)"
                else -> "${simpleType(method.returnType)} $shown($paramText)"
            }
            MemberRef(
                kind = kind,
                name = method.name,
                signature = signature,
                accessFlags = method.accessFlags,
                typeDescriptor = method.returnType,
                parameterDescriptors = params,
                instructionCount = countInstructions(method.implementation?.instructions)
            )
        }.sortedWith(
            compareBy<MemberRef>(
                { if (it.kind == MemberKind.CONSTRUCTOR) 0 else if (it.kind == MemberKind.STATIC_INIT) 1 else 2 },
                { it.name }
            )
        )

        return ClassDetail(
            ref = ref,
            superName = def.superclass?.let { simpleOrFull(it) },
            interfaces = def.interfaces.map { simpleOrFull(it) },
            sourceFile = def.sourceFile,
            fields = fields,
            methods = methods
        )
    }

    private fun countInstructions(instructions: Iterable<*>?): Int {
        if (instructions == null) return 0
        var n = 0
        for (ignored in instructions) n++
        return n
    }

    /** `[Ljava/lang/String;` -> `String[]`, `I` -> `int`. */
    fun simpleType(descriptor: String): String {
        var arrays = 0
        var d = descriptor
        while (d.startsWith("[")) {
            arrays++
            d = d.substring(1)
        }
        val base = when (d) {
            "V" -> "void"
            "Z" -> "boolean"
            "B" -> "byte"
            "S" -> "short"
            "C" -> "char"
            "I" -> "int"
            "J" -> "long"
            "F" -> "float"
            "D" -> "double"
            else -> if (d.startsWith("L") && d.endsWith(";")) {
                d.substring(1, d.length - 1).substringAfterLast('/').replace('$', '.')
            } else d
        }
        return base + "[]".repeat(arrays)
    }

    private fun simpleOrFull(descriptor: String): String =
        if (descriptor.startsWith("L") && descriptor.endsWith(";")) {
            descriptor.substring(1, descriptor.length - 1).replace('/', '.')
        } else simpleType(descriptor)
}
