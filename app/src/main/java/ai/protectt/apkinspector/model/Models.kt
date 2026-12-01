package ai.protectt.apkinspector.model

import java.io.File

/**
 * One entry of the APK's ZIP directory, arranged as a tree.
 */
class ApkNode(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    var size: Long = 0L,
    var compressedSize: Long = 0L,
    var crc: Long = 0L,
    var lastModified: Long = 0L,
    var method: String = ""
) {
    val children = ArrayList<ApkNode>()
    var parent: ApkNode? = null

    val extension: String
        get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()

    /** Number of files (not folders) anywhere below this node. */
    var fileCount: Int = 0

    /** Sum of the uncompressed sizes below this node. */
    var totalSize: Long = 0L

    fun add(child: ApkNode) {
        child.parent = this
        children.add(child)
    }

    fun find(childName: String): ApkNode? = children.firstOrNull { it.name == childName }

    fun descendants(): Sequence<ApkNode> = sequence {
        val pending = ArrayDeque<Iterator<ApkNode>>()
        pending.addLast(children.iterator())
        while (pending.isNotEmpty()) {
            val siblings = pending.last()
            if (!siblings.hasNext()) {
                pending.removeLast()
                continue
            }
            val child = siblings.next()
            if (child.children.isNotEmpty()) pending.addLast(child.children.iterator())
            yield(child)
        }
    }

    /** Path of every ancestor, root first, used for the breadcrumb. */
    fun trail(): List<ApkNode> {
        val out = ArrayList<ApkNode>()
        var n: ApkNode? = this
        while (n != null) {
            out.add(0, n)
            n = n.parent
        }
        return out
    }
}

data class CertInfo(
    val subject: String,
    val issuer: String,
    val serial: String,
    val validFrom: String,
    val validTo: String,
    val algorithm: String,
    val md5: String,
    val sha1: String,
    val sha256: String
)

data class ApkInfo(
    val fileName: String,
    val fileSize: Long,
    val label: String?,
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val compileSdk: Int,
    val permissions: List<String>,
    val features: List<String>,
    val activities: Int,
    val services: Int,
    val receivers: Int,
    val providers: Int,
    val nativeLibAbis: List<String>,
    val certs: List<CertInfo>,
    val md5: String,
    val sha1: String,
    val sha256: String,
    val debuggable: Boolean,
    val extractNativeLibs: Boolean?
)

/** A classes*.dex found inside the APK. */
data class DexEntry(
    val name: String,
    val zipPath: String,
    val file: File,
    val size: Long
)

/** One class inside a dex, as shown in the class list. */
data class SmaliClass(
    val type: String,
    val displayName: String,
    val packageName: String,
    val simpleName: String,
    val accessFlags: Int,
    val methodCount: Int,
    val fieldCount: Int,
    val superClass: String?
)
