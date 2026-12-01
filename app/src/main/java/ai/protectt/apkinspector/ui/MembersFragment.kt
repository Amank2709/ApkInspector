package ai.protectt.apkinspector.ui

import ai.protectt.apkinspector.R
import ai.protectt.apkinspector.core.CodeIndex
import ai.protectt.apkinspector.databinding.FragmentMembersBinding
import ai.protectt.apkinspector.databinding.ItemClassHeaderBinding
import ai.protectt.apkinspector.databinding.ItemMemberBinding
import ai.protectt.apkinspector.databinding.ItemSectionBinding
import ai.protectt.apkinspector.util.Formatters
import ai.protectt.apkinspector.util.Prefs
import ai.protectt.apkinspector.util.show
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch

/**
 * Fields and methods of the open class. Tapping a member jumps to it in the Java pane,
 * long-pressing jumps to it in the smali pane.
 */
class MembersFragment : Fragment() {

    private var binding: FragmentMembersBinding? = null
    private val model: ClassViewModel by activityViewModels()
    private lateinit var adapter: MembersAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val b = FragmentMembersBinding.inflate(inflater, container, false)
        binding = b
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = binding ?: return
        adapter = MembersAdapter(
            onTap = { member -> jump(member, ClassViewModel.TAB_JAVA) },
            onHold = { member -> jump(member, ClassViewModel.TAB_SMALI) }
        )
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter

        viewLifecycleOwner.lifecycleScope.launch {
            model.detail.collect { detail ->
                val view2 = binding ?: return@collect
                view2.loading.show(detail == null)
                if (detail != null) adapter.submit(build(detail))
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            model.detailError.collect { error ->
                val view2 = binding ?: return@collect
                if (error != null) {
                    view2.loading.show(false)
                    adapter.submit(listOf(MemberItem.Error(error)))
                }
            }
        }
    }

    private fun build(detail: CodeIndex.ClassDetail): List<MemberItem> {
        val hide = Prefs.hideSynthetic(requireContext())
        val out = ArrayList<MemberItem>()
        out.add(MemberItem.Header(detail))

        val fields = detail.fields.filter { !hide || !isSynthetic(it) }
        if (fields.isNotEmpty()) {
            out.add(MemberItem.Section(getString(R.string.section_fields), fields.size))
            fields.forEach { out.add(MemberItem.Row(it)) }
        }
        val methods = detail.methods.filter { !hide || !isSynthetic(it) }
        if (methods.isNotEmpty()) {
            out.add(MemberItem.Section(getString(R.string.section_methods), methods.size))
            methods.forEach { out.add(MemberItem.Row(it)) }
        }
        return out
    }

    private fun isSynthetic(member: CodeIndex.MemberRef): Boolean =
        (member.accessFlags and 0x1000) != 0 ||
                member.name.startsWith(R8_LAMBDA) ||
                member.name.startsWith("access" + DOLLAR)

    private fun jump(member: CodeIndex.MemberRef, tab: Int) {
        val needle: String
        val fallback: String
        if (member.kind == CodeIndex.MemberKind.FIELD) {
            needle = if (tab == ClassViewModel.TAB_SMALI) " ${member.name}:" else " ${member.name}"
            fallback = member.name
        } else {
            val shown = if (member.kind == CodeIndex.MemberKind.CONSTRUCTOR &&
                tab == ClassViewModel.TAB_JAVA
            ) {
                model.ref?.simpleName?.substringAfterLast(DOLLAR).orEmpty()
            } else {
                member.name
            }
            needle = if (tab == ClassViewModel.TAB_SMALI) " ${member.name}(" else "$shown("
            fallback = member.name
        }
        model.requestJump(tab, needle, fallback)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding = null
    }

    companion object {
        private val DOLLAR = 36.toChar().toString()
        private val R8_LAMBDA = DOLLAR + "r8" + DOLLAR
    }

    // ------------------------------------------------------------------ list

    sealed class MemberItem {
        data class Header(val detail: CodeIndex.ClassDetail) : MemberItem()
        data class Section(val title: String, val count: Int) : MemberItem()
        data class Row(val member: CodeIndex.MemberRef) : MemberItem()
        data class Error(val message: String) : MemberItem()
    }

    private class MembersAdapter(
        private val onTap: (CodeIndex.MemberRef) -> Unit,
        private val onHold: (CodeIndex.MemberRef) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var items: List<MemberItem> = emptyList()

        fun submit(newItems: List<MemberItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun getItemViewType(position: Int) = when (items[position]) {
            is MemberItem.Header -> 0
            is MemberItem.Section -> 1
            is MemberItem.Row -> 2
            is MemberItem.Error -> 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return when (viewType) {
                0 -> HeaderVH(ItemClassHeaderBinding.inflate(inflater, parent, false))
                1 -> SectionVH(ItemSectionBinding.inflate(inflater, parent, false))
                3 -> SectionVH(ItemSectionBinding.inflate(inflater, parent, false))
                else -> MemberVH(ItemMemberBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is MemberItem.Header -> (holder as HeaderVH).bind(item.detail)
                is MemberItem.Section -> (holder as SectionVH).bind(item.title, "${item.count}")
                is MemberItem.Error -> (holder as SectionVH).bind(item.message, "")
                is MemberItem.Row -> (holder as MemberVH).bind(item.member, onTap, onHold)
            }
        }

        private class HeaderVH(val binding: ItemClassHeaderBinding) :
            RecyclerView.ViewHolder(binding.root) {
            fun bind(detail: CodeIndex.ClassDetail) {
                val context = binding.root.context
                binding.txtKind.text = KindStyle.label(detail.ref.kind)
                binding.txtKind.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, KindStyle.color(detail.ref.kind))
                )
                binding.txtSignature.text = buildString {
                    append(Formatters.accessFlags(detail.ref.accessFlags)).append(' ')
                    append(detail.ref.fqName)
                    detail.superName?.let {
                        if (it != "java.lang.Object") append("\n    extends ").append(it)
                    }
                    if (detail.interfaces.isNotEmpty()) {
                        append("\n    implements ").append(detail.interfaces.joinToString(", "))
                    }
                }
                binding.txtDetails.text = buildString {
                    append(detail.fields.size).append(" fields · ")
                    append(detail.methods.size).append(" methods · ")
                    append(detail.ref.dexName)
                    detail.sourceFile?.let { append("\nsource: ").append(it) }
                }
            }
        }

        private class SectionVH(val binding: ItemSectionBinding) :
            RecyclerView.ViewHolder(binding.root) {
            fun bind(title: String, count: String) {
                binding.sectionTitle.text = title
                binding.sectionCount.text = count
            }
        }

        private class MemberVH(val binding: ItemMemberBinding) :
            RecyclerView.ViewHolder(binding.root) {
            fun bind(
                member: CodeIndex.MemberRef,
                onTap: (CodeIndex.MemberRef) -> Unit,
                onHold: (CodeIndex.MemberRef) -> Unit
            ) {
                val context = binding.root.context
                val isField = member.kind == CodeIndex.MemberKind.FIELD
                binding.badge.text = if (isField) "f" else "m"
                binding.badge.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        context,
                        if (isField) R.color.kind_field else R.color.kind_method
                    )
                )
                binding.txtSignature.text = member.signature
                binding.txtModifiers.text = Formatters.accessFlags(member.accessFlags)
                binding.trailing.show(member.instructionCount > 0)
                binding.trailing.text = "${member.instructionCount} ops"
                binding.root.setOnClickListener { onTap(member) }
                binding.root.setOnLongClickListener {
                    onHold(member)
                    true
                }
            }
        }
    }
}
