package ai.protectt.apkinspector.core

import ai.protectt.apkinspector.model.ApkNode
import ai.protectt.apkinspector.model.DexEntry
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

data class OpenProgress(val stage: String, val percent: Int)

/**
 * Copies the picked APK into our own cache, unpacks every ZIP entry to disk and
 * builds the tree the UI browses.
 */
object ApkOpener {

    private const val WORK = "apk_work"
    private const val APK_COPY = "current.apk"

    suspend fun openUri(
        context: Context,
        uri: Uri,
        onProgress: (OpenProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val name = queryDisplayName(context, uri) ?: "input.apk"
            onProgress(OpenProgress("Copying $name", 2))
            val work = freshWorkDir(context)
            val apk = File(work.parentFile, APK_COPY)
            if (apk.exists()) apk.delete()
            val total = querySize(context, uri)
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Cannot read the selected file" }
                FileOutputStream(apk).use { out ->
                    val buf = ByteArray(256 * 1024)
                    var copied = 0L
                    var lastPercent = 2
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        copied += read
                        if (total > 0) {
                            val percent = (2 + copied * 18 / total).toInt().coerceIn(2, 20)
                            if (percent != lastPercent) {
                                onProgress(OpenProgress("Copying $name", percent))
                                lastPercent = percent
                            }
                        }
                    }
                }
            }
            unpack(context, apk, name, "Picked from storage", work, onProgress)
        }
    }

    suspend fun openFile(
        context: Context,
        source: File,
        displayName: String,
        sourceLabel: String,
        onProgress: (OpenProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            onProgress(OpenProgress("Copying $displayName", 2))
            val work = freshWorkDir(context)
            val apk = File(work.parentFile, APK_COPY)
            if (apk.exists()) apk.delete()
            source.inputStream().use { input ->
                FileOutputStream(apk).use { out -> input.copyTo(out, 256 * 1024) }
            }
            unpack(context, apk, displayName, sourceLabel, work, onProgress)
        }
    }

    private fun unpack(
        context: Context,
        apk: File,
        displayName: String,
        sourceLabel: String,
        work: File,
        onProgress: (OpenProgress) -> Unit
    ) {
        ApkSession.clear()
        onProgress(OpenProgress("Reading ZIP directory", 22))

        val root = ApkNode(name = displayName, path = "", isDirectory = true)
        val dexFiles = ArrayList<DexEntry>()

        ZipFile(apk).use { zip ->
            val entries = zip.entries().asSequence()
            val count = zip.size().coerceAtLeast(1)
            val childrenByParent = HashMap<ApkNode, MutableMap<String, ApkNode>>()
            val buffer = ByteArray(128 * 1024)
            entries.forEachIndexed { index, entry ->
                val clean = sanitize(entry.name) ?: return@forEachIndexed
                val node = insert(root, clean, entry, childrenByParent)
                if (!entry.isDirectory) {
                    val target = File(work, clean)
                    target.parentFile?.mkdirs()
                    if (!target.canonicalPath.startsWith(work.canonicalPath)) {
                        return@forEachIndexed // zip-slip guard
                    }
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(target).use { out ->
                            var length = input.read(buffer)
                            while (length != -1) {
                                out.write(buffer, 0, length)
                                length = input.read(buffer)
                            }
                        }
                    }
                    if (clean.substringAfterLast('/').lowercase().endsWith(".dex")) {
                        dexFiles.add(
                            DexEntry(
                                name = clean.substringAfterLast('/'),
                                zipPath = clean,
                                file = target,
                                size = if (entry.size >= 0) entry.size else target.length()
                            )
                        )
                    }
                }
                if (node != null && index % 25 == 0) {
                    onProgress(
                        OpenProgress(
                            "Unpacking ${index + 1} / $count",
                            (22 + index.toLong() * 60 / count).toInt().coerceIn(22, 82)
                        )
                    )
                }
            }
        }

        sortAndMeasure(root)
        onProgress(OpenProgress("Decoding AndroidManifest.xml", 86))

        val manifestFile = File(work, "AndroidManifest.xml")
        if (manifestFile.exists()) {
            try {
                ManifestStore.decodedManifest = AxmlDecoder.decode(manifestFile.readBytes())
                ManifestStore.error = null
            } catch (t: Throwable) {
                ManifestStore.decodedManifest = null
                ManifestStore.error = t.message ?: t.javaClass.simpleName
            }
        } else {
            ManifestStore.decodedManifest = null
            ManifestStore.error = "AndroidManifest.xml is not present in this archive"
        }

        onProgress(OpenProgress("Reading package info", 92))
        val read = ApkInfoReader.read(context, apk, displayName, root, dexFiles.size)
        dexFiles.sortWith(compareBy({ it.name.length }, { it.name }))

        ApkSession.install(
            apkFile = apk,
            displayName = displayName,
            sourceLabel = sourceLabel,
            workDir = work,
            root = root,
            info = read.first,
            icon = read.second,
            dexEntries = dexFiles
        )
        onProgress(OpenProgress("Done", 100))
    }

    private fun insert(
        root: ApkNode,
        path: String,
        entry: ZipEntry,
        childrenByParent: MutableMap<ApkNode, MutableMap<String, ApkNode>>
    ): ApkNode? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        var current = root
        for (i in parts.indices) {
            val isLast = i == parts.lastIndex
            val leafIsFile = isLast && !entry.isDirectory
            val name = parts[i]
            val siblings = childrenByParent.getOrPut(current) { HashMap() }
            val child = siblings.getOrPut(name) {
                ApkNode(
                    name = name,
                    path = parts.subList(0, i + 1).joinToString("/"),
                    isDirectory = !leafIsFile
                ).also(current::add)
            }
            if (leafIsFile) {
                child.size = if (entry.size >= 0) entry.size else 0
                child.compressedSize = if (entry.compressedSize >= 0) entry.compressedSize else 0
                child.crc = entry.crc
                child.lastModified = entry.time
                child.method = if (entry.method == ZipEntry.STORED) "stored" else "deflated"
            }
            current = child
        }
        return current
    }

    private fun sortAndMeasure(node: ApkNode) {
        node.children.sortWith(
            compareByDescending<ApkNode> { it.isDirectory }
                .thenBy { it.name.lowercase() }
        )
        var files = 0
        var bytes = 0L
        for (child in node.children) {
            if (child.isDirectory) {
                sortAndMeasure(child)
                files += child.fileCount
                bytes += child.totalSize
            } else {
                files += 1
                bytes += child.size
            }
        }
        node.fileCount = files
        node.totalSize = bytes
    }

    /** Drops absolute / traversing paths so a hostile APK cannot write outside our cache. */
    private fun sanitize(name: String): String? {
        val normalized = name.replace('\\', '/').trim()
        if (normalized.isEmpty()) return null
        if (normalized.startsWith("/")) return null
        if (normalized.split('/').any { it == ".." }) return null
        return normalized
    }

    private fun freshWorkDir(context: Context): File {
        val dir = File(context.cacheDir, WORK)
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()
        return dir
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        var cursor: Cursor? = null
        return try {
            cursor = context.contentResolver.query(uri, null, null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else uri.lastPathSegment
            } else uri.lastPathSegment
        } catch (t: Throwable) {
            uri.lastPathSegment
        } finally {
            cursor?.close()
        }
    }

    private fun querySize(context: Context, uri: Uri): Long {
        var cursor: Cursor? = null
        return try {
            cursor = context.contentResolver.query(uri, null, null, null, null)
            if (cursor != null && cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else -1L
            } else -1L
        } catch (t: Throwable) {
            -1L
        } finally {
            cursor?.close()
        }
    }
}
