package ai.protectt.apkinspector.core

import ai.protectt.apkinspector.util.Errors
import jadx.api.CommentsLevel
import jadx.api.DecompilationMode
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import jadx.api.JavaClass
import jadx.api.security.JadxSecurityFlag
import jadx.api.security.impl.JadxSecurity
import java.io.File
import java.util.EnumSet

/**
 * Turns the bytecode of one class back into readable Java.
 *
 * The rest of the app never depends on this working: the class tree, the member lists and
 * the smali all come from the DEX reader. If the decompiler cannot load an APK (or runs
 * out of memory on a very large one) only the Java pane reports it.
 */
object JavaDecompiler {

    private const val OUT_DIR = "decompiler_out"

    @Volatile
    private var decompiler: JadxDecompiler? = null

    @Volatile
    private var loadedApk: String? = null

    @Volatile
    var lastError: String? = null
        private set

    val isLoaded: Boolean get() = decompiler != null

    fun engineVersion(): String = try {
        JadxDecompiler.getVersion()
    } catch (t: Throwable) {
        "unknown"
    }

    @Synchronized
    fun close() {
        try {
            decompiler?.close()
        } catch (t: Throwable) {
            // nothing useful to do while tearing down
        }
        decompiler = null
        loadedApk = null
        lastError = null
    }

    /**
     * Loads the APK into the decompiler once. Heavy — always call from a background thread.
     */
    @Synchronized
    fun load(apk: File, cacheDir: File): Result<Unit> {
        if (decompiler != null && loadedApk == apk.absolutePath) return Result.success(Unit)
        close()

        val first = attempt(apk, cacheDir, relaxedSecurity())
        if (first.isSuccess) return first

        // Some hardening options the engine enables by default rely on desktop-only XML
        // parser features. Retry with all of them off before giving up.
        val second = attempt(apk, cacheDir, JadxSecurity(JadxSecurityFlag.none()))
        if (second.isSuccess) return second

        lastError = Errors.userMessage(second.exceptionOrNull() ?: first.exceptionOrNull())
        return second
    }

    /**
     * Android's XML parser rejects the DTD-hardening features the engine sets by default,
     * so that one flag is dropped; everything else stays on.
     */
    private fun relaxedSecurity(): JadxSecurity {
        val flags = EnumSet.noneOf(JadxSecurityFlag::class.java)
        flags.addAll(JadxSecurityFlag.all())
        flags.remove(JadxSecurityFlag.SECURE_XML_PARSER)
        return JadxSecurity(flags)
    }

    private fun attempt(apk: File, cacheDir: File, security: JadxSecurity): Result<Unit> =
        runCatching {
            val out = File(cacheDir, OUT_DIR)
            out.mkdirs()
            val args = JadxArgs().apply {
                setInputFile(apk)
                outDir = out
                outDirSrc = out
                outDirRes = out
                setSecurity(security)
                isSkipResources = true
                isShowInconsistentCode = true
                isRespectBytecodeAccModifiers = false
                isDebugInfo = true
                isInlineAnonymousClasses = true
                isInlineMethods = true
                setCommentsLevel(CommentsLevel.WARN)
                setDecompilationMode(DecompilationMode.AUTO)
                threadsCount = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            }
            val engine = JadxDecompiler(args)
            engine.load()
            decompiler = engine
            loadedApk = apk.absolutePath
            lastError = null
        }.onFailure {
            runCatching { decompiler?.close() }
            decompiler = null
            loadedApk = null
        }

    /**
     * Decompiled Java for one class. [load] must have succeeded first.
     */
    @Throws(Exception::class)
    fun javaFor(fqName: String, dexDescriptor: String): String {
        val engine = decompiler ?: throw IllegalStateException(
            lastError ?: "The Java engine is not loaded yet"
        )
        val target = findClass(engine, fqName, dexDescriptor)
            ?: throw IllegalStateException(
                "No Java source was produced for $fqName.\n\n" +
                        "It may have been inlined into its parent class, or dropped as unused. " +
                        "The Smali tab always has the real bytecode."
            )
        val code = target.code
        if (code.isNullOrBlank()) {
            throw IllegalStateException(
                "This class has no Java body — check the Smali tab for its bytecode."
            )
        }
        return code
    }

    private fun findClass(
        engine: JadxDecompiler,
        fqName: String,
        dexDescriptor: String
    ): JavaClass? {
        // Inner classes are addressed with '$' in the dex and often with '.' in Java.
        val candidates = linkedSetOf(
            fqName,
            fqName.replace('$', '.'),
            dexDescriptor.trim('L', ';').replace('/', '.')
        )
        for (name in candidates) {
            runCatching { engine.searchJavaClassByOrigFullName(name) }.getOrNull()
                ?.let { return it }
        }
        for (name in candidates) {
            runCatching { engine.searchJavaClassByAliasFullName(name) }.getOrNull()
                ?.let { return it }
        }
        // Last resort: walk the loaded classes, inners included.
        return runCatching {
            engine.classesWithInners.firstOrNull { it.fullName == fqName || it.rawName == fqName }
        }.getOrNull()
    }
}
