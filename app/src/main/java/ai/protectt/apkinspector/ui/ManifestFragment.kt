package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.ManifestStore
import ai.protectt.apkinspector.databinding.FragmentSourceBinding
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.XmlHighlighter
import ai.protectt.apkinspector.util.copyToClipboard
import ai.protectt.apkinspector.util.exportText
import ai.protectt.apkinspector.util.shareFile
import ai.protectt.apkinspector.util.show
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment

/** The decoded AndroidManifest.xml, shown in the same viewer as Java and smali. */
class ManifestFragment : Fragment() {

    private var binding: FragmentSourceBinding? = null
    private var code: CodeViewController? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentSourceBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return
        val controller = CodeViewController(requireContext(), b.code, XmlHighlighter)
        code = controller
        controller.setWrap(Prefs.wrap(requireContext()))
        controller.setLineNumbers(Prefs.lineNumbers(requireContext()))
        controller.setFontSize(Prefs.fontSizeSp(requireContext()))

        val xml = ManifestStore.decodedManifest
        if (xml == null) {
            b.txtTitle.text = "AndroidManifest.xml"
            controller.showError(
                "Could not decode AndroidManifest.xml\n\n" + (ManifestStore.error ?: "")
            )
        } else {
            controller.setContent(xml)
            b.txtTitle.text = "AndroidManifest.xml  ·  ${controller.lineCount()} lines"
        }

        b.btnFind.setOnClickListener {
            val visible = b.findBar.visibility != View.VISIBLE
            b.findBar.show(visible)
            if (visible) b.search.edtSearch.requestFocus() else b.search.edtSearch.setText("")
        }
        b.btnCopy.setOnClickListener {
            requireContext().copyToClipboard("AndroidManifest.xml", controller.text())
        }
        b.btnMore.setOnClickListener { anchor ->
            val popup = PopupMenu(requireContext(), anchor)
            popup.menu.add(0, 1, 0, R.string.action_share)
            popup.menu.add(0, 2, 1, R.string.action_wrap).apply {
                isCheckable = true
                isChecked = Prefs.wrap(requireContext())
            }
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> {
                        val file = requireContext()
                            .exportText("AndroidManifest.xml", controller.text())
                        requireContext()
                            .shareFile(file, "text/xml", getString(R.string.action_share))
                    }
                    2 -> {
                        val next = !Prefs.wrap(requireContext())
                        Prefs.setWrap(requireContext(), next)
                        controller.setWrap(next)
                    }
                }
                true
            }
            popup.show()
        }

        b.search.edtSearch.hint = getString(R.string.search_in_code)
        b.search.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                b.search.btnClearSearch.show(q.isNotEmpty())
                val count = controller.search(q)
                b.txtMatches.text = when {
                    q.isEmpty() -> ""
                    count == 0 -> getString(R.string.no_matches)
                    else -> "1/$count"
                }
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b1: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b1: Int, c: Int) = Unit
        })
        b.search.btnClearSearch.setOnClickListener { b.search.edtSearch.setText("") }
        b.btnNext.setOnClickListener {
            controller.nextMatch()
            if (controller.matchCount > 0) {
                b.txtMatches.text = "${controller.currentMatch + 1}/${controller.matchCount}"
            }
        }
        b.btnPrev.setOnClickListener {
            controller.previousMatch()
            if (controller.matchCount > 0) {
                b.txtMatches.text = "${controller.currentMatch + 1}/${controller.matchCount}"
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
        code = null
    }
}
