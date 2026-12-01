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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager

class FilesFragment : Fragment() {

    private var binding: FragmentFilesBinding? = null
    private lateinit var adapter: FilesAdapter
    private var current: ApkNode? = null
    private var searchJob: Job? = null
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
        searchJob?.cancel()
        val needle = query
        if (needle.isEmpty()) {
            val folders = node.children.count { it.isDirectory }
            adapter.submit(node.children)
            val files = node.children.size - folders
            val folderCount = resources.getQuantityString(R.plurals.folder_count, folders, folders)
            val fileSummary = resources.getQuantityString(
                R.plurals.folder_summary, files, files, Formatters.bytes(node.totalSize)
            )
            b.txtSummary.text = getString(R.string.directory_summary, folderCount, fileSummary)
            return
        }
        adapter.submit(emptyList())
        b.txtSummary.setText(R.string.searching_files)
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            val matches = withContext(Dispatchers.Default) {
                val byPath = '/' in needle
                node.descendants().filter { child ->
                    ensureActive()
                    val value = if (byPath) child.path else child.name
                    value.contains(needle, ignoreCase = true)
                }.take(RESULT_LIMIT + 1).toList()
            }
            adapter.submit(matches.take(RESULT_LIMIT), showPaths = true)
            val count = if (matches.size > RESULT_LIMIT) "$RESULT_LIMIT+" else matches.size.toString()
            b.txtSummary.text = resources.getQuantityString(
                R.plurals.file_search_count, matches.size, count, node.path
            )
        }
    }

    private companion object {
        const val RESULT_LIMIT = 500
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
