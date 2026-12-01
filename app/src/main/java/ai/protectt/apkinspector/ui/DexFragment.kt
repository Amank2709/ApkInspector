package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.core.ApkSession
import ai.protectt.apkinspector.core.SmaliEngine
import ai.protectt.apkinspector.databinding.FragmentDexBinding
import ai.protectt.apkinspector.databinding.ItemDexBinding
import ai.protectt.apkinspector.model.DexEntry
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.show
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DexFragment : Fragment() {

    private var binding: FragmentDexBinding? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentDexBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return
        val entries = ApkSession.dexEntries
        b.txtEmpty.show(entries.isEmpty())
        if (entries.isEmpty()) {
            b.txtEmpty.text = "This archive has no classes.dex — it may be an app bundle, " +
                    "a split without code, or a resources-only APK."
        }

        val adapter = DexAdapter(entries) { entry ->
            startActivity(
                Intent(requireContext(), DexClassesActivity::class.java)
                    .putExtra(DexClassesActivity.EXTRA_DEX_PATH, entry.file.absolutePath)
                    .putExtra(DexClassesActivity.EXTRA_DEX_NAME, entry.name)
            )
        }
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            val headers = withContext(Dispatchers.IO) {
                entries.associate { it.file.absolutePath to SmaliEngine.header(it.file) }
            }
            adapter.setHeaders(headers)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }
}

class DexAdapter(
    private val items: List<DexEntry>,
    private val onClick: (DexEntry) -> Unit
) : RecyclerView.Adapter<DexAdapter.VH>() {

    private var headers: Map<String, SmaliEngine.DexHeader?> = emptyMap()

    fun setHeaders(value: Map<String, SmaliEngine.DexHeader?>) {
        headers = value
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemDexBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val entry = items[position]
        val b = holder.binding
        val header = headers[entry.file.absolutePath]

        b.txtName.text = entry.name
        b.txtMeta.text = buildString {
            append(Formatters.bytes(entry.size))
            if (header != null) {
                append("  ·  dex ").append(header.version)
                append("  ·  ").append(header.classDefs).append(" classes")
            }
        }

        if (header == null) {
            b.txtMethodLabel.text = "Reading header…"
            b.methodBar.progress = 0
            b.txtCounts.text = ""
        } else {
            val pct = (header.methodIds * 100 / 65536).coerceIn(0, 100)
            b.txtMethodLabel.text =
                "${header.methodIds} / 65536 method references  ($pct% of the dex limit)"
            b.methodBar.max = 65536
            b.methodBar.setProgressCompat(header.methodIds.coerceAtMost(65536), true)
            b.txtCounts.text = "strings ${header.stringIds}   types ${header.typeIds}   " +
                    "protos ${header.protoIds}   fields ${header.fieldIds}"
        }

        b.card.setOnClickListener { onClick(entry) }
    }

    class VH(val binding: ItemDexBinding) : RecyclerView.ViewHolder(binding.root)
}
