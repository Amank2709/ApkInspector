package ai.protectt.apkinspector

import ai.protectt.apkinspector.core.AxmlDecoder
import ai.protectt.apkinspector.core.SmaliEngine
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/**
 * Runs the two pieces of machinery that have no Android dependencies — the binary XML
 * decoder and the disassembler — against a real APK on this machine.
 */
class CoreSmokeTest {

    private fun sampleApk(): File? {
        val candidates = listOfNotNull(
            System.getProperty("sample.apk")?.let { File(it) },
            File("build/outputs/apk/debug/app-debug.apk"),
            File("../app/build/outputs/apk/debug/app-debug.apk")
        )
        return candidates.firstOrNull { it.exists() && it.length() > 100_000 }
    }

    @Test
    fun decodesBinaryManifest() {
        val apk = sampleApk()
        Assume.assumeTrue("No sample APK available", apk != null)

        val bytes = ZipFile(apk!!).use { zip ->
            val entry = zip.getEntry("AndroidManifest.xml")!!
            zip.getInputStream(entry).readBytes()
        }
        assertTrue("manifest should be compiled binary XML", AxmlDecoder.looksBinary(bytes))

        val xml = AxmlDecoder.decode(bytes)
        println("---- decoded manifest (first 40 lines) ----")
        xml.lineSequence().take(40).forEach(::println)
        println("---- ${xml.lines().size} lines total ----")

        assertTrue("has a manifest element", xml.contains("<manifest"))
        assertTrue("has a package attribute", xml.contains("package="))
        assertTrue("has an application element", xml.contains("<application"))
        assertTrue("closes the manifest", xml.contains("</manifest>"))
        assertTrue("attribute names resolved", xml.contains("android:name="))
    }

    @Test
    fun decodesEveryCompiledResourceXml() {
        val apk = sampleApk()
        Assume.assumeTrue("No sample APK available", apk != null)

        var decoded = 0
        var failed = 0
        ZipFile(apk!!).use { zip ->
            zip.entries().asSequence()
                .filter { it.name.startsWith("res/") && it.name.endsWith(".xml") }
                .take(400)
                .forEach { entry ->
                    val bytes = zip.getInputStream(entry).readBytes()
                    if (!AxmlDecoder.looksBinary(bytes)) return@forEach
                    try {
                        val xml = AxmlDecoder.decode(bytes)
                        if (xml.contains("<")) decoded++ else failed++
                    } catch (t: Throwable) {
                        failed++
                        println("FAILED ${entry.name}: ${t.javaClass.simpleName} ${t.message}")
                    }
                }
        }
        println("decoded $decoded compiled res XML files, $failed failures")
        assertTrue("some res XML was decoded", decoded > 0)
        assertTrue("no decode failures", failed == 0)
    }

    @Test
    fun disassemblesFirstClass() {
        val apk = sampleApk()
        Assume.assumeTrue("No sample APK available", apk != null)

        val temp = File.createTempFile("classes", ".dex")
        ZipFile(apk!!).use { zip ->
            val entry = zip.getEntry("classes.dex")!!
            zip.getInputStream(entry).use { input ->
                temp.outputStream().use { input.copyTo(it) }
            }
        }

        val header = SmaliEngine.header(temp)
        println("dex header: $header")
        assertTrue("header parsed", header != null)
        assertTrue("class defs counted", header!!.classDefs > 0)

        val classes = SmaliEngine.classes(temp)
        println("classes found: ${classes.size}, first = ${classes.first().displayName}")
        assertTrue("classes listed", classes.isNotEmpty())
        assertTrue(
            "class list size roughly matches the header",
            classes.size == header.classDefs
        )

        val target = classes.firstOrNull { it.displayName.contains("apkinspector") }
            ?: classes.first()
        val smali = SmaliEngine.smaliFor(temp, target.type)
        println("---- smali for ${target.displayName} (first 40 lines) ----")
        smali.lineSequence().take(40).forEach(::println)

        assertTrue("starts with a class directive", smali.trimStart().startsWith(".class"))
        assertTrue("mentions the super class", smali.contains(".super"))
        temp.delete()
    }
}
