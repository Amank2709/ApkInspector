package ai.protectt.apkinspector.core

import ai.protectt.apkinspector.model.ApkInfo
import ai.protectt.apkinspector.model.ApkNode
import ai.protectt.apkinspector.model.CertInfo
import ai.protectt.apkinspector.util.Formatters
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale

object ApkInfoReader {

    private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

    @Suppress("DEPRECATION")
    fun read(
        context: Context,
        apk: File,
        displayName: String,
        root: ApkNode,
        dexCount: Int
    ): Pair<ApkInfo?, Drawable?> {
        val pm = context.packageManager
        var pkg: PackageInfo? = null
        var icon: Drawable? = null

        val flags = PackageManager.GET_PERMISSIONS or
                PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                PackageManager.GET_CONFIGURATIONS or
                if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                else PackageManager.GET_SIGNATURES

        try {
            pkg = pm.getPackageArchiveInfo(apk.absolutePath, flags)
        } catch (t: Throwable) {
            pkg = null
        }

        var label: String? = null
        var debuggable = false
        var extractNativeLibs: Boolean? = null
        var compileSdk = 0

        pkg?.applicationInfo?.let { app ->
            app.sourceDir = apk.absolutePath
            app.publicSourceDir = apk.absolutePath
            label = try {
                app.loadLabel(pm).toString()
            } catch (t: Throwable) {
                null
            }
            icon = try {
                app.loadIcon(pm)
            } catch (t: Throwable) {
                null
            }
            debuggable = (app.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            extractNativeLibs = (app.flags and FLAG_EXTRACT_NATIVE_LIBS) != 0
            if (Build.VERSION.SDK_INT >= 31) compileSdk = app.compileSdkVersion
        }

        val manifestFallback = if (pkg == null) readManifestFallback() else null

        val permissions = (pkg?.requestedPermissions?.toList()
            ?: manifestFallback?.permissions
            ?: emptyList()).sorted()

        val features = pkg?.reqFeatures?.mapNotNull { it.name }?.sorted() ?: emptyList()

        val abis = root.find("lib")?.children
            ?.filter { it.isDirectory }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()

        val digests = digest(apk)

        val info = ApkInfo(
            fileName = displayName,
            fileSize = apk.length(),
            label = label ?: manifestFallback?.appLabel,
            packageName = pkg?.packageName ?: manifestFallback?.packageName,
            versionName = pkg?.versionName ?: manifestFallback?.versionName,
            versionCode = when {
                pkg == null -> manifestFallback?.versionCode ?: 0L
                Build.VERSION.SDK_INT >= 28 -> pkg.longVersionCode
                else -> pkg.versionCode.toLong()
            },
            minSdk = pkg?.applicationInfo?.minSdkVersion ?: (manifestFallback?.minSdk ?: 0),
            targetSdk = pkg?.applicationInfo?.targetSdkVersion ?: (manifestFallback?.targetSdk ?: 0),
            compileSdk = compileSdk,
            permissions = permissions,
            features = features,
            activities = pkg?.activities?.size ?: 0,
            services = pkg?.services?.size ?: 0,
            receivers = pkg?.receivers?.size ?: 0,
            providers = pkg?.providers?.size ?: 0,
            nativeLibAbis = abis,
            certs = readCerts(pkg),
            md5 = digests[0],
            sha1 = digests[1],
            sha256 = digests[2],
            debuggable = debuggable,
            extractNativeLibs = extractNativeLibs
        )
        return info to icon
    }

    private const val FLAG_EXTRACT_NATIVE_LIBS = 0x10000000

    private data class ManifestFacts(
        val packageName: String?,
        val versionName: String?,
        val versionCode: Long,
        val minSdk: Int,
        val targetSdk: Int,
        val appLabel: String?,
        val permissions: List<String>
    )

    /** Used only when PackageManager refuses the archive; reads our own decoded manifest. */
    private fun readManifestFallback(): ManifestFacts? = try {
        val xml = ManifestStore.decodedManifest ?: return null
        fun attr(tag: String, name: String): String? =
            Regex("""<$tag[^>]*?\b$name="([^"]*)"""", RegexOption.DOT_MATCHES_ALL)
                .find(xml)?.groupValues?.getOrNull(1)

        val perms = Regex("""<uses-permission[^>]*?android:name="([^"]+)"""")
            .findAll(xml).map { it.groupValues[1] }.toList()

        ManifestFacts(
            packageName = attr("manifest", "package"),
            versionName = attr("manifest", "android:versionName"),
            versionCode = attr("manifest", "android:versionCode")?.toLongOrNull() ?: 0L,
            minSdk = attr("uses-sdk", "android:minSdkVersion")?.toIntOrNull() ?: 0,
            targetSdk = attr("uses-sdk", "android:targetSdkVersion")?.toIntOrNull() ?: 0,
            appLabel = null,
            permissions = perms
        )
    } catch (t: Throwable) {
        null
    }

    @Suppress("DEPRECATION")
    private fun readCerts(pkg: PackageInfo?): List<CertInfo> {
        if (pkg == null) return emptyList()
        val raw: Array<android.content.pm.Signature>? = if (Build.VERSION.SDK_INT >= 28) {
            pkg.signingInfo?.apkContentsSigners ?: pkg.signatures
        } else {
            pkg.signatures
        }
        if (raw == null) return emptyList()
        val out = ArrayList<CertInfo>(raw.size)
        for (sig in raw) {
            try {
                val bytes = sig.toByteArray()
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(bytes.inputStream()) as X509Certificate
                out.add(
                    CertInfo(
                        subject = cert.subjectDN.name,
                        issuer = cert.issuerDN.name,
                        serial = cert.serialNumber.toString(16).uppercase(),
                        validFrom = dateFmt.format(cert.notBefore),
                        validTo = dateFmt.format(cert.notAfter),
                        algorithm = cert.sigAlgName,
                        md5 = Formatters.hex(MessageDigest.getInstance("MD5").digest(bytes)),
                        sha1 = Formatters.hex(MessageDigest.getInstance("SHA-1").digest(bytes)),
                        sha256 = Formatters.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
                    )
                )
            } catch (t: Throwable) {
                // Unparseable signature block: skip it rather than failing the whole read.
            }
        }
        return out
    }

    /** md5, sha1, sha256 of the APK itself, in one pass. */
    private fun digest(apk: File): Array<String> {
        val md5 = MessageDigest.getInstance("MD5")
        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha256 = MessageDigest.getInstance("SHA-256")
        return try {
            apk.inputStream().use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    md5.update(buf, 0, read)
                    sha1.update(buf, 0, read)
                    sha256.update(buf, 0, read)
                }
            }
            arrayOf(
                md5.digest().joinToString("") { "%02x".format(it) },
                sha1.digest().joinToString("") { "%02x".format(it) },
                sha256.digest().joinToString("") { "%02x".format(it) }
            )
        } catch (t: Throwable) {
            arrayOf("—", "—", "—")
        }
    }
}

/** Holds the decoded AndroidManifest so both the Manifest tab and the fallback reader share it. */
object ManifestStore {
    @Volatile
    var decodedManifest: String? = null

    @Volatile
    var error: String? = null
}
