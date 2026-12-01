package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.databinding.FragmentInfoBinding
import ai.protectt.apkinspector.databinding.ItemKvBinding
import ai.protectt.apkinspector.databinding.PartInfoCardBinding
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.copyToClipboard
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.fragment.app.Fragment

class InfoFragment : Fragment() {

    private var binding: FragmentInfoBinding? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentInfoBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return
        val info = ApkSession.info
        val root = ApkSession.root

        card(b.container, "Identity") { rows ->
            kv(rows, "File", ApkSession.displayName)
            kv(rows, "App name", info?.label ?: "—")
            kv(rows, "Package", info?.packageName ?: "—", mono = true)
            kv(
                rows, "Version",
                if (info == null) "—"
                else "${info.versionName ?: "—"}  (code ${info.versionCode})"
            )
            kv(rows, "Source", ApkSession.sourceLabel.ifEmpty { "—" })
        }

        card(b.container, "SDK & flags") { rows ->
            kv(rows, "Minimum SDK", Formatters.sdk(info?.minSdk ?: 0))
            kv(rows, "Target SDK", Formatters.sdk(info?.targetSdk ?: 0))
            if ((info?.compileSdk ?: 0) > 0) kv(rows, "Compile SDK", Formatters.sdk(info!!.compileSdk))
            kv(rows, "Debuggable", if (info?.debuggable == true) "yes" else "no")
            info?.extractNativeLibs?.let { kv(rows, "extractNativeLibs", it.toString()) }
        }

        card(b.container, "Contents") { rows ->
            kv(rows, "Size on disk", Formatters.bytes(info?.fileSize ?: 0))
            kv(
                rows, "Entries",
                "${root?.fileCount ?: 0} files, ${Formatters.bytes(root?.totalSize ?: 0)} unpacked"
            )
            kv(rows, "DEX files", ApkSession.dexEntries.size.toString())
            kv(
                rows, "Native ABIs",
                info?.nativeLibAbis?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "none"
            )
            if (info != null) {
                kv(
                    rows, "Components",
                    "${info.activities} activities · ${info.services} services · " +
                            "${info.receivers} receivers · ${info.providers} providers"
                )
            }
            kv(rows, "Permissions requested", (info?.permissions?.size ?: 0).toString())
        }

        card(b.container, "File hashes (tap to copy)") { rows ->
            kv(rows, "MD5", info?.md5 ?: "—", mono = true, copyable = true)
            kv(rows, "SHA-1", info?.sha1 ?: "—", mono = true, copyable = true)
            kv(rows, "SHA-256", info?.sha256 ?: "—", mono = true, copyable = true)
        }

        val certs = info?.certs ?: emptyList()
        if (certs.isEmpty()) {
            card(b.container, "Signature") { rows ->
                kv(rows, "Certificates", "Could not be read on this device")
            }
        } else {
            certs.forEachIndexed { index, cert ->
                card(
                    b.container,
                    if (certs.size == 1) "Signing certificate" else "Signing certificate ${index + 1}"
                ) { rows ->
                    kv(rows, "Subject", cert.subject)
                    kv(rows, "Issuer", cert.issuer)
                    kv(rows, "Algorithm", cert.algorithm)
                    kv(rows, "Serial", cert.serial, mono = true)
                    kv(rows, "Valid", "${cert.validFrom}  →  ${cert.validTo}")
                    kv(rows, "SHA-256", cert.sha256, mono = true, copyable = true)
                    kv(rows, "SHA-1", cert.sha1, mono = true, copyable = true)
                    kv(rows, "MD5", cert.md5, mono = true, copyable = true)
                }
            }
        }

        val features = info?.features ?: emptyList()
        if (features.isNotEmpty()) {
            card(b.container, "Required features") { rows ->
                features.forEach { kv(rows, "", it, mono = true) }
            }
        }
    }

    private fun card(
        parent: LinearLayout,
        title: String,
        build: (LinearLayout) -> Unit
    ) {
        val cardBinding = PartInfoCardBinding.inflate(layoutInflater, parent, false)
        cardBinding.cardTitle.text = title
        build(cardBinding.cardRows)
        parent.addView(cardBinding.root)
    }

    private fun kv(
        parent: LinearLayout,
        key: String,
        value: String,
        mono: Boolean = false,
        copyable: Boolean = false
    ) {
        val row = ItemKvBinding.inflate(layoutInflater, parent, false)
        row.txtKey.text = key
        row.txtKey.visibility = if (key.isEmpty()) View.GONE else View.VISIBLE
        row.txtValue.text = value
        if (mono) row.txtValue.typeface = android.graphics.Typeface.MONOSPACE
        if (copyable) {
            row.txtValue.setTextIsSelectable(false)
            row.kvRoot.setOnClickListener {
                context?.copyToClipboard(key, value)
            }
        }
        parent.addView(row.root)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }
}
