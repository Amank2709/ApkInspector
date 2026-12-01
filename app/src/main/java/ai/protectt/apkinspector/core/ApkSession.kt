package ai.protectt.apkinspector.core

import ai.protectt.apkinspector.model.ApkInfo
import ai.protectt.apkinspector.model.ApkNode
import ai.protectt.apkinspector.model.DexEntry
import android.graphics.drawable.Drawable
import java.io.File

/**
 * The APK currently being inspected. A single in-memory session keeps the activities
 * decoupled without making the whole tree parcelable.
 */
object ApkSession {

    var apkFile: File? = null
        private set
    var displayName: String = ""
        private set
    var sourceLabel: String = ""
        private set
    var workDir: File? = null
        private set
    var root: ApkNode? = null
        private set
    var info: ApkInfo? = null
        private set
    var icon: Drawable? = null
        private set
    var dexEntries: List<DexEntry> = emptyList()
        private set

    val isOpen: Boolean get() = apkFile != null && root != null

    internal fun install(
        apkFile: File,
        displayName: String,
        sourceLabel: String,
        workDir: File,
        root: ApkNode,
        info: ApkInfo?,
        icon: Drawable?,
        dexEntries: List<DexEntry>
    ) {
        this.apkFile = apkFile
        this.displayName = displayName
        this.sourceLabel = sourceLabel
        this.workDir = workDir
        this.root = root
        this.info = info
        this.icon = icon
        this.dexEntries = dexEntries
    }

    fun clear() {
        apkFile = null
        displayName = ""
        sourceLabel = ""
        workDir = null
        root = null
        info = null
        icon = null
        dexEntries = emptyList()
        SmaliEngine.clearCache()
        IndexLoader.reset()
        JavaDecompiler.close()
    }

    /** Resolve a zip-relative path such as "res/layout/main.xml" to its tree node. */
    fun nodeAt(path: String): ApkNode? {
        val r = root ?: return null
        if (path.isEmpty()) return r
        var node: ApkNode = r
        for (part in path.split('/')) {
            if (part.isEmpty()) continue
            node = node.find(part) ?: return null
        }
        return node
    }

    /** The real, extracted file on disk for a zip-relative path. */
    fun extractedFile(path: String): File? {
        val dir = workDir ?: return null
        val f = File(dir, path)
        return if (f.exists()) f else null
    }
}
