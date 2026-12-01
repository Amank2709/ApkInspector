package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.core.IndexLoader
import ai.protectt.apkinspector.databinding.FragmentCodeBinding
import ai.protectt.apkinspector.databinding.ItemCrumbBinding
import ai.protectt.apkinspector.databinding.ItemRowBinding
import ai.protectt.apkinspector.util.Errors
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.show
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/**
 * The code browser: packages, then sub-packages, then the classes inside them.
 */
class CodeFragment : Fragment() {

    private var binding: FragmentCodeBinding? = null
    private lateinit var adapter: TreeAdapter
    private var current: CodeIndex.PackageDir? = null
    private var query: String = ""

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            // Going up must not re-collapse the chain we just walked out of.
            current?.parent?.let { open(it, collapse = false) }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentCodeBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return

        adapter = TreeAdapter(
            onPackage = { pkg ->
                b.search.edtSearch.setText("")
                open(pkg)
            },
            onClass = { ref -> openClass(ref) }
        )
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter

        b.search.edtSearch.hint = getString(R.string.search_classes)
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

        b.btnSynthetic.setOnClickListener {
            val next = !Prefs.hideSynthetic(requireContext())
            Prefs.setHideSynthetic(requireContext(), next)
            updateFilterLabel()
            render()
        }
        updateFilterLabel()

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, backCallback)

        IndexLoader.ensure()
        viewLifecycleOwner.lifecycleScope.launch {
            IndexLoader.state.collect { state ->
                val view = binding ?: return@collect
                when (state) {
                    is IndexLoader.State.Working -> {
                        view.loading.show(true)
                        view.txtLoading.text = state.stage
                    }
                    is IndexLoader.State.Ready -> {
                        view.loading.show(false)
                        if (current == null) open(CodeIndex.root)
                    }
                    is IndexLoader.State.Failed -> {
                        view.loading.show(false)
                        view.empty.show(true)
                        view.txtEmpty.text = "Could not index the DEX files.\n\n" +
                                Errors.clean(state.message)
                    }
                    IndexLoader.State.Idle -> view.loading.show(true)
                }
            }
        }
    }

    private fun updateFilterLabel() {
        binding?.btnSynthetic?.setText(
            if (Prefs.hideSynthetic(requireContext())) R.string.filter_synthetic_hidden
            else R.string.filter_synthetic_shown
        )
    }

    private fun openClass(ref: CodeIndex.ClassRef) {
        startActivity(
            Intent(requireContext(), ClassActivity::class.java)
                .putExtra(ClassActivity.EXTRA_FQ_NAME, ref.fqName)
        )
    }

    private fun open(node: CodeIndex.PackageDir?, collapse: Boolean = true) {
        val root = CodeIndex.root ?: return
        var target = node ?: root
        if (collapse) {
            // Walk through single-child chains so `com.example.app` is one tap, not three.
            while (target !== root) {
                val only = target.singleChildChain() ?: break
                target = only
            }
        }
        current = target
        syncBackCallback()
        render()
        renderCrumbs()
    }

    /**
     * Only the visible tab may consume the back press — both this fragment and the file
     * browser live in the same pager and register on the same dispatcher.
     */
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
        val hideSynthetic = Prefs.hideSynthetic(requireContext())

        if (query.isNotEmpty()) {
            val hits = CodeIndex.search(query)
                .filter { !hideSynthetic || !isSynthetic(it) }
            adapter.submit(hits.map { TreeItem.Cls(it, showPackage = true) })
            b.txtSummary.text = "${hits.size} matching classes"
            b.empty.show(hits.isEmpty())
            b.txtEmpty.setText(R.string.no_matches)
            return
        }

        val node = current ?: return
        val packages = node.subPackages.values.toList()
        val classes = node.classes.filter { !hideSynthetic || !isSynthetic(it) }
        val items = ArrayList<TreeItem>(packages.size + classes.size)
        packages.forEach { items.add(TreeItem.Pkg(it)) }
        classes.forEach { items.add(TreeItem.Cls(it, showPackage = false)) }
        adapter.submit(items)

        b.txtSummary.text = buildString {
            append(packages.size).append(" packages · ")
            append(classes.size).append(" classes here · ")
            append(Formatters.count(node.totalClasses)).append(" below")
        }
        b.empty.show(items.isEmpty())
        b.txtEmpty.setText(R.string.code_empty)
    }

    private fun isSynthetic(ref: CodeIndex.ClassRef): Boolean {
        val name = ref.simpleName
        return SYNTHETIC_MARKERS.any { name.contains(it) } ||
                (ref.accessFlags and ACC_SYNTHETIC) != 0
    }

    companion object {
        private const val ACC_SYNTHETIC = 0x1000

        // Two dollar signs, built from char codes so the source has no string template.
        private val DD = String(charArrayOf(36.toChar(), 36.toChar()))

        /** Compiler-generated class names that add nothing when reading an app. */
        private val SYNTHETIC_MARKERS = listOf(
            DD + "ExternalSyntheticLambda",
            DD + "Lambda",
            DD + "inlined",
            DD + "serializer"
        )
    }

    private fun renderCrumbs() {
        val b = binding ?: return
        val node = current ?: return
        b.crumbs.removeAllViews()
        val trail = node.trail()
        trail.forEachIndexed { index, crumb ->
            val item = ItemCrumbBinding.inflate(layoutInflater, b.crumbs, false)
            item.crumb.text = if (index == 0) "‹root›" else crumb.name
            val isLast = index == trail.lastIndex
            item.crumb.alpha = if (isLast) 1f else 0.6f
            item.crumb.setTypeface(null, if (isLast) Typeface.BOLD else Typeface.NORMAL)
            item.crumb.setOnClickListener { open(crumb, collapse = false) }
            b.crumbs.addView(item.root)
            if (!isLast) {
                val sep = ItemCrumbBinding.inflate(layoutInflater, b.crumbs, false)
                sep.crumb.text = "."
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

    // ------------------------------------------------------------------ list

    private sealed class TreeItem {
        data class Pkg(val dir: CodeIndex.PackageDir) : TreeItem()
        data class Cls(val ref: CodeIndex.ClassRef, val showPackage: Boolean) : TreeItem()
    }

    private class TreeAdapter(
        private val onPackage: (CodeIndex.PackageDir) -> Unit,
        private val onClass: (CodeIndex.ClassRef) -> Unit
    ) : RecyclerView.Adapter<RowHolder>() {

        private var items: List<TreeItem> = emptyList()

        fun submit(newItems: List<TreeItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            RowHolder(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: RowHolder, position: Int) {
            when (val item = items[position]) {
                is TreeItem.Pkg -> holder.binding.bindRow(
                    title = item.dir.name,
                    subtitle = item.dir.fqName,
                    badgeIconRes = R.drawable.ic_folder,
                    badgeColorRes = R.color.type_folder,
                    trailing = Formatters.count(item.dir.totalClasses),
                    chevron = true,
                    onClick = { onPackage(item.dir) }
                )
                is TreeItem.Cls -> holder.binding.bindRow(
                    title = item.ref.simpleName,
                    subtitle = if (item.showPackage) item.ref.packageName.ifEmpty { "(default)" }
                    else Formatters.accessFlags(item.ref.accessFlags),
                    badgeText = KindStyle.letter(item.ref.kind),
                    badgeColorRes = KindStyle.color(item.ref.kind),
                    onClick = { onClass(item.ref) }
                )
            }
        }
    }
}
