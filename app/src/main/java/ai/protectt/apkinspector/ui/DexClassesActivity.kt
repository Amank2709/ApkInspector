package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.SmaliEngine
import ai.protectt.apkinspector.databinding.ActivityDexClassesBinding
import ai.protectt.apkinspector.databinding.ItemRowBinding
import ai.protectt.apkinspector.model.SmaliClass
import ai.protectt.apkinspector.util.Errors
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.shareFile
import ai.protectt.apkinspector.util.show
import ai.protectt.apkinspector.util.padForSystemBars
import ai.protectt.apkinspector.util.toast
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Flat class list for a single DEX, with method counts and the bulk smali export.
 * The package tree lives in [CodeFragment]; this screen is the per-DEX view.
 */
class DexClassesActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_DEX_PATH = "dex_path"
        const val EXTRA_DEX_NAME = "dex_name"
    }

    private lateinit var binding: ActivityDexClassesBinding
    private lateinit var adapter: DexClassesAdapter

    private var dexFile: File? = null
    private var dexName: String = "classes.dex"
    private var all: List<SmaliClass> = emptyList()
    private var query: String = ""
    private var sortByMethods = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDexClassesBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        val path = intent.getStringExtra(EXTRA_DEX_PATH)
        dexName = intent.getStringExtra(EXTRA_DEX_NAME) ?: "classes.dex"
        if (path == null) {
            finish()
            return
        }
        dexFile = File(path)

        binding.toolbar.title = dexName
        binding.toolbar.subtitle = getString(R.string.title_classes)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_sort_name -> {
                    sortByMethods = false; render(); true
                }
                R.id.action_sort_methods -> {
                    sortByMethods = true; render(); true
                }
                R.id.action_export -> {
                    exportSmali(); true
                }
                else -> false
            }
        }

        adapter = DexClassesAdapter { smaliClass ->
            startActivity(
                Intent(this, ClassActivity::class.java)
                    .putExtra(ClassActivity.EXTRA_FQ_NAME, smaliClass.displayName)
                    .putExtra(ClassActivity.EXTRA_TYPE, smaliClass.type)
                    .putExtra(ClassActivity.EXTRA_DEX_PATH, dexFile?.absolutePath)
                    .putExtra(ClassActivity.EXTRA_DEX_NAME, dexName)
            )
        }
        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter

        binding.search.edtSearch.hint = getString(R.string.search_classes)
        binding.search.edtSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim().orEmpty()
                binding.search.btnClearSearch.show(query.isNotEmpty())
                render()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        binding.search.btnClearSearch.setOnClickListener { binding.search.edtSearch.setText("") }

        load()
    }

    private fun load() {
        val file = dexFile ?: return
        binding.loading.show(true)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    SmaliEngine.classes(file) { done, total ->
                        lifecycleScope.launch {
                            binding.txtLoading.text = "Reading classes… $done / $total"
                        }
                    }
                }
            }
            binding.loading.show(false)
            result.fold(
                onSuccess = {
                    all = it
                    render()
                },
                onFailure = { error ->
                    binding.txtEmpty.show(true)
                    binding.txtEmpty.text = "Could not parse $dexName\n\n" +
                            Errors.userMessage(error)
                }
            )
        }
    }

    private fun render() {
        var items = if (query.isEmpty()) all
        else all.filter { it.displayName.contains(query, ignoreCase = true) }

        items = if (sortByMethods) items.sortedByDescending { it.methodCount }
        else items.sortedBy { it.displayName }

        adapter.submit(items)
        binding.txtEmpty.show(items.isEmpty() && all.isNotEmpty())
        binding.txtSummary.text = buildString {
            append(items.size)
            if (query.isNotEmpty()) append(" of ").append(all.size)
            append(" classes")
            val methods = all.sumOf { it.methodCount }
            if (query.isEmpty() && methods > 0) {
                append("  ·  ").append(Formatters.count(methods)).append(" methods")
            }
            if (sortByMethods) append("  ·  by method count")
        }
    }

    private fun exportSmali() {
        val file = dexFile ?: return
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.action_export_smali)
            .setMessage("Disassembling every class in $dexName. This can take a while for a large DEX.")
            .setCancelable(false)
            .show()

        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    SmaliEngine.exportSmaliZip(file, dexName, cacheDir) { stage ->
                        lifecycleScope.launch { dialog.setMessage(stage) }
                    }
                }
            }
            dialog.dismiss()
            result.fold(
                onSuccess = { zip -> shareFile(zip, "application/zip", "Share smali") },
                onFailure = { toast("Export failed: ${it.message}") }
            )
        }
    }
}

private class DexClassesAdapter(
    private val onClick: (SmaliClass) -> Unit
) : RecyclerView.Adapter<RowHolder>() {

    private var items: List<SmaliClass> = emptyList()

    fun submit(newItems: List<SmaliClass>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        RowHolder(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: RowHolder, position: Int) {
        val item = items[position]
        holder.binding.bindRow(
            title = item.simpleName,
            subtitle = item.packageName,
            meta = Formatters.accessFlags(item.accessFlags),
            badgeText = badgeFor(item.accessFlags),
            badgeColorRes = colorFor(item.accessFlags),
            trailing = "${item.methodCount}m",
            onClick = { onClick(item) }
        )
    }

    private fun badgeFor(flags: Int): String = when {
        flags and 0x2000 != 0 -> "@"
        flags and 0x200 != 0 -> "I"
        flags and 0x4000 != 0 -> "E"
        flags and 0x400 != 0 -> "A"
        else -> "C"
    }

    private fun colorFor(flags: Int): Int = when {
        flags and 0x2000 != 0 -> R.color.kind_annotation
        flags and 0x200 != 0 -> R.color.kind_interface
        flags and 0x4000 != 0 -> R.color.kind_enum
        flags and 0x400 != 0 -> R.color.kind_abstract
        else -> R.color.kind_class
    }
}
