package ai.protectt.apkinspector

import ai.protectt.apkinspector.core.JavaDecompiler
import jadx.api.security.JadxSecurityFlag
import jadx.api.security.impl.JadxSecurity
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

/**
 * Reproduces the crash seen on device — "JadxSecurity$SecureDBFHolder" — and proves the
 * configuration the app ships with avoids it.
 *
 * Android's DocumentBuilderFactory rejects the DTD-hardening features the decompiler sets
 * by default, so its secure-parser holder fails to initialise and every load() blows up
 * with NoClassDefFoundError. Here we install a factory that behaves the same way.
 */
class DecompilerSecurityTest {

    /** Behaves like Android's parser: usable, but refuses every setFeature call. */
    class AndroidLikeFactory : DocumentBuilderFactory() {
        private val attributes = HashMap<String?, Any?>()

        /** Borrows the real JDK factory with our override switched off for a moment. */
        private fun platform(): DocumentBuilderFactory {
            val previous = System.getProperty(PROPERTY)
            System.clearProperty(PROPERTY)
            try {
                return newInstance()
            } finally {
                if (previous != null) System.setProperty(PROPERTY, previous)
            }
        }

        override fun newDocumentBuilder(): DocumentBuilder =
            platform().also { it.isNamespaceAware = isNamespaceAware }.newDocumentBuilder()

        override fun setAttribute(name: String?, value: Any?) {
            attributes[name] = value
        }

        override fun getAttribute(name: String?): Any? = attributes[name]
        override fun getFeature(name: String?): Boolean = false

        override fun setFeature(name: String?, value: Boolean) {
            throw ParserConfigurationException("Unrecognized feature: " + name)
        }
    }

    private var previous: String? = null

    @Before
    fun installAndroidLikeParser() {
        previous = System.getProperty(PROPERTY)
        System.setProperty(PROPERTY, AndroidLikeFactory::class.java.name)
    }

    @After
    fun restore() {
        if (previous == null) System.clearProperty(PROPERTY) else System.setProperty(PROPERTY, previous)
        JavaDecompiler.close()
    }

    @Test
    fun defaultSecurityIsTheThingThatBreaksOnAndroid() {
        val strict = JadxSecurity(JadxSecurityFlag.all())
        val failure = runCatching {
            strict.parseXml(ByteArrayInputStream("<a/>".toByteArray()))
        }.exceptionOrNull()

        assertNotNull("the strict parser is expected to fail on an Android-like factory", failure)
        val text = generateSequence(failure) { it.cause }
            .joinToString(" | ") { it.javaClass.name + ": " + it.message }
        println("strict parser failure chain: $text")
        assertTrue(
            "failure comes from the secure factory holder",
            text.contains("SecureDBFHolder") || text.contains("Unrecognized feature")
        )
    }

    @Test
    fun appSecuritySettingsParseXmlFine() {
        val relaxed = JadxSecurity(
            java.util.EnumSet.copyOf(JadxSecurityFlag.all())
                .also { it.remove(JadxSecurityFlag.SECURE_XML_PARSER) }
        )
        val doc = relaxed.parseXml(ByteArrayInputStream("<manifest package=\"x\"/>".toByteArray()))
        assertNotNull("relaxed parser returns a document", doc)
        println("relaxed parser root element: " + doc.documentElement.tagName)
    }

    @Test
    fun decompilerLoadsWithAnAndroidLikeParser() {
        val apk = listOfNotNull(
            System.getProperty("sample.apk")?.let { File(it) },
            File("build/outputs/apk/debug/app-debug.apk")
        ).firstOrNull { it.exists() && it.length() > 100_000 }
        Assume.assumeTrue("No sample APK available", apk != null)

        val cache = File(System.getProperty("java.io.tmpdir"), "apkinspector-test-security")
        cache.deleteRecursively()
        cache.mkdirs()

        JavaDecompiler.close()
        val result = JavaDecompiler.load(apk!!, cache)
        result.exceptionOrNull()?.printStackTrace()
        assertTrue(
            "load must survive an Android-like XML parser: ${JavaDecompiler.lastError}",
            result.isSuccess
        )

        val java = JavaDecompiler.javaFor(
            "ai.protectt.apkinspector.util.Formatters",
            "Lai/protectt/apkinspector/util/Formatters;"
        )
        assertTrue("still produces Java", java.contains("class Formatters"))
        println("decompiled ${java.lines().size} lines with the Android-like parser installed")

        JavaDecompiler.close()
        cache.deleteRecursively()
    }

    companion object {
        private const val PROPERTY = "javax.xml.parsers.DocumentBuilderFactory"
    }
}
