package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.databinding.FragmentSourceBinding
import ai.protectt.apkinspector.util.JavaHighlighter
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.SmaliHighlighter
import ai.protectt.apkinspector.util.copyToClipboard
import ai.protectt.apkinspector.util.exportText
import ai.protectt.apkinspector.util.saveToDownloads
import ai.protectt.apkinspector.util.shareFile
import ai.protectt.apkinspector.util.show
import ai.protectt.apkinspector.util.toast
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** The Java or smali pane of [ClassActivity]. */
class SourceFragment : Fragment() {

    companion object {
        const val KIND_JAVA = "java"
        const val KIND_SMALI = "smali"
        private const val ARG_KIND = "kind"

        fun create(kind: String) = SourceFragment().apply {
            arguments = Bundle().apply { putString(ARG_KIND, kind) }
        }
    }

    private var binding: FragmentSourceBinding? = null
    private var code: CodeViewController? = null
    private val model: ClassViewModel by activityViewModels()

    private val kind: String get() = arguments?.getString(ARG_KIND) ?: KIND_SMALI
    private val isJava: Boolean get() = kind == KIND_JAVA
    private val tabIndex: Int
        get() = if (isJava) ClassViewModel.TAB_JAVA else ClassViewModel.TAB_SMALI

    private var pendingJump: Jump? = null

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
        val controller = CodeViewController(
            requireContext(),
            b.code,
            if (isJava) JavaHighlighter else SmaliHighlighter
        )
        code = controller
        applyViewPrefs()

        b.btnFind.setOnClickListener { toggleFind() }
        b.btnCopy.setOnClickListener {
            requireContext().copyToClipboard(fileName(), controller.text())
        }
        b.btnMore.setOnClickListener { showMore(it) }
        setupFind()

        val flow: StateFlow<SourceState> = if (isJava) model.java else model.smali
        viewLifecycleOwner.lifecycleScope.launch {
            flow.collect { state -> render(state) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            model.jump.collect { jump ->
                if (jump == null || jump.tab != tabIndex) return@collect
                pendingJump = jump
                applyJump()
            }
        }
    }

    private fun render(state: SourceState) {
        val b = binding ?: return
        val controller = code ?: return
        when {
            state.loading -> {
                controller.showLoading(
                    true,
                    state.stage ?: getString(
                        if (isJava) R.string.decompiling else R.string.disassembling
                    )
                )
                b.txtTitle.text = fileName()
            }
            state.error != null -> {
                controller.showLoading(false)
                controller.showError(state.error, if (state.retryable) ::retry else null)
                b.txtTitle.text = fileName()
            }
            state.text != null -> {
                controller.setContent(state.text)
                b.txtTitle.text = "${fileName()}  ·  ${controller.lineCount()} lines"
                applyJump()
            }
        }
    }

    private fun retry() {
        val ref = model.ref ?: return
        if (isJava) model.loadJava(ref)
    }

    private fun applyJump() {
        val jump = pendingJump ?: return
        val controller = code ?: return
        if (controller.lineCount() == 0) return
        var line = controller.findLine(jump.needle)
        if (line < 0) line = controller.findLine(jump.fallback)
        if (line >= 0) controller.focusLine(line)
        pendingJump = null
        model.consumeJump(jump.stamp)
    }

    /** Re-reads the wrap / line-number / font settings. */
    fun applyViewPrefs() {
        val controller = code ?: return
        val context = context ?: return
        controller.setWrap(Prefs.wrap(context))
        controller.setLineNumbers(Prefs.lineNumbers(context))
        controller.setFontSize(Prefs.fontSizeSp(context))
    }

    private fun fileName(): String {
        val ref = model.ref ?: return if (isJava) "Class.java" else "Class.smali"
        val simple = ref.simpleName.substringAfterLast(36.toChar())
        return simple + if (isJava) ".java" else ".smali"
    }

    private fun setupFind() {
        val b = binding ?: return
        b.search.edtSearch.hint = getString(R.string.search_in_code)
        b.search.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val controller = code ?: return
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
            code?.nextMatch()
            showMatchPosition()
        }
        b.btnPrev.setOnClickListener {
            code?.previousMatch()
            showMatchPosition()
        }
    }

    private fun showMatchPosition() {
        val controller = code ?: return
        if (controller.matchCount == 0) return
        binding?.txtMatches?.text = "${controller.currentMatch + 1}/${controller.matchCount}"
    }

    private fun toggleFind() {
        val b = binding ?: return
        val visible = b.findBar.visibility != View.VISIBLE
        b.findBar.show(visible)
        if (visible) b.search.edtSearch.requestFocus() else b.search.edtSearch.setText("")
    }

    private fun showMore(anchor: View) {
        val controller = code ?: return
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, 1, 0, R.string.action_share)
        popup.menu.add(0, 2, 1, R.string.action_save)
        popup.menu.add(0, 3, 2, R.string.action_wrap).apply {
            isCheckable = true
            isChecked = Prefs.wrap(requireContext())
        }
        popup.menu.add(0, 4, 3, R.string.action_line_numbers).apply {
            isCheckable = true
            isChecked = Prefs.lineNumbers(requireContext())
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    val file = requireContext().exportText(fileName(), controller.text())
                    requireContext().shareFile(file, "text/plain", getString(R.string.action_share))
                }
                2 -> {
                    val saved = requireContext()
                        .saveToDownloads(fileName(), "text/plain", controller.text())
                    if (saved != null) {
                        requireContext().toast("Saved to $saved")
                    } else {
                        val file = requireContext().exportText(fileName(), controller.text())
                        requireContext().shareFile(file, "text/plain", getString(R.string.action_save))
                    }
                }
                3 -> {
                    Prefs.setWrap(requireContext(), !Prefs.wrap(requireContext()))
                    applyViewPrefs()
                }
                4 -> {
                    Prefs.setLineNumbers(requireContext(), !Prefs.lineNumbers(requireContext()))
                    applyViewPrefs()
                }
            }
            true
        }
        popup.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
        code = null
    }
}
