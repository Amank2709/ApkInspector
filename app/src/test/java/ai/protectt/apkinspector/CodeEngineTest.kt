package ai.protectt.apkinspector

import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.core.JavaDecompiler
import ai.protectt.apkinspector.core.SmaliEngine
import ai.protectt.apkinspector.model.DexEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/**
 * Exercises the code browser's two engines against a real APK: the DEX index that
 * builds the package tree and member lists, and the Java decompiler.
 */
class CodeEngineTest {

    private fun sampleApk(): File? = listOfNotNull(
        System.getProperty("sample.apk")?.let { File(it) },
        File("build/outputs/apk/debug/app-debug.apk")
    ).firstOrNull { it.exists() && it.length() > 100_000 }

    private fun extractDexes(apk: File, into: File): List<DexEntry> {
        into.mkdirs()
        val out = ArrayList<DexEntry>()
        ZipFile(apk).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".dex") }
                .forEach { entry ->
                    val target = File(into, entry.name.substringAfterLast('/'))
                    zip.getInputStream(entry).use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                    out.add(DexEntry(target.name, entry.name, target, target.length()))
                }
        }
        return out.sortedBy { it.name }
    }

    @Test
    fun buildsPackageTreeAndMembers() {
        val apk = sampleApk()
        Assume.assumeTrue("No sample APK available", apk != null)

        val work = File(System.getProperty("java.io.tmpdir"), "apkinspector-test-dex")
        work.deleteRecursively()
        val dexes = extractDexes(apk!!, work)
        println("dex files: ${dexes.map { it.name }}")
        assertTrue("at least one dex", dexes.isNotEmpty())

        CodeIndex.clear()
        CodeIndex.build(dexes) { stage, pct -> println("[$pct%] $stage") }

        val root = CodeIndex.root!!
        println("indexed ${CodeIndex.classes.size} classes, ${CodeIndex.totalMethodIds} method ids")
        println("top level packages: ${root.subPackages.keys.take(20)}")
        assertTrue("classes indexed", CodeIndex.classes.size > 1000)
        assertEquals("tree total matches flat list", CodeIndex.classes.size, root.totalClasses)

        val ours = CodeIndex.packageAt("ai.protectt.apkinspector.core")
        assertTrue("our own package is in the tree", ours != null)
        println("classes in ai.protectt.apkinspector.core: " + ours!!.classes.map { it.simpleName })

        val target = CodeIndex.classFor("ai.protectt.apkinspector.core.CodeIndex")
        assertTrue("CodeIndex class found", target != null)

        val detail = CodeIndex.detailOf(target!!)
        println("super=${detail.superName} source=${detail.sourceFile}")
        println("fields:")
        detail.fields.take(8).forEach { println("   ${it.signature}") }
        println("methods:")
        detail.methods.take(12).forEach { println("   ${it.signature}  [${it.instructionCount} instrs]") }
        assertTrue("methods listed", detail.methods.isNotEmpty())
        assertTrue(
            "signatures look like Java",
            detail.methods.any { it.signature.contains("(") && !it.signature.contains(";L") }
        )

        val hits = CodeIndex.search("CodeIndex")
        assertTrue("search finds the class", hits.any { it.fqName.endsWith("CodeIndex") })

        work.deleteRecursively()
    }

    @Test
    fun memberJumpNeedlesResolveInBothPanes() {
        val apk = sampleApk()
        Assume.assumeTrue("No sample APK available", apk != null)

        val work = File(System.getProperty("java.io.tmpdir"), "apkinspector-test-jump")
        work.deleteRecursively()
        val dexes = extractDexes(apk!!, work)
        CodeIndex.clear()
        CodeIndex.build(dexes)

        val target = CodeIndex.classFor("ai.protectt.apkinspector.util.Formatters")!!
        val detail = CodeIndex.detailOf(target)
        val smali = SmaliEngine.smaliFor(File(target.dexPath), target.type)
        val smaliLines = smali.lines()

        // The Members tab jumps by searching for " name(" in the smali pane.
        val real = detail.methods.filter { it.accessFlags and 0x1000 == 0 }
        assertTrue("class has real methods", real.isNotEmpty())
        val missing = real.filter { m -> smaliLines.none { it.contains(" " + m.name + "(") } }
        println("methods: ${real.size}, unresolved smali jumps: ${missing.map { it.name }}")
        assertTrue("every method is reachable in smali", missing.isEmpty())

        // And by searching for "name(" in the Java pane.
        val cache = File(System.getProperty("java.io.tmpdir"), "apkinspector-test-jump-java")
        cache.deleteRecursively()
        cache.mkdirs()
        JavaDecompiler.load(apk, cache).getOrThrow()
        val java = JavaDecompiler.javaFor(target.fqName, target.type)
        val javaMissing = real
            .filter { it.kind == CodeIndex.MemberKind.METHOD && !it.name.startsWith("access") }
            .filter { m -> !java.contains(m.name + "(") }
        println("unresolved java jumps: ${javaMissing.map { it.name }}")
        assertTrue("public methods are reachable in Java", javaMissing.size < real.size / 2)

        JavaDecompiler.close()
        cache.deleteRecursively()
        work.deleteRecursively()
    }

    @Test
    fun decompilesJavaSource() {
        val apk = sampleApk()
        Assume.assumeTrue("No sample APK available", apk != null)

        val cache = File(System.getProperty("java.io.tmpdir"), "apkinspector-test-decompiler")
        cache.deleteRecursively()
        cache.mkdirs()

        println("decompiler engine: ${JavaDecompiler.engineVersion()}")
        val loaded = JavaDecompiler.load(apk!!, cache)
        loaded.exceptionOrNull()?.printStackTrace()
        assertTrue("decompiler loaded the APK: ${JavaDecompiler.lastError}", loaded.isSuccess)

        val name = "ai.protectt.apkinspector.util.Formatters"
        val java = JavaDecompiler.javaFor(name, "Lai/protectt/apkinspector/util/Formatters;")
        println("---- decompiled $name (first 45 lines) ----")
        java.lineSequence().take(45).forEach(::println)
        println("---- ${java.lines().size} lines ----")

        assertTrue("has a package statement", java.contains("package ai.protectt.apkinspector.util"))
        assertTrue("declares the class", java.contains("class Formatters"))
        assertTrue("has method bodies", java.contains("{") && java.contains("return"))

        JavaDecompiler.close()
        cache.deleteRecursively()
    }
}
