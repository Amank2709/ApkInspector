package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.databinding.FragmentFilesBinding
import ai.protectt.apkinspector.databinding.ItemCrumbBinding
import ai.protectt.apkinspector.model.ApkNode
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.show
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Toast
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager

class FilesFragment : Fragment() {

    private var binding: FragmentFilesBinding? = null
    private lateinit var adapter: FilesAdapter
    private var current: ApkNode? = null
    private var query: String = ""

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            val parent = current?.parent ?: return
            open(parent)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentFilesBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return
        adapter = FilesAdapter(emptyList()) { node -> onNodeClicked(node) }
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter

        b.search.edtSearch.hint = getString(R.string.search_files)
        b.search.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                b.search.btnClearSearch.show(query.isNotEmpty())
                render()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b1: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b1: Int, c: Int) = Unit
        })
        b.search.btnClearSearch.setOnClickListener { b.search.edtSearch.setText("") }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)
        open(ApkSession.root)
    }

    private fun onNodeClicked(node: ApkNode) {
        if (node.isDirectory) {
            binding?.search?.edtSearch?.setText("")
            open(node)
        } else if (node.name.lowercase().endsWith(".dex")) {
            // A DEX opens straight into its class list, which is the point of the app.
            val onDisk = ApkSession.extractedFile(node.path)
            if (onDisk == null) {
                Toast.makeText(requireContext(), "That DEX was not unpacked", Toast.LENGTH_SHORT).show()
                return
            }
            startActivity(
                Intent(requireContext(), DexClassesActivity::class.java)
                    .putExtra(DexClassesActivity.EXTRA_DEX_PATH, onDisk.absolutePath)
                    .putExtra(DexClassesActivity.EXTRA_DEX_NAME, node.name)
            )
        } else {
            startActivity(
                Intent(requireContext(), FileViewerActivity::class.java)
                    .putExtra(FileViewerActivity.EXTRA_PATH, node.path)
            )
        }
    }

    private fun open(node: ApkNode?) {
        current = node ?: ApkSession.root
        syncBackCallback()
        render()
        renderCrumbs()
    }

    /** Only the visible tab may consume the back press. */
    private fun syncBackCallback() {
        backCallback.isEnabled = isResumed && current?.parent != null
    }

    override fun onResume() {
        super.onResume()
        syncBackCallback()
    }

    override fun onPause() {
        super.onPause()
        backCallback.isEnabled = false
    }

    private fun render() {
        val b = binding ?: return
        val node = current ?: return
        val items = if (query.isEmpty()) {
            node.children
        } else {
            collectMatches(node, query)
        }
        adapter.submit(items)
        b.txtSummary.text = if (query.isEmpty()) {
            "${node.children.count { it.isDirectory }} folders · " +
                    "${node.children.count { !it.isDirectory }} files · " +
                    Formatters.bytes(node.totalSize)
        } else {
            "${items.size} matches below /${node.path}"
        }
    }

    private fun collectMatches(node: ApkNode, needle: String): List<ApkNode> {
        val out = ArrayList<ApkNode>()
        fun walk(n: ApkNode) {
            for (child in n.children) {
                if (child.name.contains(needle, ignoreCase = true)) out.add(child)
                if (child.isDirectory) walk(child)
            }
        }
        walk(node)
        return out.take(500)
    }

    private fun renderCrumbs() {
        val b = binding ?: return
        val node = current ?: return
        b.crumbs.removeAllViews()
        val trail = node.trail()
        trail.forEachIndexed { index, crumb ->
            val item = ItemCrumbBinding.inflate(layoutInflater, b.crumbs, false)
            item.crumb.text = if (index == 0) "root" else crumb.name
            val isLast = index == trail.lastIndex
            item.crumb.alpha = if (isLast) 1f else 0.6f
            item.crumb.setTypeface(null, if (isLast) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            item.crumb.setOnClickListener { open(crumb) }
            b.crumbs.addView(item.root)
            if (!isLast) {
                val sep = ItemCrumbBinding.inflate(layoutInflater, b.crumbs, false)
                sep.crumb.text = "/"
                sep.crumb.alpha = 0.35f
                b.crumbs.addView(sep.root)
            }
        }
        b.crumbScroll.post { b.crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }
}
